package com.yourfinanceapp.rules.warranty

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionType
import java.time.LocalDate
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
}
