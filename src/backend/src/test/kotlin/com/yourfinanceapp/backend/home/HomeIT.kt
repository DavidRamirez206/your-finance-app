package com.yourfinanceapp.backend.home

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.home.CardKind
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import com.yourfinanceapp.backend.support.TestDatabase
import kotlin.test.assertEquals
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** The home layout stored in the profile, the same on every device (FR-HOM-003 to FR-HOM-012, BR-HOM-006). */
class HomeIT : IntegrationTest() {
    private var clock: Instant = Instant.now().minusSeconds(3_600)

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = clock.plusSeconds(10).also { clock = it })

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String? = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.ruleId

    /** The profile as another device downloads it. */
    private fun profile(user: TestUser): JsonNode {
        val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("changes").single { it.path("table").asText() == "app_user" && it.path("row").path("id").asText() == user.id.toString() }.path("row")
    }

    private fun cards(user: TestUser): List<String> = profile(user).path("home_cards").map { it.asText() }

    private fun shown(user: TestUser): List<String> = profile(user).path("home_accounts").map { it.asText() }

    private fun account(user: TestUser, name: String): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", mapOf("id" to id, "name" to name, "description" to name, "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0)))
    }

    @Test
    fun `AC-HOM-003-01 a new user starts with the three default cards`() {
        val user = registerUser()
        assertEquals(listOf("spending_breakdown", "latest_transactions", "upcoming_planned_payments"), cards(user))
        assertEquals(0, profile(user).path("card_periods").size())
        assertEquals(emptyList(), shown(user))
    }

    @Test
    fun `AC-HOM-004-01 a statistics card is added last, and AC-HOM-004-02 never twice`() {
        val user = registerUser()
        ok(run(user, "SetHomeCards", mapOf("cards" to listOf("spending_breakdown", "latest_transactions", "upcoming_planned_payments", "credit_utilization"))))
        assertEquals("credit_utilization", cards(user).last())
        assertEquals("BR-HOM-004", refused(run(user, "SetHomeCards", mapOf("cards" to listOf("credit_utilization", "credit_utilization")))))
        assertEquals("BR-HOM-004", refused(run(user, "SetHomeCards", mapOf("cards" to listOf("weather")))))
    }

    @Test
    fun `AC-HOM-005-01 a removed card leaves, and the home can keep only its fixed cards`() {
        val user = registerUser()
        ok(run(user, "SetHomeCards", mapOf("cards" to listOf("spending_breakdown", "upcoming_planned_payments"))))
        assertEquals(listOf("spending_breakdown", "upcoming_planned_payments"), cards(user))
        ok(run(user, "SetHomeCards", mapOf("cards" to emptyList<String>())))
        assertEquals(emptyList(), cards(user))
    }

    @Test
    fun `AC-HOM-006-01 the new order is the same on another device`() {
        val user = registerUser()
        ok(run(user, "SetHomeCards", mapOf("cards" to listOf("upcoming_planned_payments", "spending_breakdown", "latest_transactions"))))
        assertEquals(listOf("upcoming_planned_payments", "spending_breakdown", "latest_transactions"), cards(user))
    }

    @Test
    fun `AC-HOM-008-03 the accounts chosen reach every device, AC-HOM-008-01 never more than three`() {
        val user = registerUser()
        val (a, b, c, d) = listOf("A", "B", "C", "D").map { account(user, it) }
        ok(run(user, "SetHomeAccounts", mapOf("accountIds" to listOf(a, c))))
        assertEquals(listOf(a, c).map(UUID::toString), shown(user))
        assertEquals("BR-HOM-001", refused(run(user, "SetHomeAccounts", mapOf("accountIds" to listOf(a, b, c, d)))))
        // AC-HOM-008-02: the last one stays.
        assertEquals("BR-HOM-001", refused(run(user, "SetHomeAccounts", mapOf("accountIds" to emptyList<UUID>()))))
        // Someone else's account is not one of the user's.
        val other = registerUser()
        assertEquals("BR-XCT-008", refused(run(other, "SetHomeAccounts", mapOf("accountIds" to listOf(a)))))
    }

    @Test
    fun `AC-HOM-008-04 a deleted account leaves the selection`() {
        val user = registerUser()
        val a = account(user, "A")
        val c = account(user, "C")
        ok(run(user, "SetHomeAccounts", mapOf("accountIds" to listOf(a, c))))
        ok(run(user, "DeleteAccount", mapOf("id" to c)))
        assertEquals(listOf(a.toString()), shown(user))
    }

    @Test
    fun `AC-HOM-012-02 the period chosen for a card reaches every device`() {
        val user = registerUser()
        ok(run(user, "SetCardPeriod", mapOf("card" to "spending_breakdown", "period" to "last_1_year")))
        assertEquals("last_1_year", profile(user).path("card_periods").path("spending_breakdown").asText())
        assertEquals("BR-HOM-002", refused(run(user, "SetCardPeriod", mapOf("card" to "latest_transactions", "period" to "this_month"))))
        assertEquals("BR-HOM-002", refused(run(user, "SetCardPeriod", mapOf("card" to "planned_timeline", "period" to "this_month"))))
        assertEquals("BR-HOM-002", refused(run(user, "SetCardPeriod", mapOf("card" to "cash_flow", "period" to "forever"))))
        assertEquals("BR-HOM-004", refused(run(user, "SetCardPeriod", mapOf("card" to "weather", "period" to "this_month"))))
    }

    @Test
    fun `BR-HOM-004 BR-HOM-002 every card and every period of the shared rules can be kept`() {
        val user = registerUser()
        ok(run(user, "SetHomeCards", mapOf("cards" to CardKind.entries.map { it.code })))
        assertEquals(CardKind.entries.map { it.code }, cards(user))
        for (kind in listOf(CardKind.INCOME_BY_SOURCE, CardKind.BALANCE_FORECAST)) {
            for (option in kind.periods.options) {
                ok(run(user, "SetCardPeriod", mapOf("card" to kind.code, "period" to option.code)))
                assertEquals(option.code, profile(user).path("card_periods").path(kind.code).asText())
            }
        }
        // The upcoming planned payments look forward: they have no month already over.
        assertEquals("BR-HOM-002", refused(run(user, "SetCardPeriod", mapOf("card" to "upcoming_planned_payments", "period" to "last_month"))))
    }

    @Test
    fun `AC-STA-023-02 a card keeps its period off the home, and deleting the data keeps the layout`() {
        val user = registerUser()
        ok(run(user, "SetCardPeriod", mapOf("card" to "cash_flow", "period" to "last_6_months")))
        ok(run(user, "SetHomeCards", mapOf("cards" to listOf("cash_flow"))))
        ok(run(user, "SetHomeCards", mapOf("cards" to listOf("latest_transactions"))))
        assertEquals("last_6_months", profile(user).path("card_periods").path("cash_flow").asText())
        val a = account(user, "A")
        ok(run(user, "SetHomeAccounts", mapOf("accountIds" to listOf(a))))
        val request = post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, user.firebaseUid)
            .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
            .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"data"}""")
        assertEquals(204, mockMvc.perform(request).andReturn().response.status)
        assertEquals(listOf("latest_transactions"), cards(user))
        assertEquals("last_6_months", profile(user).path("card_periods").path("cash_flow").asText())
        assertEquals(emptyList(), shown(user))
    }

    @Test
    fun `DEC-153 a database with the old period of home cards keeps the periods and loses the column`() {
        val user = registerUser()
        TestDatabase.asOwner("alter table app.home_card add column period app.card_period")
        TestDatabase.asOwner("update app.home_card set period = 'last_1_year' where user_id = '${user.id}' and kind = 'spending_breakdown'")
        TestDatabase.reapply()
        assertEquals("last_1_year", TestDatabase.queryAsOwner("select period from app.card_setting where user_id = '${user.id}' and kind = 'spending_breakdown'"))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from information_schema.columns where table_schema = 'app' and table_name = 'home_card' and column_name = 'period'"))
    }
}
