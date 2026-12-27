package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Small expenses (FR-STA-026, BR-STA-017): March 2026, COP. */
class SmallExpensesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val march = Period(d("2026-03-01"), d("2026-03-31"))
    private val today = d("2026-03-31")

    private fun expense(
        amountMinor: Long, category: String? = "Bar, cafe", nature: Nature = Nature.WANT, date: String = "2026-03-05", rate: String = "1",
        type: TransactionType = TransactionType.EXPENSE, origin: TransactionOrigin = TransactionOrigin.MANUAL, deleted: Boolean = false, excluded: Boolean = false,
    ) = StatTransaction("$category-$amountMinor-$date", type, origin, deleted, excluded, d(date), amountMinor, BigDecimal(rate), categoryId = category, nature = nature)

    /** 20 rides of 3,500.00, 10 coffees of 4,000.00 and groceries of 290,000.00: 400,000.00. */
    private val month = List(20) { expense(350_000, "Public transport", Nature.NEED, date = "2026-03-01") } + List(10) { expense(400_000) } +
        expense(29_000_000, "Groceries", Nature.NEED)

    @Test
    fun `AC-STA-026-01 how much they add up to, of what, and in a year`() {
        val small = SmallExpenses.of(month, march, limitMinor = 500_000, today)
        assertEquals(listOf(11_000_000L, 30L, 4_000_000L, 40_000_000L), listOf(small.totalMinor, small.count.toLong(), small.wantMinor, small.spentMinor))
        assertEquals(BigDecimal("27.5"), small.percent)
        assertEquals(129_516_129L, small.yearlyMinor)
        assertEquals(listOf(SmallGroup("Public transport", 7_000_000, 20), SmallGroup("Bar, cafe", 4_000_000, 10)), small.groups)
    }

    @Test
    fun `AC-STA-026-02 only what was recorded by hand and is not above the limit`() {
        val none = listOf(
            expense(500_001),
            expense(400_000, origin = TransactionOrigin.PLANNED_PAYMENT),
            expense(300_000, "Loans, interest", origin = TransactionOrigin.INSTALLMENT),
            expense(200_000, null, origin = TransactionOrigin.DEBT),
            expense(400_000, type = TransactionType.TRANSFER),
            expense(400_000, type = TransactionType.INCOME),
            expense(400_000, deleted = true),
            expense(400_000, excluded = true),
            expense(400_000, date = "2026-02-28"),
        )
        assertEquals(0, SmallExpenses.of(none, march, 500_000, today).count)
        // Up to the limit counts, also from another currency, and so does one without category.
        val small = SmallExpenses.of(none + expense(500_000, null) + expense(125, rate = "4000"), march, 500_000, today)
        assertEquals(listOf(SmallGroup(null, 500_000, 1), SmallGroup("Bar, cafe", 500_000, 1)), small.groups)
        // Everything spent does count the planned payment, the interest and the large one.
        assertEquals(500_001L + 400_000 + 300_000 + 1_000_000, small.spentMinor)
    }

    @Test
    fun `AC-STA-026-03 the suggested limit is what half of the latest expenses do not exceed, rounded up`() {
        fun suggested(vararg amounts: Long) = SmallExpenses.suggestedLimit(amounts.map { expense(it) }, today)
        assertEquals(500_000L, suggested(250_000, 350_000, 350_000, 4_500_000, 12_000_000))
        assertEquals(500_000L, suggested(300_000, 1_270_000))
        assertEquals(listOf<Long?>(2_000_000, 5_000_000, 1_000_000), listOf(suggested(1_270_000), suggested(5_000_000), suggested(510_000)))
        assertEquals(Money.MAX_AMOUNT_MINOR, suggested(Money.MAX_AMOUNT_MINOR))
        assertNull(suggested())
    }

    @Test
    fun `AC-STA-026-03 only the last 90 days suggest it, unless nothing was recorded in them`() {
        val old = expense(9_000_000, date = "2025-12-31")
        val recent = expense(90_000, date = "2026-01-01")
        assertEquals(100_000L, SmallExpenses.suggestedLimit(listOf(old, old, recent), today))
        assertEquals(10_000_000L, SmallExpenses.suggestedLimit(listOf(old), today))
    }

    @Test
    fun `AC-STA-026-05 the year waits for seven days and counts from the first thing recorded`() {
        val coffee = expense(700_000, date = "2026-03-01")
        assertNull(SmallExpenses.of(listOf(coffee), march, 1_000_000, d("2026-03-06")).yearlyMinor)
        assertEquals(36_500_000L, SmallExpenses.of(listOf(coffee), march, 1_000_000, d("2026-03-07")).yearlyMinor)
        // Someone who started on March 22 has ten days, not thirty-one.
        val started = expense(700_000, date = "2026-03-22")
        assertEquals(25_550_000L, SmallExpenses.of(listOf(started), march, 1_000_000, today).yearlyMinor)
    }

    @Test
    fun `AC-STA-026-06 without small expenses there is nothing to add up`() {
        val nothing = SmallExpenses.of(emptyList(), march, 500_000, today)
        assertEquals(listOf(0L, 0L, 0L), listOf(nothing.totalMinor, nothing.spentMinor, nothing.wantMinor))
        assertNull(nothing.percent)
        assertNull(nothing.yearlyMinor)
        assertNull(SmallExpenses.of(listOf(expense(900_000)), march, 500_000, today).yearlyMinor)
        assertEquals(emptyList(), nothing.groups)
    }

    @Test
    fun `BR-STA-017 the limit is an amount like any other`() {
        assertEquals(1L, assertIs<RuleResult.Ok<Long>>(SmallExpenses.checkLimit(1)).value)
        assertEquals(Money.MAX_AMOUNT_MINOR, assertIs<RuleResult.Ok<Long>>(SmallExpenses.checkLimit(Money.MAX_AMOUNT_MINOR)).value)
        listOf(0, -1, Money.MAX_AMOUNT_MINOR + 1).forEach { assertEquals("BR-STA-017", assertIs<RuleResult.Rejected>(SmallExpenses.checkLimit(it)).violation.ruleId) }
    }
}
