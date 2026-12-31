package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.getOrThrow
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.BalanceChange
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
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
            listOf("usage_reminder", "weekly_summary", "accounts", "unsynced", "budgets", "planned_payments", "debts", "goals", "sharing", "joint_account_activity", "friends", "warranties"),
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
        assertEquals(LocalTime.of(20, 0), NotificationType.USAGE_REMINDER.defaultTime)
    }

    @Test
    fun `AC-NOT-005-02 day with a transaction`() {
        assertFalse(UsageReminder.due(transactionsRecordedToday = 1, sentToday = false))
    }

    @Test
    fun `AC-NOT-005-03 a streak that ends today`() {
        // Five days in a row until the 9th, and the 10th has not counted.
        assertEquals(5, UsageReminder.streakAtRisk(5, d("2026-03-09"), d("2026-03-10")))
        assertEquals(2, UsageReminder.streakAtRisk(2, d("2026-03-09"), d("2026-03-10")))
    }

    @Test
    fun `AC-NOT-005-04 a streak that does not end today`() {
        assertEquals(null, UsageReminder.streakAtRisk(5, d("2026-03-10"), d("2026-03-10"))) // the day already counted
        assertEquals(null, UsageReminder.streakAtRisk(1, d("2026-03-09"), d("2026-03-10"))) // a single day is not a streak to lose
        assertEquals(null, UsageReminder.streakAtRisk(5, d("2026-03-08"), d("2026-03-10"))) // already lost
        assertEquals(null, UsageReminder.streakAtRisk(0, null, d("2026-03-10")))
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
    fun `AC-ACC-004-07 what the pockets hold cannot be used, so it does not count`() {
        val savings = AccountLimits(AccountType.SAVINGS, pocketedMinor = 45_000_000)
        assertEquals(5_000_000L, BalanceAlerts.watchedMinor(AlertKind.MINIMUM, savings, 50_000_000))
        assertTrue(minimum(savings, 50_000_000, thresholdMinor = 10_000_000, armed = true).notify)
        // Taking the money out arms it again, and the maximum one watches all that is there.
        assertTrue(minimum(savings.copy(pocketedMinor = 0), 50_000_000, thresholdMinor = 10_000_000, armed = false).armed)
        assertEquals(50_000_000L, BalanceAlerts.watchedMinor(AlertKind.MAXIMUM, savings, 50_000_000))
        // A loan has no minimum to watch.
        assertEquals(-5_000L, BalanceAlerts.watchedMinor(AlertKind.MINIMUM, AccountLimits(AccountType.LOAN), -5_000))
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

    private val bogota = ZoneId.of("America/Bogota")
    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(bogota).toInstant()
    private fun moments(offsets: List<ReminderOffset>, due: String, time: String = "09:00", state: OccurrenceState = OccurrenceState.PENDING, setAt: Instant? = null, zone: ZoneId = bogota) =
        PlannedReminders.moments(offsets, d(due), state, LocalTime.parse(time), zone, setAt)

    @Test
    fun `AC-PLN-006-01 three days before`() {
        assertEquals(LocalTime.of(9, 0), NotificationType.PLANNED_PAYMENTS.defaultTime)
        assertEquals(listOf(at("2026-03-29T09:00")), moments(listOf(ReminderOffset.THREE_DAYS), "2026-04-01"))
    }

    @Test
    fun `AC-PLN-006-02 no reminder for confirmed`() {
        assertEquals(emptyList(), moments(listOf(ReminderOffset.THREE_DAYS), "2026-04-01", state = OccurrenceState.CONFIRMED))
        assertEquals(emptyList(), moments(listOf(ReminderOffset.THREE_DAYS), "2026-04-01", state = OccurrenceState.SKIPPED))
        assertEquals(emptyList(), moments(listOf(ReminderOffset.NONE), "2026-04-01"))
        assertEquals(emptyList(), moments(emptyList(), "2026-04-01"))
    }

    @Test
    fun `AC-NOT-003-03 default reminder times`() {
        val times = NotificationType.entries.filter { it.defaultTime != null }.associate { it.code to it.defaultTime.toString() }
        assertEquals(mapOf("usage_reminder" to "20:00", "weekly_summary" to "09:00", "planned_payments" to "09:00", "debts" to "09:00", "warranties" to "09:00"), times)
    }

    @Test
    fun `AC-NOT-003-04 any minute of the day`() {
        val planned = NotificationType.PLANNED_PAYMENTS
        for (time in listOf("00:00", "07:00", "07:30", "18:47", "23:59")) assertEquals(RuleResult.ok(LocalTime.parse(time)), ReminderTimes.check(planned, LocalTime.parse(time)))
        assertEquals("BR-NOT-005", rejectedRule(ReminderTimes.check(planned, LocalTime.of(7, 30, 1))))
        assertEquals("BR-NOT-005", rejectedRule(ReminderTimes.check(LocalTime.of(7, 30, 0, 1))))
    }

    @Test
    fun `AC-NOT-003-05 only scheduled types have a time`() {
        val scheduled = NotificationType.entries.filter { it.scheduled }.map { it.code }
        assertEquals(listOf("usage_reminder", "weekly_summary", "planned_payments", "debts", "warranties"), scheduled)
        assertEquals("BR-NOT-006", (ReminderTimes.check(NotificationType.ACCOUNTS, LocalTime.of(7, 0)) as RuleResult.Rejected).violation.ruleId)
    }

    @Test
    fun `AC-PLN-006-03 reminder at the chosen time, in the zone of the user`() {
        assertEquals(listOf(at("2026-04-01T07:25")), moments(listOf(ReminderOffset.SAME_DAY), "2026-04-01", time = "07:25"))
        // Half an hour of offset and a day that starts before the one in UTC.
        assertEquals(listOf(Instant.parse("2026-04-01T01:55:00Z")), moments(listOf(ReminderOffset.SAME_DAY), "2026-04-01", time = "07:25", zone = ZoneId.of("Asia/Kolkata")))
        // The clocks go from 02:00 to 03:00 that night: 02:30 does not exist and comes at 03:30.
        assertEquals(LocalTime.of(3, 30), ReminderTimes.momentOf(d("2026-03-29"), LocalTime.of(2, 30), ZoneId.of("Europe/Madrid")).atZone(ZoneId.of("Europe/Madrid")).toLocalTime())
    }

    @Test
    fun `AC-PLN-006-06 a moment that had passed when the reminder was set does not come`() {
        val both = listOf(ReminderOffset.ONE_DAY, ReminderOffset.SAME_DAY)
        // Set on the due date at 15:00: that morning's reminder and the one of the day before had passed.
        assertEquals(emptyList(), moments(both, "2026-04-01", setAt = at("2026-04-01T15:00")))
        assertEquals(listOf(at("2026-04-01T09:00")), moments(both, "2026-04-01", setAt = at("2026-03-31T09:01")))
        assertEquals(listOf(at("2026-03-31T09:00"), at("2026-04-01T09:00")), moments(both, "2026-04-01", setAt = at("2026-03-31T08:00")))
        assertTrue(ReminderTimes.comes(at("2026-04-01T09:00"), at("2026-04-01T08:59:59")))
        assertFalse(ReminderTimes.comes(at("2026-04-01T09:00"), at("2026-04-01T09:00")))
        assertTrue(ReminderTimes.comes(at("2026-04-01T09:00"), null))
    }

    private fun every(offsets: List<ReminderOffset>, due: String, time: String = "09:00", state: OccurrenceState = OccurrenceState.PENDING, setAt: Instant? = null, shared: Boolean = false) =
        PlannedReminders.all(offsets, d(due), state, LocalTime.parse(time), bogota, setAt, shared)

    @Test
    fun `AC-PLN-006-09 the day after, once and at the same time`() {
        assertEquals(listOf(at("2026-03-29T18:45"), at("2026-04-02T18:45")), every(listOf(ReminderOffset.THREE_DAYS), "2026-04-01", time = "18:45"))
        // Set on its date after its time had passed: only the one of the day after comes.
        assertEquals(listOf(at("2026-04-02T09:00")), every(listOf(ReminderOffset.SAME_DAY), "2026-04-01", setAt = at("2026-04-01T15:00")))
        assertEquals(emptyList(), every(listOf(ReminderOffset.SAME_DAY), "2026-04-01", setAt = at("2026-04-02T09:30")))
    }

    @Test
    fun `AC-PLN-006-10 no day after without reminders, once answered or for a shared fixed expense`() {
        assertEquals(emptyList(), every(emptyList(), "2026-04-01"))
        assertEquals(emptyList(), every(listOf(ReminderOffset.NONE), "2026-04-01"))
        assertEquals(emptyList(), every(listOf(ReminderOffset.SAME_DAY), "2026-04-01", state = OccurrenceState.CONFIRMED))
        assertEquals(emptyList(), every(listOf(ReminderOffset.SAME_DAY), "2026-04-01", state = OccurrenceState.SKIPPED))
        assertEquals(listOf(at("2026-04-01T09:00")), every(listOf(ReminderOffset.SAME_DAY), "2026-04-01", shared = true))
    }

    @Test
    fun `DEC-206 the stored reminders, or the single one of an older app`() {
        assertEquals(listOf(ReminderOffset.ONE_WEEK, ReminderOffset.SAME_DAY), PlannedReminders.stored("one_week,same_day", "one_week"))
        assertEquals(listOf(ReminderOffset.ONE_WEEK, ReminderOffset.SAME_DAY), PlannedReminders.stored(" one_week , same_day", "none"))
        assertEquals(emptyList(), PlannedReminders.stored("", "one_day")) // an empty list is none, whatever the single one says
        assertEquals(listOf(ReminderOffset.ONE_DAY), PlannedReminders.stored(null, "one_day"))
        assertEquals(emptyList(), PlannedReminders.stored(null, "none"))
    }

    @Test
    fun `DEC-206 up to three different reminders, earliest first, each on its own day`() {
        assertEquals(RuleResult.ok(listOf(ReminderOffset.ONE_WEEK, ReminderOffset.ONE_DAY, ReminderOffset.SAME_DAY)), PlannedReminders.check(listOf("same_day", "one_week", "one_day")))
        assertEquals(RuleResult.ok(emptyList()), PlannedReminders.check(listOf("none")))
        assertTrue(PlannedReminders.check(listOf("one_day", "one_day")) is RuleResult.Rejected)
        assertTrue(PlannedReminders.check(listOf("same_day", "one_day", "three_days", "one_week")) is RuleResult.Rejected)
        assertTrue(PlannedReminders.check(listOf("two_days")) is RuleResult.Rejected)
        assertEquals(listOf(at("2026-04-03T09:00"), at("2026-04-09T09:00")), moments(listOf(ReminderOffset.ONE_DAY, ReminderOffset.ONE_WEEK), "2026-04-10"))
    }
}
