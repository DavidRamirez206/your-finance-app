package com.yourfinanceapp.rules.warranty

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WarrantyRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private fun rejectedRule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId

    @Test
    fun `AC-WAR-001-01 range`() {
        assertEquals("BR-WAR-001", rejectedRule(Warranties.checkMonths(0, TransactionType.EXPENSE)))
        assertEquals("BR-WAR-001", rejectedRule(Warranties.checkMonths(121, TransactionType.EXPENSE)))
        assertIs<RuleResult.Ok<*>>(Warranties.checkMonths(24, TransactionType.EXPENSE))
        assertIs<RuleResult.Ok<*>>(Warranties.checkMonths(null, TransactionType.EXPENSE)) // "none"
    }

    @Test
    fun `AC-WAR-001-02 expenses only`() {
        assertFalse(Warranties.offeredFor(TransactionType.TRANSFER))
        assertFalse(Warranties.offeredFor(TransactionType.INCOME))
        assertTrue(Warranties.offeredFor(TransactionType.EXPENSE))
        assertEquals("BR-WAR-001", rejectedRule(Warranties.checkMonths(12, TransactionType.TRANSFER)))
        assertIs<RuleResult.Ok<*>>(Warranties.checkMonths(null, TransactionType.TRANSFER))
    }

    @Test
    fun `AC-WAR-002-01 expiry date`() {
        assertEquals(d("2026-02-28"), Warranties.expiryDate(d("2026-01-31"), 1))
        assertEquals(d("2028-01-31"), Warranties.expiryDate(d("2026-01-31"), 24))
    }

    @Test
    fun `AC-WAR-002-02 status`() {
        val today = d("2026-03-10")
        assertTrue(Warranties.isActive(d("2026-03-10"), today))
        assertFalse(Warranties.isActive(d("2026-03-09"), today))
        assertEquals(0L, Warranties.daysLeft(d("2026-03-10"), today))
        assertEquals(21L, Warranties.daysLeft(d("2026-03-31"), today))
    }

    @Test
    fun `AC-WAR-002-03 order`() {
        val today = d("2026-03-10")
        val items = listOf(
            WarrantyListItem("december", d("2026-12-01")),
            WarrantyListItem("expired", d("2026-01-15")),
            WarrantyListItem("may", d("2026-05-01")),
        )
        assertEquals(listOf("may", "december", "expired"), Warranties.listOrder(items, today).map { it.id })
    }

    @Test
    fun `AC-WAR-003-01 thirty days before`() {
        val expiry = d("2026-06-30")
        assertFalse(Warranties.reminderDue(expiry, today = d("2026-05-30"), reminderSent = false))
        assertTrue(Warranties.reminderDue(expiry, today = d("2026-05-31"), reminderSent = false))
        assertFalse(Warranties.reminderDue(expiry, today = d("2026-06-01"), reminderSent = true))
    }

    @Test
    fun `AC-WAR-003-02 short warranty`() {
        assertTrue(Warranties.reminderDue(d("2026-03-25"), today = d("2026-03-10"), reminderSent = false))
    }

    @Test
    fun `BR-WAR-003 an expired warranty is not reminded`() {
        assertFalse(Warranties.reminderDue(d("2026-03-09"), today = d("2026-03-10"), reminderSent = false))
    }

    @Test
    fun `DEC-204 one to three reminders, each equal to or fewer days than the one before`() {
        assertEquals(RuleResult.ok(listOf(30, 15, 3)), Warranties.checkReminderDays(listOf(30, 15, 3)))
        assertEquals(RuleResult.ok(listOf(30, 3)), Warranties.checkReminderDays(listOf(30, 30, 3)))
        assertTrue(Warranties.checkReminderDays(emptyList()) is RuleResult.Rejected)
        assertTrue(Warranties.checkReminderDays(listOf(30, 20, 10, 5)) is RuleResult.Rejected)
        assertTrue(Warranties.checkReminderDays(listOf(3, 15)) is RuleResult.Rejected)
        assertTrue(Warranties.checkReminderDays(listOf(0)) is RuleResult.Rejected)
        assertTrue(Warranties.checkReminderDays(listOf(366)) is RuleResult.Rejected)
    }

    @Test
    fun `DEC-204 each chosen reminder is sent once, the nearest when several are due together`() {
        val expiry = LocalDate.of(2027, 1, 31)
        val days = listOf(30, 15, 3)
        assertEquals(null, Warranties.reminderToSend(expiry, expiry.minusDays(31), days, null))
        assertEquals(30, Warranties.reminderToSend(expiry, expiry.minusDays(30), days, null))
        assertEquals(null, Warranties.reminderToSend(expiry, expiry.minusDays(20), days, 30))
        assertEquals(15, Warranties.reminderToSend(expiry, expiry.minusDays(15), days, 30))
        assertEquals(3, Warranties.reminderToSend(expiry, expiry.minusDays(2), days, 15))
        assertEquals(null, Warranties.reminderToSend(expiry, expiry, days, 3))
        assertEquals(3, Warranties.reminderToSend(expiry, expiry.minusDays(1), days, null))
        assertEquals(null, Warranties.reminderToSend(expiry, expiry.plusDays(1), days, null))
    }

    private val bogota = ZoneId.of("America/Bogota")
    private val nine = LocalTime.of(9, 0)
    private fun reminders(expiry: String, setAt: String, vararg days: Int) =
        Warranties.reminders(d(expiry), days.toList(), Instant.parse(setAt), nine, bogota).map { it.moment.toString() to it.daysBefore }

    @Test
    fun `BR-WAR-003 each reminder comes at the chosen time of its day`() {
        assertEquals(
            listOf("2027-01-01T14:00:00Z" to 30, "2027-01-16T14:00:00Z" to 15, "2027-01-28T14:00:00Z" to 3),
            reminders("2027-01-31", "2026-12-01T15:00:00Z", 30, 15, 3),
        )
    }

    @Test
    fun `AC-WAR-003-02 those that had passed when it was set come at the next chosen time, as one`() {
        // Set on 20 January at 8:00, eleven days before it expires: the one of that day, and the last one.
        assertEquals(listOf("2027-01-20T14:00:00Z" to 15, "2027-01-28T14:00:00Z" to 3), reminders("2027-01-31", "2027-01-20T13:00:00Z", 30, 15, 3))
        // At 15:00 the time of that day has gone.
        assertEquals(listOf("2027-01-21T14:00:00Z" to 15, "2027-01-28T14:00:00Z" to 3), reminders("2027-01-31", "2027-01-20T20:00:00Z", 30, 15, 3))
    }

    @Test
    fun `BR-WAR-003 nothing comes once it expired`() {
        // Set in the afternoon of its last day: the next chosen time is already the day after.
        assertEquals(emptyList(), reminders("2027-01-31", "2027-01-31T20:00:00Z", 30))
        assertEquals(listOf("2027-01-31T14:00:00Z" to 30), reminders("2027-01-31", "2027-01-31T13:00:00Z", 30))
    }

    @Test
    fun `BR-WAR-003 going day by day gives the same reminders`() {
        // The server asks every day; the phone knows them beforehand: they are the same ones.
        for (set in listOf("2026-12-01T15:00:00Z", "2027-01-02T13:00:00Z", "2027-01-20T20:00:00Z", "2027-01-29T20:00:00Z")) {
            val expiry = d("2027-01-31")
            val setAt = Instant.parse(set)
            var reminded: Int? = null
            val daily = mutableListOf<Pair<String, Int>>()
            var day = setAt.atZone(bogota).toLocalDate()
            while (!day.isAfter(expiry.plusDays(2))) {
                val moment = day.atTime(nine).atZone(bogota).toInstant()
                if (moment >= setAt) Warranties.reminderToSend(expiry, day, listOf(30, 15, 3), reminded)?.let { reminded = it; daily += moment.toString() to it }
                day = day.plusDays(1)
            }
            assertEquals(daily, reminders("2027-01-31", set, 30, 15, 3), "set at $set")
        }
    }
}
