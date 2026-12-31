package com.yourfinanceapp.rules.notification

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** BR-NOT-005: what comes when nobody could show it at its moment. */
class ReminderWindowTest {
    private val zone = ZoneId.of("America/Bogota")
    private val day = LocalDate.of(2026, 4, 1)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Instant = date.atTime(hour, minute).atZone(zone).toInstant()

    @Test
    fun `BR-NOT-005 what came due since the last time comes, its last moment included and the first one not`() {
        val window = ReminderWindow(at(day, 9), at(day, 11), zone)
        assertFalse(at(day, 9) in window, "it already came the last time")
        assertTrue(at(day, 9, 1) in window)
        assertTrue(at(day, 11) in window)
        assertFalse(at(day, 11, 1) in window, "not yet")
        assertTrue(window.reaches(day, LocalTime.of(10, 0)))
        assertFalse(window.reaches(day.plusDays(1), LocalTime.of(10, 0)))
        assertEquals(listOf(day), window.days)
    }

    @Test
    fun `BR-NOT-005 a day that ended says nothing more, but for its last ten minutes`() {
        val late = ReminderWindow(at(day.minusDays(1), 8), at(day, 0, 5), zone)
        assertEquals(listOf(day.minusDays(1), day), late.days)
        assertFalse(at(day.minusDays(1), 9) in late)
        assertFalse(at(day.minusDays(1), 23, 55) in late, "exactly ten minutes before")
        assertTrue(at(day.minusDays(1), 23, 56) in late)
        assertEquals(day.minusDays(1), late.dayOf(at(day.minusDays(1), 23, 56)))
        // At eleven past midnight nothing of yesterday is left.
        assertEquals(listOf(day), ReminderWindow(at(day.minusDays(1), 8), at(day, 0, 11), zone).days)
    }

    @Test
    fun `BR-NOT-005 what is still true later comes on whichever day`() {
        val threeDaysOff = ReminderWindow(at(day.minusDays(3), 8), at(day, 8), zone)
        assertTrue(threeDaysOff.passed(at(day.minusDays(2), 9)))
        assertFalse(at(day.minusDays(2), 9) in threeDaysOff)
        assertFalse(threeDaysOff.passed(at(day.minusDays(3), 8)))
        assertFalse(threeDaysOff.passed(at(day, 9)))
    }

    @Test
    fun `BR-NOT-005 without a last time it is all of today until now`() {
        val window = ReminderWindow(null, at(day, 9, 3), zone)
        assertEquals(listOf(day), window.days)
        assertTrue(at(day, 0) in window)
        assertTrue(at(day, 9) in window)
        assertFalse(at(day, 9, 4) in window)
        assertFalse(at(day.minusDays(1), 12) in window)
    }
}
