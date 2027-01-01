package com.yourfinanceapp.backend.debts

import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired

/** DEC-172, BR-DBT-015: a bank loan is a debt with a saved bank, repaid by fixed installments. */
class BankLoansIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob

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

    /** The day of each notification about the debts of [user] and what it says and opens, from [from] to [to], looked at each day at the two times used here. */
    private fun told(user: TestUser, from: String, to: String): List<String> {
        fun all() = asUser(user) { db -> db.sql("select title || ' > ' || target_type from app.notification where type = 'debts' order by created_at, id").query(String::class.java).list() }
        return generateSequence(LocalDate.parse(from)) { it.plusDays(1) }.takeWhile { it <= LocalDate.parse(to) }.flatMap { day ->
            listOf("14:00", "23:45").flatMap { time ->
                val before = all().size
                val now = Instant.parse("${day}T$time:00Z")
                reminders.run(now, now.minusSeconds(3_600))
                all().drop(before).map { "$day $time $it" }
            }.asSequence()
        }.toList()
    }

    @Test
    fun `AC-DBT-022-09 each installment of a bank loan is reminded as the loan says, and the day after when it was not paid`() {
        val ana = registerUser()
        val account = checking(ana, 0)
        assertEquals("accepted", loan(ana, bank(ana, "Banco Uno"), account).outcome)
        val debt = one(ana, "select id from app.debt", UUID::class.java)
        val first = asUser(ana) { it.sql("select id from app.occurrence order by due_date limit 1").query(UUID::class.java).single() }
        // Nobody chose: one day before, at 09:00 in Bogotá. It is due on April 10 and is still pending on the 11th.
        assertEquals(
            listOf("2026-04-09 14:00 Your Banco Uno installment is due tomorrow > occurrence", "2026-04-11 14:00 Did you pay your Banco Uno installment? > occurrence"),
            told(ana, "2026-04-01", "2026-04-15"),
        )
        assertEquals(first, asUser(ana) { it.sql("select distinct target_id from app.notification where type = 'debts'").query(UUID::class.java).single() })
        assertTrue(asUser(ana) { it.sql("select body from app.notification where type = 'debts' order by created_at limit 1").query(String::class.java).single() }.startsWith("$ 113.471,52 · "))
        // Paid, it is not told, and the next one comes as it was chosen meanwhile.
        assertEquals("accepted", command(ana, "ConfirmOccurrence", mapOf("occurrenceId" to first, "payingAccountId" to account, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID()), recordedAt = tick()).outcome)
        assertEquals("accepted", command(ana, "SetDebtReminders", mapOf("debtId" to debt, "reminders" to listOf("same_day"), "remindAt" to "18:45"), recordedAt = tick()).outcome)
        assertEquals(
            listOf("2026-05-10 23:45 Your Banco Uno installment is due today > occurrence", "2026-05-11 23:45 Did you pay your Banco Uno installment? > occurrence"),
            told(ana, "2026-05-01", "2026-05-15"),
        )
        // Nothing of it is told as a planned payment.
        assertEquals(0L, one(ana, "select count(*) from app.notification where type = 'planned_payments'", Long::class.java))
    }

    @Test
    fun `AC-DBT-022-09 a bank loan is recorded with its reminders, and the day after its last installment tells that the loan is overdue`() {
        val ana = registerUser()
        val account = checking(ana, 0)
        assertEquals("accepted", loan(ana, bank(ana, "Banco Uno"), account, mapOf("reminders" to emptyList<String>())).outcome)
        assertEquals("accepted", loan(ana, bank(ana, "Banco Dos"), account, mapOf("reminders" to listOf("one_week"), "remindAt" to "18:45")).outcome)
        assertEquals(
            listOf("2027-02-11 23:45 Did you pay your Banco Dos installment? > occurrence", "2027-03-03 23:45 Your Banco Dos installment is due in a week > occurrence",
                "2027-03-11 14:00 Overdue debt > debt", "2027-03-11 14:00 Overdue debt > debt"),
            told(ana, "2027-02-04", "2027-03-12"),
        )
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

    @Test
    fun `AC-DBT-020-01 the insurance is an expense of its own with each installment, and all of it is undone together`() {
        val ana = registerUser()
        val account = checking(ana, 0)
        assertEquals("BR-DBT-021", loan(ana, bank(ana, "Banco Cero"), account, mapOf("insuranceMinor" to -1)).ruleId)
        assertEquals("accepted", loan(ana, bank(ana, "Banco Uno"), account, mapOf("insuranceMinor" to 15_000_00)).outcome)
        val first = asUser(ana) { db ->
            db.sql("select id, principal_minor, interest_minor, insurance_minor from app.occurrence order by due_date limit 1")
                .query { rs, _ -> listOf(rs.getObject(1, UUID::class.java), rs.getLong(2), rs.getLong(3), rs.getLong(4)) }.single()
        }
        assertEquals(15_000_00L, first[3])
        val total = (1..3).sumOf { first[it] as Long }
        assertEquals(total, one(ana, "select amount_minor from app.planned_payment where installment_plan_id is not null", Long::class.java))
        fun state() = listOf(one(ana, "select outstanding_minor from app.debt", Long::class.java), one(ana, "select balance_minor from app.account where id = ?", Long::class.java, account),
            one(ana, "select count(*) from app.debt_record", Long::class.java), one(ana, "select count(*) from app.occurrence where state = 'pending'", Long::class.java))
        val before = state()
        val insurance = UUID.randomUUID()
        fun payload(more: Map<String, Any?> = emptyMap()) = mapOf("occurrenceId" to first[0], "payingAccountId" to account, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID()) + more
        assertEquals("BR-XCT-008", command(ana, "ConfirmOccurrence", payload(), recordedAt = tick()).ruleId)
        assertEquals(before, state())
        accepted(ana, "ConfirmOccurrence", payload(mapOf("insuranceId" to insurance)))
        assertEquals(listOf<Any>(1_200_000_00L - first[1] as Long, 1_200_000_00L - total, 1L, 11L), state())
        assertEquals("financial_expenses_insurance", one(ana, "select c.default_key from app.transaction t join app.category c on c.id = t.category_id where t.id = ?", String::class.java, insurance))
        // BR-PLN-013: deleting the latest of them undoes the repayment too.
        accepted(ana, "DeleteTransaction", mapOf("id" to insurance))
        assertEquals(before, state())
        assertEquals("active", one(ana, "select status from app.debt", String::class.java))
        // AC-DBT-020-02: paid ahead, each installment left keeps it.
        val payment = one(ana, "select id from app.planned_payment where installment_plan_id is not null", UUID::class.java)
        accepted(ana, "PrepayOccurrences", mapOf("plannedPaymentId" to payment, "transactionId" to UUID.randomUUID(), "payingAccountId" to account, "amountMinor" to 600_000_00, "mode" to "lower"))
        assertEquals(12L, one(ana, "select count(*) from app.occurrence where state = 'pending' and insurance_minor = 1500000", Long::class.java))
    }

    @Test
    fun `BR-PLN-013 deleting the repayment of an installment without interest leaves it pending`() {
        val ana = registerUser()
        val account = checking(ana, 0)
        assertEquals("accepted", loan(ana, bank(ana, "Banco Uno"), account, mapOf("interestRate" to "0", "termMonths" to 1)).outcome)
        val record = UUID.randomUUID()
        accepted(ana, "ConfirmOccurrence", mapOf("occurrenceId" to one(ana, "select id from app.occurrence", UUID::class.java), "payingAccountId" to account, "transferId" to record, "interestId" to UUID.randomUUID()))
        assertEquals("closed" to "completed", one(ana, "select status from app.debt", String::class.java) to one(ana, "select status from app.installment_plan", String::class.java))
        accepted(ana, "DeleteDebtMovement", mapOf("transactionId" to record))
        assertEquals(Triple("active", "active", "pending"), Triple(one(ana, "select status from app.debt", String::class.java), one(ana, "select status from app.installment_plan", String::class.java), one(ana, "select state from app.occurrence", String::class.java)))
    }
}
