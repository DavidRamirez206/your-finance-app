package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.time.CalendarUnit
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import com.yourfinanceapp.rules.time.PeriodOption
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Size of the sub-periods of a trend (BR-STA-004). */
enum class Granularity(val unit: CalendarUnit) {
    DAY(CalendarUnit.DAY),
    WEEK(CalendarUnit.WEEK),
    MONTH(CalendarUnit.MONTH),
    YEAR(CalendarUnit.YEAR),
}

/**
 * BR-STA-004: days for periods up to one month, weeks up to 12 weeks, months up to 1 year and years
 * beyond. Sub-periods follow the calendar (weeks from Monday, months from the month start day) and are
 * cut at the period's limits, so the first and the last can be partial.
 */
object SubPeriods {
    fun granularity(period: Period): Granularity {
        val days = ChronoUnit.DAYS.between(period.start, period.end) + 1
        return when {
            days <= 31 -> Granularity.DAY
            days <= 84 -> Granularity.WEEK
            days <= 366 -> Granularity.MONTH
            else -> Granularity.YEAR
        }
    }

    fun split(period: Period, calculator: PeriodCalculator, granularity: Granularity = granularity(period)): List<Period> {
        val parts = mutableListOf<Period>()
        var cursor = period.start
        while (!cursor.isAfter(period.end)) {
            val unitEnd = calculator.current(granularity.unit, cursor).end
            val end = if (unitEnd.isAfter(period.end)) period.end else unitEnd
            parts += Period(cursor, end)
            cursor = end.plusDays(1)
        }
        return parts
    }
}

/** What the period comparison shows (FR-STA-012). */
enum class ComparisonView { CASH_FLOW, EXPENSES, INCOME }

data class ComparisonPeriods(val current: Period, val previous: Period, val sameLastYear: Period)

/** BR-STA-011: the three periods of a comparison and their cumulative daily values. */
object Comparison {
    /**
     * The previous period is the calendar period before a calendar period (February for March), or
     * the same number of days immediately before a rolling one; the same period last year is shifted
     * by one year.
     */
    fun periods(option: PeriodOption, today: LocalDate, calculator: PeriodCalculator): ComparisonPeriods {
        val current = option.resolve(today, calculator)
        val unit = option.calendarUnit
        val previous = if (unit != null) {
            calculator.previous(unit, current)
        } else {
            val days = ChronoUnit.DAYS.between(current.start, current.end) + 1
            Period(current.start.minusDays(days), current.start.minusDays(1))
        }
        return ComparisonPeriods(current, previous, Period(current.start.minusYears(1), current.end.minusYears(1)))
    }

    /**
     * What one figure of the current period is compared with: while it has not ended on [today], as many days of the
     * previous one as have gone by of it; then, the whole previous one.
     */
    fun previousSoFar(periods: ComparisonPeriods, today: LocalDate): Period {
        val gone = periods.current.until(today)
        return if (gone == periods.current) periods.previous else periods.previous.until(periods.previous.start.plusDays(gone.days - 1))
    }

    /** One value per day of [period]: the total of the view from the period's first day to that day. */
    fun cumulative(transactions: Collection<StatTransaction>, period: Period, view: ComparisonView): List<Long> {
        val line = mutableListOf<Long>()
        var day = period.start
        while (!day.isAfter(period.end)) {
            val flow = Flows.cashFlow(transactions, Period(period.start, day))
            line += when (view) {
                ComparisonView.CASH_FLOW -> flow.netMinor
                ComparisonView.EXPENSES -> flow.expensesMinor
                ComparisonView.INCOME -> flow.incomeMinor
            }
            day = day.plusDays(1)
        }
        return line
    }
}
