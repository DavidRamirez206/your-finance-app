package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.ReminderOffset
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Reminders of a debt before its due date (FR-DBT-022, BR-DBT-023). */
class DebtRemindersTest {
    private val bogota = ZoneId.of("America/Bogota")
    private val due = LocalDate.of(2026, 4, 30)
    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(bogota).toInstant()
    private val recorded = at("2026-04-01T12:00")

    private fun moments(
        reminders: String?, dueDate: LocalDate = due, time: LocalTime = NotificationType.DEBTS.defaultTime!!, setAt: Instant = recorded, dayAfter: Boolean = false,
    ) = DebtReminders.moments(DebtReminders.stored(reminders), dueDate, time, bogota, setAt, dayAfter)

    private fun refused(result: RuleResult<*>): Pair<String, String> = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-DBT-022-01 one day before at the time of debts while nobody chose`() {
        assertEquals(listOf(at("2026-04-29T09:00")), moments(null))
    }

    @Test
    fun `AC-DBT-022-02 the chosen ones, at the time of the debt, earliest first`() {
        assertEquals(listOf(at("2026-04-23T18:45"), at("2026-04-30T18:45")), moments("same_day,one_week", time = LocalTime.of(18, 45)))
    }

    @Test
    fun `AC-DBT-022-04 without reminders nothing comes`() {
        assertEquals(emptyList(), moments(""))
        assertEquals(emptyList(), moments("", dayAfter = true))
    }

    @Test
    fun `AC-DBT-022-09 an installment of a bank loan is asked about the day after too`() {
        assertEquals(listOf(at("2026-04-29T09:00"), at("2026-05-01T09:00")), moments(null, dayAfter = true))
        assertEquals(listOf(at("2026-04-30T18:45"), at("2026-05-01T18:45")), moments("same_day", time = LocalTime.of(18, 45), dayAfter = true))
        // What had passed when it was recorded does not come, and the day after does.
        assertEquals(listOf(at("2026-05-01T09:00")), moments(null, setAt = at("2026-04-29T10:00"), dayAfter = true))
    }

    @Test
    fun `AC-DBT-022-05 what cannot be chosen`() {
        assertEquals("BR-DBT-023" to "at most 3 reminders", refused(DebtReminders.check(listOf("same_day", "one_day", "three_days", "one_week"))))
        assertEquals("BR-DBT-023" to "a reminder is chosen once", refused(DebtReminders.check(listOf("one_day", "one_day"))))
        assertEquals("BR-DBT-023" to "unknown reminder", refused(DebtReminders.check(listOf("one_month"))))
        assertEquals(RuleResult.ok(listOf(ReminderOffset.ONE_WEEK, ReminderOffset.SAME_DAY)), DebtReminders.check(listOf("same_day", "one_week")))
        assertEquals(RuleResult.ok(emptyList()), DebtReminders.check(emptyList()))
        assertEquals("BR-DBT-023" to "no_due_date", refused(DebtReminders.checkOffered(DebtStatus.ACTIVE, null)))
        assertEquals("BR-DBT-023" to "closed", refused(DebtReminders.checkOffered(DebtStatus.CLOSED, due)))
        assertEquals(RuleResult.ok(due), DebtReminders.checkOffered(DebtStatus.ACTIVE, due))
    }

    @Test
    fun `AC-DBT-022-06 a moment that had passed when it was recorded does not come, and the new date has its own`() {
        val now = at("2026-04-29T10:00")
        assertEquals(emptyList(), moments(null, setAt = now))
        assertEquals(listOf(at("2026-05-14T09:00")), moments(null, dueDate = LocalDate.of(2026, 5, 15), setAt = now))
    }
}
