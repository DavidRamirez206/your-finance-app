package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.notification.PlannedReminders
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * BR-DBT-023: when a debt is reminded before its due date or, a bank loan, before the one of each of its installments; the
 * options are those of a planned payment (BR-PLN-006).
 */
object DebtReminders {
    const val RULE = "BR-DBT-023"

    /** While the user has not chosen: one day before, so the debts recorded before they could choose are reminded too. */
    val DEFAULT: List<ReminderOffset> = listOf(ReminderOffset.ONE_DAY)

    /** None, or one to three different ones, sorted from the earliest to the latest. */
    fun check(codes: List<String>): RuleResult<List<ReminderOffset>> = PlannedReminders.check(codes, RULE)

    /** Which debts have reminders: the active ones with a due date. */
    fun checkOffered(status: DebtStatus, dueDate: LocalDate?): RuleResult<LocalDate> = when {
        status != DebtStatus.ACTIVE -> RuleResult.rejected(RULE, "closed")
        dueDate == null -> RuleResult.rejected(RULE, "no_due_date")
        else -> RuleResult.ok(dueDate)
    }

    /** The reminders as they are stored: null while the user has not chosen, empty for none. */
    fun stored(reminders: String?): List<ReminderOffset> = if (reminders == null) DEFAULT else PlannedReminders.stored(reminders, ReminderOffset.NONE.code)

    /**
     * FR-DBT-022: when what an active debt has due on [dueDate] is reminded: at [time] of the day of each of its reminders, in
     * [zone], earliest first. Those that had passed when it was recorded, or when its date, its reminders or their time were
     * last set ([setAt]), do not come. With [dayAfter] it is asked about that day too, as a planned payment (DEC-318): an
     * installment of a bank loan, but for the one the loan is due with, whose day after tells that the loan is overdue (FR-DBT-008).
     */
    fun moments(offsets: Collection<ReminderOffset>, dueDate: LocalDate, time: LocalTime, zone: ZoneId, setAt: Instant, dayAfter: Boolean = false): List<Instant> =
        if (dayAfter) PlannedReminders.all(offsets, dueDate, OccurrenceState.PENDING, time, zone, setAt, shared = false)
        else PlannedReminders.moments(offsets, dueDate, OccurrenceState.PENDING, time, zone, setAt)
}
