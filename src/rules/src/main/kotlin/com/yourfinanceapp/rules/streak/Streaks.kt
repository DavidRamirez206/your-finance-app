package com.yourfinanceapp.rules.streak

import java.time.LocalDate

/** A streak as it is read (BR-STK-003): the run that ends today or yesterday, and the longest ever. */
data class Streak(val current: Int, val best: Int)

/** Streaks, computed when read from the days that counted (BR-STK-001, BR-STK-003, DEC-158), and their special days (BR-STK-004). */
object Streaks {
    private val FIRST_SPECIAL = setOf(3, 7, 14, 30, 50)

    /** BR-STK-004: 3, 7, 14, 30 and 50 days, each hundred and each year of 365. */
    fun isSpecial(count: Int): Boolean = count in FIRST_SPECIAL || count > 0 && (count % 100 == 0 || count % 365 == 0)

    /** BR-STK-004: the last special day that a streak of [count] days reached; 0 before the first one. */
    fun lastSpecial(count: Int): Int = (count downTo 1).firstOrNull(::isSpecial) ?: 0

    /** BR-STK-004: the first special day after [count]. */
    fun nextSpecial(count: Int): Int = generateSequence(maxOf(count, 0) + 1) { it + 1 }.first(::isSpecial)

    /**
     * The current streak is the run of consecutive days that ends today, or yesterday while today has not
     * counted yet; a missing day restarts it at 0. The best is the longest run ever.
     */
    fun of(days: Collection<LocalDate>, today: LocalDate): Streak {
        val sorted = days.toSortedSet()
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (day in sorted) {
            run = if (previous != null && day == previous.plusDays(1)) run + 1 else 1
            best = maxOf(best, run)
            previous = day
        }
        val end = when {
            today in sorted -> today
            today.minusDays(1) in sorted -> today.minusDays(1)
            else -> return Streak(0, best)
        }
        var current = 0
        var day = end
        while (day in sorted) {
            current++
            day = day.minusDays(1)
        }
        return Streak(current, best)
    }
}
