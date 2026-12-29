package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.LocalDate
import java.time.LocalTime

/**
 * BR-NOT-006: a scheduled notification is sent at the time the user chose, in the user's time zone; an
 * event notification is sent when its fact happens, once per crossing.
 */
enum class NotificationTiming(val code: String) {
    SCHEDULED("scheduled"),
    EVENT("event"),
}

/**
 * BR-NOT-001: the notification types, in the order they are listed; all on by default. Each has its
 * timing (BR-NOT-006); scheduled types carry their default time once their domain defines one (BR-NOT-005).
 */
enum class NotificationType(
    val code: String,
    val timing: NotificationTiming,
    val enabledByDefault: Boolean = true,
    val defaultTime: LocalTime? = null,
) {
    USAGE_REMINDER("usage_reminder", NotificationTiming.SCHEDULED, defaultTime = LocalTime.of(20, 0)),
    ACCOUNTS("accounts", NotificationTiming.EVENT),
    UNSYNCED("unsynced", NotificationTiming.EVENT),
    BUDGETS("budgets", NotificationTiming.EVENT),
    PLANNED_PAYMENTS("planned_payments", NotificationTiming.SCHEDULED, defaultTime = LocalTime.of(9, 0)),

    // DEC-091. The default time of warranty reminders is set when that domain is built.
    DEBTS("debts", NotificationTiming.SCHEDULED, defaultTime = LocalTime.of(9, 0)),
    GOALS("goals", NotificationTiming.EVENT),
    SHARING("sharing", NotificationTiming.EVENT),

    // BR-NOT-008 (DEC-119): transactions of other members in a joint account and payments of shared fixed expenses.
    JOINT_ACCOUNT_ACTIVITY("joint_account_activity", NotificationTiming.EVENT),

    // BR-NOT-008 (DEC-119): friend requests received and accepted.
    FRIENDS("friends", NotificationTiming.EVENT),
    WARRANTIES("warranties", NotificationTiming.SCHEDULED, defaultTime = LocalTime.of(9, 0)); // DEC-152

    val scheduled: Boolean get() = timing == NotificationTiming.SCHEDULED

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

/**
 * BR-NOT-005: each scheduled type has a time the user chooses, on the hour (00:00 to 23:00), in the user's
 * time zone. The hourly job sends what is due once the time of its day has been reached, so a run that
 * comes late, or a time zone whose offset is not whole hours, still sends it, and only once.
 */
object ReminderTimes {
    fun check(type: NotificationType, time: LocalTime): RuleResult<LocalTime> = when {
        !type.scheduled -> RuleResult.rejected("BR-NOT-006", "only scheduled notifications have a time")
        time.minute != 0 || time.second != 0 || time.nano != 0 -> RuleResult.rejected("BR-NOT-005", "times go on the hour")
        else -> RuleResult.ok(time)
    }

    /** Whether [now], local time of the user, has reached the [time] of a scheduled type. */
    fun reached(now: LocalTime, time: LocalTime): Boolean = !now.isBefore(time)
}

/** BR-NOT-003: one reminder at the app usage reminder time (20:00 by default) on a day without recorded transactions. */
object UsageReminder {
    /** Evaluated when the app usage reminder time arrives. Transactions recorded offline that day count. */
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
    /**
     * DEC-293: whether an account of this [type] has the alert. A loan or a mortgage has none: its balance is
     * a debt until it is paid. A credit card has the minimum one, which watches its available credit.
     */
    fun offered(kind: AlertKind, type: AccountType): Boolean = !type.isDebt || (kind == AlertKind.MINIMUM && type == AccountType.CREDIT_CARD)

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

/** FR-PLN-006: one reminder per pending occurrence, at the planned-payment reminder time on the reminder day. */
object PlannedReminders {
    /** DEC-206: at most three reminders per planned payment. */
    const val MAX = 3

    /**
     * DEC-206: none, or one to three different reminders among those of BR-PLN-006, sorted from the earliest
     * (most days before) to the latest. "none" alone means no reminder.
     */
    fun check(codes: List<String>): RuleResult<List<ReminderOffset>> {
        val known = codes.map { code -> ReminderOffset.entries.firstOrNull { it.code == code } ?: return RuleResult.rejected("BR-PLN-006", "unknown reminder") }
        val chosen = known.filter { it != ReminderOffset.NONE }
        return when {
            chosen.size != chosen.distinct().size -> RuleResult.rejected("BR-PLN-006", "a reminder is chosen once")
            chosen.size > MAX -> RuleResult.rejected("BR-PLN-006", "at most $MAX reminders")
            else -> RuleResult.ok(chosen.sortedByDescending { it.daysBefore })
        }
    }

    /** DEC-206: a pending occurrence is reminded on the day of each of its reminders. */
    fun dueAny(offsets: List<ReminderOffset>, dueDate: LocalDate, state: OccurrenceState, today: LocalDate): Boolean =
        state == OccurrenceState.PENDING && offsets.any { it.reminderDate(dueDate) == today }

    /** Evaluated when the planned-payment reminder time (BR-NOT-005) arrives on [today]. */
    fun due(offset: ReminderOffset, dueDate: LocalDate, state: OccurrenceState, reminderSent: Boolean, today: LocalDate): Boolean =
        state == OccurrenceState.PENDING && !reminderSent && offset.reminderDate(dueDate) == today
}
