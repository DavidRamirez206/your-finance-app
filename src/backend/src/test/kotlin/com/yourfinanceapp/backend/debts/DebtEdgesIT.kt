package com.yourfinanceapp.backend.debts

import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** Debts at their edges: closed debts, unknown actions, credit cards, and movements that are not debts. */
class DebtEdgesIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun send(user: TestUser, type: String, vararg payload: Pair<String, Any?>): CommandAnswer = command(user, type, mapOf(*payload), recordedAt = tick())

    private fun accepted(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun account(user: TestUser, balance: Long, type: String = "cash", vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { id ->
        accepted(
            command(
                user, "CreateAccount",
                mapOf("id" to id, "name" to type, "description" to type, "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
                recordedAt = Instant.parse("2025-12-01T12:00:00Z"),
            ),
        )
    }

    private fun person(user: TestUser): UUID = UUID.randomUUID().also { accepted(send(user, "CreateCounterparty", "id" to it, "firstName" to "Luis", "lastName" to "Gómez")) }

    private fun lend(user: TestUser, account: UUID, amount: Long, counterparty: UUID?): Pair<UUID, CommandAnswer> = UUID.randomUUID().let { id ->
        id to send(user, "CreateDebt", "id" to id, "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to counterparty, "accountId" to account, "amountMinor" to amount, "dueDate" to "2026-12-31")
    }

    private fun record(user: TestUser, debt: UUID, action: String, account: UUID, amount: Long) =
        send(user, "AddDebtRecord", "id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to UUID.randomUUID(), "action" to action, "accountId" to account, "amountMinor" to amount)

    private fun balance(user: TestUser, account: UUID): Long = asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(account).query(Long::class.java).single() }

    @Test
    fun `BR-DBT-004 BR-DBT-005 a closed debt takes no record and no new due date`() {
        val user = registerUser()
        val wallet = account(user, 100_000)
        val (debt, created) = lend(user, wallet, 10_000, person(user))
        accepted(created)
        accepted(record(user, debt, "repay", wallet, 10_000))
        val repay = record(user, debt, "repay", wallet, 1)
        assertEquals("BR-DBT-004", repay.ruleId)
        assertEquals("error.br_dbt_004.closed", repay.body.path("messageKey").asText(), repay.body.toString())
        assertEquals("BR-DBT-004", record(user, debt, "increase", wallet, 1).ruleId)
        assertEquals("BR-DBT-005", send(user, "ExtendDebtDueDate", "debtId" to debt, "dueDate" to "2027-01-31").ruleId)
        assertEquals(100_000L, balance(user, wallet))
    }

    @Test
    fun `AC-DBT-004-08 BR-DBT-009 an unknown action, an amount that is not one, and lending from a credit card`() {
        val user = registerUser()
        val wallet = account(user, 100_000)
        val (debt, created) = lend(user, wallet, 10_000, person(user))
        accepted(created)
        assertEquals("BR-DBT-009", record(user, debt, "forgive", wallet, 1_000).ruleId)
        assertEquals("BR-TRX-001", record(user, debt, "repay", wallet, 0).ruleId)
        assertEquals("BR-TRX-001", record(user, debt, "increase", wallet, -5).ruleId)
        val above = record(user, debt, "repay", wallet, 10_001)
        assertEquals("error.br_dbt_004.above_outstanding", above.body.path("messageKey").asText(), above.body.toString())
        assertEquals(10_000, above.body.path("details").path("outstandingMinor").asLong())
        val card = account(user, 0, "credit_card", "creditLimitMinor" to 1_000_000, "interestRate" to "24.00", "rateType" to "namv")
        assertEquals("BR-DBT-009", lend(user, card, 1_000, person(user)).second.ruleId)
        assertEquals("BR-DBT-009", record(user, debt, "increase", card, 1_000).ruleId)
        // Nor does it receive what a debt brings.
        val back = record(user, debt, "repay", card, 1_000)
        assertEquals("error.br_dbt_009.into_credit_card", back.body.path("messageKey").asText(), back.body.toString())
        assertEquals("BR-DBT-009", send(user, "CreateDebt", "id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "borrowed", "counterpartyId" to person(user), "accountId" to card, "amountMinor" to 1_000).ruleId)
        assertEquals(0L, balance(user, card))
        assertEquals(90_000L, balance(user, wallet))
    }

    @Test
    fun `BR-DBT-001 a movement that is not a debt's is not deleted as one`() {
        val user = registerUser()
        val wallet = account(user, 100_000)
        val expense = UUID.randomUUID()
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_restaurant'").query(UUID::class.java).single() }
        accepted(send(user, "RecordTransaction", "id" to expense, "type" to "expense", "amountMinor" to 1_000, "accountId" to wallet, "categoryId" to category, "paymentMethod" to "cash"))
        assertEquals("BR-XCT-008", send(user, "DeleteDebtMovement", "transactionId" to expense).ruleId)
        assertEquals(99_000L, balance(user, wallet))
    }
}
