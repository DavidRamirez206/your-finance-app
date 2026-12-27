package com.yourfinanceapp.rules.recurrence

import com.yourfinanceapp.rules.RuleResult
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** How often a recurring planned payment repeats (BR-PLN-004). */
sealed interface Repeat {
    val every: Int

    data class Daily(override val every: Int) : Repeat

    /** Every N weeks on the given weekdays (at least one). Weeks start on Monday (BR-TRX-020). */
    data class Weekly(override val every: Int, val weekdays: Set<DayOfWeek>) : Repeat

    /** Every N months on day D (1–31); in a month without day D, on its last day (DEC-257). */
    data class MonthlyByDay(override val every: Int, val day: Int) : Repeat

    /** Every N months on the first to fourth given weekday. */
    data class MonthlyByWeekday(override val every: Int, val ordinal: Int, val weekday: DayOfWeek) : Repeat

    /** Every N years on the payment date's month and day; February 29 falls on the 28th in the years without it (DEC-257). */
    data class Yearly(override val every: Int) : Repeat
}

/** When the recurrence ends (BR-PLN-005). */
sealed interface End {
    data object Never : End
    data class Until(val date: LocalDate) : End
    data class AfterCount(val count: Int) : End
}

data class Recurrence(val repeat: Repeat, val end: End)

object Recurrences {
    const val MAX_EVERY = 99
    const val MAX_COUNT = 99

    /**
     * Validates a recurrence created or edited on [today] (BR-PLN-004, BR-PLN-005).
     * The result says whether the user must be told that in some months the last day stands for the chosen one (D > 28).
     */
    fun check(recurrence: Recurrence, today: LocalDate): RuleResult<Boolean> {
        val repeat = recurrence.repeat
        if (repeat.every !in 1..MAX_EVERY) return RuleResult.rejected("BR-PLN-004", "every must be 1–99")
        when (repeat) {
            is Repeat.Weekly -> if (repeat.weekdays.isEmpty()) return RuleResult.rejected("BR-PLN-004", "choose at least one weekday")
            is Repeat.MonthlyByDay -> if (repeat.day !in 1..31) return RuleResult.rejected("BR-PLN-004", "day must be 1–31")
            is Repeat.MonthlyByWeekday -> if (repeat.ordinal !in 1..4) return RuleResult.rejected("BR-PLN-004", "first to fourth weekday")
            else -> Unit
        }
        when (val end = recurrence.end) {
            is End.Until -> if (!end.date.isAfter(today)) return RuleResult.rejected("BR-PLN-005", "end date must be later than today")
            is End.AfterCount -> if (end.count !in 1..MAX_COUNT) return RuleResult.rejected("BR-PLN-005", "count must be 1–99")
            End.Never -> Unit
        }
        return RuleResult.ok(repeat is Repeat.MonthlyByDay && repeat.day > 28)
    }

    /**
     * Due dates from [firstDate] (the payment date) on, at most [limit] of them, honoring the end
     * condition. The payment date is the first occurrence.
     */
    fun occurrences(recurrence: Recurrence, firstDate: LocalDate, limit: Int = 500): List<LocalDate> =
        dates(recurrence, firstDate).take(limit).toList()

    /** Every due date from [firstDate] on, in order, until the end condition (endless for [End.Never]). */
    fun dates(recurrence: Recurrence, firstDate: LocalDate): Sequence<LocalDate> {
        val all = candidates(recurrence.repeat, firstDate)
        return when (val end = recurrence.end) {
            is End.AfterCount -> all.take(end.count)
            is End.Until -> all.takeWhile { !it.isAfter(end.date) }
            End.Never -> all
        }
    }

    private fun candidates(repeat: Repeat, first: LocalDate): Sequence<LocalDate> = when (repeat) {
        is Repeat.Daily -> generateSequence(first) { it.plusDays(repeat.every.toLong()) }

        is Repeat.Weekly -> {
            val firstMonday = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            generateSequence(0L) { it + repeat.every }
                .flatMap { weeks ->
                    val monday = firstMonday.plusWeeks(weeks)
                    repeat.weekdays.sorted().asSequence().map { monday.plusDays((it.value - 1).toLong()) }
                }
                .filter { !it.isBefore(first) }
        }

        is Repeat.MonthlyByDay -> monthSequence(first, repeat.every)
            .map { it.atDay(minOf(repeat.day, it.lengthOfMonth())) }
            .filter { !it.isBefore(first) }

        is Repeat.MonthlyByWeekday -> monthSequence(first, repeat.every)
            .map { it.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(repeat.ordinal, repeat.weekday)) }
            .filter { !it.isBefore(first) }

        is Repeat.Yearly -> generateSequence(0L) { it + repeat.every }
            .map { YearMonth.from(first).plusYears(it) }
            .map { it.atDay(minOf(first.dayOfMonth, it.lengthOfMonth())) }
    }

    private fun monthSequence(first: LocalDate, every: Int): Sequence<YearMonth> =
        generateSequence(YearMonth.from(first)) { it.plusMonths(every.toLong()) }

    /** Days between two due dates, used by reminders (BR-PLN-006). */
    fun daysBetween(from: LocalDate, to: LocalDate): Long = ChronoUnit.DAYS.between(from, to)
}
