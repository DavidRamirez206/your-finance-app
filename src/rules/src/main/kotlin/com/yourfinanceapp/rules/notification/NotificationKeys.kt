package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.warranty.Warranties
import java.time.LocalDate
import java.util.UUID

/**
 * BR-NOT-010, ADR-0044: a notification about one fact is one, whoever raises it. The server and each phone of the user
 * write it with the same key, and the same key gives the same id: the inbox keeps one entry and a phone shows it once.
 */
object NotificationKeys {
    /** The id of the notification with [key] in the inbox of [userId]. */
    fun idOf(userId: String, key: String): String = UUID.nameUUIDFromBytes("notification:$userId:$key".toByteArray()).toString()

    /** FR-PLN-006: the reminder on [day] of a pending occurrence. */
    fun planned(day: LocalDate, occurrenceId: String): String = "${NotificationType.PLANNED_PAYMENTS.code}:$day:$occurrenceId"

    /** FR-PLN-010: the reminder on [day] of the user's share of an occurrence. */
    fun share(day: LocalDate, occurrenceId: String): String = "${NotificationType.PLANNED_PAYMENTS.code}:share:$day:$occurrenceId"

    /** FR-DBT-022: the reminder on [day] of a debt or, by the id of its occurrence, of an installment of a bank loan. */
    fun debt(day: LocalDate, id: String): String = "${NotificationType.DEBTS.code}:due:$day:$id"

    /** FR-DBT-008: a debt whose [dueDate] passed. */
    fun overdue(dueDate: LocalDate, debtId: String): String = "${NotificationType.DEBTS.code}:$dueDate:$debtId"

    /** FR-WAR-003: the reminder [daysBefore] the [expiry] of the warranty of a transaction. */
    fun warranty(expiry: LocalDate, transactionId: String, daysBefore: Int): String =
        "${NotificationType.WARRANTIES.code}:$expiry:$transactionId" + if (daysBefore == Warranties.REMINDER_DAYS.toInt()) "" else ":$daysBefore"

    /** FR-NOT-005: the app usage reminder of [day]. */
    fun usage(day: LocalDate): String = "${NotificationType.USAGE_REMINDER.code}:$day"

    /** BR-ACC-006, BR-ACC-007: the alert of an account that the change [commandId] of the user made come true. */
    fun balance(kind: AlertKind, accountId: String, commandId: String): String = "${NotificationType.ACCOUNTS.code}:${kind.code}:$accountId:$commandId"

    /** FR-BUD-006, FR-BUD-007: the alert of a budget that the change [commandId] of the user made come true. */
    fun budget(exceeded: Boolean, budgetId: String, commandId: String): String =
        "${NotificationType.BUDGETS.code}:${if (exceeded) "exceeded" else "tendency"}:$budgetId:$commandId"

    /** FR-GOL-006: the goal that the change [commandId] of the user completed. */
    fun goal(goalId: String, commandId: String): String = "${NotificationType.GOALS.code}:$goalId:$commandId"

    /** BR-GOL-010: the goal that got to half of its target with the change [commandId] of the user. */
    fun goalHalfway(goalId: String, commandId: String): String = "${NotificationType.GOALS.code}:half:$goalId:$commandId"

    /** FR-NOT-011: the summary told on [monday] of the week that ended the day before. */
    fun week(monday: LocalDate): String = "${NotificationType.WEEKLY_SUMMARY.code}:$monday"
}
