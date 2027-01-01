package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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

    // BR-NOT-012 (DEC-318): on Mondays, how the week that ended went.
    WEEKLY_SUMMARY("weekly_summary", NotificationTiming.SCHEDULED, defaultTime = LocalTime.of(9, 0)),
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
 * BR-NOT-005: each scheduled type has a time the user chooses, to the minute, in the user's time zone; a planned
 * payment or a debt can have one of its own (DEC-311, DEC-331). What is due comes at that moment of its day or, when nobody could show it
 * then, as soon as it can be shown that same day; never twice.
 */
object ReminderTimes {
    fun check(type: NotificationType, time: LocalTime): RuleResult<LocalTime> =
        if (!type.scheduled) RuleResult.rejected("BR-NOT-006", "only scheduled notifications have a time") else check(time)

    fun check(time: LocalTime): RuleResult<LocalTime> =
        if (time.second != 0 || time.nano != 0) RuleResult.rejected("BR-NOT-005", "times go to the minute") else RuleResult.ok(time)

    /** The moment [time] comes on [day] in [zone]; on a day whose clocks skip it, as much later as they skip. */
    fun momentOf(day: LocalDate, time: LocalTime, zone: ZoneId): Instant = day.atTime(time).atZone(zone).toInstant()

    /** The first day on which [time] comes at [from] or later, in [zone]. */
    fun nextDay(from: Instant, time: LocalTime, zone: ZoneId): LocalDate {
        val day = from.atZone(zone).toLocalDate()
        return if (momentOf(day, time, zone) < from) day.plusDays(1) else day
    }

    /**
     * DEC-311: whether what is reminded at [moment] still comes when the user set it at [setAt], as an alarm: a time
     * that had already passed is not reminded at the moment of saving.
     */
    fun comes(moment: Instant, setAt: Instant?): Boolean = setAt == null || moment.isAfter(setAt)
}

/** BR-NOT-003: one reminder at the app usage reminder time (20:00 by default) on a day without recorded transactions. */
object UsageReminder {
    /** Evaluated when the app usage reminder time arrives. Transactions recorded offline that day count. */
    fun due(transactionsRecordedToday: Int, sentToday: Boolean): Boolean = transactionsRecordedToday == 0 && !sentToday

    /**
     * BR-NOT-011: the days of the streak that ends on [day] unless it counts, for the reminder to name it: one of
     * [count] days whose last one was [lastDay]. Null for one of a single day, one already lost and one that counted that day.
     */
    fun streakAtRisk(count: Int, lastDay: LocalDate?, day: LocalDate): Int? = count.takeIf { it >= STREAK_WORTH_NAMING && lastDay == day.minusDays(1) }

    private const val STREAK_WORTH_NAMING = 2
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
     * The value an alert compares with its threshold. The maximum one watches the balance, and the minimum one what can
     * still be used: the balance less what the pockets hold, or the available credit of a credit card (credit limit − debt).
     */
    fun watchedMinor(kind: AlertKind, limits: AccountLimits, balanceMinor: Long): Long =
        (if (kind == AlertKind.MINIMUM) limits.availableMinor(balanceMinor) else null) ?: balanceMinor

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
     * (most days before) to the latest. "none" alone means no reminder. [rule] is the one of what is reminded: a debt has
     * the same options (BR-DBT-023).
     */
    fun check(codes: List<String>, rule: String = "BR-PLN-006"): RuleResult<List<ReminderOffset>> {
        val known = codes.map { code -> ReminderOffset.entries.firstOrNull { it.code == code } ?: return RuleResult.rejected(rule, "unknown reminder") }
        val chosen = known.filter { it != ReminderOffset.NONE }
        return when {
            chosen.size != chosen.distinct().size -> RuleResult.rejected(rule, "a reminder is chosen once")
            chosen.size > MAX -> RuleResult.rejected(rule, "at most $MAX reminders")
            else -> RuleResult.ok(chosen.sortedByDescending { it.daysBefore })
        }
    }

    /**
     * FR-PLN-006: when a pending occurrence due on [dueDate] is reminded: at [time] of the day of each of its
     * reminders, in [zone], earliest first. Those that had passed when the user set them ([setAt]) do not come (DEC-311).
     */
    fun moments(offsets: Collection<ReminderOffset>, dueDate: LocalDate, state: OccurrenceState, time: LocalTime, zone: ZoneId, setAt: Instant?): List<Instant> =
        if (state != OccurrenceState.PENDING) emptyList()
        else offsets.mapNotNull { it.reminderDate(dueDate) }.distinct().map { ReminderTimes.momentOf(it, time, zone) }.filter { ReminderTimes.comes(it, setAt) }.sorted()

    /**
     * The [moments] of an occurrence and, when it has some reminder and is not of a [shared] fixed expense, the one of the
     * day after its date, which asks whether it was paid (BR-PLN-006, DEC-318).
     */
    fun all(offsets: Collection<ReminderOffset>, dueDate: LocalDate, state: OccurrenceState, time: LocalTime, zone: ZoneId, setAt: Instant?, shared: Boolean): List<Instant> {
        val chosen = moments(offsets, dueDate, state, time, zone, setAt)
        if (shared || state != OccurrenceState.PENDING || offsets.all { it.daysBefore == null }) return chosen
        return chosen + listOf(ReminderTimes.momentOf(dueDate.plusDays(DAYS_AFTER), time, zone)).filter { ReminderTimes.comes(it, setAt) }
    }

    /** BR-PLN-006: how many days after its date an occurrence is reminded for the last time. */
    const val DAYS_AFTER = 1L

    /** The reminders as they are stored: the list of [reminders] or, without one, the single [reminder] of an older app. */
    fun stored(reminders: String?, reminder: String): List<ReminderOffset> =
        (reminders?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: listOf(reminder)).map(ReminderOffset::fromCode).filter { it != ReminderOffset.NONE }
}
