package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.budget.Budgets
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Advice from the user's own figures (FR-STA-027, BR-STA-018). */
class AdviceRulesTest {
    private fun d(text: String) = LocalDate.parse(text)

    /** Someone who breaks even, with two months of expenses put aside and nothing owed. */
    private val calm = MoneyHabits(
        days = 90, flow = CashFlow(300_000_000, 270_000_000), borrowedMinor = 0, wantMinor = 0, liquidMinor = 180_000_000, paymentsMinor = 0, plannedIncomeMinor = 0,
        averageExpensesMinor = 90_000_000, debtRatioPercent = null, credit = null, small = null,
    )

    private fun of(habits: MoneyHabits) = AdviceRules.of(habits)

    @Test
    fun `AC-STA-027-01 borrowing while the expenses exceed the income`() {
        val short = calm.copy(flow = CashFlow(240_000_000, 270_000_000), borrowedMinor = 20_000_000)
        assertEquals(listOf(Advice.Borrowing(90, 270_000_000, 240_000_000, 20_000_000)), of(short))
        // The same without borrowing is spending more than what is earned.
        assertEquals(listOf(Advice.Overspending(90, 30_000_000)), of(short.copy(borrowedMinor = 0)))
        // Borrowing alone, with the money being enough, calls for nothing.
        assertEquals(emptyList(), of(calm.copy(borrowedMinor = 20_000_000)))
        assertEquals(emptyList(), of(calm.copy(flow = CashFlow(270_000_000, 270_000_000), borrowedMinor = 1)))
    }

    @Test
    fun `AC-STA-027-01 without income recorded it asks for it, and less than 30 days say nothing`() {
        val noIncome = calm.copy(flow = CashFlow(0, 270_000_000))
        assertEquals(listOf<Advice>(Advice.RecordIncome), of(noIncome))
        assertEquals(listOf(Advice.Borrowing(90, 270_000_000, 0, 5), Advice.RecordIncome), of(noIncome.copy(borrowedMinor = 5)))
        assertEquals(emptyList(), of(calm.copy(flow = CashFlow(0, 0))))
        val early = calm.copy(days = 29, flow = CashFlow(100, 200), borrowedMinor = 50, wantMinor = 100)
        assertEquals(emptyList(), of(early))
        assertEquals(emptyList(), of(noIncome.copy(days = 29)))
        assertEquals("borrowing", of(early.copy(days = 30)).first().key)
    }

    @Test
    fun `AC-STA-027-02 payments of the next 30 days that the money does not cover`() {
        val due = calm.copy(paymentsMinor = 200_000_000, plannedIncomeMinor = 5_000_000)
        assertEquals(listOf<Advice>(Advice.PaymentsShort(200_000_000, 185_000_000)), of(due))
        assertEquals(15_000_000, (of(due).single() as Advice.PaymentsShort).missingMinor)
        // AC-STA-027-11: how much of it the cards ask for goes with it.
        assertEquals(60_000_000, (of(due.copy(cardsMinor = 60_000_000)).single() as Advice.PaymentsShort).cardsMinor)
        assertEquals(emptyList(), of(due.copy(plannedIncomeMinor = 20_000_000)))
    }

    @Test
    fun `AC-STA-027-03 debts that take more than 43 percent and cards above half their limit`() {
        fun credit(percent: String) = Utilization(BigDecimal(percent), 110, 200)
        assertEquals(listOf<Advice>(Advice.DebtLoad(BigDecimal("43.1"))), of(calm.copy(debtRatioPercent = BigDecimal("43.1"))))
        assertEquals(emptyList(), of(calm.copy(debtRatioPercent = BigDecimal("43"), credit = credit("50"))))
        val used = of(calm.copy(credit = credit("55"))).single()
        assertEquals(Advice.CardUse(credit("55")) to AdviceTone.CARE, used to used.tone)
    }

    private fun budget(id: String, spent: Long, today: String) = Budgets.progress(100_000, spent).let {
        BudgetState(id, id, "COP", it, Budgets.projection(100_000, spent, Period(d("2026-03-01"), d("2026-03-31")), d(today)))
    }

    @Test
    fun `AC-STA-027-04 the budget most exceeded, and what is left a day of the one that will be`() {
        val over = of(calm.copy(budgets = listOf(budget("food", 120_000, "2026-03-11"), budget("fun", 150_000, "2026-03-11"), budget("bus", 60_000, "2026-03-11"), budget("home", 10_000, "2026-03-11"))))
        assertEquals(listOf(Advice.BudgetOver("fun", "fun", 50_000, "COP"), Advice.BudgetPace("bus", "bus", 40_000, 20, "COP")), over)
        assertEquals(2_000, (over[1] as Advice.BudgetPace).perDayMinor)
        assertEquals(listOf("budget_over:fun", "budget_pace:bus"), over.map { it.key })
        // On its last day there are no days to share what is left.
        val last = budget("bus", 100_000, "2026-03-31")
        assertEquals(emptyList(), of(calm.copy(budgets = listOf(last, last.copy(projection = last.projection.copy(atRisk = true))))))
    }

