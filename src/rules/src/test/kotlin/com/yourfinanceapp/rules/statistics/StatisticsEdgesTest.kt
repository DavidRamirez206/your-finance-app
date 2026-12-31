package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.budget.BudgetPeriod
import com.yourfinanceapp.rules.budget.Budgets
import com.yourfinanceapp.rules.category.Categories
import com.yourfinanceapp.rules.category.CategoryReferences
import com.yourfinanceapp.rules.category.CategoryUse
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.currency.RateHistory
import com.yourfinanceapp.rules.currency.RateTable
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.ReminderTimes
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Statistics, budgets, categories, rates and reminder times with empty, excluded and limit inputs. */
class StatisticsEdgesTest {
    private val today = LocalDate.of(2026, 3, 10)

    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `BR-STA-008 utilization - no cards, excluded cards, cards with a credit balance and limits of zero`() {
        assertNull(Credit.utilization(emptyList()))
        val wallet = StatAccount("w", AccountType.CASH, "COP", 5_000)
        val excluded = StatAccount("v", AccountType.CREDIT_CARD, "COP", -500, excludedFromStatistics = true, creditLimitMinor = 1_000)
        assertNull(Credit.utilization(listOf(wallet, excluded)))
        // A card that is owed nothing (a credit balance) counts as no debt.
        val inCredit = StatAccount("m", AccountType.CREDIT_CARD, "COP", 200, creditLimitMinor = 1_000)
        val owing = StatAccount("a", AccountType.CREDIT_CARD, "COP", -500, creditLimitMinor = 1_000)
        val both = Credit.utilization(listOf(inCredit, owing, wallet))!!
        assertEquals(500L to 2_000L, both.debtMinor to both.limitMinor)
        assertEquals(0, both.percent.compareTo(BigDecimal(25)))
        assertNull(Credit.utilization(listOf(StatAccount("z", AccountType.CREDIT_CARD, "COP", -1, creditLimitMinor = 0))))
        assertNull(Credit.cardUtilization(emptyList()))
        assertNull(Credit.cardUtilization(listOf(CardDay(100, 0))))
        val days = Credit.cardUtilization(listOf(CardDay(-50, 100), CardDay(50, 100), CardDay(10, 0)))!!
        assertEquals(0, days.average.compareTo(BigDecimal(25)))
        assertEquals(0, days.maximum.compareTo(BigDecimal(50)))
    }

    @Test
    fun `BR-STA-015 net worth - only positive assets, a card in favor among them, only debts that are owed, excluded accounts never`() {
        val accounts = listOf(
            StatAccount("cash", AccountType.CASH, "COP", 1_000),
            StatAccount("overdrawn", AccountType.CHECKING, "COP", -300),
            StatAccount("card", AccountType.CREDIT_CARD, "COP", -400, creditLimitMinor = 1_000),
            StatAccount("card-credit", AccountType.CREDIT_CARD, "COP", 50, creditLimitMinor = 1_000),
            StatAccount("hidden", AccountType.SAVINGS, "COP", 9_999, excludedFromStatistics = true),
        )
        val worth = Balances.netWorth(accounts, lentOutstandingMinor = 200, borrowedOutstandingMinor = 100)
        // DEC-320: the 50 that the card has in favor of the user are money of the user.
        assertEquals(1_250L to 500L, worth.assetsMinor to worth.liabilitiesMinor)
        assertEquals(750L, worth.netMinor)
        assertEquals(NetWorth(0, 0), Balances.netWorth(emptyList(), 0, 0))
        assertEquals(700L, Balances.liquidMinor(accounts))
    }

    @Test
    fun `BR-STA-014 the expenses gauge needs an average and a day within the month`() {
        assertFalse(Gauges.expenses(1_000, null, 10, 31).available)
        assertFalse(Gauges.expenses(1_000, 0, 10, 31).available)
        assertFalse(Gauges.expenses(1_000, -5, 10, 31).available)
        assertTrue(Gauges.expenses(1_000, 3_100, 31, 31).available)
        assertFailsWith<IllegalArgumentException> { Gauges.expenses(1_000, 3_100, 0, 31) }
        assertFailsWith<IllegalArgumentException> { Gauges.expenses(1_000, 3_100, 32, 31) }
    }

