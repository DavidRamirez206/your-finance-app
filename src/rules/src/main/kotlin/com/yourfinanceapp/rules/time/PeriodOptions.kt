package com.yourfinanceapp.rules.time

import java.time.LocalDate

/**
 * Periods a card can show (BR-HOM-002, BR-STA-004), with the codes stored with each card. Calendar
 * periods have a [calendarUnit]; rolling periods end today; outlook periods start today.
 */
enum class PeriodOption(val code: String, val calendarUnit: CalendarUnit? = null, val isOutlook: Boolean = false) {
    TODAY("today", CalendarUnit.DAY),
    THIS_WEEK("this_week", CalendarUnit.WEEK),
    THIS_MONTH("this_month", CalendarUnit.MONTH),
    LAST_MONTH("last_month", CalendarUnit.MONTH),
    THIS_YEAR("this_year", CalendarUnit.YEAR),
    LAST_7_DAYS("last_7_days"),
    LAST_30_DAYS("last_30_days"),
    LAST_12_WEEKS("last_12_weeks"),
    LAST_6_MONTHS("last_6_months"),
    LAST_1_YEAR("last_1_year"),
    LAST_5_YEARS("last_5_years"),
    NEXT_7_DAYS("next_7_days", isOutlook = true),
    NEXT_30_DAYS("next_30_days", isOutlook = true),
    REST_OF_MONTH("rest_of_month", isOutlook = true),
    NEXT_MONTH("next_month", isOutlook = true);

    /** The dates this option covers on [today]. */
    fun resolve(today: LocalDate, calculator: PeriodCalculator): Period = when (this) {
        TODAY, THIS_WEEK, THIS_MONTH, THIS_YEAR -> calculator.current(calendarUnit!!, today)
        LAST_MONTH -> calculator.previous(CalendarUnit.MONTH, calculator.current(CalendarUnit.MONTH, today))
        LAST_7_DAYS -> calculator.lastDays(7, today)
        LAST_30_DAYS -> calculator.lastDays(30, today)
        LAST_12_WEEKS -> calculator.lastWeeks(12, today)
        LAST_6_MONTHS -> calculator.lastMonths(6, today)
        LAST_1_YEAR -> calculator.lastYears(1, today)
        LAST_5_YEARS -> calculator.lastYears(5, today)
        NEXT_7_DAYS -> Period(today, today.plusDays(6))
        NEXT_30_DAYS -> Period(today, today.plusDays(29))
        REST_OF_MONTH -> Period(today, calculator.current(CalendarUnit.MONTH, today).end)
        NEXT_MONTH -> calculator.next(CalendarUnit.MONTH, calculator.current(CalendarUnit.MONTH, today))
    }

    companion object {
        /** Options of cards about the past and present (BR-HOM-002). */
        val history: List<PeriodOption> = entries.filter { !it.isOutlook }

        /** Options of outlook cards (BR-STA-004). */
        val outlook: List<PeriodOption> = entries.filter { it.isOutlook }

        fun fromCode(code: String): PeriodOption = entries.first { it.code == code }
    }
}
