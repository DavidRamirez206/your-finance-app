package com.yourfinanceapp.rules.recurrence

import com.yourfinanceapp.rules.RuleResult
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RecurrenceRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val today = d("2026-03-01")

    @Test
    fun `AC-PLN-001-04 monthly on day 31`() {
        val recurrence = Recurrence(Repeat.MonthlyByDay(1, 31), End.Never)
        val warn = assertIs<RuleResult.Ok<Boolean>>(Recurrences.check(recurrence, today)).value
        assertEquals(true, warn)
        assertEquals(
            listOf(d("2026-01-31"), d("2026-02-28"), d("2026-03-31"), d("2026-04-30")),
            Recurrences.occurrences(recurrence, d("2026-01-31")).take(4),
        )
    }

    @Test
    fun `AC-PLN-001-11 day 29 is the 28th only in a February without it`() {
        val recurrence = Recurrence(Repeat.MonthlyByDay(1, 29), End.Never)
        assertEquals(listOf(d("2027-01-29"), d("2027-02-28"), d("2027-03-29")), Recurrences.occurrences(recurrence, d("2027-01-29")).take(3))
        assertEquals(listOf(d("2028-01-29"), d("2028-02-29"), d("2028-03-29")), Recurrences.occurrences(recurrence, d("2028-01-29")).take(3))
        // A payment that starts on the last day of a short month counts it.
        assertEquals(listOf(d("2027-02-28"), d("2027-03-31")), Recurrences.occurrences(Recurrence(Repeat.MonthlyByDay(1, 31), End.Never), d("2027-02-28")).take(2))
    }

    @Test
    fun `AC-PLN-001-05 ends after a count`() {
        val recurrence = Recurrence(Repeat.Weekly(2, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)), End.AfterCount(3))
        assertEquals(listOf(d("2026-03-09"), d("2026-03-12"), d("2026-03-23")), Recurrences.occurrences(recurrence, d("2026-03-09")))
    }

    @Test
    fun `AC-PLN-007-01 every 3 days`() {
        val recurrence = Recurrence(Repeat.Daily(3), End.Never)
        assertEquals(listOf(d("2026-03-10"), d("2026-03-13"), d("2026-03-16")), Recurrences.occurrences(recurrence, d("2026-03-10")).take(3))
    }

    @Test
    fun `AC-PLN-007-02 fourth Friday`() {
        val recurrence = Recurrence(Repeat.MonthlyByWeekday(1, 4, DayOfWeek.FRIDAY), End.Never)
        assertEquals(listOf(d("2026-03-27"), d("2026-04-24"), d("2026-05-22")), Recurrences.occurrences(recurrence, d("2026-03-27")).take(3))
    }

    @Test
    fun `AC-PLN-007-03 N bounds`() {
        assertEquals("BR-PLN-004", assertIs<RuleResult.Rejected>(Recurrences.check(Recurrence(Repeat.Daily(100), End.Never), today)).violation.ruleId)
        assertIs<RuleResult.Ok<Boolean>>(Recurrences.check(Recurrence(Repeat.Daily(99), End.Never), today))
    }

    @Test
    fun `AC-PLN-007-04 until a date`() {
        val recurrence = Recurrence(Repeat.MonthlyByDay(1, 5), End.Until(d("2026-06-30")))
        assertEquals(listOf(d("2026-04-05"), d("2026-05-05"), d("2026-06-05")), Recurrences.occurrences(recurrence, d("2026-04-05")))
    }

    @Test
    fun `AC-PLN-007-05 every 2 years`() {
        val recurrence = Recurrence(Repeat.Yearly(2), End.Never)
        assertEquals(listOf(d("2026-07-01"), d("2028-07-01")), Recurrences.occurrences(recurrence, d("2026-07-01")).take(2))
    }

    @Test
    fun `BR-PLN-005 end conditions`() {
        assertIs<RuleResult.Rejected>(Recurrences.check(Recurrence(Repeat.Daily(1), End.Until(today)), today))
        assertIs<RuleResult.Rejected>(Recurrences.check(Recurrence(Repeat.Daily(1), End.AfterCount(100)), today))
        assertIs<RuleResult.Rejected>(Recurrences.check(Recurrence(Repeat.Weekly(1, emptySet()), End.Never), today))
    }
}
