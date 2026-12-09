package com.yourfinanceapp.backend.goals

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
    fun `AC-GOL-001-02 only the user's own savings accounts are linked, each to one goal`() {
        val user = registerUser()
        val fund = account(user, "Trip fund")
        val checking = account(user, "Checking", type = "checking")
        val first = UUID.randomUUID()
        assertEquals("error.br_gol_002", refused(run(user, "CreateGoal", goal(first, "accountIds" to listOf(checking)))))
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
        assertEquals(listOf("You reached your goal Car."), reached(user))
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
}
