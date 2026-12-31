package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import com.yourfinanceapp.rules.time.PeriodOption
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Uses the reference data set S1 of the statistics specification: COP, today 2026-03-31. */
class StatisticsRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val today = d("2026-03-31")
    private val calc = PeriodCalculator()
    private val march = Period(d("2026-03-01"), d("2026-03-31"))
    private fun BigDecimal?.rounded(scale: Int) = this!!.setScale(scale, RoundingMode.HALF_UP)

    private fun account(
        id: String,
        type: AccountType,
        balanceMinor: Long,
        currency: String = "COP",
        rate: String = "1",
        excluded: Boolean = false,
        limitMinor: Long? = null,
    ) = StatAccount(id, type, currency, balanceMinor, BigDecimal(rate), excluded, limitMinor)

    private val accounts = listOf(
        account("Checking", AccountType.CHECKING, 300_000_000),
        account("Savings", AccountType.SAVINGS, 600_000_000),
        account("Wallet", AccountType.CASH, 20_000_000),
        account("Dollars", AccountType.SAVINGS, 50_000, currency = "USD", rate = "4000"),
        account("Visa", AccountType.CREDIT_CARD, -60_000_000, limitMinor = 200_000_000),
        account("MasterCard", AccountType.CREDIT_CARD, -30_000_000, limitMinor = 300_000_000),
        account("Car loan", AccountType.LOAN, -800_000_000),
        account("Old", AccountType.CHECKING, 100_000_000, excluded = true),
    )

    private fun trx(
        id: String,
        type: TransactionType,
        amountMinor: Long,
        date: String = "2026-03-05",
        category: String? = null,
        top: String? = category,
        nature: Nature = Nature.NONE,
        tags: Set<String> = emptySet(),
        origin: TransactionOrigin = TransactionOrigin.MANUAL,
        gross: Long? = null,
        excluded: Boolean = false,
        deleted: Boolean = false,
        rate: String = "1",
    ) = StatTransaction(id, type, origin, deleted, excluded, d(date), amountMinor, BigDecimal(rate), gross, category, top, nature, tags)

    private val transactions = listOf(
        trx("Salary", TransactionType.INCOME, 500_000_000, category = "Salary, invoices", top = "Income", gross = 600_000_000),
        trx("Sale", TransactionType.INCOME, 100_000_000, category = "Sale", top = "Income"),
        trx("Groceries", TransactionType.EXPENSE, 80_000_000, category = "Groceries", top = "Food & drinks", nature = Nature.NEED, tags = setOf("Family")),
        trx("Restaurant", TransactionType.EXPENSE, 40_000_000, category = "Restaurant, fast food", top = "Food & drinks", nature = Nature.WANT, tags = setOf("Family")),
        trx("Rent", TransactionType.EXPENSE, 150_000_000, category = "Rent", top = "Housing", nature = Nature.MUST, origin = TransactionOrigin.PLANNED_PAYMENT),
        trx("Internet", TransactionType.EXPENSE, 10_000_000, category = "Internet", top = "Communication, PC", nature = Nature.NEED),
        trx("Interest", TransactionType.EXPENSE, 2_400_000, category = "Loans, interest", top = "Financial expenses", nature = Nature.MUST, origin = TransactionOrigin.INSTALLMENT),
        trx("To savings", TransactionType.TRANSFER, 100_000_000),
        trx("Visa principal", TransactionType.TRANSFER, 40_000_000, origin = TransactionOrigin.INSTALLMENT),
        trx("Lent to Luis", TransactionType.EXPENSE, 30_000_000, origin = TransactionOrigin.DEBT),
        trx("In Old", TransactionType.EXPENSE, 25_000_000, category = "Groceries", top = "Food & drinks", excluded = true),
    )

    // ---- Balance ----

    @Test
    fun `AC-STA-004-01 last point`() {
        assertEquals(230_000_000L, Balances.overallMinor(accounts))
    }

    @Test
    fun `AC-STA-004-02 sub-periods`() {
        val sixMonths = PeriodOption.LAST_6_MONTHS.resolve(today, calc)
        assertEquals(Granularity.MONTH, SubPeriods.granularity(sixMonths))
        val parts = SubPeriods.split(sixMonths, calc)
        assertEquals(6, parts.size)
        assertEquals(Period(d("2025-10-01"), d("2025-10-31")), parts.first())
        assertEquals(march, parts.last())
    }

    @Test
    fun `AC-STA-005-01 distribution`() {
        assertEquals(
            listOf(
                KeyAmount("Savings", 600_000_000),
                KeyAmount("Checking", 300_000_000),
                KeyAmount("Dollars", 200_000_000),
                KeyAmount("Wallet", 20_000_000),
                KeyAmount("MasterCard", -30_000_000),
                KeyAmount("Visa", -60_000_000),
                KeyAmount("Car loan", -800_000_000),
            ),
            Balances.byAccount(accounts),
        )
    }

    @Test
    fun `AC-STA-006-01 by currency`() {
        val byCurrency = Balances.byCurrency(accounts).associateBy { it.currency }
        assertEquals(CurrencyBalance("USD", 50_000, 200_000_000), byCurrency["USD"])
        assertEquals(CurrencyBalance("COP", 30_000_000, 30_000_000), byCurrency["COP"])
        assertEquals(2, byCurrency.size)
    }

    // ---- Outlook ----

    private val april = PeriodOption.NEXT_30_DAYS.resolve(today, calc)
    private fun occurrence(id: String, due: String, amountMinor: Long, category: String, state: OccurrenceState = OccurrenceState.PENDING, type: TransactionType = TransactionType.EXPENSE) =
        PlannedOccurrence(id, type, state, d(due), amountMinor, BigDecimal.ONE, category)

    private val occurrences = listOf(
        occurrence("Gym", "2026-04-10", 9_000_000, "Life & entertainment"),
        occurrence("Rent", "2026-04-01", 150_000_000, "Housing"),
        occurrence("Electricity", "2026-04-05", 12_000_000, "Housing"),
    )

    @Test
    fun `AC-STA-007-01 grouped`() {
        val more = occurrences + listOf(
            occurrence("Skipped", "2026-04-02", 1_000, "Housing", OccurrenceState.SKIPPED),
            occurrence("Confirmed", "2026-04-02", 1_000, "Housing", OccurrenceState.CONFIRMED),
            occurrence("Salary", "2026-04-02", 1_000, "Income", type = TransactionType.INCOME),
            occurrence("Later", "2026-06-01", 1_000, "Housing"),
        )
        assertEquals(
            listOf(KeyAmount("Housing", 162_000_000), KeyAmount("Life & entertainment", 9_000_000)),
            Outlook.plannedByCategory(more, april, today),
        )
    }

    @Test
    fun `AC-STA-007-02 what is overdue still has to be paid`() {
        val day = d("2026-04-10")
        val pending = listOf(occurrence("Rent", "2026-04-05", 150_000_000, "Housing"), occurrence("Electricity", "2026-04-20", 12_000_000, "Housing"))
        assertEquals(listOf(KeyAmount("Housing", 162_000_000)), Outlook.plannedByCategory(pending, PeriodOption.NEXT_30_DAYS.resolve(day, calc), day))
        assertEquals(162_000_000L, Outlook.plannedTotalMinor(pending, PeriodOption.NEXT_7_DAYS.resolve(d("2026-04-14"), calc), d("2026-04-14"), TransactionType.EXPENSE))
        // Next month has only what is due in it.
        assertEquals(emptyList(), Outlook.plannedByCategory(pending, PeriodOption.NEXT_MONTH.resolve(day, calc), day))
    }

    @Test
    fun `AC-STA-008-01 timeline`() {
        val timeline = Outlook.timeline(occurrences, april, today)
        assertEquals(listOf("Rent", "Electricity", "Gym"), timeline.map { it.id })
        assertEquals(listOf(150_000_000L, 162_000_000L, 171_000_000L), timeline.map { it.runningTotalMinor })
        assertTrue(timeline.none { it.overdue })
    }

    @Test
    fun `BR-STA-019 overdue pending occurrences come first in the timeline`() {
        val timeline = Outlook.timeline(occurrences + occurrence("Late", "2026-03-20", 5_000_000, "Housing"), april, today)
        assertEquals(listOf("Late", "Rent", "Electricity", "Gym"), timeline.map { it.id })
        assertTrue(timeline.first().overdue)
        assertEquals(176_000_000L, timeline.last().runningTotalMinor)
    }

    @Test
    fun `AC-STA-008-02 next month has only what is due in it, and nothing of it is overdue`() {
        val day = d("2026-04-10")
        val pending = listOf(
            occurrence("Rent", "2026-04-05", 150_000_000, "Housing"), occurrence("Electricity", "2026-04-20", 12_000_000, "Housing"),
            occurrence("Gym", "2026-05-10", 9_000_000, "Life & entertainment"),
        )
        fun shown(option: PeriodOption) = Outlook.timeline(pending, option.resolve(day, calc), day).map { it.id to it.overdue }
        assertEquals(listOf("Gym" to false), shown(PeriodOption.NEXT_MONTH))
        assertEquals(listOf("Rent" to true, "Electricity" to false), shown(PeriodOption.REST_OF_MONTH))
        // What is due today is not overdue.
        assertEquals(listOf("Rent" to false), Outlook.timeline(pending, PeriodOption.NEXT_7_DAYS.resolve(d("2026-04-05"), calc), d("2026-04-05")).map { it.id to it.overdue })
    }

    @Test
    fun `AC-STA-009-01 forecast`() {
        val forecast = Outlook.forecast(
            initialBalanceMinor = 1_120_000_000,
            plannedExpensesMinor = 280_448_789,
            plannedIncomeMinor = 500_000_000,
            averageMonthlyExpensesMinor = 130_000_000,
            averageMonthlyIncomeMinor = 100_000_000,
            days = 30,
        )
        assertEquals(1_309_551_211L, forecast.finalBalanceMinor)
        assertTrue(forecast.estimateAvailable)
    }

    @Test
    fun `AC-STA-009-03 a purchase in installments counts once, in its installments`() {
        val month = Period(d("2026-03-01"), d("2026-03-31"))
        fun bought(id: String, amountMinor: Long, credit: Boolean, installments: Boolean) = StatTransaction(
            id, TransactionType.EXPENSE, TransactionOrigin.MANUAL, deleted = false, accountExcluded = false, date = d("2026-03-10"), amountMinor = amountMinor,
            onCredit = credit, inInstallments = installments,
        )
        val spent = listOf(
            bought("Television", 120_000_000, credit = true, installments = true),
            bought("Dinner with Visa", 5_000_000, credit = true, installments = false),
            bought("Groceries", 30_000_000, credit = false, installments = false),
        )
        // Expected are the groceries and the dinner; the television is in the installments already planned.
        assertEquals(35_000_000L, Flows.averageMonthly(spent, listOf(month), TransactionType.EXPENSE, excludePlanned = true))
        // What was spent in the month is still everything bought in it.
        assertEquals(155_000_000L, Flows.averageMonthly(spent, listOf(month), TransactionType.EXPENSE))
    }

    @Test
    fun `AC-STA-009-02 no history`() {
        // Registered 20 days ago: no complete month yet.
        assertEquals(emptyList(), Flows.completeMonths(today, calc, historyStart = today.minusDays(20)))
        assertNull(Flows.averageMonthly(transactions, emptyList(), TransactionType.EXPENSE))
        val forecast = Outlook.forecast(230_000_000, 0, 0, null, null, days = 30)
        assertEquals(0L, forecast.expectedExpensesMinor)
        assertEquals(0L, forecast.expectedIncomeMinor)
        assertFalse(forecast.estimateAvailable)
    }

    @Test
    fun `AC-STA-009-04 next month starts from the balance expected at the end of this one`() {
        val day = d("2026-01-05")
        val pending = listOf(
            occurrence("Rent of January", "2026-01-20", 120_000_000, "Housing"), occurrence("Salary", "2026-01-30", 250_000_000, "Income", type = TransactionType.INCOME),
            occurrence("Rent of February", "2026-02-20", 120_000_000, "Housing"),
        )
        fun of(option: PeriodOption, spent: Long? = null) = Outlook.forecast(300_000_000, pending, option.resolve(day, calc), day, spent, spent?.let { 0 })
        val planned = of(PeriodOption.NEXT_MONTH)
        assertEquals(listOf(430_000_000L, 120_000_000L, 310_000_000L), listOf(planned.initialBalanceMinor, planned.plannedExpensesMinor, planned.finalBalanceMinor))
        assertTrue(planned.initialExpected)
        // With 300,000.00 of other expenses a month: 27 days are left of January, and February has 28.
        val usual = of(PeriodOption.NEXT_MONTH, spent = 30_000_000)
        assertEquals(listOf(403_000_000L, 28_000_000L, 255_000_000L), listOf(usual.initialBalanceMinor, usual.expectedExpensesMinor, usual.finalBalanceMinor))
        // It starts where the rest of this month ends, and a period that starts today, from what there is.
        assertEquals(of(PeriodOption.REST_OF_MONTH, spent = 30_000_000).finalBalanceMinor, usual.initialBalanceMinor)
        assertEquals(300_000_000L to false, of(PeriodOption.REST_OF_MONTH).let { it.initialBalanceMinor to it.initialExpected })
    }

    @Test
    fun `AC-STA-009-05 an overdue payment is still to be paid`() {
        val yesterday = occurrence("Rent", today.minusDays(1).toString(), 120_000_000, "Housing")
        val forecast = Outlook.forecast(200_000_000, listOf(yesterday), PeriodOption.NEXT_30_DAYS.resolve(today, calc), today, null, null)
        assertEquals(120_000_000L to 80_000_000L, forecast.plannedExpensesMinor to forecast.finalBalanceMinor)
        // Next month counts it once, in what is left of this one.
        val later = Outlook.forecast(200_000_000, listOf(yesterday), PeriodOption.NEXT_MONTH.resolve(today, calc), today, null, null)
        assertEquals(listOf(80_000_000L, 0L, 80_000_000L), listOf(later.initialBalanceMinor, later.plannedExpensesMinor, later.finalBalanceMinor))
    }

    @Test
    fun `BR-STA-005 next 7 days scales the averages by 7 over 30`() {
        val forecast = Outlook.forecast(0, 0, 0, averageMonthlyExpensesMinor = 130_000_000, averageMonthlyIncomeMinor = 100_000_000, days = 7)
        assertEquals(30_333_333L, forecast.expectedExpensesMinor) // 303,333.33
        assertEquals(23_333_333L, forecast.expectedIncomeMinor)
        assertEquals(-7_000_000L, forecast.finalBalanceMinor)
    }

    @Test
    fun `BR-STA-005 averages use the last three complete months without planned payments`() {
        val months = Flows.completeMonths(today, calc, historyStart = d("2025-01-01"))
        assertEquals(listOf(d("2025-12-01"), d("2026-01-01"), d("2026-02-01")), months.map { it.start })
        val history = listOf(
            trx("a", TransactionType.EXPENSE, 100_000_000, date = "2025-12-10"),
            trx("b", TransactionType.EXPENSE, 200_000_000, date = "2026-01-10"),
            trx("c", TransactionType.EXPENSE, 90_000_000, date = "2026-02-10"),
            trx("rent", TransactionType.EXPENSE, 150_000_000, date = "2026-02-01", origin = TransactionOrigin.PLANNED_PAYMENT),
            trx("march", TransactionType.EXPENSE, 999, date = "2026-03-10"),
        )
        assertEquals(130_000_000L, Flows.averageMonthly(history, months, TransactionType.EXPENSE, excludePlanned = true))
        assertEquals(180_000_000L, Flows.averageMonthly(history, months, TransactionType.EXPENSE))
        // A user with one complete month averages over that month only.
        assertEquals(listOf(d("2026-02-01")), Flows.completeMonths(today, calc, historyStart = d("2026-01-15")).map { it.start })
    }

    // ---- Cash flow ----

    @Test
    fun `AC-STA-010-01 March cash flow`() {
        val flow = Flows.cashFlow(transactions, march)
        assertEquals(600_000_000L, flow.incomeMinor)
        assertEquals(282_400_000L, flow.expensesMinor)
        assertEquals(317_600_000L, flow.netMinor)
    }

    @Test
    fun `AC-STA-010-02 foreign currency at its date`() {
        val extra = trx("usd", TransactionType.EXPENSE, 1_000, date = "2026-03-02", rate = "3900")
        assertEquals(282_400_000L + 3_900_000L, Flows.cashFlow(transactions + extra, march).expensesMinor)
    }

    @Test
    fun `AC-STA-010-03 period options`() {
        assertEquals(
            listOf("today", "this_week", "this_month", "last_month", "this_year", "last_7_days", "last_30_days", "last_12_weeks", "last_6_months", "last_1_year", "last_5_years"),
            PeriodOption.history.map { it.code },
        )
        assertEquals(march, PeriodOption.THIS_MONTH.resolve(today, calc))
    }

    @Test
    fun `AC-HOM-012-03 last month is the whole month before, from the month start day`() {
        assertEquals(march, PeriodOption.LAST_MONTH.resolve(d("2026-04-01"), calc))
        assertEquals(Period(d("2026-02-15"), d("2026-03-14")), PeriodOption.LAST_MONTH.resolve(today, PeriodCalculator(15)))
        // It is compared with the month before it.
        assertEquals(Period(d("2026-02-01"), d("2026-02-28")), Comparison.periods(PeriodOption.LAST_MONTH, d("2026-04-01"), calc).previous)
    }

    @Test
    fun `AC-STA-011-01 monthly bars`() {
        val trend = Flows.trend(transactions, PeriodOption.LAST_6_MONTHS.resolve(today, calc), calc)
        val (period, flow) = trend.last()
        assertEquals(march, period)
        assertEquals(CashFlow(600_000_000, 282_400_000), flow)
        assertEquals(317_600_000L, flow.netMinor)
        assertEquals(CashFlow(0, 0), trend.first().second) // a sub-period without data shows 0.00
    }

    @Test
    fun `AC-STA-011-02 sub-period granularity`() {
        val week = PeriodOption.LAST_7_DAYS.resolve(today, calc)
        assertEquals(Granularity.DAY, SubPeriods.granularity(week))
        assertEquals(7, SubPeriods.split(week, calc).size)
    }

    @Test
    fun `BR-STA-004 sub-periods by length`() {
        assertEquals(Granularity.DAY, SubPeriods.granularity(march))
        assertEquals(Granularity.DAY, SubPeriods.granularity(PeriodOption.LAST_30_DAYS.resolve(today, calc)))
        assertEquals(Granularity.WEEK, SubPeriods.granularity(PeriodOption.LAST_12_WEEKS.resolve(today, calc)))
        assertEquals(Granularity.MONTH, SubPeriods.granularity(PeriodOption.LAST_1_YEAR.resolve(today, calc)))
        assertEquals(Granularity.MONTH, SubPeriods.granularity(PeriodOption.THIS_YEAR.resolve(today, calc)))
        assertEquals(Granularity.YEAR, SubPeriods.granularity(PeriodOption.LAST_5_YEARS.resolve(today, calc)))
        // Sub-periods never leave the period and cover it without gaps.
        val weeks = SubPeriods.split(Period(d("2026-03-04"), d("2026-03-17")), calc, Granularity.WEEK)
        assertEquals(
            listOf(Period(d("2026-03-04"), d("2026-03-08")), Period(d("2026-03-09"), d("2026-03-15")), Period(d("2026-03-16"), d("2026-03-17"))),
            weeks,
        )
    }

    @Test
    fun `AC-STA-012-01 comparison periods`() {
        val periods = Comparison.periods(PeriodOption.THIS_MONTH, today, calc)
        assertEquals(march, periods.current)
        assertEquals(Period(d("2026-02-01"), d("2026-02-28")), periods.previous)
        assertEquals(Period(d("2025-03-01"), d("2025-03-31")), periods.sameLastYear)
    }

    @Test
    fun `BR-STA-011 a rolling period compares with the equal length before`() {
        val periods = Comparison.periods(PeriodOption.LAST_7_DAYS, today, calc)
        assertEquals(Period(d("2026-03-25"), d("2026-03-31")), periods.current)
        assertEquals(Period(d("2026-03-18"), d("2026-03-24")), periods.previous)
        assertEquals(Period(d("2025-03-25"), d("2025-03-31")), periods.sameLastYear)
    }

    @Test
    fun `AC-STA-012-02 cumulative values`() {
        val expenses = listOf(
            trx("a", TransactionType.EXPENSE, 10_000_000, date = "2026-03-01"),
            trx("b", TransactionType.EXPENSE, 20_000_000, date = "2026-03-03"),
            trx("income", TransactionType.INCOME, 50_000_000, date = "2026-03-02"),
        )
        val line = Comparison.cumulative(expenses, march, ComparisonView.EXPENSES)
        assertEquals(31, line.size)
        assertEquals(listOf(10_000_000L, 10_000_000L, 30_000_000L, 30_000_000L), line.take(4))
        assertEquals(30_000_000L, line.last())
        assertEquals(50_000_000L, Comparison.cumulative(expenses, march, ComparisonView.INCOME).last())
        assertEquals(20_000_000L, Comparison.cumulative(expenses, march, ComparisonView.CASH_FLOW).last())
        // February's line ends at its last day.
        assertEquals(28, Comparison.cumulative(expenses, Period(d("2026-02-01"), d("2026-02-28")), ComparisonView.EXPENSES).size)
    }

    @Test
    fun `AC-STA-010-04 a month that has not ended is compared with the same days of the previous one`() {
        fun compared(day: String, option: PeriodOption = PeriodOption.THIS_MONTH) = Comparison.previousSoFar(Comparison.periods(option, d(day), calc), d(day))
        assertEquals(Period(d("2026-02-01"), d("2026-02-05")), compared("2026-03-05"))
        // February has no day 30, and a month that ends is compared with the whole previous one.
        assertEquals(Period(d("2026-02-01"), d("2026-02-28")), compared("2026-03-30"))
        assertEquals(Period(d("2026-01-01"), d("2026-01-31")), compared("2026-02-28"))
        assertEquals(Period(d("2026-01-01"), d("2026-01-31")), compared("2026-03-05", PeriodOption.LAST_MONTH))
        assertEquals(Period(d("2026-02-22"), d("2026-02-28")), compared("2026-03-07", PeriodOption.LAST_7_DAYS))
    }

    @Test
    fun `AC-STA-012-03 the line of a month that has not ended goes up to today`() {
        val expenses = listOf(trx("a", TransactionType.EXPENSE, 10_000_000, date = "2026-03-01"), trx("b", TransactionType.EXPENSE, 20_000_000, date = "2026-03-03"))
        val line = Comparison.cumulative(expenses, march.until(d("2026-03-04")), ComparisonView.EXPENSES)
        assertEquals(listOf(10_000_000L, 10_000_000L, 30_000_000L, 30_000_000L), line)
        assertEquals(march, march.until(d("2026-04-01")))
        assertEquals(31L, march.days)
    }

    // ---- Spending ----

    @Test
    fun `AC-STA-013-01 by category`() {
        assertEquals(
            listOf(
                KeyAmount("Housing", 150_000_000),
                KeyAmount("Food & drinks", 120_000_000),
                KeyAmount("Communication, PC", 10_000_000),
                KeyAmount("Financial expenses", 2_400_000),
            ),
            Flows.expensesByCategory(transactions, march),
        )
    }

    @Test
    fun `AC-STA-013-02 by tag`() {
        assertEquals(listOf(KeyAmount(null, 162_400_000), KeyAmount("Family", 120_000_000)), Flows.expensesByTag(transactions, march))
    }

    @Test
    fun `BR-STA-013 an expense with two tags counts in both tag groups`() {
        val both = listOf(trx("x", TransactionType.EXPENSE, 100, tags = setOf("Family", "Trip")))
        assertEquals(listOf(KeyAmount("Family", 100), KeyAmount("Trip", 100)), Flows.expensesByTag(both, march))
    }

    @Test
    fun `AC-STA-013-03 top 5`() {
        val small = trx("Coffee", TransactionType.EXPENSE, 500_000)
        assertEquals(
            listOf(
                KeyAmount("Rent", 150_000_000),
                KeyAmount("Groceries", 80_000_000),
                KeyAmount("Restaurant", 40_000_000),
                KeyAmount("Internet", 10_000_000),
                KeyAmount("Interest", 2_400_000),
            ),
            Flows.topExpenses(transactions + small, march),
        )
    }

    @Test
    fun `AC-STA-014-01 natures`() {
        val natures = Flows.expensesByNature(transactions, march)
        assertEquals(152_400_000L, natures[Nature.MUST])
        assertEquals(90_000_000L, natures[Nature.NEED])
        assertEquals(40_000_000L, natures[Nature.WANT])
        assertEquals(0L, natures[Nature.NONE])
    }

    @Test
    fun `AC-STA-014-02 category nature when no subcategory`() {
        assertEquals(Nature.NEED, Nature.resolve(subcategoryNature = null, categoryNature = Nature.NEED))
        assertEquals(Nature.WANT, Nature.resolve(subcategoryNature = Nature.WANT, categoryNature = Nature.NEED))
        assertEquals(Nature.NONE, Nature.resolve(subcategoryNature = Nature.NONE, categoryNature = Nature.NEED))
    }

    // ---- Credit ----

    @Test
    fun `AC-STA-015-01 utilization`() {
        val utilization = Credit.utilization(accounts)!!
        assertEquals(90_000_000L, utilization.debtMinor)
        assertEquals(500_000_000L, utilization.limitMinor)
        assertEquals(BigDecimal("18.00"), utilization.percent.rounded(2))
    }

    @Test
    fun `AC-STA-015-02 no cards`() {
        assertNull(Credit.utilization(accounts.filter { it.type != AccountType.CREDIT_CARD }))
        // An excluded card does not count either; a card with a positive balance owes nothing.
        assertNull(Credit.utilization(listOf(account("x", AccountType.CREDIT_CARD, -1, excluded = true, limitMinor = 100))))
        assertEquals(0L, Credit.utilization(listOf(account("x", AccountType.CREDIT_CARD, 5_000, limitMinor = 100_000)))!!.debtMinor)
    }

    @Test
    fun `AC-STA-016-01 average and maximum`() {
        val days = listOf(CardDay(20_000_000, 200_000_000), CardDay(60_000_000, 200_000_000), CardDay(40_000_000, 200_000_000))
        val result = Credit.cardUtilization(days)!!
        assertEquals(BigDecimal("20.00"), result.average.rounded(2))
        assertEquals(BigDecimal("30.00"), result.maximum.rounded(2))
        assertNull(Credit.cardUtilization(emptyList()))
    }

    private val debtPayments = listOf(
        DebtPayment("Visa", d("2026-03-15"), 42_400_000, recurring = true),
        DebtPayment("Car loan", d("2026-03-28"), 88_848_789, recurring = true),
        DebtPayment("One-off", d("2026-03-10"), 5_000_000, recurring = false),
        DebtPayment("Car loan", d("2026-04-28"), 88_848_789, recurring = true),
    )

    @Test
    fun `AC-STA-017-01 ratio with gross income`() {
        val payments = Credit.recurringDebtPayments(debtPayments, march).sumOf { it.amountMinor }
        val income = Flows.incomeForRatio(transactions, march)
        assertEquals(131_248_789L, payments)
        assertEquals(700_000_000L, income.amountMinor)
        assertTrue(income.usedGross)
        assertEquals(BigDecimal("18.75"), Credit.debtToIncome(payments, income.amountMinor).rounded(2))
    }

    @Test
    fun `AC-STA-017-02 no income`() {
        assertNull(Credit.debtToIncome(131_248_789, 0))
        assertFalse(Flows.incomeForRatio(emptyList(), march).usedGross)
    }

    @Test
    fun `AC-STA-018-01 listed`() {
        assertEquals(
            listOf(KeyAmount("Car loan", 88_848_789), KeyAmount("Visa", 42_400_000)),
            Credit.recurringDebtPayments(debtPayments, march),
        )
    }

    // ---- Reports ----

    @Test
    fun `AC-STA-019-01 table`() {
        val table = Flows.moneyFlowTable(transactions, march, d("2026-03-31"))
        assertEquals(FlowSummary(count = 2, totalMinor = 600_000_000, averagePerDayMinor = 19_354_839, averagePerTransactionMinor = 300_000_000), table.income)
        assertEquals(FlowSummary(count = 5, totalMinor = 282_400_000, averagePerDayMinor = 9_109_677, averagePerTransactionMinor = 56_480_000), table.expenses)
    }

    @Test
    fun `BR-STA-010 averages are not available without transactions`() {
        val empty = Flows.moneyFlowTable(emptyList(), march, d("2026-03-31"))
        assertEquals(FlowSummary(0, 0, null, null), empty.income)
        assertEquals(FlowSummary(0, 0, null, null), empty.expenses)
    }

    @Test
    fun `AC-STA-019-02 the average per day divides by the days gone by`() {
        val spent = listOf(trx("a", TransactionType.EXPENSE, 10_000_000, date = "2026-03-02"), trx("b", TransactionType.EXPENSE, 20_000_000, date = "2026-03-09"))
        fun average(day: String, period: Period = march) = Flows.moneyFlowTable(spent, period, d(day)).expenses.averagePerDayMinor
        assertEquals(3_000_000L, average("2026-03-10"))
        // Once the month ends, by all its days.
        assertEquals(967_742L, average("2026-03-31"))
        assertEquals(967_742L, average("2026-04-15"))
        // On the first day, what was spent that day.
        assertEquals(10_000_000L, Flows.moneyFlowTable(spent.take(1), Period(d("2026-03-02"), d("2026-03-08")), d("2026-03-02")).expenses.averagePerDayMinor)
    }

    @Test
    fun `AC-STA-020-01 ledger`() {
        val ledger = Flows.ledger(transactions, march)
        assertEquals(600_000_000L, ledger.incomeMinor)
        assertEquals(listOf(KeyAmount("Salary, invoices", 500_000_000), KeyAmount("Sale", 100_000_000)), ledger.incomeByCategory)
        assertEquals(282_400_000L, ledger.expensesMinor)
        assertEquals(Flows.expensesByCategory(transactions, march), ledger.expensesByCategory)
    }

    // ---- Assets ----

    @Test
    fun `AC-STA-021-01 net worth`() {
        val netWorth = Balances.netWorth(accounts, lentOutstandingMinor = 30_000_000, borrowedOutstandingMinor = 0)
        assertEquals(1_150_000_000L, netWorth.assetsMinor)
        assertEquals(890_000_000L, netWorth.liabilitiesMinor)
        assertEquals(260_000_000L, netWorth.netMinor)
    }

    @Test
    fun `AC-STA-021-02 liquidity`() {
        assertEquals(1_120_000_000L, Balances.liquidMinor(accounts))
        assertEquals(BigDecimal("97.39"), Balances.liquidity(accounts, lentOutstandingMinor = 30_000_000).rounded(2))
        assertNull(Balances.liquidity(emptyList(), 0))
    }

    @Test
    fun `BR-STA-015 borrowed debts with a person are liabilities`() {
        val netWorth = Balances.netWorth(accounts, lentOutstandingMinor = 0, borrowedOutstandingMinor = 50_000_000)
        assertEquals(940_000_000L, netWorth.liabilitiesMinor)
        assertEquals(1_120_000_000L, netWorth.assetsMinor)
    }

    @Test
    fun `AC-STA-021-06 what a card has in favor of the user is theirs`() {
        val visa = StatAccount("Visa", AccountType.CREDIT_CARD, "COP", 10_000_000)
        val own = listOf(StatAccount("Savings", AccountType.SAVINGS, "COP", 50_000_000), visa)
        val worth = Balances.netWorth(own, lentOutstandingMinor = 0, borrowedOutstandingMinor = 0)
        assertEquals(NetWorth(60_000_000, 0), worth)
        assertEquals(worth.netMinor, Balances.byAccount(own).sumOf { it.amountMinor })
        assertEquals(listOf("Savings", "Visa"), Balances.owned(own).map { it.id })
        // It is not money to use now, and an excluded card is left out.
        assertEquals(50_000_000L, Balances.liquidMinor(own))
        assertEquals(NetWorth(0, 0), Balances.netWorth(listOf(visa.copy(excludedFromStatistics = true)), 0, 0))
    }

    // ---- Gauges ----

    @Test
    fun `AC-STA-022-10 what is ahead counts what is planned and what is usual`() {
        val pending = listOf(
            occurrence("Rent", today.minusDays(3).toString(), 20_000_000, "Housing"), occurrence("Phone", today.plusDays(10).toString(), 60_000_000, "Housing"),
            occurrence("Sale", today.plusDays(5).toString(), 50_000_000, "Income", type = TransactionType.INCOME),
        )
        fun gauge(spent: Long?, earned: Long?) = Outlook.forecast(100_000_000, pending, april, today, spent, earned)
            .let { Gauges.outlook(100_000_000, it.plannedIncomeMinor + it.expectedIncomeMinor, it.plannedExpensesMinor + it.expectedExpensesMinor) }
        val usual = gauge(spent = 70_000_000, earned = 30_000_000)
        assertEquals(BigDecimal("1.20"), usual.value.rounded(2))
        assertEquals(Band.GOOD, usual.band)
        assertEquals(BigDecimal("1.88"), gauge(null, null).value.rounded(2))
    }

    @Test
    fun `AC-STA-022-01 balance gauge`() {
        val gauge = Gauges.balance(Balances.liquidMinor(accounts), averageMonthlyExpensesMinor = 280_000_000)
        assertEquals(BigDecimal("4.0"), gauge.value.rounded(1))
        assertEquals(Band.GOOD, gauge.band)
    }

    @Test
    fun `AC-STA-022-02 cash flow gauge`() {
        val flow = Flows.cashFlow(transactions, march)
        val gauge = Gauges.cashFlow(flow.incomeMinor, flow.expensesMinor)
        assertEquals(BigDecimal("52.9"), gauge.value.rounded(1))
        assertEquals(Band.GOOD, gauge.band)
    }

    @Test
    fun `AC-STA-022-03 expenses gauge`() {
        val gauge = Gauges.expenses(282_400_000, averageMonthlyExpensesMinor = 280_000_000, elapsedDays = 31, totalDays = 31)
        assertEquals(BigDecimal("100.9"), gauge.value.rounded(1))
        assertEquals(Band.MEDIUM, gauge.band)
    }

    @Test
    fun `AC-STA-022-04 credit and payables gauges`() {
        val credit = Gauges.credit(Credit.utilization(accounts)?.percent)
        assertEquals(BigDecimal("18"), credit.value.rounded(0))
        assertEquals(Band.GOOD, credit.band)
        val payables = Gauges.payables(Credit.debtToIncome(131_248_789, 700_000_000))
        assertEquals(BigDecimal("18.75"), payables.value.rounded(2))
        assertEquals(Band.GOOD, payables.band)
    }

    @Test
    fun `AC-STA-022-05 receivables gauge`() {
        val gauge = Gauges.receivables(overdueLentMinor = 30_000_000, outstandingLentMinor = 30_000_000)
        assertEquals(BigDecimal("100"), gauge.value.rounded(0))
        assertEquals(Band.LOW, gauge.band)
    }

    @Test
    fun `AC-STA-022-06 not available`() {
        val gauge = Gauges.receivables(0, 0)
        assertFalse(gauge.available)
        assertNull(gauge.value)
        assertNull(gauge.band)
        assertFalse(Gauges.balance(1_000, null).available)
        assertFalse(Gauges.balance(1_000, 0).available)
        assertFalse(Gauges.cashFlow(0, 500).available)
        assertFalse(Gauges.outlook(1_000, 0, 0).available)
        assertFalse(Gauges.expenses(1_000, null, 10, 31).available)
        assertFalse(Gauges.credit(null).available)
        assertFalse(Gauges.payables(null).available)
    }

    @Test
    fun `BR-STA-014 band limits`() {
        // Balance: low < 1, medium 1 to < 3, good ≥ 3.
        assertEquals(Band.LOW, Gauges.balance(99, 100).band)
        assertEquals(Band.MEDIUM, Gauges.balance(100, 100).band)
        assertEquals(Band.MEDIUM, Gauges.balance(299, 100).band)
        assertEquals(Band.GOOD, Gauges.balance(300, 100).band)
        // Cash flow: low < 0%, medium 0% to < 20%, good ≥ 20%.
        assertEquals(Band.LOW, Gauges.cashFlow(100, 101).band)
        assertEquals(Band.MEDIUM, Gauges.cashFlow(100, 100).band)
        assertEquals(Band.MEDIUM, Gauges.cashFlow(1_000, 801).band)
        assertEquals(Band.GOOD, Gauges.cashFlow(1_000, 800).band)
        // Outlook: low < 1, medium 1 to < 1.2, good ≥ 1.2.
        assertEquals(Band.LOW, Gauges.outlook(liquidMinor = 50, incomeNext30Minor = 49, outgoingNext30Minor = 100).band)
        assertEquals(Band.MEDIUM, Gauges.outlook(50, 50, 100).band)
        assertEquals(Band.MEDIUM, Gauges.outlook(50, 69, 100).band)
        assertEquals(Band.GOOD, Gauges.outlook(50, 70, 100).band)
        // Expenses: low > 110%, medium 90% to 110%, good < 90%.
        assertEquals(Band.LOW, Gauges.expenses(1_101, 1_000, 31, 31).band)
        assertEquals(Band.MEDIUM, Gauges.expenses(1_100, 1_000, 31, 31).band)
        assertEquals(Band.MEDIUM, Gauges.expenses(900, 1_000, 31, 31).band)
        assertEquals(Band.GOOD, Gauges.expenses(899, 1_000, 31, 31).band)
        // Half the month elapsed: 500 of a usual 1,000 is exactly the usual pace.
        assertEquals(BigDecimal("100.0"), Gauges.expenses(500, 1_000, 15, 30).value.rounded(1))
        // Credit: low > 50%, medium 30% to 50%, good < 30%.
        assertEquals(Band.LOW, Gauges.credit(BigDecimal("50.01")).band)
        assertEquals(Band.MEDIUM, Gauges.credit(BigDecimal("50")).band)
        assertEquals(Band.MEDIUM, Gauges.credit(BigDecimal("30")).band)
        assertEquals(Band.GOOD, Gauges.credit(BigDecimal("29.99")).band)
        // Receivables: low > 25%, medium > 0% to 25%, good 0%.
        assertEquals(Band.LOW, Gauges.receivables(26, 100).band)
        assertEquals(Band.MEDIUM, Gauges.receivables(25, 100).band)
        assertEquals(Band.MEDIUM, Gauges.receivables(1, 100).band)
        assertEquals(Band.GOOD, Gauges.receivables(0, 100).band)
        // Payables: low > 43%, medium 36% to 43%, good < 36%.
        assertEquals(Band.LOW, Gauges.payables(BigDecimal("43.01")).band)
        assertEquals(Band.MEDIUM, Gauges.payables(BigDecimal("43")).band)
        assertEquals(Band.MEDIUM, Gauges.payables(BigDecimal("36")).band)
        assertEquals(Band.GOOD, Gauges.payables(BigDecimal("35.99")).band)
    }

    // ---- Periods ----

    @Test
    fun `AC-STA-023-01 outlook options`() {
        assertEquals(listOf("next_7_days", "next_30_days", "rest_of_month", "next_month"), PeriodOption.outlook.map { it.code })
        val day = d("2026-03-10")
        assertEquals(Period(d("2026-03-10"), d("2026-03-16")), PeriodOption.NEXT_7_DAYS.resolve(day, calc))
        assertEquals(Period(d("2026-03-10"), d("2026-04-08")), PeriodOption.NEXT_30_DAYS.resolve(day, calc))
        assertEquals(Period(d("2026-03-10"), d("2026-03-31")), PeriodOption.REST_OF_MONTH.resolve(day, calc))
        assertEquals(Period(d("2026-04-01"), d("2026-04-30")), PeriodOption.NEXT_MONTH.resolve(day, calc))
    }

    @Test
    fun `BR-STA-001 deleted transactions never count`() {
        val deleted = trx("gone", TransactionType.EXPENSE, 1_000, deleted = true)
        val income = trx("gone too", TransactionType.INCOME, 1_000, deleted = true)
        assertEquals(CashFlow(0, 0), Flows.cashFlow(listOf(deleted, income), march))
    }

    @Test
    fun `DEC-193 the day with the largest expenses and the savings rate of a period`() {
        val list = listOf(
            trx("a", TransactionType.EXPENSE, 30_000, date = "2026-03-02"),
            trx("b", TransactionType.EXPENSE, 20_000, date = "2026-03-02"),
            trx("c", TransactionType.EXPENSE, 50_000, date = "2026-03-09"),
            trx("d", TransactionType.EXPENSE, 90_000, date = "2026-04-01"),
            trx("e", TransactionType.INCOME, 200_000, date = "2026-03-10"),
        )
        // Two days with 50,000: the earliest wins; April is outside the period.
        assertEquals(d("2026-03-02") to 50_000L, Flows.topExpenseDay(list, march))
        assertEquals(null, Flows.topExpenseDay(emptyList(), march))
        assertEquals(BigDecimal("50.0"), Flows.savingsRate(Flows.cashFlow(list, march)))
        assertEquals(BigDecimal("-33.3"), Flows.savingsRate(CashFlow(30_000, 40_000)))
        assertEquals(null, Flows.savingsRate(CashFlow(0, 40_000)))
    }
}

