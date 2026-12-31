package com.yourfinanceapp.rules.time

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** A closed range of local dates in the device time zone (BR-XCT-013). */
data class Period(val start: LocalDate, val end: LocalDate) {
    init {
        require(!end.isBefore(start)) { "end before start" }
    }

    /** How many days it has, both ends included. */
    val days: Long get() = ChronoUnit.DAYS.between(start, end) + 1

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)

    /** What has gone by of it on [day]: up to that day, or all of it when the day is not in it. */
    fun until(day: LocalDate): Period = if (day in this) Period(start, day) else this
}

/** Kinds of calendar period that move with previous/next (BR-TRX-020). */
enum class CalendarUnit { DAY, WEEK, MONTH, YEAR }

/**
 * Calendar periods (BR-TRX-020, BR-SET-004): weeks start on Monday; months start on the user's month
 * start day, or on the last day of a month that lacks it; years start on January 1.
 */
class PeriodCalculator(private val monthStartDay: Int = 1) {
    init {
        require(monthStartDay in 1..31) { "BR-SET-004: month start day is 1–31" }
    }

    fun current(unit: CalendarUnit, today: LocalDate): Period = when (unit) {
        CalendarUnit.DAY -> Period(today, today)
        CalendarUnit.WEEK -> {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            Period(monday, monday.plusDays(6))
        }
        CalendarUnit.MONTH -> monthContaining(today)
        CalendarUnit.YEAR -> Period(LocalDate.of(today.year, 1, 1), LocalDate.of(today.year, 12, 31))
    }

    fun next(unit: CalendarUnit, period: Period): Period = current(unit, period.end.plusDays(1))

    fun previous(unit: CalendarUnit, period: Period): Period = current(unit, period.start.minusDays(1))

    /** Rolling periods ending today: 7 days, 30 days, 12 weeks, 6 months, 1 year, 5 years (BR-HOM-002). */
    fun lastDays(days: Long, today: LocalDate): Period = Period(today.minusDays(days - 1), today)

    fun lastWeeks(weeks: Long, today: LocalDate): Period = Period(today.minusWeeks(weeks).plusDays(1), today)

    fun lastMonths(months: Long, today: LocalDate): Period = Period(today.minusMonths(months).plusDays(1), today)

    fun lastYears(years: Long, today: LocalDate): Period = Period(today.minusYears(years).plusDays(1), today)

    /** First day of the month period that starts in [month]. */
    fun monthStart(month: YearMonth): LocalDate =
        month.atDay(minOf(monthStartDay, month.lengthOfMonth()))

    private fun monthContaining(date: LocalDate): Period {
        val thisMonthStart = monthStart(YearMonth.from(date))
        val start = if (date.isBefore(thisMonthStart)) monthStart(YearMonth.from(date).minusMonths(1)) else thisMonthStart
        val nextStart = monthStart(YearMonth.from(start).plusMonths(1))
        return Period(start, nextStart.minusDays(1))
    }
}
