package com.yourfinanceapp.rules.streak

import java.time.LocalDate
import java.time.ZoneId

/** A streak as it is read (BR-STK-003): the run that ends today or yesterday, and the longest ever. */
data class Streak(val current: Int, val best: Int)

/** Streaks, computed when read from the days that counted (BR-STK-001 to BR-STK-003, DEC-158). */
object Streaks {
    /** BR-STK-002: the chat streak's days are those of Bogotá. */
    val CHAT_ZONE: ZoneId = ZoneId.of("America/Bogota")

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

    /** BR-STK-002: a chat day counts when both wrote that day, both of them since the friendship began. */
    fun chatDays(mine: Collection<LocalDate>, theirs: Collection<LocalDate>, friendsSince: LocalDate): Set<LocalDate> =
        mine.filter { !it.isBefore(friendsSince) }.toSet().intersect(theirs.toSet())
}
