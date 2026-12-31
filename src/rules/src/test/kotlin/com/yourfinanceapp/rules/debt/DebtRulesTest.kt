package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.getOrThrow
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.BalanceChange
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DebtRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val today = d("2026-03-10")
    private val wallet = AccountLimits(AccountType.CASH)
    private val checking = AccountLimits(AccountType.CHECKING)
    private fun rejected(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation
    private fun check(
        kind: DebtKind = DebtKind.LENT,
        source: DebtSource = DebtSource.PERSON,
        amountMinor: Long = 10_000_000,
        dueDate: LocalDate? = d("2026-04-30"),
        hasCounterparty: Boolean = true,
        hasAccount: Boolean = true,
    ) = Debts.checkDefinition(kind, source, amountMinor, dueDate, today, hasCounterparty, hasAccount)

    // ---- FR-DBT-001 ----

    @Test
    fun `AC-DBT-001-01 lend`() {
        assertIs<RuleResult.Ok<*>>(check())
        val delta = Debts.accountDelta(DebtKind.LENT, DebtMovement.CREATE, 10_000_000)
        assertEquals(20_000_000L, BalanceChange.apply(wallet, 30_000_000, delta).getOrThrow())
        assertEquals(DebtState(outstandingMinor = 10_000_000, status = DebtStatus.ACTIVE), Debts.open(10_000_000))
    }

    @Test
    fun `AC-DBT-001-03 insufficient balance`() {
        val delta = Debts.accountDelta(DebtKind.LENT, DebtMovement.CREATE, 6_000_000)
        assertEquals("BR-ACC-004", rejected(BalanceChange.apply(wallet, 5_000_000, delta)).ruleId)
    }

    @Test
    fun `AC-DBT-001-04 debt in another currency`() {
        // 50.00 USD lent from a COP account at 1 USD = 4,000.00 COP
        val accountAmount = Debts.accountAmountMinor(debtAmountMinor = 5_000, rateDebtToAccount = BigDecimal("4000"))
        assertEquals(20_000_000L, accountAmount)
        assertEquals(-20_000_000L, Debts.accountDelta(DebtKind.LENT, DebtMovement.CREATE, accountAmount))
        assertEquals(5_000L, Debts.open(5_000).outstandingMinor)
    }

    @Test
    fun `AC-DBT-001-05 due date in the past`() {
        assertEquals("BR-DBT-005", rejected(check(dueDate = d("2026-03-09"))).ruleId)
        assertIs<RuleResult.Ok<*>>(check(dueDate = d("2026-03-10")))
    }

    // ---- FR-DBT-002 ----

    @Test
    fun `AC-DBT-002-01 borrow`() {
        assertIs<RuleResult.Ok<*>>(check(kind = DebtKind.BORROWED, amountMinor = 50_000_000, dueDate = d("2026-06-30")))
        val delta = Debts.accountDelta(DebtKind.BORROWED, DebtMovement.CREATE, 50_000_000)
        assertEquals(50_000_000L, BalanceChange.apply(checking, 0, delta).getOrThrow())
        assertEquals(50_000_000L, Debts.open(50_000_000).outstandingMinor)
    }

    @Test
    fun `AC-DBT-001-10 a debt without a due date`() {
        assertIs<RuleResult.Ok<*>>(check(kind = DebtKind.BORROWED, dueDate = null))
        // One shared with a friend needs it.
        assertEquals("BR-DBT-009", rejected(Debts.checkDefinition(DebtKind.LENT, DebtSource.PERSON, 100, null, today, hasCounterparty = true, hasAccount = true, needsDueDate = true)).ruleId)
    }

    @Test
    fun `AC-DBT-002-04 currency conversion`() {
        val accountAmount = Debts.accountAmountMinor(10_000, BigDecimal("4000"))
        assertEquals(40_000_000L, Debts.accountDelta(DebtKind.BORROWED, DebtMovement.CREATE, accountAmount))
    }

    @Test
    fun `AC-DBT-002-05 counterparty required`() {
        assertEquals("BR-DBT-007", rejected(check(kind = DebtKind.BORROWED, hasCounterparty = false)).ruleId)
        // A credit card names its account instead of a person; a bank loan is owed to its bank (DEC-172).
        assertIs<RuleResult.Ok<*>>(check(kind = DebtKind.BORROWED, source = DebtSource.CREDIT_CARD, hasCounterparty = false))
        assertEquals("BR-DBT-007", rejected(check(kind = DebtKind.BORROWED, source = DebtSource.BANK_LOAN, hasCounterparty = false)).ruleId)
    }

    @Test
    fun `AC-DBT-004-08 what a debt brings never enters a credit card, and what it takes can leave it`() {
        assertEquals("into_credit_card", rejected(Debts.checkArrives(com.yourfinanceapp.rules.ledger.AccountType.CREDIT_CARD, 1)).detail)
        assertEquals(RuleResult.ok(Unit), Debts.checkArrives(com.yourfinanceapp.rules.ledger.AccountType.CREDIT_CARD, -1))
        assertEquals(RuleResult.ok(Unit), Debts.checkArrives(com.yourfinanceapp.rules.ledger.AccountType.SAVINGS, 1))
    }

    @Test
    fun `BR-DBT-009 required data of a debt`() {
        assertEquals("BR-DBT-009", rejected(check(hasAccount = false)).ruleId)
        assertEquals("BR-TRX-001", rejected(check(amountMinor = 0)).ruleId)
        assertEquals("BR-TRX-001", rejected(check(amountMinor = 100_000_000_000)).ruleId)
        // Only money the user borrowed can come from a bank loan or a credit card.
        assertEquals("BR-DBT-009", rejected(check(kind = DebtKind.LENT, source = DebtSource.CREDIT_CARD)).ruleId)
    }

    // ---- FR-DBT-003 ----

    @Test
    fun `AC-DBT-003-01 new loan account in the flow`() {
        // 10,000,000.00 at MV 1% for 12 months
        val schedule = Amortization.fixedInstallment(1_000_000_000, 12, Rates.monthly(BigDecimal("1"), RateType.MV), d("2026-03-10"))
        assertEquals(12, schedule.size)
        assertEquals(List(11) { 88_848_789L } + 88_848_785L, schedule.map { it.principalMinor + it.interestMinor })
        assertEquals(1_000_000_000L, schedule.sumOf { it.principalMinor })
        // The loan account goes to −10,000,000.00 and the receiving account up by the same amount.
        assertEquals(-1_000_000_000L, BalanceChange.apply(AccountLimits(AccountType.LOAN), 0, -1_000_000_000).getOrThrow())
        assertEquals(1_000_000_000L, Debts.accountDelta(DebtKind.BORROWED, DebtMovement.CREATE, 1_000_000_000))
    }

    @Test
    fun `AC-DBT-003-02 card above available credit`() {
        val visa = AccountLimits(AccountType.CREDIT_CARD, creditLimitMinor = 200_000_000)
        assertEquals("BR-ACC-004", rejected(BalanceChange.apply(visa, -150_000_000, -60_000_000)).ruleId)
        assertIs<RuleResult.Ok<*>>(BalanceChange.apply(visa, -150_000_000, -50_000_000))
    }

    // ---- FR-DBT-004 ----

    @Test
    fun `AC-DBT-004-01 partial repayment of a lent debt`() {
        val state = Debts.applyRecord(Debts.open(10_000_000), DebtAction.REPAY, 4_000_000).getOrThrow()
        assertEquals(DebtState(6_000_000, DebtStatus.ACTIVE), state)
        val delta = Debts.accountDelta(DebtKind.LENT, DebtMovement.REPAY, 4_000_000)
        assertEquals(24_000_000L, BalanceChange.apply(wallet, 20_000_000, delta).getOrThrow())
    }

    @Test
    fun `AC-DBT-004-02 repayment above outstanding`() {
        val violation = rejected(Debts.applyRecord(DebtState(6_000_000, DebtStatus.ACTIVE), DebtAction.REPAY, 6_000_001))
        assertEquals("BR-DBT-004", violation.ruleId)
        assertEquals("6000000", violation.detail) // the outstanding amount to show, in minor units
    }

    @Test
    fun `AC-DBT-004-03 repaying a borrowed debt needs funds`() {
        val delta = Debts.accountDelta(DebtKind.BORROWED, DebtMovement.REPAY, 15_000_000)
        assertEquals("BR-ACC-004", rejected(BalanceChange.apply(checking, 10_000_000, delta)).ruleId)
    }

    @Test
    fun `AC-DBT-004-04 increase a borrowed debt`() {
        val state = Debts.applyRecord(Debts.open(50_000_000), DebtAction.INCREASE, 20_000_000).getOrThrow()
        assertEquals(70_000_000L, state.outstandingMinor)
        assertEquals(20_000_000L, Debts.accountDelta(DebtKind.BORROWED, DebtMovement.INCREASE, 20_000_000))
    }

    @Test
    fun `AC-DBT-004-05 record in debt currency`() {
        // 20.00 USD of a 50.00 USD lent debt repaid into a COP account at 4,100.00
        val state = Debts.applyRecord(Debts.open(5_000), DebtAction.REPAY, 2_000).getOrThrow()
        assertEquals(3_000L, state.outstandingMinor)
        val accountAmount = Debts.accountAmountMinor(2_000, BigDecimal("4100"))
        assertEquals(8_200_000L, Debts.accountDelta(DebtKind.LENT, DebtMovement.REPAY, accountAmount))
    }

    @Test
    fun `BR-DBT-006 direction of the money for every debt movement`() {
        assertEquals(-1L, Debts.accountDelta(DebtKind.LENT, DebtMovement.CREATE, 1))
        assertEquals(1L, Debts.accountDelta(DebtKind.LENT, DebtMovement.REPAY, 1))
        assertEquals(-1L, Debts.accountDelta(DebtKind.LENT, DebtMovement.INCREASE, 1))
        assertEquals(1L, Debts.accountDelta(DebtKind.BORROWED, DebtMovement.CREATE, 1))
        assertEquals(-1L, Debts.accountDelta(DebtKind.BORROWED, DebtMovement.REPAY, 1))
        assertEquals(1L, Debts.accountDelta(DebtKind.BORROWED, DebtMovement.INCREASE, 1))
    }

    @Test
    fun `BR-DBT-004 records on a closed debt are not possible`() {
        val closed = DebtState(0, DebtStatus.CLOSED)
        assertEquals("BR-DBT-004", rejected(Debts.applyRecord(closed, DebtAction.INCREASE, 1_000)).ruleId)
        assertEquals("BR-DBT-004", rejected(Debts.applyRecord(closed, DebtAction.REPAY, 1_000)).ruleId)
        assertEquals("BR-TRX-001", rejected(Debts.applyRecord(Debts.open(5_000), DebtAction.REPAY, 0)).ruleId)
    }

    // ---- FR-DBT-005 ----

    @Test
    fun `AC-DBT-005-01 ten most recent`() {
        val debts = (1..12).map { DebtListItem("debt-$it", DebtKind.LENT, DebtStatus.ACTIVE, d("2026-03-01").plusDays(it.toLong()).atStartOfDay()) }
        val shown = Debts.recentActive(debts.shuffled(java.util.Random(7)))
        assertEquals((12 downTo 3).map { "debt-$it" }, shown.map { it.id })
    }

    @Test
    fun `AC-DBT-005-03 filter by kind`() {
        val created = d("2026-03-01").atStartOfDay()
        val debts = listOf(
            DebtListItem("a", DebtKind.LENT, DebtStatus.ACTIVE, created),
            DebtListItem("b", DebtKind.BORROWED, DebtStatus.ACTIVE, created.plusDays(1)),
            DebtListItem("c", DebtKind.BORROWED, DebtStatus.CLOSED, created.plusDays(2)),
        )
        assertEquals(listOf("b"), Debts.filter(debts, DebtStatus.ACTIVE, DebtKind.BORROWED).map { it.id })
        assertEquals(listOf("b", "a"), Debts.filter(debts, DebtStatus.ACTIVE, kind = null).map { it.id })
    }

    @Test
    fun `AC-DBT-006-02 not in active`() {
        val closed = DebtListItem("a", DebtKind.LENT, DebtStatus.CLOSED, d("2026-02-01").atStartOfDay())
        assertEquals(emptyList(), Debts.recentActive(listOf(closed)))
        assertEquals(listOf(closed), Debts.filter(listOf(closed), DebtStatus.CLOSED, kind = null))
    }

    // ---- FR-DBT-007 ----

    @Test
    fun `AC-DBT-007-01 extend twice`() {
        val first = Debts.extendDueDate(DueDates(d("2026-04-30")), d("2026-05-31"), today).getOrThrow()
        val second = Debts.extendDueDate(first, d("2026-06-30"), today).getOrThrow()
        assertEquals(d("2026-06-30"), second.current)
        assertEquals(listOf(d("2026-04-30"), d("2026-05-31")), second.previous)
    }

    @Test
    fun `AC-DBT-007-02 same date rejected`() {
        assertEquals("BR-DBT-005", rejected(Debts.extendDueDate(DueDates(d("2026-04-30")), d("2026-04-30"), today)).ruleId)
        assertEquals("BR-DBT-005", rejected(Debts.extendDueDate(DueDates(d("2026-04-30")), d("2026-04-29"), today)).ruleId)
    }

    @Test
    fun `AC-DBT-007-03 a debt without a due date takes one`() {
        assertEquals(DueDates(d("2026-03-10")), Debts.extendDueDate(DueDates(null), d("2026-03-10"), today).getOrThrow())
        assertEquals("BR-DBT-005", rejected(Debts.extendDueDate(DueDates(null), d("2026-03-09"), today)).ruleId)
    }

    // ---- FR-DBT-017 ----

    @Test
    fun `AC-DBT-017-01 the interest of a month and of the next six`() {
        val five = BigDecimal("5")
        assertEquals(5_000_000L, DebtInterest.monthly(100_000_000, five))
        val months = DebtInterest.outlook(100_000_000, five, created = d("2026-01-31"), today = d("2026-03-10"))
        assertEquals(listOf("2026-03-31", "2026-04-30", "2026-05-31", "2026-06-30", "2026-07-31", "2026-08-31").map(::d), months.map { it.date })
        assertEquals(List(6) { 5_000_000L }, months.map { it.interestMinor })
        assertEquals(30_000_000L, months.last().accumulatedMinor)
        // Half a cent goes up.
        assertEquals(3L, DebtInterest.monthly(100, BigDecimal("2.5")))
    }

    @Test
    fun `BR-DBT-018 a monthly rate goes from 0_01 to 100 percent and a shared debt has none`() {
        listOf(null, "0.01", "2.50", "2.1594", "100").forEach { assertIs<RuleResult.Ok<*>>(DebtInterest.check(it?.let(::BigDecimal))) }
        listOf("0", "-1", "0.0099", "100.01", "1.23456").forEach { assertEquals("rate", rejected(DebtInterest.check(BigDecimal(it))).detail) }
        assertEquals("linked", rejected(DebtInterest.check(BigDecimal.ONE, linked = true)).detail)
    }

    // ---- FR-DBT-018 ----

    @Test
    fun `AC-DBT-018-01 AC-DBT-018-02 a debt is forgiven and owed again`() {
        val open = DebtState(4_000_000, DebtStatus.ACTIVE)
        val forgiven = Debts.forgive(open, DebtSource.PERSON, linked = false, part = false).getOrThrow()
        assertEquals(DebtState(0, DebtStatus.CLOSED), forgiven)
        assertEquals(open, Debts.unforgive(forgiven, 4_000_000).getOrThrow())
        assertEquals("not_forgiven", rejected(Debts.unforgive(forgiven, 0)).detail)
    }

    @Test
    fun `BR-DBT-019 what cannot be forgiven here`() {
        val open = DebtState(100, DebtStatus.ACTIVE)
        fun why(state: DebtState = open, source: DebtSource = DebtSource.PERSON, linked: Boolean = false, part: Boolean = false) = rejected(Debts.forgive(state, source, linked, part)).detail
        assertEquals(listOf("bank", "linked", "part", "closed"), listOf(why(source = DebtSource.BANK_LOAN), why(linked = true), why(part = true), why(state = DebtState(0, DebtStatus.CLOSED))))
    }

    // ---- FR-DBT-008 ----

    @Test
    fun `AC-DBT-008-01 overdue once`() {
        val due = d("2026-04-30")
        assertFalse(Debts.evaluateOverdue(due, d("2026-04-30"), DebtStatus.ACTIVE, overdueNotified = false).notify)
        val first = Debts.evaluateOverdue(due, d("2026-05-01"), DebtStatus.ACTIVE, overdueNotified = false)
        assertTrue(first.notify)
        val second = Debts.evaluateOverdue(due, d("2026-05-02"), DebtStatus.ACTIVE, first.overdueNotified)
        assertFalse(second.notify)
        assertTrue(Debts.isOverdue(due, d("2026-05-02"), DebtStatus.ACTIVE))
    }

    @Test
    fun `AC-DBT-008-02 closed in time`() {
        assertFalse(Debts.evaluateOverdue(d("2026-04-30"), d("2026-05-01"), DebtStatus.CLOSED, overdueNotified = false).notify)
    }

    @Test
    fun `AC-DBT-008-01 it is told at the chosen time of the day after the due date`() {
        val bogota = ZoneId.of("America/Bogota")
        assertEquals(Instant.parse("2026-05-01T14:00:00Z"), Debts.overdueMoment(d("2026-04-30"), Instant.parse("2026-04-01T10:00:00Z"), LocalTime.of(9, 0), bogota))
    }

    @Test
    fun `BR-DBT-020 one recorded when it was already late is told at the next chosen time`() {
        val bogota = ZoneId.of("America/Bogota")
        fun told(createdAt: String) = Debts.overdueMoment(d("2026-04-30"), Instant.parse(createdAt), LocalTime.of(9, 0), bogota)
        // Recorded on 10 May at 8:00, before the time of that day; and at 15:00, after it.
        assertEquals(Instant.parse("2026-05-10T14:00:00Z"), told("2026-05-10T13:00:00Z"))
        assertEquals(Instant.parse("2026-05-11T14:00:00Z"), told("2026-05-10T20:00:00Z"))
    }

    @Test
    fun `BR-DBT-005 a new notification can follow an extended due date`() {
        val extended = Debts.extendDueDate(DueDates(d("2026-04-30"), overdueNotified = true), d("2026-05-31"), today).getOrThrow()
        assertFalse(extended.overdueNotified)
        assertFalse(Debts.evaluateOverdue(extended.current!!, d("2026-05-31"), DebtStatus.ACTIVE, extended.overdueNotified).notify)
        assertTrue(Debts.evaluateOverdue(extended.current!!, d("2026-06-01"), DebtStatus.ACTIVE, extended.overdueNotified).notify)
    }

    // ---- FR-DBT-009 ----

    @Test
    fun `AC-DBT-009-01 close at zero`() {
        val state = Debts.applyRecord(DebtState(6_000_000, DebtStatus.ACTIVE), DebtAction.REPAY, 6_000_000).getOrThrow()
        assertEquals(DebtState(0, DebtStatus.CLOSED), state)
    }

    @Test
    fun `AC-DBT-009-02 reopen on deletion`() {
        val reopened = Debts.revertRecord(DebtState(0, DebtStatus.CLOSED), DebtAction.REPAY, 6_000_000)
        assertEquals(DebtState(6_000_000, DebtStatus.ACTIVE), reopened)
        // Deleting an increase takes it back out.
        assertEquals(DebtState(50_000_000, DebtStatus.ACTIVE), Debts.revertRecord(DebtState(70_000_000, DebtStatus.ACTIVE), DebtAction.INCREASE, 20_000_000))
    }

    private val march = com.yourfinanceapp.rules.time.Period(LocalDate.parse("2026-03-01"), LocalDate.parse("2026-03-31"))

    private fun stat(id: String, type: com.yourfinanceapp.rules.ledger.TransactionType, origin: com.yourfinanceapp.rules.ledger.TransactionOrigin, amount: Long) =
        com.yourfinanceapp.rules.statistics.StatTransaction(id, type, origin, deleted = false, accountExcluded = false, date = LocalDate.parse("2026-03-15"), amountMinor = amount)

    @Test
    fun `AC-DBT-001-02 not an expense`() {
        val lent = stat("loan", com.yourfinanceapp.rules.ledger.TransactionType.EXPENSE, com.yourfinanceapp.rules.ledger.TransactionOrigin.DEBT, 10_000_000)
        val lunch = stat("lunch", com.yourfinanceapp.rules.ledger.TransactionType.EXPENSE, com.yourfinanceapp.rules.ledger.TransactionOrigin.MANUAL, 3_000_000)
        assertEquals(3_000_000L, com.yourfinanceapp.rules.statistics.Flows.cashFlow(listOf(lent, lunch), march).expensesMinor)
    }

    @Test
    fun `AC-DBT-002-02 not income`() {
        val borrowed = stat("borrowed", com.yourfinanceapp.rules.ledger.TransactionType.INCOME, com.yourfinanceapp.rules.ledger.TransactionOrigin.DEBT, 50_000_000)
        assertEquals(0L, com.yourfinanceapp.rules.statistics.Flows.cashFlow(listOf(borrowed), march).incomeMinor)
    }

    @Test
    fun `AC-DBT-003-03 not income`() {
        // Borrowing from a bank loan is a transfer (BR-DBT-011): never income or expense.
        val disbursement = stat("loan", com.yourfinanceapp.rules.ledger.TransactionType.TRANSFER, com.yourfinanceapp.rules.ledger.TransactionOrigin.MANUAL, 1_000_000_000)
        val flow = com.yourfinanceapp.rules.statistics.Flows.cashFlow(listOf(disbursement), march)
        assertEquals(0L, flow.incomeMinor)
        assertEquals(0L, flow.expensesMinor)
    }

    @Test
    fun `DEC-188 a debt is overdue after its date, due soon within 3 days and on time before`() {
        val due = java.time.LocalDate.of(2026, 12, 20)
        assertEquals(DueState.ON_TIME, DebtDue.state(due, due.minusDays(4)))
        assertEquals(DueState.DUE_SOON, DebtDue.state(due, due.minusDays(3)))
        assertEquals(DueState.DUE_SOON, DebtDue.state(due, due))
        assertEquals(DueState.OVERDUE, DebtDue.state(due, due.plusDays(1)))
    }

    @Test
    fun `AC-DBT-019-01 a debt that existed leaves its account as it was, whoever owes it`() {
        for (kind in DebtKind.entries) assertEquals(0L, Debts.openingDelta(kind, 10_000_000, existed = true))
        assertEquals(-10_000_000L, Debts.openingDelta(DebtKind.LENT, 10_000_000, existed = false))
        assertEquals(10_000_000L, Debts.openingDelta(DebtKind.BORROWED, 10_000_000, existed = false))
    }

    @Test
    fun `BR-DBT-020 a debt that existed can be overdue already, is not offered to a friend, and is deleted by itself`() {
        val today = LocalDate.parse("2026-03-10")
        fun check(due: LocalDate?, linked: Boolean = false, existed: Boolean = true) =
            Debts.checkDefinition(DebtKind.LENT, DebtSource.PERSON, 1_000, due, today, hasCounterparty = true, hasAccount = true, needsDueDate = linked, existed = existed)
        fun rule(result: RuleResult<*>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }
        assertEquals(RuleResult.ok(Unit), check(today.minusDays(20)))
        assertEquals("BR-DBT-005", rule(check(today.minusDays(20), existed = false)).first)
        assertEquals("BR-DBT-020" to "linked", rule(check(today, linked = true)))
        assertEquals(RuleResult.ok(Unit), Debts.checkDelete(existed = true, records = 0))
        assertEquals("BR-DBT-001" to "has_records", rule(Debts.checkDelete(existed = true, records = 1)))
        assertEquals("BR-DBT-020" to "movement", rule(Debts.checkDelete(existed = false, records = 0)))
    }
}
