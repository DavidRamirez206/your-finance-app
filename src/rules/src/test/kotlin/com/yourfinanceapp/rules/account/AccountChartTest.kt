package com.yourfinanceapp.rules.account

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AccountChartTest {
    private fun day(text: String) = LocalDate.parse(text)

    @Test
    fun `AC-ACC-008-01 thirty-one daily points with four labels`() {
        val chart = AccountChart.of(day("2026-03-31"), day("2026-01-01"), 0, emptyList())
        assertEquals(31, chart.points.size)
        assertEquals(day("2026-03-01"), chart.points.first().date)
        assertEquals(day("2026-03-31"), chart.points.last().date)
        assertEquals(listOf("2026-03-01", "2026-03-11", "2026-03-21", "2026-03-31").map(::day), chart.labels)
    }

    @Test
    fun `AC-ACC-008-02 the end-of-day balance counts every movement of that day`() {
        // 100,000.00 at the start of 10 March; −30,000.00 at 09:00 and +10,000.00 at 18:00; nothing since.
        val chart = AccountChart.of(day("2026-03-31"), day("2026-01-01"), 8_000_000, listOf(DayMovement(day("2026-03-10"), -3_000_000), DayMovement(day("2026-03-10"), 1_000_000)))
        val byDay = chart.points.associate { it.date to it.balanceMinor }
        assertEquals(10_000_000, byDay[day("2026-03-09")])
        assertEquals(8_000_000, byDay[day("2026-03-10")])
        assertEquals(8_000_000, byDay[day("2026-03-31")])
    }

    @Test
    fun `BR-ACC-017 days before the account existed have no balance`() {
        val chart = AccountChart.of(day("2026-03-31"), day("2026-03-20"), 5_000, emptyList())
        assertNull(chart.points.first { it.date == day("2026-03-19") }.balanceMinor)
        assertEquals(5_000, chart.points.first { it.date == day("2026-03-20") }.balanceMinor)
        assertEquals(31, AccountChart.of(day("2026-03-31"), null, 1, emptyList()).points.count { it.balanceMinor == 1L })
    }
}
