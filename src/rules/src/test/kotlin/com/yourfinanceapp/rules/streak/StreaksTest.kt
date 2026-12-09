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
    fun `AC-STK-002-01 both wrote since the friendship began`() {
        val days = Streaks.chatDays(listOf(d(1), d(2), d(3)), listOf(d(1), d(2)), friendsSince = d(1))
        assertEquals(Streak(2, 2), Streaks.of(days, d(2)))
        // AC-STK-002-02: one did not write.
        assertEquals(Streak(0, 2), Streaks.of(days, d(4)))
        // AC-STK-002-07: days before a new friendship do not count.
        assertEquals(setOf(d(3)), Streaks.chatDays(listOf(d(1), d(3)), listOf(d(1), d(3)), friendsSince = d(3)))
        assertEquals("America/Bogota", Streaks.CHAT_ZONE.id)
    }
}
