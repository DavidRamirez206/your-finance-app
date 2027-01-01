package com.yourfinanceapp.backend.goals

import com.yourfinanceapp.backend.support.FakePushSender
import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** Personal goals (FR-GOL-001 to FR-GOL-006). */
class GoalsIT : IntegrationTest() {
    @org.springframework.beans.factory.annotation.Autowired lateinit var push: FakePushSender
    @org.springframework.beans.factory.annotation.Autowired lateinit var notifications: com.yourfinanceapp.backend.goals.application.GoalNotifications

    private var clock: Instant = Instant.now().minusSeconds(3_600)

    private fun tick(): Instant = clock.plusSeconds(10).also { clock = it }

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, name: String, balance: Long = 0, type: String = "savings", currency: String = "COP"): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance)))
    }

    private fun goal(id: UUID, vararg changes: Pair<String, Any?>): Map<String, Any?> = mapOf(
        "id" to id, "name" to "Japan trip", "description" to " Spring ", "targetMinor" to 1_000_000_000, "currency" to "cop", "manualSavedMinor" to 0,
        "desiredDate" to LocalDate.now().plusYears(1).toString(), "color" to "#2e7d32", "icon" to "cat_food_groceries", "accountIds" to emptyList<UUID>(),
    ) + changes

    private fun income(user: TestUser, account: UUID, amount: Long) {
        val salary = asUser(user) { it.sql("select id from app.category where default_key = 'income_salary'").query(UUID::class.java).single() }
        ok(run(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "income", "amountMinor" to amount, "accountId" to account, "categoryId" to salary, "paymentMethod" to "bank_transfer")))
    }

    private fun rows(user: TestUser, table: String): List<JsonNode> {
        val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }
    }

    private fun reached(user: TestUser): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(body, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = 'goals'")
            .split('|').filter { it.isNotEmpty() }

    @Test
    fun `AC-GOL-001-01 a goal is created with its linked savings account`() {
        val user = registerUser()
        val fund = account(user, "Trip fund", 200_000_000)
        val id = UUID.randomUUID()
        ok(run(user, "CreateGoal", goal(id, "accountIds" to listOf(fund), "manualSavedMinor" to 5)))
        val row = rows(user, "goal").single()
        assertEquals(listOf("Japan trip", "Spring", "COP", "#2E7D32"), listOf("name", "description", "currency", "color").map { row.path(it).asText().trim() })
        assertEquals(listOf(fund.toString()), row.path("account_ids").map { it.asText() })
        // BR-GOL-003: with a linked account the amount saved is the account's; the typed one is not kept.
        assertEquals(0, row.path("manual_saved_minor").asLong())
        assertEquals(emptyList(), reached(user))
    }

    @Test
    fun `AC-GOL-001-02 only the user's own savings and general accounts are linked, each to one goal`() {
        val user = registerUser()
        val fund = account(user, "Trip fund")
        val first = UUID.randomUUID()
        for (type in listOf("checking", "cash")) {
            assertEquals("error.br_gol_002", refused(run(user, "CreateGoal", goal(first, "accountIds" to listOf(account(user, type, type = type))))))
        }
        assertEquals("error.br_xct_008.not_found", refused(run(user, "CreateGoal", goal(first, "accountIds" to listOf(account(registerUser(), "Other"))))))
        ok(run(user, "CreateGoal", goal(first, "accountIds" to listOf(fund, fund))))
        // AC-GOL-001-03, AC-GOL-004-02: an account already in a goal is not linked to another.
        val car = UUID.randomUUID()
        assertEquals("error.br_gol_002", refused(run(user, "CreateGoal", goal(car, "name" to "Car", "accountIds" to listOf(fund)))))
        ok(run(user, "CreateGoal", goal(car, "name" to "Car")))
        assertEquals("error.br_gol_002", refused(run(user, "UpdateGoal", goal(car, "name" to "Car", "accountIds" to listOf(fund)))))
        // Saving the same goal again keeps its own account.
        ok(run(user, "UpdateGoal", goal(first, "accountIds" to listOf(fund))))
    }

    @Test
    fun `AC-GOL-001-07 a whole general account saves for a goal, which has what the account has`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 25_000_000, type = "general")
        val id = UUID.randomUUID()
        ok(run(user, "CreateGoal", goal(id, "targetMinor" to 60_000_000, "accountIds" to listOf(wallet))))
        assertEquals(listOf(wallet.toString()), rows(user, "goal").single().path("account_ids").map { it.asText() })
        // What it spends lowers what the goal has, and it gets to half of the target, and to the target, with what arrives.
        expense(user, wallet, 5_000_000)
        income(user, wallet, 9_999_999)
        assertEquals(emptyList(), reached(user))
        income(user, wallet, 1)
        assertEquals(listOf("You already have half of your goal Japan trip"), reached(user))
        income(user, wallet, 29_999_999)
        assertEquals(1, reached(user).size)
        income(user, wallet, 1)
        assertEquals("You reached your goal Japan trip", reached(user).last())
        // DEC-177: while it is linked its type and its initial balance stay.
        val other = account(user, "Other wallet", 10_000_000, type = "general")
        ok(run(user, "UpdateGoal", goal(id, "accountIds" to listOf(other))))
        val changed = mapOf("id" to other, "name" to "Other wallet", "description" to "Other wallet", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 10_000_000)
        assertEquals("error.br_acc_008.goal_linked", refused(run(user, "UpdateAccount", changed)))
    }

    @Test
    fun `AC-GOL-001-04 the desired date is later than today, and every required field is checked`() {
        val user = registerUser()
        val id = UUID.randomUUID()
        assertEquals("error.br_gol_004", refused(run(user, "CreateGoal", goal(id, "desiredDate" to LocalDate.now().minusDays(2).toString()))))
        assertEquals("error.br_gol_001.desired_date", refused(run(user, "CreateGoal", goal(id, "desiredDate" to null))))
        assertEquals("error.br_gol_001", refused(run(user, "CreateGoal", goal(id, "name" to ""))))
        assertEquals("error.br_gol_001", refused(run(user, "CreateGoal", goal(id, "targetMinor" to 0))))
        assertEquals("error.br_gol_001.currency", refused(run(user, "CreateGoal", goal(id, "currency" to "EUR"))))
        assertEquals("error.br_gol_001.currency", refused(run(user, "CreateGoal", goal(id, "currency" to null))))
        assertEquals("error.br_gol_001.color", refused(run(user, "CreateGoal", goal(id, "color" to "green"))))
        assertEquals("error.br_gol_001.color", refused(run(user, "CreateGoal", goal(id, "color" to null))))
        assertEquals("error.br_gol_001.icon", refused(run(user, "CreateGoal", goal(id, "icon" to "no_such_icon"))))
        assertEquals("error.br_gol_001.icon", refused(run(user, "CreateGoal", goal(id, "icon" to null))))
        assertEquals(400, run(user, "CreateGoal", mapOf("id" to "not-an-id")).status)
        assertEquals(400, run(user, "CreateGoal", goal(id, "accountIds" to listOf("not-an-id"))).status)
        assertEquals(0L, TestDatabase.queryAsOwner("select count(*) from app.goal where user_id = '${user.id}'").toLong())
    }

    @Test
    fun `AC-GOL-004-01 any field of a goal changes, and its links are replaced`() {
        val user = registerUser()
        val fund = account(user, "Trip fund")
        val id = UUID.randomUUID()
        assertEquals("error.br_xct_008.not_found", refused(run(user, "UpdateGoal", goal(id))))
        ok(run(user, "CreateGoal", goal(id, "accountIds" to listOf(fund))))
        ok(run(user, "UpdateGoal", goal(id, "targetMinor" to 800_000_000, "description" to "  ", "manualSavedMinor" to 150_000_000)))
        val row = rows(user, "goal").single()
        assertEquals(800_000_000, row.path("target_minor").asLong())
        assertTrue(row.path("description").isNull)
        assertEquals(0, row.path("account_ids").size())
        // AC-GOL-003-02: without linked accounts the user types the amount saved.
        assertEquals(150_000_000, row.path("manual_saved_minor").asLong())
        assertEquals("error.br_xct_008.not_found", refused(run(registerUser(), "UpdateGoal", goal(id))))
    }

    @Test
    fun `AC-GOL-005-01 deleting a goal releases its accounts and changes none`() {
        val user = registerUser()
        val fund = account(user, "Trip fund", 5_000)
        val id = UUID.randomUUID()
        ok(run(user, "CreateGoal", goal(id, "accountIds" to listOf(fund))))
        ok(run(user, "DeleteGoal", mapOf("id" to id)))
        ok(run(user, "DeleteGoal", mapOf("id" to id)))
        assertEquals(0L, TestDatabase.queryAsOwner("select count(*) from app.goal where id = '$id'").toLong())
        assertEquals(5_000L, TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$fund'").toLong())
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "name" to "Car", "accountIds" to listOf(fund))))
    }

    @Test
    fun `AC-GOL-006-01 the goal notifies when its linked account reaches the target`() {
        val user = registerUser()
        val fund = account(user, "Car fund", 295_000_000)
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "name" to "Car", "targetMinor" to 300_000_000, "accountIds" to listOf(fund))))
        income(user, fund, 4_999_999)
        assertEquals(emptyList(), reached(user))
        income(user, fund, 1)
        assertEquals(listOf("You reached your goal Car"), reached(user))
    }

    @Test
    fun `AC-GOL-006-02 a goal reached once is never notified again`() {
        val user = registerUser()
        val fund = account(user, "Car fund", 300_000_000)
        val id = UUID.randomUUID()
        // Reached from the start: told once, when it is created.
        ok(run(user, "CreateGoal", goal(id, "name" to "Car", "targetMinor" to 300_000_000, "accountIds" to listOf(fund))))
        assertEquals(1, reached(user).size)
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        ok(run(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100, "accountId" to fund, "categoryId" to category, "paymentMethod" to "bank_transfer")))
        income(user, fund, 500)
        assertEquals(1, reached(user).size)
    }

    private fun expense(user: TestUser, account: UUID, amount: Long) {
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        ok(run(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category, "paymentMethod" to "bank_transfer")))
    }

    @Test
    fun `AC-GOL-006-03 half of the target is told once`() {
        val user = registerUser()
        val fund = account(user, "Car fund", 140_000_000)
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "name" to "Car", "targetMinor" to 300_000_000, "accountIds" to listOf(fund))))
        assertEquals(emptyList(), reached(user))
        income(user, fund, 10_000_000)
        assertEquals(listOf("You already have half of your goal Car"), reached(user))
        expense(user, fund, 5_000_000)
        income(user, fund, 5_000_000)
        assertEquals(1, reached(user).size)
        // A lower target can get there too, and the rest of the way is told when it is reached.
        val bike = UUID.randomUUID()
        ok(run(user, "CreateGoal", goal(bike, "name" to "Bike", "targetMinor" to 1_000, "manualSavedMinor" to 300)))
        ok(run(user, "UpdateGoal", goal(bike, "name" to "Bike", "targetMinor" to 600, "manualSavedMinor" to 300)))
        ok(run(user, "UpdateGoal", goal(bike, "name" to "Bike", "targetMinor" to 600, "manualSavedMinor" to 600)))
        assertEquals(listOf("You already have half of your goal Bike", "You reached your goal Bike"), reached(user).drop(1))
    }

    @Test
    fun `AC-GOL-006-04 half is not told when the goal began there, was looked at for the first time or was reached at once`() {
        val user = registerUser()
        val car = account(user, "Car fund", 150_000_000)
        val trip = account(user, "Trip fund", 10_000_000)
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "name" to "Car", "targetMinor" to 300_000_000, "accountIds" to listOf(car))))
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "name" to "Trip", "targetMinor" to 100_000_000, "accountIds" to listOf(trip))))
        income(user, car, 1_000)
        income(user, trip, 90_000_000)
        assertEquals(listOf("You reached your goal Trip"), reached(user))
        expense(user, trip, 60_000_000)
        income(user, trip, 30_000_000)
        assertEquals(1, reached(user).size)
        // A goal from before the notification existed: the first look only notes where it stands.
        val old = account(user, "Old fund", 60_000)
        val id = UUID.randomUUID()
        ok(run(user, "CreateGoal", goal(id, "name" to "Old", "targetMinor" to 100_000, "accountIds" to listOf(old))))
        TestDatabase.asOwner("update app.goal set half_notified = null where id = '$id'")
        income(user, old, 1)
        assertEquals("true", TestDatabase.queryAsOwner("select half_notified::text from app.goal where id = '$id'"))
        assertEquals(1, reached(user).size)
    }

    @Test
    fun `BR-GOL-010 half of a shared goal is told to every member, once`() {
        val (ana, luis, trip) = trip(100_000_000)
        val id = UUID.randomUUID()
        ok(run(ana, "CreateGoal", goal(id, "name" to "Trip", "targetMinor" to 300_000_000, "accountIds" to listOf(trip))))
        val bank = account(luis, "Bank", 90_000_000, type = "checking")
        transferIn(luis, bank, trip, 50_000_000)
        transferIn(luis, bank, trip, 1)
        for (user in listOf(ana, luis)) assertEquals(listOf("You already have half of your goal Trip"), told(user, "goals"))
        // Someone who does not see the goal neither notes its half nor learns who does.
        TestDatabase.asOwner("update app.goal set half_notified = false where id = '$id'")
        assertEquals(emptyList<UUID>(), asUser(registerUser()) { it.sql("select app.half_goal(?, true)").param(id).query(UUID::class.java).list() })
        assertEquals("false", TestDatabase.queryAsOwner("select half_notified::text from app.goal where id = '$id'"))
    }

    @Test
    fun `AC-GOL-003-01 linked accounts in another currency count at the latest rate, and one without a rate adds nothing`() {
        val user = registerUser()
        asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD'), (?, 'CHF') on conflict do nothing").params(user.id, user.id).update() }
        TestDatabase.asOwner("delete from app.exchange_rate where rate_date >= current_date - 3")
        TestDatabase.asOwner("insert into app.exchange_rate (rate_date, currency, units_per_usd, source) select d, c, u, 'test' from (values ('COP', 4000), ('USD', 1)) as r(c, u), generate_series(current_date - 1, current_date + 1, interval '1 day') as d on conflict do nothing")
        val pesos = account(user, "Trip fund", 200_000_000)
        val dollars = account(user, "USD savings", 50_000, currency = "USD")
        val yen = account(user, "Yen", 900_000_000, currency = "CHF")
        // 2,000,000.00 COP + 500.00 USD at 4,000.00 = 4,000,000.00 COP; the yen has no rate.
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "targetMinor" to 400_000_001, "accountIds" to listOf(pesos, dollars, yen))))
        assertEquals(emptyList(), reached(user))
        income(user, pesos, 1)
        assertEquals(1, reached(user).size)
        // A goal the user types the amount of is reached when they type enough.
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "name" to "Bike", "targetMinor" to 1_000, "manualSavedMinor" to 1_000)))
        assertEquals(2, reached(user).size)
    }

    // ---- shared goals (FR-GOL-007, FR-GOL-008, DEC-112) ----

    private fun call(user: TestUser, method: String, path: String, body: Any? = null): org.springframework.mock.web.MockHttpServletResponse {
        val builder = when (method) {
            "POST" -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
            "DELETE" -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path)
            else -> get(path)
        }.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) builder.contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(builder).andReturn().response
    }

    /** Ana's joint savings account "Trip", with Luis as a member, and [balance] in it. */
    private fun trip(balance: Long): Triple<TestUser, TestUser, UUID> {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val trip = account(ana, "Trip", balance)
        val sent = call(ana, "POST", "/v1/invitations", mapOf("kind" to "account", "thingId" to trip, "userIds" to listOf(luis.id)))
        val invitation = mapper.readTree(sent.contentAsString).path("ids")[0].asText()
        assertEquals(204, call(luis, "POST", "/v1/invitations/$invitation/answer", mapOf("accept" to true)).status)
        return Triple(ana, luis, trip)
    }

    private fun transferIn(user: TestUser, from: UUID, into: UUID, amount: Long): UUID = UUID.randomUUID().also { id ->
        val body = mapOf(
            "commandId" to UUID.randomUUID(), "type" to "RecordTransaction", "recordedAt" to tick().toString(), "recordedZone" to "America/Bogota",
            "payload" to mapOf("id" to id, "type" to "transfer", "amountMinor" to amount, "sourceAccountId" to from, "destinationAccountId" to into, "paymentMethod" to "bank_transfer"),
        )
        val response = call(user, "POST", "/v1/joint-accounts/$into/transactions", body)
        assertEquals(200, response.status, response.contentAsString)
    }

    private fun gone(user: TestUser, table: String): Set<String> =
        mapper.readTree(call(user, "GET", "/v1/changes?since=0&limit=1000").contentAsString).path("tombstones")
            .filter { it.path("table").asText() == table }.map { it.path("id").asText() }.toSet()

    private fun told(user: TestUser, type: String): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(body, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = '$type'")
            .split('|').filter { it.isNotEmpty() }

    @Test
    fun `AC-GOL-007-01 every member of the joint account sees the shared goal set on it`() {
        val (ana, luis, trip) = trip(120_000_000)
        val id = UUID.randomUUID()
        ok(run(ana, "CreateGoal", goal(id, "name" to "Trip", "targetMinor" to 300_000_000, "accountIds" to listOf(trip))))
        val seen = rows(luis, "goal").single()
        assertEquals(listOf(id.toString(), ana.id.toString(), "300000000"), listOf("id", "user_id", "target_minor").map { seen.path(it).asText() })
        assertEquals(listOf(trip.toString()), seen.path("account_ids").map { it.asText() })
        assertEquals("joint", seen.path("access").asText())
        assertTrue(rows(ana, "goal").single().path("access").isMissingNode)
        // The balance it is measured with is the joint account's, which Luis has too.
        assertEquals(120_000_000, rows(luis, "account").single { it.path("id").asText() == trip.toString() }.path("balance_minor").asLong())
        // BR-GOL-005: a goal on a joint account is that account's alone.
        val other = account(ana, "Other fund")
        assertEquals("error.br_gol_005", refused(run(ana, "UpdateGoal", goal(id, "accountIds" to listOf(trip, other)))))
        // Someone who joins later gets the goal with the account.
        val marta = registerUser()
        befriend(ana, marta)
        val sent = call(ana, "POST", "/v1/invitations", mapOf("kind" to "account", "thingId" to trip, "userIds" to listOf(marta.id)))
        assertEquals(204, call(marta, "POST", "/v1/invitations/${mapper.readTree(sent.contentAsString).path("ids")[0].asText()}/answer", mapOf("accept" to true)).status)
        assertEquals(1, rows(marta, "goal").size)
        assertEquals(emptyList(), rows(registerUser(), "goal"))
    }

    @Test
    fun `AC-GOL-007-02 only the owner changes a shared goal, and the members are told`() {
        val (ana, luis, trip) = trip(0)
        val id = UUID.randomUUID()
        ok(run(ana, "CreateGoal", goal(id, "name" to "Trip", "accountIds" to listOf(trip))))
        assertEquals("error.br_gol_006", refused(run(luis, "UpdateGoal", goal(id, "name" to "Mine", "accountIds" to listOf(trip)))))
        assertEquals("error.br_gol_006", refused(run(luis, "DeleteGoal", mapOf("id" to id))))
        ok(run(ana, "UpdateGoal", goal(id, "name" to "Japan", "targetMinor" to 500, "accountIds" to listOf(trip))))
        assertEquals(1, told(luis, "sharing").count { "changed the goal Japan" in it })
        assertEquals(emptyList(), told(ana, "sharing").filter { "goal" in it })
        // Someone who no longer sees the owner is told nothing (ADR-0029).
        notifications.on(com.yourfinanceapp.backend.goals.application.SharedGoalChanged(id, "Japan", registerUser().id, setOf(luis.id)))
        assertEquals(1, told(luis, "sharing").count { "changed the goal" in it })
        // No longer on the joint account, it is Ana's own again: Luis is told and stops seeing it.
        ok(run(ana, "UpdateGoal", goal(id, "name" to "Japan")))
        assertTrue(id.toString() in gone(luis, "goal"))
        assertEquals(2, told(luis, "sharing").count { "changed the goal" in it })
        // Shared again and deleted: gone for both, and Luis is told.
        ok(run(ana, "UpdateGoal", goal(id, "name" to "Japan", "accountIds" to listOf(trip))))
        ok(run(ana, "DeleteGoal", mapOf("id" to id)))
        assertTrue(told(luis, "sharing").any { "deleted" in it && "Japan" in it })
        assertEquals(emptyList(), rows(luis, "goal"))
    }

    @Test
    fun `AC-GOL-007-03 reaching a shared goal notifies every member`() {
        val (ana, luis, trip) = trip(290_000_000)
        ok(run(ana, "CreateGoal", goal(UUID.randomUUID(), "name" to "Trip", "targetMinor" to 300_000_000, "accountIds" to listOf(trip))))
        val bank = account(luis, "Bank", 50_000_000, type = "checking")
        transferIn(luis, bank, trip, 9_999_999)
        assertEquals(emptyList(), told(ana, "goals") + told(luis, "goals"))
        transferIn(luis, bank, trip, 1)
        assertEquals(listOf("You reached your goal Trip"), told(ana, "goals"))
        assertEquals(listOf("You reached your goal Trip"), told(luis, "goals"))
        // Once, for everyone.
        transferIn(luis, bank, trip, 5)
        assertEquals(1, told(ana, "goals").size)
    }

    @Test
    fun `AC-GOL-008-02 a member who left keeps their name on what they contributed, and loses the goal`() {
        val (ana, luis, trip) = trip(0)
        val id = UUID.randomUUID()
        ok(run(ana, "CreateGoal", goal(id, "name" to "Trip", "accountIds" to listOf(trip))))
        val bank = account(luis, "Bank", 50_000_000, type = "checking")
        val paid = transferIn(luis, bank, trip, 50_000_000)
        assertEquals(204, call(luis, "DELETE", "/v1/memberships/account/$trip").status)
        assertTrue(id.toString() in gone(luis, "goal"))
        // AC-GOL-008-01: Ana still reads who put the money in.
        val row = rows(ana, "transaction").single { it.path("id").asText() == paid.toString() }
        assertEquals(luis.id.toString(), row.path("author_id").asText())
        assertEquals("Ana Pérez", row.path("author_name").asText())
        assertEquals(50_000_000, row.path("amount_minor").asLong())
    }

    private fun device(user: TestUser, token: String) = assertEquals(
        204,
        mockMvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v1/devices").header(FakeTokenVerifier.HEADER, user.firebaseUid)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota"))),
        ).andReturn().response.status,
    )

    @Test
    fun `AC-NOT-004-01 a goal reached reaches both phones once and the inbox once`() {
        push.reset()
        val user = registerUser()
        device(user, "phone-1")
        device(user, "phone-2")
        val fund = account(user, "Car fund", 299_000_000)
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "name" to "Car", "targetMinor" to 300_000_000, "accountIds" to listOf(fund))))
        income(user, fund, 1_000_000)
        assertEquals(listOf("You reached your goal Car"), reached(user))
        val sent = push.sent.filter { it.tokens.any { token -> token.startsWith("phone-") } }
        assertEquals(1, sent.size)
        assertEquals(setOf("phone-1", "phone-2"), sent.single().tokens.toSet())
    }

    @Test
    fun `DEC-177 a linked goal locks the type and the initial balance of its account`() {
        val user = registerUser()
        val fund = account(user, "Fund", 100_000)
        fun update(vararg changes: Pair<String, Any?>) = run(user, "UpdateAccount", mapOf(
            "id" to fund, "name" to "Fund", "description" to "Fund", "type" to "savings", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 100_000,
        ) + changes)
        ok(run(user, "CreateGoal", goal(UUID.randomUUID(), "accountIds" to listOf(fund))))
        assertEquals("error.br_acc_008.goal_linked", refused(update("type" to "checking")))
        assertEquals("error.br_acc_008.goal_linked", refused(update("initialBalanceMinor" to 5)))
        // The name still changes.
        ok(update("name" to "Japan fund"))
    }
}

