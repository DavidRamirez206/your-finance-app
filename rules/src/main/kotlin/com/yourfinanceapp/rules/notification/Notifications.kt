package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.LocalDate

/** BR-NOT-001: the notification types, in the order they are listed; all on by default. */
enum class NotificationType(val code: String, val enabledByDefault: Boolean = true) {
    USAGE_REMINDER("usage_reminder"),
    ACCOUNTS("accounts"),
    UNSYNCED("unsynced"),
    BUDGETS("budgets"),
    PLANNED_PAYMENTS("planned_payments"),
    DEBTS("debts"),
    GOALS("goals"),
    SHARING("sharing"),
    WARRANTIES("warranties");

    companion object {
        fun fromCode(code: String): NotificationType = entries.first { it.code == code }
    }
}

object Delivery {
    /**
     * BR-NOT-002: a type turned off produces no push and no inbox entry; the setting of the item (an
     * account's alert, a budget's alert, a planned payment's reminder) applies in addition.
     */
    fun shouldDeliver(typeEnabled: Boolean, itemEnabled: Boolean = true): Boolean = typeEnabled && itemEnabled
}

/** BR-NOT-003: one reminder at 20:00 device time on a day without recorded transactions. */
object UsageReminder {
    const val LOCAL_HOUR = 20

    /** Evaluated when [LOCAL_HOUR] arrives. Transactions recorded offline that day count. */
    fun due(transactionsRecordedToday: Int, sentToday: Boolean): Boolean = transactionsRecordedToday == 0 && !sentToday
}

enum class AlertKind(val code: String) {
    MINIMUM("minimum"),
    MAXIMUM("maximum");

    companion object {
        fun fromCode(code: String): AlertKind = entries.first { it.code == code }
    }
}

/** Whether to notify now, and whether the alert is armed afterwards. */
data class AlertOutcome(val notify: Boolean, val armed: Boolean)

/** Balance alerts of an account (BR-ACC-006, BR-ACC-007). */
object BalanceAlerts {
    /** BR-ACC-006: the minimum threshold defaults to 0 and accepts 0 to 999,999,999.99. */
    fun checkMinimumThreshold(thresholdMinor: Long?): RuleResult<Long> =
        Money.checkAmountOrZero(thresholdMinor ?: 0, "BR-ACC-006")

    /** BR-ACC-007: the maximum threshold is required, 0.01 to 999,999,999.99. */
    fun checkMaximumThreshold(thresholdMinor: Long?): RuleResult<Long> = when {
        thresholdMinor == null -> RuleResult.rejected("BR-ACC-007", "threshold required")
        thresholdMinor < 1 || thresholdMinor > Money.MAX_AMOUNT_MINOR ->
            RuleResult.rejected("BR-ACC-007", "threshold must be between 0.01 and 999,999,999.99")
        else -> RuleResult.ok(thresholdMinor)
    }

    /**
     * The value an alert compares with its threshold: the balance, except that the minimum alert of a
     * credit card watches its available credit (credit limit − debt).
     */
    fun watchedMinor(kind: AlertKind, limits: AccountLimits, balanceMinor: Long): Long =
        if (kind == AlertKind.MINIMUM && limits.type == AccountType.CREDIT_CARD) limits.availableMinor(balanceMinor)!! else balanceMinor

    /**
     * The minimum alert's condition is watched ≤ threshold, the maximum's is watched ≥ threshold. An
     * armed alert notifies when its condition becomes true and is armed again when it becomes false.
     */
    fun evaluate(kind: AlertKind, enabled: Boolean, thresholdMinor: Long, watchedMinor: Long, armed: Boolean): AlertOutcome {
        if (!enabled) return AlertOutcome(notify = false, armed = true)
        val condition = when (kind) {
            AlertKind.MINIMUM -> watchedMinor <= thresholdMinor
            AlertKind.MAXIMUM -> watchedMinor >= thresholdMinor
        }
        return AlertOutcome(notify = condition && armed, armed = !condition)
    }
}

/** BR-PLN-006: when a planned payment reminds, relative to the due date of each occurrence. */
enum class ReminderOffset(val code: String, val daysBefore: Long?) {
    NONE("none", null),
    SAME_DAY("same_day", 0),
    ONE_DAY("one_day", 1),
    THREE_DAYS("three_days", 3),
    ONE_WEEK("one_week", 7);

    fun reminderDate(dueDate: LocalDate): LocalDate? = daysBefore?.let { dueDate.minusDays(it) }

    companion object {
        fun fromCode(code: String): ReminderOffset = entries.first { it.code == code }
    }
}

/** FR-PLN-006: one reminder per pending occurrence, at 09:00 device time on the reminder day. */
object PlannedReminders {
    const val LOCAL_HOUR = 9

    /** Evaluated when [LOCAL_HOUR] arrives on [today]. */
    fun due(offset: ReminderOffset, dueDate: LocalDate, state: OccurrenceState, reminderSent: Boolean, today: LocalDate): Boolean =
        state == OccurrenceState.PENDING && !reminderSent && offset.reminderDate(dueDate) == today
}
