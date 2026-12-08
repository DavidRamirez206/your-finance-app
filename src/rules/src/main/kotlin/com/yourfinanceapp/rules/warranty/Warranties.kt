package com.yourfinanceapp.rules.warranty

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionType
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the warranties list needs to order its rows (FR-WAR-002). */
data class WarrantyListItem(val id: String, val expiryDate: LocalDate)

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

    /**
     * BR-WAR-003: one reminder from 30 days before the expiry date, which is at once for a warranty
     * set with fewer than 30 days left. Changing the months sets [reminderSent] back to false.
     */
    fun reminderDue(expiryDate: LocalDate, today: LocalDate, reminderSent: Boolean): Boolean =
        !reminderSent && isActive(expiryDate, today) && !today.isBefore(expiryDate.minusDays(REMINDER_DAYS))
}
