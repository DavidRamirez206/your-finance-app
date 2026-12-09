package com.yourfinanceapp.backend.common.commands

import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.FakeRateProvider
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired

/**
 * Commands that arrive after what they refer to is gone, that name a value the server does not know, or
 * that lack a part: each is refused with its rule and nothing is written.
 */
class CommandEdgesIT : IntegrationTest() {
    @Autowired private lateinit var provider: FakeRateProvider

    private var clock: Instant = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun send(user: TestUser, type: String, vararg payload: Pair<String, Any?>): CommandAnswer = command(user, type, mapOf(*payload), recordedAt = tick())

    private fun accepted(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun account(user: TestUser, name: String, balance: Long = 0, type: String = "checking", vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { id ->
        accepted(
            command(
                user, "CreateAccount",
                mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
                recordedAt = Instant.parse("2025-12-01T12:00:00Z"),
            ),
        )
    }

    private fun category(user: TestUser, key: String = "food_drinks_restaurant"): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun count(user: TestUser, table: String): Long = asUser(user) { it.sql("select count(*) from app.$table").query(Long::class.java).single() }

    @Test
    fun `BR-XCT-008 a change to something that was deleted on another device is refused, for every kind of thing`() {
        val user = registerUser()
        val gone = UUID.randomUUID()
        val checking = account(user, "Checking", 100_000)
        val refused = listOf(
            send(user, "UpdateTag", "id" to gone, "name" to "Home", "color" to "#1565C0"),
            send(user, "DeleteTag", "id" to gone),
            send(user, "UpdateCounterparty", "id" to gone, "firstName" to "Luis", "lastName" to "Gómez"),
            send(user, "UnlinkCounterparty", "id" to gone),
            send(user, "DeleteCounterparty", "id" to gone),
            send(user, "UpdateCategory", "id" to gone, "name" to "Taxis", "nature" to "none", "icon" to "cat_transport_taxi"),
            send(user, "SetCategoryVisibility", "id" to gone, "visible" to false),
            send(user, "DeleteCategory", "id" to gone),
            send(user, "CreateCategory", "id" to UUID.randomUUID(), "parentId" to gone, "name" to "Taxis", "nature" to "none", "icon" to "cat_transport_taxi"),
            send(user, "DeleteAccount", "id" to gone),
            send(user, "UpdateAccount", "id" to gone, "name" to "Gone", "description" to "Gone", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0),
            send(user, "DeleteTransaction", "id" to gone),
            send(user, "ReclassifyTransaction", "id" to gone, "note" to "x", "categoryId" to category(user), "tagIds" to emptyList<UUID>()),
            send(user, "RecordTransaction", "id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100, "accountId" to checking, "categoryId" to gone, "paymentMethod" to "cash"),
            send(user, "RecordTransaction", "id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100, "accountId" to gone, "categoryId" to category(user), "paymentMethod" to "cash"),
            send(user, "RecordTransaction", "id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100, "accountId" to checking, "categoryId" to category(user), "paymentMethod" to "cash", "tagIds" to listOf(gone)),
            send(user, "RecordTransaction", "id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100, "accountId" to checking, "categoryId" to category(user), "paymentMethod" to "cash", "counterpartyId" to gone),
            send(user, "AddDebtRecord", "id" to UUID.randomUUID(), "debtId" to gone, "transactionId" to UUID.randomUUID(), "action" to "repayment", "accountId" to checking, "amountMinor" to 100),
            send(user, "ExtendDebtDueDate", "debtId" to gone, "dueDate" to "2026-12-31"),
            send(user, "DeleteDebtMovement", "transactionId" to gone),
            send(user, "CreateDebt", "id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "lent", "accountId" to gone, "amountMinor" to 100, "dueDate" to "2026-12-31"),
        )
        for ((index, answer) in refused.withIndex()) {
            assertEquals("rejected", answer.outcome, "command $index: ${answer.body}")
            assertEquals("BR-XCT-008", answer.ruleId, "command $index: ${answer.body}")
        }
        assertEquals(0L, count(user, "transaction"))
        assertEquals(100_000L, asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(checking).query(Long::class.java).single() })
    }

    @Test
    fun `BR-XCT-008 a value the server does not know is refused with the rule of its field`() {
        val user = registerUser()
        val checking = account(user, "Checking", 100_000)
        fun newAccount(vararg changes: Pair<String, Any?>) = send(
            user, "CreateAccount",
            *(mapOf<String, Any?>("id" to UUID.randomUUID(), "name" to "Other", "description" to "Other", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0) + changes).toList().toTypedArray(),
        )
        assertEquals("FR-ACC-002", newAccount("type" to "wallet").ruleId)
        assertEquals("BR-ACC-010", newAccount("type" to "credit_card", "creditLimitMinor" to 1_000, "interestRate" to "24.00", "rateType" to "weekly").ruleId)
        assertEquals("BR-ACC-011", newAccount("type" to "loan", "interestRate" to "1.00", "rateType" to "weekly", "termMonths" to 12).ruleId)
        assertEquals("BR-TRX-002", send(user, "RecordTransaction", "id" to UUID.randomUUID(), "type" to "gift", "amountMinor" to 100, "accountId" to checking, "categoryId" to category(user), "paymentMethod" to "cash").ruleId)
        assertEquals("BR-CAT-008", send(user, "CreateCategory", "id" to UUID.randomUUID(), "type" to "transfer", "name" to "Taxis", "nature" to "none", "icon" to "cat_transport_taxi").ruleId)
        assertEquals("BR-CAT-008", send(user, "CreateCategory", "id" to UUID.randomUUID(), "name" to "Taxis", "nature" to "none", "icon" to "cat_transport_taxi").ruleId)
        assertEquals("BR-DBT-009", send(user, "CreateDebt", "id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "gift", "accountId" to checking, "amountMinor" to 100).ruleId)
        for (source in listOf("bank", "nobody")) {
            assertEquals("BR-DBT-009", send(user, "CreateDebt", "id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "borrowed", "source" to source, "accountId" to checking, "amountMinor" to 100).ruleId, source)
        }
        assertEquals("BR-NOT-001", send(user, "UpdateNotificationPreferences", "preferences" to mapOf("lottery" to true)).ruleId)
        assertEquals("BR-NOT-001", send(user, "UpdateNotificationPreferences", "reminderTimes" to mapOf("lottery" to "09:00")).ruleId)
        assertEquals("BR-AUT-001", send(user, "UpdateProfile", "firstName" to "Ana", "lastName" to "Pérez", "country" to "Colombia").ruleId)
        assertEquals(1L, count(user, "account"))
        assertEquals(0L, count(user, "debt"))
    }

    @Test
    fun `BR-NOT-004 marking as read - nothing chosen marks nothing, and a list longer than 500 is not a request`() {
        val user = registerUser()
        val nothing = send(user, "MarkNotificationsRead")
        accepted(nothing)
        assertEquals(0, nothing.body.path("result").path("marked").asInt(-1))
        accepted(send(user, "MarkNotificationsRead", "ids" to List(500) { UUID.randomUUID() }))
        assertEquals(400, send(user, "MarkNotificationsRead", "ids" to List(501) { UUID.randomUUID() }).status)
        accepted(send(user, "MarkNotificationsRead", "all" to true))
    }

    @Test
    fun `BR-XCT-008 a payload of the wrong shape is refused as malformed, never stored`() {
        val user = registerUser()
        val malformed = listOf(
            send(user, "CreateTag", "id" to "not-an-id", "name" to "Home"),
            send(user, "CreateAccount", "id" to UUID.randomUUID(), "name" to "A", "description" to "A", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to "a lot"),
            send(user, "RecordTransaction", "id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to listOf(1)),
            send(user, "DeleteTag"),
        )
        for ((index, answer) in malformed.withIndex()) assertEquals(400, answer.status, "command $index: ${answer.body}")
        assertEquals(0L, count(user, "tag"))
        assertEquals(0L, count(user, "account"))
    }

    @Test
    fun `BR-ACC-009 BR-CUR-004 what cannot be deleted says what still uses it`() {
        val user = registerUser()
        val checking = account(user, "Checking", 100_000)
        val person = UUID.randomUUID()
        accepted(send(user, "CreateCounterparty", "id" to person, "firstName" to "Luis", "lastName" to "Gómez"))
        accepted(
            send(
                user, "CreatePlannedPayment", "id" to UUID.randomUUID(), "type" to "expense", "name" to "Rent", "categoryId" to category(user, "housing_rent"), "accountId" to checking,
                "amountMinor" to 1_000, "currency" to "COP", "paymentMethod" to "cash", "paymentDate" to "2026-03-20", "reminder" to "none", "counterpartyId" to person,
            ),
        )
        accepted(send(user, "CreateDebt", "id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to person, "accountId" to checking, "amountMinor" to 1_000, "dueDate" to "2026-12-31"))
        val account = send(user, "DeleteAccount", "id" to checking)
        assertEquals("BR-ACC-009", account.ruleId, account.body.toString())
        val details = account.body.path("details")
        assertEquals(listOf("Rent"), details.path("plannedPayments").map { it.asText() }, account.body.toString())
        assertEquals(1, details.path("debts").asInt())
        assertEquals(1, details.path("transactions").asInt())
        assertTrue(details.path("budgets").isMissingNode && details.path("goals").isMissingNode, account.body.toString())

        val payee = send(user, "DeleteCounterparty", "id" to person)
        assertEquals("rejected", payee.outcome, payee.body.toString())
        assertEquals(listOf("Rent"), payee.body.path("details").path("plannedPayments").map { it.asText() }, payee.body.toString())
        val used = send(user, "DeleteCategory", "id" to category(user, "housing_rent"))
        assertEquals("rejected", used.outcome, used.body.toString())
        assertEquals(1, used.body.path("details").path("plannedPayments").asInt(), used.body.toString())

        // A currency no account, planned payment or debt uses: removing it twice is not an error.
        provider.reset()
        provider.publish("2026-03-09", "COP" to "4000", "EUR" to "0.90909090")
        accepted(send(user, "AddCurrency", "code" to "EUR"))
        val removed = send(user, "RemoveCurrency", "code" to " eur ")
        accepted(removed)
        assertEquals(true, removed.body.path("result").path("removed").asBoolean())
        val again = send(user, "RemoveCurrency", "code" to "EUR")
        accepted(again)
        assertEquals(false, again.body.path("result").path("removed").asBoolean(true))
        assertEquals("BR-CUR-004", send(user, "RemoveCurrency", "code" to "COP").ruleId)
    }
}
