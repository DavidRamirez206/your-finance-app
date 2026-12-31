package com.yourfinanceapp.rules.warranty

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.notification.ReminderTimes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the warranties list needs to order its rows (FR-WAR-002). */
data class WarrantyListItem(val id: String, val expiryDate: LocalDate)

/** A reminder of a warranty: when it comes and how many days before the expiry date it is of. */
data class WarrantyReminder(val moment: Instant, val daysBefore: Int)

/** Warranties of expenses (BR-WAR-001 to BR-WAR-003). */
object Warranties {
    const val MAX_MONTHS = 120

    /** BR-WAR-003: days before the expiry date on which the reminder is sent. */
    const val REMINDER_DAYS = 30L

    /** BR-WAR-001: only expenses carry a warranty. */
    fun offeredFor(type: TransactionType): Boolean = type == TransactionType.EXPENSE

    /** BR-WAR-001: none (null) or 1 to 120 months, on expenses only. */
    fun checkMonths(months: Int?, type: TransactionType): RuleResult<Int?> = when {
        months == null -> RuleResult.ok(null)
        !offeredFor(type) -> RuleResult.rejected("BR-WAR-001", "only expenses have a warranty")
        months !in 1..MAX_MONTHS -> RuleResult.rejected("BR-WAR-001", "warranty is 1 to $MAX_MONTHS months")
        else -> RuleResult.ok(months)
    }

    /** BR-WAR-002: the same day of the month, or the month's last day when it does not exist. */
    fun expiryDate(expenseDate: LocalDate, months: Int): LocalDate = expenseDate.plusMonths(months.toLong())

    /** BR-WAR-002: active while today ≤ expiry date. */
    fun isActive(expiryDate: LocalDate, today: LocalDate): Boolean = !today.isAfter(expiryDate)

    fun daysLeft(expiryDate: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(today, expiryDate)

    /** FR-WAR-002: active warranties first, soonest to expire first; then the expired ones. */
    fun listOrder(items: List<WarrantyListItem>, today: LocalDate): List<WarrantyListItem> =
        items.sortedWith(compareBy<WarrantyListItem> { !isActive(it.expiryDate, today) }.thenBy { it.expiryDate })

    /** DEC-204: at most three reminders. */
    const val MAX_REMINDERS = 3

    /** DEC-204: each reminder is 1 to 365 days before the expiry date. */
    const val MAX_REMINDER_DAYS = 365

    /** DEC-204: what the user has not chosen: one reminder 30 days before. */
    val DEFAULT_REMINDER_DAYS = listOf(REMINDER_DAYS.toInt())

    /**
     * DEC-204: one to three reminders, each 1 to 365 days before the expiry date, each equal to or fewer
     * days than the one before; an equal one is the same reminder, so it is kept once.
     */
    fun checkReminderDays(days: List<Int>): RuleResult<List<Int>> = when {
        days.isEmpty() || days.size > MAX_REMINDERS -> RuleResult.rejected("BR-WAR-003", "one to $MAX_REMINDERS reminders")
        days.any { it !in 1..MAX_REMINDER_DAYS } -> RuleResult.rejected("BR-WAR-003", "a reminder is 1 to $MAX_REMINDER_DAYS days before")
        days.zipWithNext().any { (before, after) -> after > before } -> RuleResult.rejected("BR-WAR-003", "each reminder is equal to or fewer days than the one before")
        else -> RuleResult.ok(days.distinct())
    }

    /**
     * DEC-204: the reminder to send today, as its days before expiry, or null. [remindedDays] is the last one
     * sent for this warranty (null: none). Reminders whose day passed together are sent as one, the nearest.
     */
    fun reminderToSend(expiryDate: LocalDate, today: LocalDate, days: List<Int>, remindedDays: Int?): Int? {
        if (!isActive(expiryDate, today)) return null
        val left = daysLeft(expiryDate, today)
        return days.filter { left <= it && (remindedDays == null || it < remindedDays) }.minOrNull()
    }

    /**
     * BR-WAR-003: when each of the reminders of [days] comes, earliest first: at [time] of its day in [zone] or, when that
     * had passed before the warranty was set ([setAt]), at the next [time]. Those that come together are one, the nearest;
     * none comes once the warranty expired. It is what [reminderToSend] gives going day by day.
     */
    fun reminders(expiryDate: LocalDate, days: List<Int>, setAt: Instant, time: LocalTime, zone: ZoneId): List<WarrantyReminder> =
        days.map { before ->
            val chosen = expiryDate.minusDays(before.toLong())
            val day = if (ReminderTimes.momentOf(chosen, time, zone) < setAt) ReminderTimes.nextDay(setAt, time, zone) else chosen
            day to before
        }.filter { (day, _) -> isActive(expiryDate, day) }
            .groupBy({ it.first }, { it.second })
            .map { (day, together) -> WarrantyReminder(ReminderTimes.momentOf(day, time, zone), together.min()) }
            .sortedBy { it.moment }

    /**
     * BR-WAR-003: one reminder from 30 days before the expiry date, which is at once for a warranty
     * set with fewer than 30 days left. Changing the months sets [reminderSent] back to false.
     */
    fun reminderDue(expiryDate: LocalDate, today: LocalDate, reminderSent: Boolean): Boolean =
        !reminderSent && isActive(expiryDate, today) && !today.isBefore(expiryDate.minusDays(REMINDER_DAYS))
}
