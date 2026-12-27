package com.yourfinanceapp.rules.home

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import com.yourfinanceapp.rules.time.PeriodOption
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class HomeTest {
    private fun d(text: String) = LocalDate.parse(text)
    private fun <T> ok(result: RuleResult<T>): T = assertIs<RuleResult.Ok<T>>(result).value
    private fun rule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId

    @Test
    fun `AC-HOM-002-01 gauges first, accounts second`() {
        assertEquals(listOf(FixedCard.GAUGES, FixedCard.ACCOUNTS), HomeLayout.FIXED)
    }

    @Test
    fun `AC-HOM-003-01 the default movable cards`() {
        assertEquals(listOf("spending_breakdown", "latest_transactions", "upcoming_planned_payments"), HomeLayout.DEFAULT.map { it.code })
    }

    @Test
    fun `AC-HOM-004-01 a statistics card goes last`() {
        assertEquals(CardKind.CREDIT_UTILIZATION, ok(HomeLayout.add(HomeLayout.DEFAULT, CardKind.CREDIT_UTILIZATION)).last())
    }

    @Test
    fun `AC-HOM-004-02 a card on the home is not added twice`() {
        val cards = HomeLayout.DEFAULT + CardKind.CREDIT_UTILIZATION
        assertEquals("BR-HOM-004", rule(HomeLayout.add(cards, CardKind.CREDIT_UTILIZATION)))
        assertEquals("BR-HOM-004", rule(HomeLayout.check(listOf("cash_flow", "cash_flow"))))
        assertEquals("BR-HOM-004", rule(HomeLayout.check(listOf("weather"))))
        assertEquals(listOf(CardKind.CASH_FLOW), ok(HomeLayout.check(listOf("cash_flow"))))
    }

    @Test
    fun `AC-HOM-005-01 a removed card leaves and can come back`() {
        val without = HomeLayout.remove(HomeLayout.DEFAULT, CardKind.LATEST_TRANSACTIONS)
        assertEquals(listOf(CardKind.SPENDING_BREAKDOWN, CardKind.UPCOMING_PLANNED_PAYMENTS), without)
        assertEquals(CardKind.LATEST_TRANSACTIONS, ok(HomeLayout.add(without, CardKind.LATEST_TRANSACTIONS)).last())
    }

    @Test
    fun `AC-HOM-006-01 C moved above A`() {
        val a = CardKind.CASH_FLOW
        val b = CardKind.ASSETS
        val c = CardKind.MONEY_FLOW
        assertEquals(listOf(c, a, b), HomeLayout.move(listOf(a, b, c), c, 0))
        assertEquals(listOf(a, c, b), HomeLayout.move(listOf(a, b, c), c, 1))
        assertEquals(listOf(b, c, a), HomeLayout.move(listOf(a, b, c), a, 99))
        assertEquals(listOf(a, b), HomeLayout.move(listOf(a, b), c, 0))
    }

    @Test
    fun `AC-HOM-012-01 the eleven options of BR-HOM-002`() {
        assertEquals(
            listOf("today", "this_week", "this_month", "last_month", "this_year", "last_7_days", "last_30_days", "last_12_weeks", "last_6_months", "last_1_year", "last_5_years"),
            CardKind.SPENDING_BREAKDOWN.periods.options.map { it.code },
        )
        assertEquals(PeriodOption.LAST_6_MONTHS, ok(HomeLayout.checkPeriod(CardKind.SPENDING_BREAKDOWN, PeriodOption.LAST_6_MONTHS)))
        assertEquals("BR-HOM-002", rule(HomeLayout.checkPeriod(CardKind.LATEST_TRANSACTIONS, PeriodOption.THIS_MONTH)))
        assertEquals("BR-HOM-002", rule(HomeLayout.checkPeriod(CardKind.PLANNED_TIMELINE, PeriodOption.THIS_MONTH)))
        assertEquals(PeriodOption.NEXT_MONTH, ok(HomeLayout.checkPeriod(CardKind.PLANNED_TIMELINE, PeriodOption.NEXT_MONTH)))
    }

    @Test
    fun `AC-HOM-009-02 a card shows its default period until one is chosen`() {
        assertEquals(PeriodOption.THIS_MONTH, HomeLayout.periodOf(CardKind.SPENDING_BREAKDOWN, emptyMap()))
        assertEquals(PeriodOption.LAST_6_MONTHS, HomeLayout.periodOf(CardKind.CASH_FLOW_TREND, emptyMap()))
        assertEquals(PeriodOption.LAST_1_YEAR, HomeLayout.periodOf(CardKind.SPENDING_BREAKDOWN, mapOf(CardKind.SPENDING_BREAKDOWN to PeriodOption.LAST_1_YEAR)))
        assertNull(HomeLayout.periodOf(CardKind.LATEST_TRANSACTIONS, emptyMap()))
        assertEquals(CardKind.ASSETS, CardKind.fromCode("assets"))
    }

    @Test
    fun `AC-HOM-011-01 upcoming payments look forward from today`() {
        val today = d("2026-03-10")
        val calc = PeriodCalculator()
        assertEquals(Period(today, d("2026-03-31")), HomeLayout.upcoming(PeriodOption.THIS_MONTH, today, calc))
        assertEquals(Period(today, d("2026-03-10")), HomeLayout.upcoming(PeriodOption.TODAY, today, calc))
        assertEquals(Period(today, d("2026-03-16")), HomeLayout.upcoming(PeriodOption.LAST_7_DAYS, today, calc))
        assertEquals(Period(today, d("2026-04-08")), HomeLayout.upcoming(PeriodOption.LAST_30_DAYS, today, calc))
        assertEquals(Period(today, d("2026-06-01")), HomeLayout.upcoming(PeriodOption.LAST_12_WEEKS, today, calc))
        assertEquals(Period(today, d("2026-09-09")), HomeLayout.upcoming(PeriodOption.LAST_6_MONTHS, today, calc))
        assertEquals(Period(today, d("2027-03-09")), HomeLayout.upcoming(PeriodOption.LAST_1_YEAR, today, calc))
        assertEquals(Period(today, d("2031-03-09")), HomeLayout.upcoming(PeriodOption.LAST_5_YEARS, today, calc))
        assertEquals(Period(today, d("2026-04-08")), HomeLayout.upcoming(PeriodOption.NEXT_30_DAYS, today, calc))
    }

    @Test
    fun `AC-HOM-011-02 the upcoming payments do not offer a month already over`() {
        assertEquals(PeriodOption.history - PeriodOption.LAST_MONTH, CardKind.UPCOMING_PLANNED_PAYMENTS.periods.options)
        assertEquals("BR-HOM-002", rule(HomeLayout.checkPeriod(CardKind.UPCOMING_PLANNED_PAYMENTS, PeriodOption.LAST_MONTH)))
    }

    @Test
    fun `AC-HOM-007-01 without a choice the three newest accounts`() {
        assertEquals(listOf("D", "C", "B"), HomeAccounts.shown(emptyList(), listOf("D", "C", "B", "A")))
        // AC-HOM-007-02: no accounts, nothing shown.
        assertEquals(emptyList(), HomeAccounts.shown(emptyList(), emptyList()))
    }

    @Test
    fun `AC-HOM-008-01 a fourth account is refused`() {
        assertEquals("BR-HOM-001", rule(HomeAccounts.select(listOf("A", "B", "C"), "D")))
        assertEquals(listOf("A", "B", "C"), ok(HomeAccounts.select(listOf("A", "B", "C"), "B")))
        assertEquals(listOf("A", "D"), ok(HomeAccounts.select(listOf("A"), "D")))
    }

    @Test
    fun `AC-HOM-008-02 the last account is not deselected`() {
        assertEquals("BR-HOM-001", rule(HomeAccounts.deselect(listOf("A"), "A")))
        assertEquals(listOf("A"), ok(HomeAccounts.deselect(listOf("A"), "B")))
        assertEquals(listOf("C"), ok(HomeAccounts.deselect(listOf("A", "C"), "A")))
    }

    @Test
    fun `AC-HOM-008-04 a deleted account leaves the selection`() {
        assertEquals(listOf("A"), HomeAccounts.shown(listOf("A", "C"), listOf("B", "A")))
        assertEquals(listOf("B", "A"), HomeAccounts.shown(listOf("C"), listOf("B", "A")))
    }

    @Test
    fun `BR-HOM-001 a stored selection has 1 to 3 different existing accounts`() {
        val all = listOf("A", "B", "C", "D")
        assertEquals(listOf("A", "C"), ok(HomeAccounts.check(listOf("A", "C"), all)))
        assertEquals("BR-HOM-001", rule(HomeAccounts.check(emptyList(), all)))
        assertEquals("BR-HOM-001", rule(HomeAccounts.check(all, all)))
        assertEquals("BR-HOM-001", rule(HomeAccounts.check(listOf("A", "A"), all)))
        assertEquals("BR-XCT-008", rule(HomeAccounts.check(listOf("Z"), all)))
    }
}
