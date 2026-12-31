package com.yourfinanceapp.rules.streak

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class StreaksTest {
    private fun d(day: Int, month: Int = 3) = LocalDate.of(2026, month, day)

    @Test
    fun `AC-STK-001-01 three days in a row`() {
        assertEquals(Streak(3, 3), Streaks.of(listOf(d(1), d(2), d(3)), d(3)))
    }

    @Test
    fun `AC-STK-001-02 today still open keeps yesterday's run`() {
        assertEquals(Streak(3, 3), Streaks.of(listOf(d(1), d(2), d(3)), d(4)))
    }

    @Test
    fun `AC-STK-001-03 a missing day restarts at zero and keeps the best`() {
        assertEquals(Streak(0, 3), Streaks.of(listOf(d(1), d(2), d(3)), d(5)))
        assertEquals(Streak(1, 3), Streaks.of(listOf(d(1), d(2), d(3), d(5)), d(5)))
        assertEquals(Streak(0, 0), Streaks.of(emptyList(), d(5)))
        // Days counted twice count once; the month boundary is just another day.
        assertEquals(Streak(3, 3), Streaks.of(listOf(d(28, 2), d(1), d(1), d(2)), d(2)))
    }

    @Test
    fun `AC-STK-003-04 the special days are 3, 7, 14, 30, 50, each hundred and each year`() {
        assertEquals(listOf(3, 7, 14, 30, 50, 100, 200, 300, 365, 400, 500, 600, 700, 730, 800), (0..800).filter(Streaks::isSpecial))
        assertEquals(listOf(14, 14, 200, 400), listOf(7, 8, 100, 365).map(Streaks::nextSpecial))
    }

    @Test
    fun `BR-STK-004 the way goes from the last special day to the next one`() {
        assertEquals(listOf(0 to 3, 0 to 3, 3 to 7, 3 to 7, 7 to 14, 50 to 100, 300 to 365), listOf(0, 2, 3, 6, 7, 99, 364).map { Streaks.lastSpecial(it) to Streaks.nextSpecial(it) })
        assertEquals(3, Streaks.nextSpecial(-1))
    }
}
