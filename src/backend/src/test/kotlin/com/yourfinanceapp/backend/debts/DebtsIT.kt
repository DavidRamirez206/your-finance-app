package com.yourfinanceapp.backend.debts

import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired

/** Debts with persons (FR-DBT-001 to FR-DBT-009) and bank borrowing (FR-DBT-003, BR-DBT-011). */
class DebtsIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob

    /** 10:00 in Bogota on 2026-03-10, moving forward a minute per recorded movement. */
    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private class Debt(val outstanding: Long, val status: String, val dueDate: LocalDate?, val currency: String)

    private fun account(user: TestUser, name: String, balance: Long, type: String = "cash", currency: String = "COP", extra: Map<String, Any?> = emptyMap()): UUID {
        val id = UUID.randomUUID()
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    private fun person(user: TestUser, first: String, last: String): UUID = UUID.randomUUID().also { id ->
        assertEquals("accepted", command(user, "CreateCounterparty", mapOf("id" to id, "firstName" to first, "lastName" to last)).outcome)
    }

    private fun usd(user: TestUser) = asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD') on conflict do nothing").param(user.id).update() }

    private fun create(
        user: TestUser, kind: String, account: UUID, amount: Long, counterparty: UUID?, due: String? = "2026-04-30",
        currency: String? = null, accountAmount: Long? = null, id: UUID = UUID.randomUUID(), transactionId: UUID = UUID.randomUUID(),
    ): Pair<UUID, CommandAnswer> = id to command(
        user, "CreateDebt",
        mapOf(
            "id" to id, "transactionId" to transactionId, "kind" to kind, "counterpartyId" to counterparty, "accountId" to account,
            "currency" to currency, "amountMinor" to amount, "accountAmountMinor" to accountAmount, "dueDate" to due,
        ),
        recordedAt = tick(),
    )

    private fun debt(user: TestUser, kind: String, account: UUID, amount: Long, counterparty: UUID, currency: String? = null, accountAmount: Long? = null): UUID {
        val (id, answer) = create(user, kind, account, amount, counterparty, currency = currency, accountAmount = accountAmount)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    private fun addRecord(user: TestUser, debt: UUID, action: String, account: UUID, amount: Long, accountAmount: Long? = null, transactionId: UUID = UUID.randomUUID()) =
        transactionId to command(
            user, "AddDebtRecord",
            mapOf("id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to transactionId, "action" to action, "accountId" to account, "amountMinor" to amount, "accountAmountMinor" to accountAmount),
            recordedAt = tick(),
        )

    private fun read(user: TestUser, id: UUID): Debt? = asUser(user) {
        it.sql("select outstanding_minor, status, due_date, currency from app.debt where id = ?").param(id)
            .query { rs, _ -> Debt(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate::class.java), rs.getString(4).trim()) }.list().firstOrNull()
    }

    private fun balance(user: TestUser, account: UUID): Long =
        asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(account).query(Long::class.java).single() }

    private fun latest(user: TestUser, account: UUID): UUID? = asUser(user) {
        it.sql("select transaction_id from app.account_entry where account_id = ? and not deleted order by sequence desc limit 1").param(account).query(UUID::class.java).list().firstOrNull()
    }

    private fun origin(user: TestUser, debt: UUID): UUID =
        asUser(user) { it.sql("select origin_transaction_id from app.debt where id = ?").param(debt).query(UUID::class.java).single() }

    private fun inbox(user: TestUser): List<String> =
        asUser(user) { it.sql("select body from app.notification where type = 'debts' order by created_at").query(String::class.java).list() }

    @Test
    fun `BR-XCT-006 an account, a debt and its repayment recorded without connection keep their own day`() {
        val ana = registerUser(); val luis = person(ana, "Luis", "Prueba")
        val cash = UUID.randomUUID(); val opened = Instant.parse("2026-03-01T15:00:00Z")
        assertEquals("accepted", command(ana, "CreateAccount", mapOf("id" to cash, "name" to "Cash", "description" to "", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 100_000_00), recordedAt = opened).outcome)
        val debt = debt(ana, "lent", cash, 50_000_00, luis); val lentAt = clock
        assertEquals("accepted", addRecord(ana, debt, "repay", cash, 10_000_00).second.outcome); val repaidAt = clock
        fun made(table: String, column: String, id: UUID) = asUser(ana) { it.sql("select created_at from app.$table where $column = ?").param(id).query(java.time.OffsetDateTime::class.java).single().toInstant() }
        assertEquals(listOf(opened, lentAt, repaidAt), listOf(made("account", "id", cash), made("debt", "id", debt), made("debt_record", "debt_id", debt)))
    }

    @Test
    fun `AC-DBT-001-01 lend`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val luis = person(user, "Luis", "Gómez")
        val debt = debt(user, "lent", wallet, 10_000_000, luis)
        assertEquals(20_000_000L, balance(user, wallet))
        val stored = read(user, debt)!!
        assertEquals(listOf<Any>(10_000_000L, "active"), listOf(stored.outstanding, stored.status))
        assertEquals(origin(user, debt), latest(user, wallet))
    }

    @Test
    fun `AC-DBT-001-08 no category or payment method`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        val row = asUser(user) {
            it.sql("select category_id is null and payment_method is null and origin = 'debt' and type = 'expense' from app.transaction where id = ?")
                .param(origin(user, debt)).query(Boolean::class.java).single()
        }
        assertTrue(row)
    }

    @Test
    fun `AC-DBT-001-03 insufficient balance`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 5_000_000)
        val (id, answer) = create(user, "lent", wallet, 6_000_000, person(user, "Luis", "Gómez"))
        assertEquals("BR-ACC-004", answer.ruleId)
        assertNull(read(user, id))
        assertEquals(5_000_000L, balance(user, wallet))
    }

    @Test
    fun `AC-DBT-001-04 debt in another currency`() {
        val user = registerUser()
        usd(user)
        val wallet = account(user, "Wallet", 30_000_000)
        // 50.00 USD at 4,000.00 COP, converted on the device.
        val debt = debt(user, "lent", wallet, 5_000, person(user, "Luis", "Gómez"), currency = "USD", accountAmount = 20_000_000)
        assertEquals(10_000_000L, balance(user, wallet))
        assertEquals(listOf<Any>(5_000L, "USD"), read(user, debt)!!.let { listOf(it.outstanding, it.currency) })
        // The movement of the wallet keeps the amount of the debt (BR-TRX-027).
        val kept = asUser(user) { it.sql("select original_amount_minor, original_currency from app.transaction where origin = 'debt'").query { rs, _ -> rs.getLong(1) to rs.getString(2)?.trim() }.single() }
        assertEquals(5_000L to "USD", kept)
        // Without the amount in the account's currency it cannot be recorded.
        assertEquals("BR-DBT-003", create(user, "lent", wallet, 5_000, person(user, "Ana", "Pérez"), currency = "USD").second.ruleId)
    }

    @Test
    fun `AC-DBT-001-05 due date in the past`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val luis = person(user, "Luis", "Gómez")
        assertEquals("BR-DBT-005", create(user, "lent", wallet, 1_000, luis, due = "2026-03-09").second.ruleId)
        assertEquals("accepted", create(user, "lent", wallet, 1_000, luis, due = "2026-03-10").second.outcome)
    }

    @Test
    fun `AC-DBT-001-06 counterparty from the registry`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        // Registered while lending: the counterparty command goes first, then the debt.
        val marta = person(user, "Marta", "Ruiz")
        debt(user, "lent", wallet, 1_000, marta)
        val names = asUser(user) { it.sql("select first_name || ' ' || last_name from app.counterparty").query(String::class.java).list() }
        assertEquals(listOf("Marta Ruiz"), names)
    }

    @Test
    fun `AC-DBT-002-01 borrow`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0, type = "checking")
        val debt = debt(user, "borrowed", checking, 50_000_000, person(user, "Ana", "Pérez"))
        assertEquals(50_000_000L, balance(user, checking))
        assertEquals(listOf<Any>(50_000_000L, "active"), read(user, debt)!!.let { listOf(it.outstanding, it.status) })
    }

    @Test
    fun `AC-DBT-001-10 AC-DBT-007-03 a debt without a due date is never overdue, and takes one later`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0, type = "checking")
        val (id, answer) = create(user, "borrowed", checking, 1_000, person(user, "Ana", "Pérez"), due = null)
        accepted(answer)
        assertEquals(null, read(user, id)!!.dueDate)
        accepted(command(user, "ExtendDebtDueDate", mapOf("debtId" to id, "dueDate" to "2026-05-31"), recordedAt = tick()))
        assertEquals(LocalDate.parse("2026-05-31"), read(user, id)!!.dueDate)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.debt_due_date_change where debt_id = ?").param(id).query(Long::class.java).single() })
    }

    private fun accepted(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    @Test
    fun `AC-DBT-017-01 BR-DBT-018 a debt keeps its monthly interest`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val luis = person(user, "Luis", "Gómez")
        fun lend(rate: Any?, linked: Boolean = false): Pair<UUID, CommandAnswer> {
            val id = UUID.randomUUID()
            return id to command(user, "CreateDebt", mapOf("id" to id, "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to luis, "accountId" to wallet, "amountMinor" to 1_000_000,
                "dueDate" to "2026-04-30", "monthlyRate" to rate, "linked" to linked), recordedAt = tick())
        }
        val (id, answer) = lend("2.5")
        accepted(answer)
        assertEquals(java.math.BigDecimal("2.5000"), asUser(user) { it.sql("select monthly_rate from app.debt where id = ?").param(id).query(java.math.BigDecimal::class.java).single() })
        assertEquals("BR-DBT-018", lend("0").second.ruleId)
        assertEquals("BR-DBT-018", lend("101").second.ruleId)
        assertEquals("BR-DBT-018", lend("2", linked = true).second.ruleId)
    }

    @Test
    fun `AC-DBT-018-01 AC-DBT-018-02 BR-DBT-019 what is owed is forgiven without moving money, and owed again`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val id = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        accepted(addRecord(user, id, "repay", wallet, 4_000_000).second)
        val before = balance(user, wallet)
        fun forgive(undo: Boolean = false) = command(user, "ForgiveDebt", mapOf("debtId" to id, "undo" to undo), recordedAt = tick())
        fun forgiven() = asUser(user) { it.sql("select forgiven_minor from app.debt where id = ?").param(id).query(Long::class.java).single() }
        assertEquals("BR-DBT-019", forgive(undo = true).ruleId)
        accepted(forgive())
        assertEquals(listOf(0L, "closed", 6_000_000L), read(user, id)!!.let { listOf(it.outstanding, it.status, forgiven()) })
        assertEquals(before, balance(user, wallet))
        assertEquals("BR-DBT-019", forgive().ruleId)
        accepted(forgive(undo = true))
        assertEquals(listOf(6_000_000L, "active", 0L), read(user, id)!!.let { listOf(it.outstanding, it.status, forgiven()) })
    }

    @Test
    fun `AC-DBT-002-04 currency conversion`() {
        val user = registerUser()
        usd(user)
        val checking = account(user, "Checking", 0, type = "checking")
        val debt = debt(user, "borrowed", checking, 10_000, person(user, "Ana", "Pérez"), currency = "USD", accountAmount = 40_000_000)
        assertEquals(40_000_000L, balance(user, checking))
        assertEquals(10_000L, read(user, debt)!!.outstanding)
    }

    @Test
    fun `AC-DBT-002-05 counterparty required`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0, type = "checking")
        assertEquals("BR-DBT-007", create(user, "borrowed", checking, 1_000, null).second.ruleId)
        // An id the registry does not have counts as none.
        assertEquals("BR-DBT-007", create(user, "borrowed", checking, 1_000, UUID.randomUUID()).second.ruleId)
    }

    @Test
    fun `AC-DBT-003-01 new loan account in the flow`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0, type = "checking")
        val loan = account(user, "Car loan", 0, type = "loan", extra = mapOf("interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12))
        val transfer = UUID.randomUUID()
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to transfer, "type" to "transfer", "amountMinor" to 1_000_000_000, "sourceAccountId" to loan, "destinationAccountId" to checking, "paymentMethod" to "bank_transfer"),
            recordedAt = tick(),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(-1_000_000_000L, balance(user, loan))
        assertEquals(1_000_000_000L, balance(user, checking))
        val installments = asUser(user) {
            it.sql("select i.principal_minor + i.interest_minor from app.installment i join app.installment_plan p on p.id = i.plan_id where p.origin_transaction_id = ? order by i.number")
                .param(transfer).query(Long::class.java).list()
        }
        assertEquals(12, installments.size)
        assertEquals(88_848_789L, installments.first())
        assertEquals(88_848_785L, installments.last())
        // BR-DBT-011: no debt record.
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.debt").query(Long::class.java).single() })
    }

    @Test
    fun `AC-DBT-003-02 card above available credit`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0, type = "checking")
        val visa = account(user, "Visa", -150_000_000, type = "credit_card", extra = mapOf("creditLimitMinor" to 200_000_000, "interestRate" to "24.00", "rateType" to "namv"))
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 60_000_000, "sourceAccountId" to visa, "destinationAccountId" to checking, "paymentMethod" to "bank_transfer", "installments" to 2),
            recordedAt = tick(),
        )
        assertEquals("BR-ACC-004", answer.ruleId)
    }

    @Test
    fun `AC-DBT-004-01 partial repayment of a lent debt`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        val (record, answer) = addRecord(user, debt, "repay", wallet, 4_000_000)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(6_000_000L, read(user, debt)!!.outstanding)
        assertEquals(24_000_000L, balance(user, wallet))
        assertEquals(record, latest(user, wallet))
    }

    @Test
    fun `AC-DBT-004-02 repayment above outstanding`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        addRecord(user, debt, "repay", wallet, 4_000_000)
        val answer = addRecord(user, debt, "repay", wallet, 6_000_001).second
        assertEquals("BR-DBT-004", answer.ruleId)
        assertEquals(6_000_000L, answer.body.path("details").path("outstandingMinor").asLong())
        assertEquals(6_000_000L, read(user, debt)!!.outstanding)
    }

    @Test
    fun `AC-DBT-004-03 repaying a borrowed debt needs funds`() {
        val user = registerUser()
        val savings = account(user, "Savings", 0, type = "savings")
        val checking = account(user, "Checking", 10_000_000, type = "checking")
        val debt = debt(user, "borrowed", savings, 50_000_000, person(user, "Ana", "Pérez"))
        assertEquals("BR-ACC-004", addRecord(user, debt, "repay", checking, 15_000_000).second.ruleId)
        assertEquals(50_000_000L, read(user, debt)!!.outstanding)
        assertEquals(10_000_000L, balance(user, checking))
    }

    @Test
    fun `AC-DBT-004-04 increase a borrowed debt`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0, type = "checking")
        val debt = debt(user, "borrowed", checking, 50_000_000, person(user, "Ana", "Pérez"))
        assertEquals("accepted", addRecord(user, debt, "increase", checking, 20_000_000).second.outcome)
        assertEquals(70_000_000L, read(user, debt)!!.outstanding)
        assertEquals(70_000_000L, balance(user, checking))
    }

    @Test
    fun `AC-DBT-004-05 record in debt currency`() {
        val user = registerUser()
        usd(user)
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 5_000, person(user, "Luis", "Gómez"), currency = "USD", accountAmount = 20_000_000)
        // 20.00 USD at 4,100.00 COP.
        assertEquals("accepted", addRecord(user, debt, "repay", wallet, 2_000, accountAmount = 8_200_000).second.outcome)
        assertEquals(3_000L, read(user, debt)!!.outstanding)
        assertEquals(18_200_000L, balance(user, wallet))
    }

    @Test
    fun `AC-DBT-004-07 old record note and tags only`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        val (record, _) = addRecord(user, debt, "repay", wallet, 4_000_000)
        addRecord(user, debt, "repay", wallet, 1_000_000)
        val groceries = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        assertEquals("accepted", command(user, "ReclassifyTransaction", mapOf("id" to record, "note" to "Part of the trip")).outcome)
        assertEquals("BR-DBT-010", command(user, "ReclassifyTransaction", mapOf("id" to record, "categoryId" to groceries)).ruleId)
        // A full edit of a debt movement goes through the debt, never through the transaction.
        assertEquals("BR-XCT-008", command(user, "EditTransaction", mapOf("id" to record, "type" to "income", "amountMinor" to 1, "accountId" to wallet)).ruleId)
    }

    @Test
    fun `AC-DBT-006-01 closed listed`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        addRecord(user, debt, "repay", wallet, 4_000_000)
        addRecord(user, debt, "repay", wallet, 6_000_000)
        val records = asUser(user) {
            it.sql("select r.amount_minor from app.debt d join app.debt_record r on r.debt_id = d.id where d.status = 'closed' and d.id = ? order by r.created_at, r.amount_minor")
                .param(debt).query(Long::class.java).list()
        }
        assertEquals(setOf(4_000_000L, 6_000_000L), records.toSet())
    }

    @Test
    fun `AC-DBT-007-01 extend twice`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        assertEquals("accepted", command(user, "ExtendDebtDueDate", mapOf("debtId" to debt, "dueDate" to "2026-05-31")).outcome)
        assertEquals("accepted", command(user, "ExtendDebtDueDate", mapOf("debtId" to debt, "dueDate" to "2026-06-30")).outcome)
        assertEquals(LocalDate.parse("2026-06-30"), read(user, debt)!!.dueDate)
        val history = asUser(user) { it.sql("select previous_due_date from app.debt_due_date_change where debt_id = ? order by previous_due_date").param(debt).query(LocalDate::class.java).list() }
        assertEquals(listOf(LocalDate.parse("2026-04-30"), LocalDate.parse("2026-05-31")), history)
        // Extending is not a transaction.
        assertEquals(origin(user, debt), latest(user, wallet))
    }

    @Test
    fun `AC-DBT-007-02 same date rejected`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        assertEquals("BR-DBT-005", command(user, "ExtendDebtDueDate", mapOf("debtId" to debt, "dueDate" to "2026-04-30")).ruleId)
    }

    @Test
    fun `AC-DBT-008-01 overdue once`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        // 08:00 in Bogota on 2026-05-01: before the time chosen for debts (09:00).
        reminders.run(Instant.parse("2026-05-01T13:00:00Z"))
        assertEquals(emptyList(), inbox(user))
        reminders.run(Instant.parse("2026-05-01T14:00:00Z"))
        reminders.run(Instant.parse("2026-05-02T14:00:00Z"))
        assertEquals(listOf("Luis Gómez was due to pay you $ 100.000 on April 30"), inbox(user))
    }

    @Test
    fun `AC-DBT-008-02 closed in time`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 6_000_000, person(user, "Luis", "Gómez"))
        addRecord(user, debt, "repay", wallet, 6_000_000)
        reminders.run(Instant.parse("2026-05-01T14:00:00Z"))
        assertEquals(emptyList(), inbox(user))
    }

    @Test
    fun `BR-DBT-005 a new notification can follow an extended due date`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 10_000_000, person(user, "Luis", "Gómez"))
        reminders.run(Instant.parse("2026-05-01T14:00:00Z"))
        assertEquals("accepted", command(user, "ExtendDebtDueDate", mapOf("debtId" to debt, "dueDate" to "2026-05-31")).outcome)
        reminders.run(Instant.parse("2026-06-01T14:00:00Z"))
        assertEquals(2, inbox(user).size)
    }

    @Test
    fun `AC-DBT-009-01 close at zero`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 6_000_000, person(user, "Luis", "Gómez"))
        addRecord(user, debt, "repay", wallet, 6_000_000)
        assertEquals("closed", read(user, debt)!!.status)
        // No records on a closed debt.
        assertEquals("BR-DBT-004", addRecord(user, debt, "increase", wallet, 1_000).second.ruleId)
    }

    @Test
    fun `AC-DBT-009-02 reopen on deletion`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 6_000_000, person(user, "Luis", "Gómez"))
        val (closing, _) = addRecord(user, debt, "repay", wallet, 6_000_000)
        assertEquals("accepted", command(user, "DeleteDebtMovement", mapOf("transactionId" to closing), recordedAt = tick()).outcome)
        val reopened = read(user, debt)!!
        assertEquals(listOf<Any>(6_000_000L, "active"), listOf(reopened.outstanding, reopened.status))
        assertEquals(24_000_000L, balance(user, wallet))
    }

    @Test
    fun `FR-DBT-009 deleting the creation deletes a debt without records`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 6_000_000, person(user, "Luis", "Gómez"))
        val other = account(user, "Savings", 0, type = "savings")
        addRecord(user, debt, "repay", other, 1_000_000)
        // With a record left, the creation cannot go.
        assertEquals("BR-DBT-001", command(user, "DeleteDebtMovement", mapOf("transactionId" to origin(user, debt)), recordedAt = tick()).ruleId)
        val record = latest(user, other)!!
        assertEquals("accepted", command(user, "DeleteDebtMovement", mapOf("transactionId" to record), recordedAt = tick()).outcome)
        assertEquals("accepted", command(user, "DeleteDebtMovement", mapOf("transactionId" to origin(user, debt)), recordedAt = tick()).outcome)
        assertNull(read(user, debt))
        assertEquals(30_000_000L, balance(user, wallet))
    }

    @Test
    fun `BR-DBT-001 a debt movement is deleted only while it is the latest`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 30_000_000)
        val debt = debt(user, "lent", wallet, 6_000_000, person(user, "Luis", "Gómez"))
        val (first, _) = addRecord(user, debt, "repay", wallet, 1_000_000)
        addRecord(user, debt, "repay", wallet, 1_000_000)
        assertEquals("BR-TRX-010", command(user, "DeleteDebtMovement", mapOf("transactionId" to first), recordedAt = tick()).ruleId)
    }

    @Test
    fun `AC-DBT-019-01 a debt that existed moves nothing, and its repayments do`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 5_000_000)
        val luis = person(user, "Luis", "Gómez")
        val spent = UUID.randomUUID()
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        assertEquals("accepted", command(user, "RecordTransaction", mapOf("id" to spent, "type" to "expense", "amountMinor" to 1_000_000, "accountId" to wallet, "categoryId" to category, "paymentMethod" to "cash"), recordedAt = tick()).outcome)
        val debt = UUID.randomUUID()
        fun existing(id: UUID, more: Map<String, Any?> = emptyMap()) = command(user, "CreateDebt",
            mapOf("id" to id, "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to luis, "accountId" to wallet, "amountMinor" to 10_000_000, "dueDate" to "2026-02-28", "existed" to true) + more, recordedAt = tick())
        val answer = existing(debt)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        // More than the wallet holds: it was lent before, so nothing leaves it, and the last expense goes on being the latest.
        assertEquals(4_000_000L, balance(user, wallet))
        assertEquals(spent, latest(user, wallet))
        assertEquals(10_000_000L, read(user, debt)!!.outstanding)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.transaction where origin = 'debt'").query(Long::class.java).single() })
        assertEquals("BR-DBT-020", existing(UUID.randomUUID(), mapOf("linked" to true)).ruleId)
        assertEquals("accepted", addRecord(user, debt, "repay", wallet, 3_000_000).second.outcome)
        assertEquals(7_000_000L, balance(user, wallet))
        assertEquals("BR-DBT-001", command(user, "DeleteDebt", mapOf("debtId" to debt)).ruleId)
    }

    @Test
    fun `AC-DBT-019-02 a bank loan that existed keeps its installments, and is deleted with them`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0, type = "checking")
        val bank = UUID.randomUUID().also { assertEquals("accepted", command(user, "CreateCounterparty", mapOf("id" to it, "firstName" to "Bank", "lastName" to "", "kind" to "bank")).outcome) }
        val loan = UUID.randomUUID()
        val answer = command(user, "CreateDebt", mapOf("id" to loan, "transactionId" to UUID.randomUUID(), "kind" to "borrowed", "source" to "bank_loan", "counterpartyId" to bank, "accountId" to checking,
            "amountMinor" to 1_200_000_00, "interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12, "existed" to true), recordedAt = tick())
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(0L, balance(user, checking))
        fun pending() = asUser(user) { it.sql("select count(*) from app.occurrence").query(Long::class.java).single() }
        assertEquals(12L, pending())
        // Changing the account its payments use, even its type, leaves the loan as it is.
        for (type in listOf("checking", "savings")) {
            val changed = command(user, "UpdateAccount", mapOf("id" to checking, "name" to "Main", "description" to "Main", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0))
            assertEquals("accepted", changed.outcome, changed.body.toString())
        }
        assertEquals(12L, pending())
        val deleted = command(user, "DeleteDebt", mapOf("debtId" to loan))
        assertEquals("accepted", deleted.outcome, deleted.body.toString())
        assertNull(read(user, loan))
        assertEquals(0L, pending())
        // One recorded with its movement is deleted through it.
        val ordinary = debt(user, "borrowed", checking, 1_000, person(user, "Ana", "Ruiz"))
        assertEquals("BR-DBT-020", command(user, "DeleteDebt", mapOf("debtId" to ordinary)).ruleId)
    }

    @Test
    fun `BR-DBT-009 BR-DBT-015 a bank loan is borrowed, from a bank, in the currency of its account and with its terms`() {
        val user = registerUser()
        usd(user)
        val checking = account(user, "Checking", 100_000_00, type = "checking")
        val visa = account(user, "Visa", 0, type = "credit_card", extra = mapOf("creditLimitMinor" to 100_000_00, "interestRate" to "2.00", "rateType" to "mv"))
        val bank = UUID.randomUUID().also { assertEquals("accepted", command(user, "CreateCounterparty", mapOf("id" to it, "firstName" to "Bank", "lastName" to "", "kind" to "bank")).outcome) }
        val luis = person(user, "Luis", "Ruiz")
        val loan = mapOf("kind" to "borrowed", "source" to "bank_loan", "counterpartyId" to bank, "accountId" to checking, "amountMinor" to 1_200_000_00, "interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12)
        fun ruleOf(vararg changed: Pair<String, Any?>) =
            command(user, "CreateDebt", mapOf<String, Any?>("id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID()) + loan + changed, recordedAt = tick()).ruleId
        assertEquals("BR-DBT-009", ruleOf("kind" to "lent"))
        assertEquals("BR-DBT-007", ruleOf("counterpartyId" to luis))
        assertEquals("BR-DBT-003", ruleOf("currency" to "USD"))
        assertEquals("BR-DBT-015", ruleOf("rateType" to "monthly"))
        assertEquals("BR-DBT-015", ruleOf("interestRate" to null))
        assertEquals("BR-DBT-015", ruleOf("termMonths" to 481))
        assertEquals("BR-DBT-018", ruleOf("monthlyRate" to "1.5"))
        assertEquals("BR-DBT-009", ruleOf("source" to "credit_card"))
        assertEquals("BR-DBT-021", ruleOf("insuranceMinor" to 1_000_000_000_00))
        assertEquals("BR-DBT-021", ruleOf("source" to "person", "counterpartyId" to luis, "insuranceMinor" to 1_000_00))
        assertEquals(100_000_00L, balance(user, checking))
        // More is not lent from a credit card either.
        val lent = debt(user, "lent", checking, 10_000_00, luis)
        assertEquals("BR-DBT-009", addRecord(user, lent, "increase", visa, 1_000_00).second.ruleId)
        assertEquals(0L, balance(user, visa))
    }
}