    @Test
    fun `AC-STA-027-05 less than a month of expenses available`() {
        assertEquals(listOf<Advice>(Advice.NoCushion(10, 90_000_000)), of(calm.copy(liquidMinor = 30_000_000)))
        assertEquals(listOf<Advice>(Advice.NoCushion(0, 90_000_000)), of(calm.copy(liquidMinor = 0)))
        assertEquals(emptyList(), of(calm.copy(liquidMinor = 90_000_000)))
        listOf(null, 0L).forEach { assertEquals(emptyList(), of(calm.copy(liquidMinor = 0, averageExpensesMinor = it))) }
    }

    private fun small(total: Long, yearly: Long? = 120_000_000) = SmallSpending(500_000, total, 30, 0, 100_000_000, yearly, emptyList())

    @Test
    fun `AC-STA-027-06 wants above 30 percent of the income and small expenses from 10 percent of the spending`() {
        assertEquals(listOf("wants"), of(calm.copy(wantMinor = 90_000_001)).map { it.key })
        assertEquals(emptyList(), of(calm.copy(wantMinor = 90_000_000)))
        assertEquals(listOf<Advice>(Advice.SmallOnes(30, 10_000_000, 120_000_000)), of(calm.copy(small = small(10_000_000))))
        listOf(small(9_900_000), small(10_000_000, yearly = null), small(0).copy(spentMinor = 0)).forEach { assertEquals(emptyList(), of(calm.copy(small = it))) }
    }

    @Test
    fun `AC-STA-027-07 keeping a fifth of the income is told, and only when nothing presses`() {
        val saver = calm.copy(flow = CashFlow(300_000_000, 240_000_000), wantMinor = 200_000_000, small = small(50_000_000))
        // Neither the wants nor the small expenses matter to someone who saves.
        assertEquals(listOf<Advice>(Advice.Saving(BigDecimal("20.0"), 90)), of(saver))
        assertEquals(AdviceTone.GOOD, of(saver).single().tone)
        assertEquals(listOf("debt_load"), of(saver.copy(debtRatioPercent = BigDecimal("60"))).map { it.key })
        assertEquals(listOf("no_cushion", "saving"), of(saver.copy(liquidMinor = 1)).map { it.key })
        assertEquals(emptyList(), of(saver.copy(days = 29, wantMinor = 0, small = null)))
    }

    @Test
    fun `AC-STA-027-08 the most pressing goes first, and before borrowing only what matters then`() {
        val all = of(calm.copy(
            flow = CashFlow(100, 200), borrowedMinor = 10, paymentsMinor = 999_000_000, debtRatioPercent = BigDecimal("90"), credit = Utilization(BigDecimal("80"), 80, 100),
            budgets = listOf(budget("fun", 150_000, "2026-03-11"), budget("bus", 60_000, "2026-03-11")), liquidMinor = 1, wantMinor = 90, small = small(50_000_000),
        ))
        assertEquals(listOf("borrowing", "payments_short", "debt_load", "card_use", "budget_over:fun", "budget_pace:bus", "no_cushion", "wants", "small_expenses"), all.map { it.key })
        assertEquals(all.map { it.tone }.sorted(), all.map { it.tone })
        assertEquals("borrowing", AdviceRules.beforeBorrowing(all)?.key)
        assertEquals("debt_load", AdviceRules.beforeBorrowing(all.drop(1))?.key)
        assertEquals("overspending", AdviceRules.beforeBorrowing(listOf(Advice.RecordIncome, Advice.Overspending(90, 1)))?.key)
        assertNull(AdviceRules.beforeBorrowing(listOf(Advice.RecordIncome)))
        assertEquals("record_income" to AdviceTone.CARE, Advice.RecordIncome.key to Advice.RecordIncome.tone)
    }

    @Test
    fun `BR-STA-018 the last 90 days, or since the first transaction`() {
        val today = d("2026-03-31")
        assertEquals(Period(d("2026-01-01"), today), AdviceRules.window(today, d("2020-01-01")))
        assertEquals(90, AdviceRules.daysOf(AdviceRules.window(today, d("2020-01-01"))))
        assertEquals(10, AdviceRules.daysOf(AdviceRules.window(today, d("2026-03-22"))))
        assertEquals(1, AdviceRules.daysOf(AdviceRules.window(today, d("2026-04-02"))))
    }
}
