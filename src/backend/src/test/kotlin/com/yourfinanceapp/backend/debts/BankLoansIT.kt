package com.yourfinanceapp.backend.debts

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** DEC-172, BR-DBT-015: a bank loan is a debt with a saved bank, repaid by fixed installments. */
class BankLoansIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun accepted(user: TestUser, type: String, payload: Map<String, Any?>) {
        val answer = command(user, type, payload, recordedAt = tick())
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun checking(user: TestUser, balance: Long): UUID = UUID.randomUUID().also { id ->
        accepted(user, "CreateAccount", mapOf("id" to id, "name" to "Checking", "description" to "", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance))
    }

    private fun bank(user: TestUser, name: String): UUID = UUID.randomUUID().also { id ->
        accepted(user, "CreateCounterparty", mapOf("id" to id, "firstName" to name, "kind" to "bank"))
    }

    private fun <T> one(user: TestUser, sql: String, type: Class<T>, vararg params: Any): T = asUser(user) { db -> db.sql(sql).params(*params).query(type).single() }

    private fun loan(user: TestUser, bank: UUID?, account: UUID, extra: Map<String, Any?> = emptyMap()) = command(
        user, "CreateDebt",
        mapOf("id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "borrowed", "source" to "bank_loan", "counterpartyId" to bank, "accountId" to account,
            "amountMinor" to 1_200_000_00, "dueDate" to "2027-03-10", "interestRate" to "24", "rateType" to "namv", "termMonths" to 12) + extra,
        recordedAt = tick(),
    )

    @Test
    fun `BR-DBT-015 a bank loan brings the money, is owed to the bank, and its installments repay it`() {
        val ana = registerUser()
        val account = checking(ana, 0)
        val bank = bank(ana, "Banco Uno")
        val answer = loan(ana, bank, account)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(1_200_000_00L, one(ana, "select balance_minor from app.account where id = ?", Long::class.java, account))
        val debt = one(ana, "select id from app.debt where source = 'bank_loan'", UUID::class.java)
        assertEquals(12L, one(ana, "select count(*) from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id join app.installment_plan i on i.id = p.installment_plan_id where i.debt_id = ?", Long::class.java, debt))
        assertEquals("Banco Uno", one(ana, "select name from app.planned_payment where installment_plan_id is not null", String::class.java))

        // The first installment: its principal repays the loan, its interest is an expense.
        val first = asUser(ana) { db ->
            db.sql("select o.id, o.principal_minor, o.interest_minor from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id order by o.due_date limit 1")
                .query { rs, _ -> Triple(rs.getObject(1, UUID::class.java), rs.getLong(2), rs.getLong(3)) }.single()
        }
        accepted(ana, "ConfirmOccurrence", mapOf("occurrenceId" to first.first, "payingAccountId" to account, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID()))
        assertEquals(1_200_000_00L - first.second, one(ana, "select outstanding_minor from app.debt where id = ?", Long::class.java, debt))
        assertEquals(1L, one(ana, "select count(*) from app.debt_record where debt_id = ? and action = 'repay'", Long::class.java, debt))
        assertEquals(1_200_000_00L - first.second - first.third, one(ana, "select balance_minor from app.account where id = ?", Long::class.java, account))
        assertEquals(1L, one(ana, "select count(*) from app.transaction where type = 'expense' and origin = 'installment'", Long::class.java))
    }

    @Test
    fun `BR-DBT-015 a bank loan needs a saved bank and valid terms`() {
        val ana = registerUser()
        val account = checking(ana, 0)
        val person = UUID.randomUUID().also { accepted(ana, "CreateCounterparty", mapOf("id" to it, "firstName" to "Luis", "lastName" to "Mora")) }
        assertEquals("BR-DBT-007", loan(ana, person, account).ruleId)
        assertEquals("BR-DBT-007", loan(ana, null, account).ruleId)
        assertEquals("BR-DBT-015", loan(ana, bank(ana, "Banco Dos"), account, mapOf("termMonths" to 0)).ruleId)
        // A bank has a name of its own and no last name.
        assertEquals("", one(ana, "select last_name from app.counterparty where kind = 'bank'", String::class.java))
    }

    @Test
    fun `DEC-182 a person or bank used only once is kept, not saved for next time`() {
        val ana = registerUser()
        val id = UUID.randomUUID()
        accepted(ana, "CreateCounterparty", mapOf("id" to id, "firstName" to "Banco Tres", "kind" to "bank", "saved" to false))
        assertEquals(false, one(ana, "select saved from app.counterparty where id = ?", Boolean::class.java, id))
    }

    @Test
    fun `AC-ACC-024-08 a bank loan paid ahead owes less, ends sooner, and returns when the payment is deleted`() {
        val ana = registerUser()
        val account = checking(ana, 0)
        assertEquals("accepted", loan(ana, bank(ana, "Banco Uno"), account).outcome)
        val payment = one(ana, "select id from app.planned_payment where installment_plan_id is not null", UUID::class.java)
        fun state() = listOf(
            one(ana, "select outstanding_minor from app.debt", Long::class.java), one(ana, "select due_date::text from app.debt", String::class.java),
            one(ana, "select count(*) from app.occurrence where state = 'pending'", Long::class.java), one(ana, "select sum(principal_minor)::bigint from app.occurrence", Long::class.java),
            one(ana, "select balance_minor from app.account where id = ?", Long::class.java, account), one(ana, "select count(*) from app.debt_record", Long::class.java),
        )
        val before = state()
        val id = UUID.randomUUID()
        accepted(ana, "PrepayOccurrences", mapOf("plannedPaymentId" to payment, "transactionId" to id, "payingAccountId" to account, "amountMinor" to 600_000_00, "mode" to "fewer"))
        assertEquals(600_000_00L, one(ana, "select outstanding_minor from app.debt", Long::class.java))
        assertEquals(600_000_00L, one(ana, "select sum(principal_minor)::bigint from app.occurrence", Long::class.java))
        assertEquals(one(ana, "select max(due_date)::text from app.occurrence", String::class.java), one(ana, "select due_date::text from app.debt", String::class.java))
        assertEquals(true, one(ana, "select count(*) < 12 from app.occurrence", Boolean::class.java))
        accepted(ana, "DeleteDebtMovement", mapOf("transactionId" to id))
        assertEquals(before, state())
        // Everything at once closes the debt and its plan.
        accepted(ana, "PrepayOccurrences", mapOf("plannedPaymentId" to payment, "transactionId" to UUID.randomUUID(), "payingAccountId" to account, "amountMinor" to 1_200_000_00, "mode" to "lower"))
        assertEquals("closed" to "completed", one(ana, "select status from app.debt", String::class.java) to one(ana, "select status from app.installment_plan", String::class.java))
    }
}