    @Test
    fun `BR-BUD-001 BR-BUD-002 a budget - amount limits, one-time dates, and its period`() {
        assertIs<RuleResult.Ok<*>>(Budgets.checkDefinition("Food", 1, BudgetPeriod.MONTHLY))
        assertEquals("BR-BUD-001", reason(Budgets.checkDefinition("Food", 0, BudgetPeriod.MONTHLY)).first)
        assertEquals("BR-BUD-001", reason(Budgets.checkDefinition("Food", 999_999_999_99 + 1, BudgetPeriod.MONTHLY)).first)
        assertEquals("BR-BUD-001", reason(Budgets.checkDefinition("Food", 100, BudgetPeriod.MONTHLY, description = "x".repeat(501))).first)
        assertEquals("BR-BUD-002", reason(Budgets.checkDefinition("Trip", 100, BudgetPeriod.ONE_TIME, startDate = today)).first)
        assertEquals("BR-BUD-002", reason(Budgets.checkDefinition("Trip", 100, BudgetPeriod.ONE_TIME, endDate = today)).first)
        assertEquals("BR-BUD-002", reason(Budgets.checkDefinition("Trip", 100, BudgetPeriod.ONE_TIME, today, today.minusDays(1))).first)
        assertIs<RuleResult.Ok<*>>(Budgets.checkDefinition("Trip", 100, BudgetPeriod.ONE_TIME, today, today))
        assertFailsWith<IllegalArgumentException> { Budgets.currentPeriod(BudgetPeriod.ONE_TIME, today, endDate = today) }
        assertFailsWith<IllegalArgumentException> { Budgets.currentPeriod(BudgetPeriod.ONE_TIME, today, startDate = today) }
        assertEquals(LocalDate.of(2026, 1, 1), Budgets.currentPeriod(BudgetPeriod.YEARLY, today).start)
        assertEquals(LocalDate.of(2026, 3, 9), Budgets.currentPeriod(BudgetPeriod.WEEKLY, today).start)
        assertFailsWith<IllegalArgumentException> { Budgets.progress(0, 10) }
    }

    @Test
    fun `BR-CAT-005 BR-CAT-006 most used categories, visibility and what counts as a reference`() {
        val uses = listOf(
            CategoryUse("a", today), CategoryUse("a", today.minusDays(89)), CategoryUse("b", today.minusDays(90)),
            CategoryUse("c", today.plusDays(1)), CategoryUse("hidden", today), CategoryUse("d", today.minusDays(3)),
        )
        assertEquals(listOf("a", "d"), Categories.mostFrequent(uses, setOf("a", "b", "c", "d"), today))
        assertEquals(emptyList(), Categories.mostFrequent(emptyList(), setOf("a"), today))
        assertEquals("BR-CAT-006", reason(Categories.checkVisibility(true, false)).first)
        assertEquals(true, assertIs<RuleResult.Ok<Boolean>>(Categories.checkVisibility(true, null)).value)
        assertEquals(false, assertIs<RuleResult.Ok<Boolean>>(Categories.checkVisibility(false, false)).value)
        assertTrue(CategoryReferences().none)
        assertTrue(CategoryReferences(subcategories = 3).none)
        assertFalse(CategoryReferences(transactions = 1).none)
        assertFalse(CategoryReferences(plannedPayments = 1).none)
        assertFalse(CategoryReferences(budgets = 1).none)
        assertEquals("BR-CAT-001", reason(Categories.checkCreate("Taxi", "luxury", "cat_transport_taxi", emptySet())).first)
    }

    @Test
    fun `BR-CUR-001 rates - unknown currencies, no rate yet, the same currency, and rates that are not positive`() {
        val table = RateTable(mapOf("COP" to BigDecimal(4000)))
        assertNull(table.rate("EUR", "COP"))
        assertNull(table.rate("COP", "EUR"))
        assertEquals(BigDecimal.ONE, table.rate("EUR", "EUR"))
        assertFailsWith<IllegalArgumentException> { RateTable(mapOf("COP" to BigDecimal.ZERO)) }
        assertFailsWith<IllegalArgumentException> { RateTable(mapOf("COP" to BigDecimal(-1))) }
        val history = RateHistory(mapOf(today to table))
        assertNull(history.rate("USD", "COP", today.minusDays(1)))
        assertEquals(0, history.rate("USD", "COP", today.plusDays(5))!!.compareTo(BigDecimal(4000)))
        assertEquals(BigDecimal.ONE, history.rate("COP", "COP", today.minusDays(100)))
        assertNull(RateHistory(emptyMap()).latestRate("USD", "COP"))
        assertEquals(BigDecimal.ONE, RateHistory(emptyMap()).latestRate("COP", "COP"))
        assertNull(history.latestRate("USD", "EUR"))
        assertFailsWith<IllegalArgumentException> { Conversion.effectiveRate(0, 10) }
        assertFailsWith<IllegalArgumentException> { Conversion.effectiveRate(10, 0) }
    }

    @Test
    fun `BR-NOT-005 BR-NOT-006 reminder times go to the minute, and only for scheduled types`() {
        val scheduled = NotificationType.entries.first { it.scheduled }
        assertIs<RuleResult.Ok<*>>(ReminderTimes.check(scheduled, LocalTime.of(0, 0)))
        assertIs<RuleResult.Ok<*>>(ReminderTimes.check(scheduled, LocalTime.of(23, 59)))
        for (time in listOf(LocalTime.of(9, 0, 1), LocalTime.of(9, 0, 0, 1))) {
            assertEquals("BR-NOT-005", reason(ReminderTimes.check(scheduled, time)).first, time.toString())
        }
        val instant = NotificationType.entries.first { !it.scheduled }
        assertEquals("BR-NOT-006", reason(ReminderTimes.check(instant, LocalTime.of(9, 0))).first)
    }
}
