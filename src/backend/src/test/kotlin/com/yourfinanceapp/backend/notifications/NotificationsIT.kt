package com.yourfinanceapp.backend.notifications

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.jobs.JobsController
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalTime
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Inbox, preferences, push delivery, balance alerts and planned-payment reminders (NOT, FR-PLN-006). */
class NotificationsIT : IntegrationTest() {
    @Autowired private lateinit var push: FakePushSender
    @Autowired private lateinit var reminders: RemindersJob

    private class Entry(val type: String, val title: String, val body: String, val read: Boolean)

    @BeforeTest
    fun clean() = push.reset()

    private var minute = 0L
    private fun at(day: String): Instant = Instant.parse("${day}T15:00:00Z").plusSeconds(60 * ++minute)

    private fun register(user: TestUser, token: String?, zone: String = "America/Bogota", installation: UUID = UUID.randomUUID()): Int =
        mockMvc.perform(
            post("/v1/devices").header(FakeTokenVerifier.HEADER, user.firebaseUid).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(mapOf("id" to installation, "pushToken" to token, "timeZone" to zone))),
        ).andReturn().response.status

    private fun preferences(user: TestUser): JsonNode = mapper.readTree(
        mockMvc.perform(get("/v1/notification-preferences").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString,
    )

    private fun inbox(user: TestUser): List<Entry> = asUser(user) { db ->
        db.sql("select type, title, body, read from app.notification order by created_at, id")
            .query { rs, _ -> Entry(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)) }.list()
    }

    private fun ok(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun category(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun account(user: TestUser, balance: Long, type: String = "checking", extra: Map<String, Any?> = emptyMap()): UUID = UUID.randomUUID().also { id ->
        ok(
            command(
                user, "CreateAccount",
                mapOf("id" to id, "name" to "Checking", "description" to "Checking", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
                recordedAt = at("2026-03-01"),
            ),
        )
    }

    private fun move(user: TestUser, account: UUID, type: String, amount: Long) = ok(
        command(
            user, "RecordTransaction",
            mapOf(
                "id" to UUID.randomUUID(), "type" to type, "amountMinor" to amount, "accountId" to account,
                "categoryId" to category(user, if (type == "expense") "food_drinks_restaurant" else "income_salary"),
                "paymentMethod" to if (type == "expense") "cash" else "bank_transfer",
            ),
            recordedAt = at("2026-03-02"),
        ),
    )

    private fun rent(user: TestUser, account: UUID, reminder: String = "three_days", due: String = "2026-04-01"): UUID = UUID.randomUUID().also { id ->
        ok(
            command(
                user, "CreatePlannedPayment",
                mapOf(
                    "id" to id, "type" to "expense", "name" to "Rent", "categoryId" to category(user, "housing_rent"), "accountId" to account,
                    "amountMinor" to 150_000_000, "currency" to "COP", "paymentMethod" to "bank_transfer", "paymentDate" to due, "reminder" to reminder,
                ),
                recordedAt = at("2026-03-20"),
            ),
        )
    }

    private fun planned(now: Instant): Int = reminders.run(now).plannedPayments

    private fun occurrence(user: TestUser, payment: UUID): UUID =
        asUser(user) { it.sql("select id from app.occurrence where planned_payment_id = ?").param(payment).query(UUID::class.java).single() }

    @Test
    fun `AC-PLN-006-01 three days before`() {
        val user = registerUser()
        assertEquals(204, register(user, "phone-1"))
        rent(user, account(user, 500_000_000))
        // 08:00 in Bogotá: not yet; 09:00 sends it; later runs and a repeated run send nothing more (BR-NOT-006).
        assertEquals(0, planned(Instant.parse("2026-03-29T13:00:00Z")))
        assertEquals(1, planned(Instant.parse("2026-03-29T14:00:00Z")))
        assertEquals(0, planned(Instant.parse("2026-03-29T14:00:00Z")))
        assertEquals(0, planned(Instant.parse("2026-03-29T15:00:00Z")))
        assertEquals(0, planned(Instant.parse("2026-03-30T14:00:00Z")))
        val entry = inbox(user).single()
        assertEquals("planned_payments" to "Planned payment", entry.type to entry.title)
        assertEquals("Rent: $ 1.500.000, due on April 1", entry.body)
        assertEquals(listOf("Planned payment"), push.receivedBy("phone-1").map { it.title })
        // AC-PLN-006-04: it can be answered from the notification.
        assertEquals(listOf<String?>("pay,skip"), push.receivedBy("phone-1").map { it.answers })
    }

    @Test
    fun `DEC-206 up to three reminders, each sent once on its day`() {
        val user = registerUser()
        val wallet = account(user, 500_000_000)
        val id = UUID.randomUUID()
        val plan = mapOf(
            "id" to id, "type" to "expense", "name" to "Rent", "categoryId" to category(user, "housing_rent"), "accountId" to wallet,
            "amountMinor" to 150_000_000, "currency" to "COP", "paymentMethod" to "bank_transfer", "paymentDate" to "2026-04-01",
        )
        val refused = command(user, "CreatePlannedPayment", plan + ("reminders" to listOf("same_day", "one_day", "three_days", "one_week")), recordedAt = at("2026-03-20"))
        assertEquals("BR-PLN-006", refused.ruleId)
        ok(command(user, "CreatePlannedPayment", plan + ("reminders" to listOf("same_day", "one_week", "one_day")), recordedAt = at("2026-03-20")))
        // The earliest is also the single reminder older app versions read.
        assertEquals("one_week", asUser(user) { it.sql("select reminder from app.planned_payment where id = ?").param(id).query(String::class.java).single() })
        val days = listOf("2026-03-25", "2026-03-26", "2026-03-31", "2026-04-01")
        assertEquals(listOf(1, 0, 1, 1), days.map { planned(Instant.parse("${it}T14:00:00Z")) })
        assertEquals(0, planned(Instant.parse("2026-04-01T15:00:00Z")))
        assertEquals(3, inbox(user).size)
    }

    @Test
    fun `AC-PLN-006-02 no reminder for confirmed`() {
        val user = registerUser()
        val payment = rent(user, account(user, 500_000_000))
        ok(command(user, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence(user, payment), "transactionId" to UUID.randomUUID()), recordedAt = at("2026-03-28")))
        assertEquals(0, planned(Instant.parse("2026-03-29T14:00:00Z")))
        assertEquals(emptyList(), inbox(user).map { it.type })
    }

    @Test
    fun `AC-PLN-006-03 reminder at the chosen time and in the user's time zone`() {
        val user = registerUser()
        // The device in Madrid makes Madrid the user's zone; 07:00 there is 06:00 UTC on 2026-03-25.
        assertEquals(204, register(user, "phone-madrid", zone = "Europe/Madrid"))
        ok(command(user, "UpdateNotificationPreferences", mapOf("reminderTimes" to mapOf("planned_payments" to "07:00")), recordedAt = at("2026-03-20")))
        rent(user, account(user, 500_000_000), reminder = "same_day", due = "2026-03-25")
        assertEquals(0, planned(Instant.parse("2026-03-25T05:00:00Z")))
        assertEquals(1, planned(Instant.parse("2026-03-25T06:00:00Z")))
        assertEquals(1, push.receivedBy("phone-madrid").size)
    }

    @Test
    fun `BR-SET-002 hidden amounts and Spanish texts`() {
        val user = registerUser()
        ok(command(user, "UpdatePreferences", mapOf("language" to "es"), recordedAt = at("2026-03-20")))
        asUser(user) { it.sql("update app.app_user set hide_amounts = true where id = ?").param(user.id).update() }
        register(user, "phone-1")
        rent(user, account(user, 500_000_000))
        reminders.run(Instant.parse("2026-03-29T14:00:00Z"))
        val entry = inbox(user).single()
        assertEquals("Pago planificado" to "Rent, vence el 1 de abril", entry.title to entry.body)
        assertEquals("Rent, vence el 1 de abril", push.receivedBy("phone-1").single().body)
    }

    @Test
    fun `AC-ACC-004-01 minimum alert fires once per crossing`() {
        val user = registerUser()
        val checking = account(user, 6_000_000, extra = mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 5_000_000))
        move(user, checking, "expense", 1_000_000)
        assertEquals(listOf("Minimum balance reached"), inbox(user).map { it.title })
        assertEquals("The balance of Checking is $ 50.000", inbox(user).single().body)
        // AC-ACC-004-02: no repeat while below.
        move(user, checking, "expense", 500_000)
        assertEquals(1, inbox(user).size)
        // AC-ACC-004-03: re-armed after recovering.
        move(user, checking, "income", 2_500_000)
        move(user, checking, "expense", 2_000_000)
        assertEquals(2, inbox(user).size)
    }

    @Test
    fun `AC-ACC-005-01 maximum alert`() {
        val user = registerUser()
        val savings = account(user, 490_000_000, type = "savings", extra = mapOf("maxAlertEnabled" to true, "maxAlertThresholdMinor" to 500_000_000))
        move(user, savings, "income", 10_000_000)
        assertEquals(listOf("Maximum balance reached"), inbox(user).map { it.title })
        // AC-ACC-005-02: the threshold does not cap the balance, and nothing repeats.
        move(user, savings, "income", 100_000_000)
        assertEquals(1, inbox(user).size)
    }

    @Test
    fun `BR-ACC-006 enabling an alert already below the threshold does not notify`() {
        val user = registerUser()
        val checking = account(user, 4_000_000)
        val edited = mapOf(
            "id" to checking, "name" to "Checking", "description" to "Checking", "type" to "checking", "currency" to "COP", "color" to "#2E7D32",
            "initialBalanceMinor" to 4_000_000, "minAlertEnabled" to true, "minAlertThresholdMinor" to 5_000_000,
        )
        ok(command(user, "UpdateAccount", edited, recordedAt = at("2026-03-01")))
        move(user, checking, "expense", 100_000)
        assertEquals(emptyList(), inbox(user).map { it.title })
    }

    @Test
    fun `AC-NOT-003-01 types listed with reminder times`() {
        val user = registerUser()
        val listed = preferences(user)
        assertEquals(
            listOf("usage_reminder", "accounts", "unsynced", "budgets", "planned_payments", "debts", "goals", "sharing", "joint_account_activity", "friends", "warranties"),
            listed.map { it.path("type").asText() },
        )
        assertTrue(listed.all { it.path("enabled").asBoolean() })
        // AC-NOT-003-03: default times; only reminder types have one.
        val times = listed.filter { !it.path("reminderTime").isMissingNode }.associate { it.path("type").asText() to LocalTime.parse(it.path("reminderTime").asText()) }
        assertEquals(mapOf("usage_reminder" to LocalTime.of(20, 0), "planned_payments" to LocalTime.of(9, 0), "debts" to LocalTime.of(9, 0), "warranties" to LocalTime.of(9, 0)), times)
    }

    @Test
    fun `BR-NOT-001 preferences belong to the type, not to its position in the catalog`() {
        val user = registerUser()
        ok(command(user, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("warranties" to false))))
        val before = TestDatabase.queryAsOwner("select position from app.notification_type where code = 'warranties'")
        // The catalog is reordered, as when a new type is inserted before an existing one.
        TestDatabase.asOwner("update app.notification_type set position = position + 100")
        try {
            val states = preferences(user).associate { it.path("type").asText() to it.path("enabled").asBoolean() }
            assertEquals(false, states["warranties"])
            assertTrue(states.filterKeys { it != "warranties" }.values.all { it })
        } finally {
            TestDatabase.asOwner("update app.notification_type set position = position - 100")
        }
        assertEquals(before, TestDatabase.queryAsOwner("select position from app.notification_type where code = 'warranties'"))
    }

    @Test
    fun `AC-NOT-003-04 time on the hour`() {
        val user = registerUser()
        assertEquals("BR-NOT-005", command(user, "UpdateNotificationPreferences", mapOf("reminderTimes" to mapOf("planned_payments" to "07:30"))).ruleId)
        ok(command(user, "UpdateNotificationPreferences", mapOf("reminderTimes" to mapOf("planned_payments" to "07:00"))))
        val planned = preferences(user).first { it.path("type").asText() == "planned_payments" }
        assertEquals(LocalTime.of(7, 0), LocalTime.parse(planned.path("reminderTime").asText()))
    }

    @Test
    fun `AC-NOT-003-05 only scheduled types have a time`() {
        val user = registerUser()
        assertEquals("BR-NOT-006", command(user, "UpdateNotificationPreferences", mapOf("reminderTimes" to mapOf("accounts" to "07:00"))).ruleId)
        ok(command(user, "UpdateNotificationPreferences", mapOf("reminderTimes" to mapOf("debts" to "18:00"))))
        // The database refuses it as well, whatever writes it.
        val refused = runCatching {
            asUser(user) { it.sql("update app.notification_preference set remind_at = '07:00' where type = 'budgets'").update() }
        }
        assertTrue(refused.exceptionOrNull()?.message.orEmpty().contains("BR-NOT-006"))
    }

    private fun usageSentTo(user: TestUser): Int = inbox(user).count { it.type == "usage_reminder" }

    @Test
    fun `AC-NOT-005-01 day without transactions`() {
        val user = registerUser()
        assertEquals(204, register(user, "phone-usage"))
        // 19:00 in Bogotá on 2026-03-10: not yet. 20:00: one reminder; the next hours send nothing more.
        reminders.run(Instant.parse("2026-03-11T00:00:00Z"))
        assertEquals(0, usageSentTo(user))
        reminders.run(Instant.parse("2026-03-11T01:00:00Z"))
        reminders.run(Instant.parse("2026-03-11T01:00:00Z"))
        reminders.run(Instant.parse("2026-03-11T02:00:00Z"))
        val entry = inbox(user).single()
        assertEquals("Record your day" to "You have not recorded any transaction today", entry.title to entry.body)
        assertEquals(listOf("Record your day"), push.receivedBy("phone-usage").map { it.title })
    }

    @Test
    fun `AC-NOT-005-02 day with a transaction`() {
        val user = registerUser()
        val wallet = account(user, 500_000_000)
        ok(
            command(
                user, "RecordTransaction",
                mapOf(
                    "id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 1_000_000, "accountId" to wallet,
                    "categoryId" to category(user, "food_drinks_restaurant"), "paymentMethod" to "cash",
                ),
                // 12:00 in Bogotá on 2026-03-11.
                recordedAt = Instant.parse("2026-03-11T17:00:00Z"),
            ),
        )
        reminders.run(Instant.parse("2026-03-12T01:00:00Z"))
        assertEquals(0, usageSentTo(user))
        // The next day has none: it is reminded.
        reminders.run(Instant.parse("2026-03-13T01:00:00Z"))
        assertEquals(1, usageSentTo(user))
    }

    @Test
    fun `BR-NOT-007 a transaction recorded and deleted the same day counts`() {
        val user = registerUser()
        val wallet = account(user, 500_000_000)
        val expense = UUID.randomUUID()
        ok(
            command(
                user, "RecordTransaction",
                mapOf(
                    "id" to expense, "type" to "expense", "amountMinor" to 1_000_000, "accountId" to wallet,
                    "categoryId" to category(user, "food_drinks_restaurant"), "paymentMethod" to "cash",
                ),
                recordedAt = Instant.parse("2026-03-11T17:00:00Z"),
            ),
        )
        ok(command(user, "DeleteTransaction", mapOf("id" to expense), recordedAt = Instant.parse("2026-03-11T18:00:00Z")))
        reminders.run(Instant.parse("2026-03-12T01:00:00Z"))
        assertEquals(0, usageSentTo(user))
    }

    @Test
    fun `BR-NOT-005 a time zone with a half-hour offset is reminded at the first run after its time`() {
        val user = registerUser()
        assertEquals(204, register(user, "phone-kolkata", zone = "Asia/Kolkata"))
        // 20:00 in Kolkata is 14:30 UTC; the hourly runs come at 14:00 (19:30 there) and 15:00 (20:30 there).
        reminders.run(Instant.parse("2026-03-10T14:00:00Z"))
        assertEquals(0, usageSentTo(user))
        reminders.run(Instant.parse("2026-03-10T15:00:00Z"))
        assertEquals(1, usageSentTo(user))
    }

    @Test
    fun `BR-NOT-002 usage reminder turned off sends nothing`() {
        val user = registerUser()
        ok(command(user, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("usage_reminder" to false))))
        reminders.run(Instant.parse("2026-03-11T01:00:00Z"))
        assertEquals(0, usageSentTo(user))
    }

    @Test
    fun `BR-NOT-002 a type turned off produces neither inbox entry nor push`() {
        val user = registerUser()
        register(user, "phone-1")
        ok(command(user, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("accounts" to false))))
        val checking = account(user, 6_000_000, extra = mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 5_000_000))
        move(user, checking, "expense", 1_000_000)
        assertEquals(emptyList(), inbox(user).map { it.title })
        assertEquals(emptyList(), push.receivedBy("phone-1"))
        // Turning it off kept the reminder times.
        assertEquals(false, preferences(user).first { it.path("type").asText() == "accounts" }.path("enabled").asBoolean())
    }

    @Test
    fun `FR-NOT-004 one inbox entry and one push for every device`() {
        val user = registerUser()
        register(user, "phone-a")
        register(user, "phone-b")
        // A phone without a token yet receives nothing and breaks nothing.
        register(user, null)
        val checking = account(user, 6_000_000, extra = mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 5_000_000))
        move(user, checking, "expense", 1_000_000)
        assertEquals(1, inbox(user).size)
        assertEquals(1, push.sent.size)
        assertEquals(setOf("phone-a", "phone-b"), push.sent.single().tokens.toSet())
    }

    @Test
    fun `ADR-0012 a token that no longer exists is forgotten, and a phone that changes of user stops receiving the previous user's`() {
        val ana = registerUser()
        val bea = registerUser()
        val installation = UUID.randomUUID()
        register(ana, "shared-phone", installation = installation)
        register(ana, "old-phone")
        push.gone += "old-phone"
        val checking = account(ana, 6_000_000, extra = mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 5_000_000))
        move(ana, checking, "expense", 1_000_000)
        assertEquals(listOf<String?>(null), asUser(ana) { it.sql("select push_token from app.device where push_token is null or push_token = 'old-phone'").query(String::class.java).list() })
        // Bea signs in on the shared phone: Ana's next alert does not reach it.
        register(bea, "shared-phone", installation = installation)
        move(ana, checking, "income", 2_500_000)
        move(ana, checking, "expense", 2_500_000)
        assertEquals(2, inbox(ana).size)
        assertEquals(1, push.receivedBy("shared-phone").size)
    }

    @Test
    fun `AC-NOT-001-01 open marks read`() {
        val user = registerUser()
        val ids = List(3) { UUID.randomUUID() }
        asUser(user) { db ->
            ids.forEach { id ->
                db.sql("insert into app.notification (id, user_id, type, title, body) values (?, ?, 'accounts', 'Title', 'Body')").params(id, user.id).update()
            }
        }
        ok(command(user, "MarkNotificationsRead", mapOf("ids" to listOf(ids[0]))))
        assertEquals(2, inbox(user).count { !it.read })
        // AC-NOT-001-02: mark all.
        ok(command(user, "MarkNotificationsRead", mapOf("all" to true)))
        assertEquals(0, inbox(user).count { !it.read })
    }

    @Test
    fun `AC-NOT-007-01 AC-NOT-007-03 clearing leaves the entries read and cleared, and a later one stays`() {
        val user = registerUser()
        asUser(user) { db ->
            repeat(3) { db.sql("insert into app.notification (user_id, type, title, body, created_at) values (?, 'accounts', 'Old', 'Body', now() - interval '1 hour')").params(user.id).update() }
            db.sql("insert into app.notification (user_id, type, title, body, created_at) values (?, 'accounts', 'New', 'Body', now() + interval '1 second')").params(user.id).update()
        }
        val until = java.time.Instant.now()
        ok(command(user, "ClearNotifications", mapOf("until" to until.toString())))
        val rows = asUser(user) { db -> db.sql("select title, read, cleared from app.notification order by title").query { rs, _ -> Triple(rs.getString(1), rs.getBoolean(2), rs.getBoolean(3)) }.list() }
        assertEquals(listOf(Triple("New", false, false), Triple("Old", true, true), Triple("Old", true, true), Triple("Old", true, true)), rows)
        // The rows stay, so a scheduled notification already sent keeps its dedupe key and is not sent again.
        assertEquals(4, rows.size)
    }

    @Test
    fun `ADR-0023 the hourly job needs the scheduler's token`() {
        val path = "/internal/jobs/hourly"
        assertEquals(401, mockMvc.perform(post(path)).andReturn().response.status)
        val answer = mockMvc.perform(post(path).header(JobsController.HEADER, "test-jobs-token")).andReturn().response
        assertEquals(200, answer.status)
        assertTrue(mapper.readTree(answer.contentAsString).has("plannedPaymentReminders"))
        // The endpoint called every 15 minutes is gone.
        assertEquals(404, mockMvc.perform(post("/internal/jobs/reminders").header(JobsController.HEADER, "test-jobs-token")).andReturn().response.status)
    }

    @Test
    fun `ADR-0012 a device's time zone must be valid`() {
        assertEquals(400, register(registerUser(), "phone", zone = "Mars/Olympus"))
    }

    @Test
    fun `AC-AUT-006-03 a phone signed out gets no more of that user's pushes`() {
        val user = registerUser()
        val installation = UUID.randomUUID()
        register(user, "signed-out-phone", installation = installation)
        register(user, "other-phone")
        val forget = { id: UUID -> mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/v1/devices/$id").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.status }
        assertEquals(204, forget(installation))
        // Forgetting it again, or one never registered, is not an error.
        assertEquals(204, forget(installation))
        assertEquals(204, forget(UUID.randomUUID()))
        val checking = account(user, 6_000_000, extra = mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 5_000_000))
        move(user, checking, "expense", 1_000_000)
        assertEquals(emptyList(), push.receivedBy("signed-out-phone"))
        assertEquals(1, push.receivedBy("other-phone").size)
    }
}
