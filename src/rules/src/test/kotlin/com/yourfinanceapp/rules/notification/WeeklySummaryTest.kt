package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.statistics.StatTransaction
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** BR-NOT-012: what the summary of Monday 2026-03-09 says of the week from 2026-03-02 to 2026-03-08. */
class WeeklySummaryTest {
    private val monday = LocalDate.of(2026, 3, 9)
    private var ids = 0

    private fun move(date: String, amount: Long, category: String? = "groceries", type: TransactionType = TransactionType.EXPENSE, rate: String = "1", excluded: Boolean = false) =
        StatTransaction("t${++ids}", type, TransactionOrigin.MANUAL, deleted = false, accountExcluded = excluded, date = LocalDate.parse(date), amountMinor = amount, rateToLocal = BigDecimal(rate), categoryId = category)

    private fun summary(vararg moves: StatTransaction) = WeeklySummary.of(moves.toList(), monday)

    @Test
    fun `AC-NOT-011-01 the expenses of the week, how they compare and the category with the most`() {
        val week = summary(
            move("2026-03-02", 20_000_000), move("2026-03-08", 5_000_000, "transport"),
            // The week before, its first and its last day.
            move("2026-02-23", 30_000_000), move("2026-03-01", 1_250_000, "transport"),
            // Neither the day of the summary nor what is older counts, nor an account left out of the statistics.
            move("2026-03-09", 70_000_000), move("2026-02-22", 70_000_000), move("2026-03-05", 90_000_000, "travel", excluded = true),
        )
        assertEquals(WeekSummary(25_000_000, -20, "groceries"), week)
        assertEquals(LocalDate.of(2026, 3, 9) to LocalDate.of(2026, 3, 15), WeeklySummary.weekOf(monday).let { it.start to it.end })
        // Only Mondays have one.
        assertEquals(listOf(monday), (-3L..3L).map(monday::plusDays).filter(WeeklySummary::comesOn))
    }

    @Test
    fun `AC-NOT-011-02 a week with only an income says that nothing was spent, and one without either has no summary`() {
        assertEquals(WeekSummary(0, null, null), summary(move("2026-03-04", 80_000_000, "salary", TransactionType.INCOME), move("2026-02-25", 1_000_000)))
        assertEquals(WeekSummary(1_000_000, null, "groceries"), summary(move("2026-03-04", 1_000_000)))
        assertNull(summary())
        assertNull(summary(move("2026-02-25", 1_000_000), move("2026-03-09", 1_000_000)))
        // A transfer is neither an income nor an expense.
        assertNull(summary(move("2026-03-04", 1_000_000, null, TransactionType.TRANSFER)))
    }

    @Test
    fun `BR-NOT-012 the comparison is a whole percentage, left out above 999, and the figures are in the local currency`() {
        fun change(now: Long, before: Long) = summary(move("2026-03-04", now), move("2026-02-25", before))!!.change
        assertEquals(listOf(0, 35, -50, -99), listOf(change(1_004, 1_000), change(1_350, 1_000), change(500, 1_000), change(10, 1_000)))
        // Half a percent goes away from zero.
        assertEquals(listOf(1, -1), listOf(change(1_005, 1_000), change(995, 1_000)))
        assertEquals(listOf(999, null), listOf(change(10_990, 1_000), change(11_000, 1_000)))
        assertEquals(WeekSummary(40_000_000, 100, "hosting"), summary(move("2026-03-04", 10_000, "hosting", rate = "4000"), move("2026-02-25", 20_000_000)))
        // Expenses without a category do not hide the one with the most.
        assertEquals("groceries", summary(move("2026-03-04", 900, null), move("2026-03-05", 100))!!.topCategoryId)
    }
}
