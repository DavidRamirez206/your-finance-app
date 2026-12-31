package com.yourfinanceapp.rules.notification

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * BR-NOT-005: what came due after [since] and until [now], in [zone], for whoever looks after a while: the server that was
 * down, the phone that was off. Without [since], everything of today until [now].
 */
class ReminderWindow(private val since: Instant?, val now: Instant, val zone: ZoneId) {
    private val justBefore = now.minus(LAST_MINUTES)

    /**
     * The local days whose notifications still come: today and, right after midnight, yesterday for its last minutes. What a
     * day that ended had to say about "today" is no longer true, so it does not come later.
     */
    val days: List<LocalDate> = listOfNotNull(justBefore.takeIf { since != null }, now).map(::dayOf).distinct()

    /** Whether what was due at [moment] comes now. */
    operator fun contains(moment: Instant): Boolean = passed(moment) && (dayOf(moment) == dayOf(now) || moment.isAfter(justBefore))

    /** Whether [moment] came in this time, on whichever day: for what is still true later, as a debt that is overdue. */
    fun passed(moment: Instant): Boolean = !moment.isAfter(now) && (since == null || moment.isAfter(since))

    fun dayOf(moment: Instant): LocalDate = moment.atZone(zone).toLocalDate()

    /** Whether what comes at [time] of [day] comes now. */
    fun reaches(day: LocalDate, time: LocalTime): Boolean = ReminderTimes.momentOf(day, time, zone) in this

    companion object {
        /** How long after midnight the end of the day before still comes. */
        val LAST_MINUTES: Duration = Duration.ofMinutes(10)
    }
}
