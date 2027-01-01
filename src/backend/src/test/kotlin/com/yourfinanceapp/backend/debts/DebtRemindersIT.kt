package com.yourfinanceapp.backend.debts

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.notifications.application.ReminderTimesChanged
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.notification.NotificationKeys
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** Reminders of a debt before its due date (FR-DBT-022, BR-DBT-023, DEC-331). */
@RecordApplicationEvents
class DebtRemindersIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob
    @Autowired private lateinit var events: ApplicationEvents

    private val bogota = ZoneId.of("America/Bogota")
    private val due = LocalDate.of(2026, 4, 30)
    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(bogota).toInstant()

    private class Told(val title: String, val body: String, val target: String, val id: UUID)

    private fun ok(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun account(user: TestUser): UUID = UUID.randomUUID().also { id ->
        ok(
            command(
                user, "CreateAccount", mapOf("id" to id, "name" to "Wallet ${id.toString().take(8)}", "description" to "", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 30_000_000),
                recordedAt = at("2026-03-10T10:00"),
            ),
        )
    }

    private fun ana(user: TestUser): UUID = UUID.randomUUID().also { id -> ok(command(user, "CreateCounterparty", mapOf("id" to id, "firstName" to "Ana", "lastName" to "Mora"))) }

    private fun create(user: TestUser, id: UUID, more: Map<String, Any?> = emptyMap(), recordedAt: String = "2026-04-01T12:00"): CommandAnswer = command(
        user, "CreateDebt",
        mapOf("id" to id, "transactionId" to UUID.randomUUID(), "kind" to "borrowed", "counterpartyId" to ana(user), "accountId" to account(user), "amountMinor" to 5_000_000, "dueDate" to due.toString()) + more,
        recordedAt = at(recordedAt),
    )

    private fun debt(user: TestUser, vararg more: Pair<String, Any?>, recordedAt: String = "2026-04-01T12:00"): UUID = UUID.randomUUID().also { ok(create(user, it, more.toMap(), recordedAt)) }

    private fun set(user: TestUser, debt: UUID, reminders: List<String>, remindAt: String? = null, recordedAt: String = "2026-04-02T12:00"): CommandAnswer =
        command(user, "SetDebtReminders", mapOf("debtId" to debt, "reminders" to reminders, "remindAt" to remindAt), recordedAt = at(recordedAt))

    private fun told(user: TestUser): List<Told> = asUser(user) { db ->
        db.sql("select title, body, target_type, target_id from app.notification where type = 'debts' order by created_at, id")
            .query { rs, _ -> Told(rs.getString(1), rs.getString(2), rs.getString(3), rs.getObject(4, UUID::class.java)) }.list()
    }

    private fun stored(user: TestUser, debt: UUID): String = asUser(user) {
        it.sql("select concat_ws(' ', coalesce(array_to_string(reminders, ','), 'default'), coalesce(remind_at::text, 'general')) from app.debt where id = ?").param(debt).query(String::class.java).single()
    }

    /** The moments of [from] to [to], at 09:00 and at 18:45 of each day, at which [user] is told something of their debts. */
    private fun toldAt(user: TestUser, from: String, to: String): List<String> {
        val moments = generateSequence(LocalDate.parse(from)) { it.plusDays(1) }.takeWhile { it <= LocalDate.parse(to) }
            .flatMap { day -> sequenceOf(LocalTime.of(9, 0), LocalTime.of(18, 45)).map { day.atTime(it) } }.toList()
        var since = moments.first().minusHours(1).atZone(bogota).toInstant()
        return moments.filter { moment ->
            val before = told(user).size
            val now = moment.atZone(bogota).toInstant()
            reminders.run(now, since)
            since = now
            told(user).size > before
        }.map { it.toString() }
    }

    @Test
    fun `AC-DBT-022-01 one day before without choosing, once`() {
        val user = registerUser()
        val debt = debt(user)
        assertEquals("default general", stored(user, debt))
        reminders.run(at("2026-04-29T08:59"))
        assertEquals(0, told(user).size)
        reminders.run(at("2026-04-29T09:00"))
        reminders.run(at("2026-04-29T09:01"))
        val told = told(user).single()
        assertEquals("Your debt with Ana Mora is due tomorrow", told.title)
        assertTrue(told.body.startsWith("$ 50.000 · "), told.body)
        assertEquals("debt" to debt, told.target to told.id)
        // The phone gives it the same id, so it is told once (AC-DBT-022-10, BR-NOT-010).
        val ids = asUser(user) { it.sql("select id from app.notification where type = 'debts'").query(UUID::class.java).list() }
        assertEquals(listOf(UUID.fromString(NotificationKeys.idOf(user.id.toString(), NotificationKeys.debt(LocalDate.of(2026, 4, 29), debt.toString())))), ids)
        // The day after the due date it is still told that it passed (FR-DBT-008).
        reminders.run(at("2026-04-30T09:00"))
        assertEquals(1, told(user).size)
        reminders.run(at("2026-05-01T09:00"))
        assertEquals(listOf("Your debt with Ana Mora is due tomorrow", "Overdue debt"), told(user).map { it.title })
    }

    @Test
    fun `AC-DBT-022-02 the chosen ones, at their time and at no other`() {
        val user = registerUser()
        val debt = debt(user, "reminders" to listOf("same_day", "one_week"), "remindAt" to "18:45")
        assertEquals("one_week,same_day 18:45:00", stored(user, debt))
        assertEquals(listOf("2026-04-23T18:45", "2026-04-30T18:45"), toldAt(user, "2026-04-22", "2026-04-30"))
        assertEquals(listOf("Your debt with Ana Mora is due in a week", "Your debt with Ana Mora is due today"), told(user).map { it.title })
    }

    @Test
    fun `AC-DBT-022-02 its own time is one of the moments at which the backend wakes up`() {
        val user = registerUser()
        debt(user, "reminders" to listOf("one_week"), "remindAt" to "18:46")
        assertEquals(1, events.stream(ReminderTimesChanged::class.java).count())
        fun next(after: String) = generateSequence(at(after)) { reminders.next(it) }.drop(1).takeWhile { it <= at("2026-04-25T00:00") }.toList()
        assertTrue(at("2026-04-23T18:46") in next("2026-04-22T00:00"))
        assertFalse(at("2026-04-22T18:46") in next("2026-04-22T00:00") || at("2026-04-24T18:46") in next("2026-04-22T00:00"))
    }

    @Test
    fun `AC-DBT-022-03 paid before, nothing is sent`() {
        val user = registerUser()
        val debt = debt(user)
        val account = asUser(user) { it.sql("select account_id from app.debt where id = ?").param(debt).query(UUID::class.java).single() }
        ok(
            command(
                user, "AddDebtRecord",
                mapOf("id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to account, "amountMinor" to 5_000_000),
                recordedAt = at("2026-04-28T12:00"),
            ),
        )
        assertEquals(emptyList(), toldAt(user, "2026-04-29", "2026-05-01"))
        // A closed debt has no reminders to set.
        set(user, debt, listOf("same_day"), recordedAt = "2026-04-28T13:00").let { assertEquals(listOf("BR-DBT-023", "error.br_dbt_023.closed"), listOf(it.ruleId, it.body.path("messageKey").asText())) }
    }

    @Test
    fun `AC-DBT-022-04 without reminders only the day after the due date is told`() {
        val user = registerUser()
        val debt = debt(user)
        ok(set(user, debt, emptyList()))
        assertEquals(" general", stored(user, debt))
        assertEquals(listOf("2026-05-01T09:00"), toldAt(user, "2026-04-22", "2026-05-01"))
        assertEquals(listOf("Overdue debt"), told(user).map { it.title })
    }

    @Test
    fun `AC-DBT-022-05 what cannot be chosen is refused and nothing changes`() {
        val user = registerUser()
        val debt = debt(user, "reminders" to listOf("three_days"), "remindAt" to "18:45")
        fun refused(answer: CommandAnswer) = answer.ruleId to answer.body.path("messageKey").asText()
        assertEquals("BR-DBT-023" to "error.br_dbt_023", refused(set(user, debt, listOf("same_day", "one_day", "three_days", "one_week"))))
        assertEquals("BR-DBT-023" to "error.br_dbt_023", refused(set(user, debt, listOf("one_day", "one_day"))))
        assertEquals("BR-DBT-023" to "error.br_dbt_023", refused(set(user, debt, listOf("one_month"))))
        for (wrong in listOf("18:45:30", "25:00", "tomorrow")) assertEquals("BR-NOT-005", set(user, debt, listOf("one_day"), wrong).ruleId, wrong)
        assertEquals("three_days 18:45:00", stored(user, debt))
        // Neither the database takes them, whatever writes them.
        for (wrong in listOf("reminders = '{one_month}'", "reminders = '{same_day,one_day,three_days,one_week}'", "remind_at = '18:45:30'")) {
            assertTrue(runCatching { asUser(user) { it.sql("update app.debt set $wrong where id = ?").param(debt).update() } }.isFailure, wrong)
        }
        // Without a due date there is nothing to remind, when it is recorded and after.
        assertEquals("BR-DBT-023" to "error.br_dbt_023.no_due_date", refused(create(user, UUID.randomUUID(), mapOf("dueDate" to null, "reminders" to listOf("one_day")))))
        val open = debt(user, "dueDate" to null)
        assertEquals("BR-DBT-023" to "error.br_dbt_023.no_due_date", refused(set(user, open, listOf("one_day"))))
        // Nor does someone else set them.
        assertEquals("rejected", set(registerUser(), debt, listOf("one_day")).outcome)
        assertEquals("three_days 18:45:00", stored(user, debt))
    }

    @Test
    fun `AC-DBT-022-06 a moment that had passed does not come, and a new date has its own`() {
        val user = registerUser()
        val debt = debt(user, recordedAt = "2026-04-29T10:00")
        reminders.run(at("2026-04-29T10:01"))
        assertEquals(0, told(user).size)
        ok(command(user, "ExtendDebtDueDate", mapOf("debtId" to debt, "dueDate" to "2026-05-15"), recordedAt = at("2026-04-29T18:00")))
        assertEquals(listOf("2026-05-14T09:00"), toldAt(user, "2026-04-29", "2026-05-15"))
        assertEquals("Your debt with Ana Mora is due tomorrow", told(user).single().title)
    }

    @Test
    fun `BR-DBT-023 what had passed when they were set again does not come`() {
        val user = registerUser()
        val debt = debt(user, "reminders" to listOf("one_week"))
        // The day before, at 10:00: one day before at 09:00 had passed; at 18:45 it had not.
        ok(set(user, debt, listOf("one_day"), recordedAt = "2026-04-29T10:00"))
        reminders.run(at("2026-04-29T10:01"))
        assertEquals(0, told(user).size)
        ok(set(user, debt, listOf("one_day"), "18:45", recordedAt = "2026-04-29T10:02"))
        reminders.run(at("2026-04-29T18:44"))
        assertEquals(0, told(user).size)
        reminders.run(at("2026-04-29T18:45"))
        assertEquals(1, told(user).size)
        // An empty time goes back to the one of debts.
        ok(set(user, debt, listOf("same_day"), "", recordedAt = "2026-04-29T19:00"))
        assertEquals("same_day general", stored(user, debt))
        reminders.run(at("2026-04-30T09:00"))
        assertEquals(listOf("Your debt with Ana Mora is due tomorrow", "Your debt with Ana Mora is due today"), told(user).map { it.title })
    }

    @Test
    fun `BR-NOT-002 with debts turned off nothing is sent`() {
        val user = registerUser()
        debt(user)
        ok(command(user, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("debts" to false))))
        assertEquals(emptyList(), toldAt(user, "2026-04-28", "2026-05-01"))
    }

    @Test
    fun `AC-DBT-022-10 the phone receives what it needs to remind without a connection`() {
        val user = registerUser()
        val debt = debt(user, "reminders" to listOf("one_week", "same_day"), "remindAt" to "18:45")
        fun row(): JsonNode {
            val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
            return mapper.readTree(response.contentAsString).path("changes").map { it.path("row") }.single { it.path("id").asText() == debt.toString() }
        }
        row().let { row ->
            assertEquals(listOf("one_week", "same_day"), row.path("reminders").map { it.asText() })
            assertEquals("18:45:00", row.path("remind_at").asText())
            assertTrue(row.path("remind_set_at").isNull)
        }
        ok(set(user, debt, emptyList(), recordedAt = "2026-04-02T12:00"))
        row().let { row ->
            assertTrue(row.path("reminders").isArray && row.path("reminders").isEmpty)
            assertTrue(row.path("remind_at").isNull)
            assertEquals(at("2026-04-02T12:00"), java.time.OffsetDateTime.parse(row.path("remind_set_at").asText()).toInstant())
        }
    }
}
