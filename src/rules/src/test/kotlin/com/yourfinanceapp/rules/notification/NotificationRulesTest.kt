package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.getOrThrow
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.BalanceChange
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NotificationRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private fun rejectedRule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private val checking = AccountLimits(AccountType.CHECKING)
    private fun minimum(limits: AccountLimits, balanceMinor: Long, thresholdMinor: Long, armed: Boolean, enabled: Boolean = true) =
        BalanceAlerts.evaluate(AlertKind.MINIMUM, enabled, thresholdMinor, BalanceAlerts.watchedMinor(AlertKind.MINIMUM, limits, balanceMinor), armed)

    // ---- Notification types and delivery ----

    @Test
    fun `AC-NOT-003-01 types listed`() {
        assertEquals(
            listOf("usage_reminder", "accounts", "unsynced", "budgets", "planned_payments", "debts", "goals", "sharing", "joint_account_activity", "friends", "warranties"),
            NotificationType.entries.map { it.code },
        )
        assertTrue(NotificationType.entries.all { it.enabledByDefault })
    }

    @Test
    fun `AC-NOT-003-02 off means nothing`() {
        assertFalse(Delivery.shouldDeliver(typeEnabled = false, itemEnabled = true))
        assertTrue(Delivery.shouldDeliver(typeEnabled = true, itemEnabled = true))
        // Per-item settings still apply when the type is on.
        assertFalse(Delivery.shouldDeliver(typeEnabled = true, itemEnabled = false))
    }

    @Test
    fun `AC-NOT-005-01 day without transactions`() {
        assertTrue(UsageReminder.due(transactionsRecordedToday = 0, sentToday = false))
        assertFalse(UsageReminder.due(transactionsRecordedToday = 0, sentToday = true)) // one reminder that day
        assertEquals(java.time.LocalTime.of(20, 0), NotificationType.USAGE_REMINDER.defaultTime)
    }

    @Test
    fun `AC-NOT-005-02 day with a transaction`() {
        assertFalse(UsageReminder.due(transactionsRecordedToday = 1, sentToday = false))
    }

    // ---- Minimum balance alert ----

    @Test
    fun `AC-ACC-004-01 alert fires on reaching the threshold`() {
        val balance = BalanceChange.apply(checking, 6_000_000, -1_000_000).getOrThrow()
        assertEquals(5_000_000L, balance)
        val outcome = minimum(checking, balance, thresholdMinor = 5_000_000, armed = true)
        assertTrue(outcome.notify)
        assertFalse(outcome.armed)
    }

    @Test
    fun `AC-ACC-004-02 no repeat while below`() {
        val outcome = minimum(checking, 4_500_000, thresholdMinor = 5_000_000, armed = false)
        assertFalse(outcome.notify)
        assertFalse(outcome.armed)
    }

    @Test
    fun `AC-ACC-004-03 re-armed after recovering`() {
        val recovered = minimum(checking, 4_500_000 + 2_500_000, thresholdMinor = 5_000_000, armed = false)
        assertFalse(recovered.notify)
        assertTrue(recovered.armed)
        val back = minimum(checking, 7_000_000 - 2_000_000, thresholdMinor = 5_000_000, armed = recovered.armed)
        assertTrue(back.notify)
    }

    @Test
    fun `AC-ACC-004-04 credit card watches available credit`() {
        val card = AccountLimits(AccountType.CREDIT_CARD, creditLimitMinor = 200_000_000)
        assertFalse(minimum(card, -155_000_000, thresholdMinor = 40_000_000, armed = true).notify) // 450,000.00 available
        val balance = BalanceChange.apply(card, -155_000_000, -10_000_000).getOrThrow()
        assertEquals(35_000_000L, BalanceAlerts.watchedMinor(AlertKind.MINIMUM, card, balance))
        assertTrue(minimum(card, balance, thresholdMinor = 40_000_000, armed = true).notify)
    }

    @Test
    fun `AC-ACC-004-06 default threshold`() {
        assertEquals(0L, BalanceAlerts.checkMinimumThreshold(null).getOrThrow())
        assertEquals(99_999_999_999L, BalanceAlerts.checkMinimumThreshold(99_999_999_999).getOrThrow())
        assertEquals("BR-ACC-006", rejectedRule(BalanceAlerts.checkMinimumThreshold(-1)))
        assertEquals("BR-ACC-006", rejectedRule(BalanceAlerts.checkMinimumThreshold(100_000_000_000)))
    }

    @Test
    fun `BR-ACC-006 an alert that is off never notifies and stays armed`() {
        val outcome = minimum(checking, 0, thresholdMinor = 5_000_000, armed = true, enabled = false)
        assertFalse(outcome.notify)
        assertTrue(outcome.armed)
    }

    // ---- Maximum balance alert ----

    private fun maximum(balanceMinor: Long, armed: Boolean) =
        BalanceAlerts.evaluate(AlertKind.MAXIMUM, true, 500_000_000, BalanceAlerts.watchedMinor(AlertKind.MAXIMUM, AccountLimits(AccountType.SAVINGS), balanceMinor), armed)

    @Test
    fun `AC-ACC-005-01 alert fires on reaching the threshold`() {
        assertFalse(maximum(490_000_000, armed = true).notify)
        assertTrue(maximum(490_000_000 + 10_000_000, armed = true).notify)
    }

    @Test
    fun `AC-ACC-005-02 threshold does not cap the balance`() {
        val balance = BalanceChange.apply(AccountLimits(AccountType.SAVINGS), 500_000_000, 100_000_000).getOrThrow()
        assertEquals(600_000_000L, balance)
        assertFalse(maximum(balance, armed = false).notify)
    }

    @Test
    fun `AC-ACC-005-03 threshold required`() {
        assertEquals("BR-ACC-007", rejectedRule(BalanceAlerts.checkMaximumThreshold(null)))
        assertEquals("BR-ACC-007", rejectedRule(BalanceAlerts.checkMaximumThreshold(0)))
        assertEquals("BR-ACC-007", rejectedRule(BalanceAlerts.checkMaximumThreshold(100_000_000_000)))
        assertEquals(1L, BalanceAlerts.checkMaximumThreshold(1).getOrThrow())
    }

    @Test
    fun `BR-ACC-006 BR-ACC-007 which accounts have each alert`() {
        fun without(kind: AlertKind) = AccountType.entries.filterNot { BalanceAlerts.offered(kind, it) }.toSet()
        assertEquals(setOf(AccountType.LOAN, AccountType.MORTGAGE), without(AlertKind.MINIMUM))
        assertEquals(setOf(AccountType.CREDIT_CARD, AccountType.LOAN, AccountType.MORTGAGE), without(AlertKind.MAXIMUM))
    }

    // ---- Planned payment reminders ----

    @Test
    fun `AC-PLN-001-06 reminder options`() {
        assertEquals(listOf("none", "same_day", "one_day", "three_days", "one_week"), ReminderOffset.entries.map { it.code })
        val due = d("2026-04-01")
        assertEquals(null, ReminderOffset.NONE.reminderDate(due))
        assertEquals(d("2026-04-01"), ReminderOffset.SAME_DAY.reminderDate(due))
        assertEquals(d("2026-03-31"), ReminderOffset.ONE_DAY.reminderDate(due))
        assertEquals(d("2026-03-29"), ReminderOffset.THREE_DAYS.reminderDate(due))
        assertEquals(d("2026-03-25"), ReminderOffset.ONE_WEEK.reminderDate(due))
    }

    @Test
    fun `AC-PLN-006-01 three days before`() {
        val due = d("2026-04-01")
        assertFalse(PlannedReminders.due(ReminderOffset.THREE_DAYS, due, OccurrenceState.PENDING, reminderSent = false, today = d("2026-03-28")))
        assertTrue(PlannedReminders.due(ReminderOffset.THREE_DAYS, due, OccurrenceState.PENDING, reminderSent = false, today = d("2026-03-29")))
        // Once: after it was sent, the following mornings send nothing.
        assertFalse(PlannedReminders.due(ReminderOffset.THREE_DAYS, due, OccurrenceState.PENDING, reminderSent = true, today = d("2026-03-30")))
        assertEquals(java.time.LocalTime.of(9, 0), NotificationType.PLANNED_PAYMENTS.defaultTime)
    }

    @Test
    fun `AC-PLN-006-02 no reminder for confirmed`() {
        val due = d("2026-04-01")
        assertFalse(PlannedReminders.due(ReminderOffset.THREE_DAYS, due, OccurrenceState.CONFIRMED, reminderSent = false, today = d("2026-03-29")))
        assertFalse(PlannedReminders.due(ReminderOffset.THREE_DAYS, due, OccurrenceState.SKIPPED, reminderSent = false, today = d("2026-03-29")))
        assertFalse(PlannedReminders.due(ReminderOffset.NONE, due, OccurrenceState.PENDING, reminderSent = false, today = due))
    }

    @Test
    fun `AC-NOT-003-03 default reminder times`() {
        val times = NotificationType.entries.filter { it.defaultTime != null }.associate { it.code to it.defaultTime.toString() }
        assertEquals(mapOf("usage_reminder" to "20:00", "planned_payments" to "09:00", "debts" to "09:00", "warranties" to "09:00"), times)
    }

    @Test
    fun `AC-NOT-003-04 time on the hour`() {
        val planned = NotificationType.PLANNED_PAYMENTS
        assertTrue(ReminderTimes.check(planned, java.time.LocalTime.of(7, 0)) is RuleResult.Ok)
        assertTrue(ReminderTimes.check(planned, java.time.LocalTime.of(0, 0)) is RuleResult.Ok)
        assertTrue(ReminderTimes.check(planned, java.time.LocalTime.of(23, 0)) is RuleResult.Ok)
        assertEquals("BR-NOT-005", (ReminderTimes.check(planned, java.time.LocalTime.of(7, 30)) as RuleResult.Rejected).violation.ruleId)
    }

    @Test
    fun `AC-NOT-003-05 only scheduled types have a time`() {
        val scheduled = NotificationType.entries.filter { it.scheduled }.map { it.code }
        assertEquals(listOf("usage_reminder", "planned_payments", "debts", "warranties"), scheduled)
        assertEquals("BR-NOT-006", (ReminderTimes.check(NotificationType.ACCOUNTS, java.time.LocalTime.of(7, 0)) as RuleResult.Rejected).violation.ruleId)
    }

    @Test
    fun `AC-PLN-006-03 reminder at the chosen time`() {
        val chosen = java.time.LocalTime.of(7, 0)
        assertFalse(ReminderTimes.reached(java.time.LocalTime.of(6, 59), chosen))
        assertTrue(ReminderTimes.reached(java.time.LocalTime.of(7, 0), chosen))
        // A zone with a half-hour offset sees the hourly run at 07:30: it is sent then.
        assertTrue(ReminderTimes.reached(java.time.LocalTime.of(7, 30), chosen))
    }

    @Test
    fun `DEC-206 up to three different reminders, earliest first, each on its own day`() {
        assertEquals(RuleResult.ok(listOf(ReminderOffset.ONE_WEEK, ReminderOffset.ONE_DAY, ReminderOffset.SAME_DAY)), PlannedReminders.check(listOf("same_day", "one_week", "one_day")))
        assertEquals(RuleResult.ok(emptyList()), PlannedReminders.check(listOf("none")))
        assertTrue(PlannedReminders.check(listOf("one_day", "one_day")) is RuleResult.Rejected)
        assertTrue(PlannedReminders.check(listOf("same_day", "one_day", "three_days", "one_week")) is RuleResult.Rejected)
        assertTrue(PlannedReminders.check(listOf("two_days")) is RuleResult.Rejected)
        val due = LocalDate.of(2026, 4, 10)
        val offsets = listOf(ReminderOffset.ONE_WEEK, ReminderOffset.ONE_DAY)
        assertTrue(PlannedReminders.dueAny(offsets, due, OccurrenceState.PENDING, LocalDate.of(2026, 4, 3)))
        assertTrue(PlannedReminders.dueAny(offsets, due, OccurrenceState.PENDING, LocalDate.of(2026, 4, 9)))
        assertFalse(PlannedReminders.dueAny(offsets, due, OccurrenceState.PENDING, LocalDate.of(2026, 4, 5)))
        assertFalse(PlannedReminders.dueAny(offsets, due, OccurrenceState.CONFIRMED, LocalDate.of(2026, 4, 9)))
    }
}
