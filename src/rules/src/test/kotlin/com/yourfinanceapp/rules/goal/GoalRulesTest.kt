package com.yourfinanceapp.rules.goal

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GoalRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val today = d("2026-03-10")
    private fun rejectedRule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private fun check(
        name: String = "Japan trip",
        targetMinor: Long = 1_000_000_000,
        desired: String = "2027-06-30",
        manualSavedMinor: Long = 0,
        description: String? = null,
    ) = Goals.checkDefinition(name, targetMinor, d(desired), today, manualSavedMinor, description)

    private val tripFund = GoalAccount("trip-fund", AccountType.SAVINGS, linkedGoalId = null)
    private val checking = GoalAccount("checking", AccountType.CHECKING, linkedGoalId = null)

    @Test
    fun `AC-GOL-001-01 create with linked account`() {
        assertIs<RuleResult.Ok<*>>(check())
        // "Trip fund" holds 2,000,000.00 COP; the target is 10,000,000.00 COP.
        val saved = Goals.savedMinor(listOf(LinkedBalance(200_000_000, BigDecimal.ONE)), manualSavedMinor = 0)
        val progress = Goals.progress(1_000_000_000, saved)
        assertEquals(200_000_000L, progress.savedMinor)
        assertEquals(0, BigDecimal("20").compareTo(progress.percent))
    }

    @Test
    fun `AC-GOL-001-02 only savings and general accounts`() {
        val all = AccountType.entries.map { GoalAccount(it.code, it, linkedGoalId = null) }
        assertEquals(setOf("savings", "general"), Goals.linkableAccounts(all, goalId = "japan").map { it.id }.toSet())
        assertEquals("BR-GOL-002", rejectedRule(Goals.checkLink(checking, goalId = "japan")))
    }

    @Test
    fun `AC-GOL-001-03 account already linked`() {
        val linked = tripFund.copy(linkedGoalId = "japan")
        assertEquals(emptyList(), Goals.linkableAccounts(listOf(linked, checking), goalId = "car"))
        // It stays offered to the goal that already holds it.
        assertEquals(listOf(linked), Goals.linkableAccounts(listOf(linked, checking), goalId = "japan"))
    }

    @Test
    fun `AC-GOL-001-04 desired date`() {
        assertEquals("BR-GOL-004", rejectedRule(check(desired = "2026-03-10")))
        assertEquals("BR-GOL-004", rejectedRule(check(desired = "2026-03-09")))
        assertIs<RuleResult.Ok<*>>(check(desired = "2026-03-11"))
    }

    @Test
    fun `BR-GOL-001 required data and limits`() {
        assertEquals("BR-GOL-001", rejectedRule(check(targetMinor = 0))) // edge case: target 0.00 is rejected
        assertEquals("BR-GOL-001", rejectedRule(check(targetMinor = 100_000_000_000)))
        assertIs<RuleResult.Ok<*>>(check(targetMinor = 1))
        assertIs<RuleResult.Ok<*>>(check(targetMinor = 99_999_999_999))
        assertEquals("BR-GOL-001", rejectedRule(check(name = " ")))
        assertEquals("BR-GOL-001", rejectedRule(check(name = "x".repeat(31))))
        assertEquals("BR-GOL-001", rejectedRule(check(description = "x".repeat(501))))
        assertEquals("BR-GOL-001", rejectedRule(check(manualSavedMinor = -1)))
        assertEquals("BR-GOL-001", rejectedRule(check(manualSavedMinor = 100_000_000_000)))
        assertIs<RuleResult.Ok<*>>(check(manualSavedMinor = 0))
    }

    @Test
    fun `AC-GOL-002-02 ordered by desired date`() {
        val later = GoalListItem("japan", d("2027-06-30"))
        val sooner = GoalListItem("car", d("2026-12-31"))
        assertEquals(listOf("car", "japan"), Goals.listOrder(listOf(later, sooner)).map { it.id })
    }

    @Test
    fun `AC-GOL-003-01 linked accounts with conversion`() {
        // 2,000,000.00 COP + 500.00 USD at 4,000.00 = 4,000,000.00 COP of 10,000,000.00
        val saved = Goals.savedMinor(
            listOf(LinkedBalance(200_000_000, BigDecimal.ONE), LinkedBalance(50_000, BigDecimal("4000"))),
            manualSavedMinor = 123,
        )
        assertEquals(400_000_000L, saved)
        assertEquals(0, BigDecimal("40").compareTo(Goals.progress(1_000_000_000, saved).percent))
    }

    @Test
    fun `AC-GOL-003-02 manual amount`() {
        val saved = Goals.savedMinor(emptyList(), manualSavedMinor = 150_000_000)
        assertEquals(0, BigDecimal("50").compareTo(Goals.progress(300_000_000, saved).percent))
    }

    @Test
    fun `AC-GOL-003-03 manual amount not editable when linked`() {
        assertFalse(Goals.manualSavedEditable(linkedAccountCount = 1))
        assertTrue(Goals.manualSavedEditable(linkedAccountCount = 0))
    }

    @Test
    fun `AC-GOL-004-01 change target`() {
        assertEquals(0, BigDecimal("40").compareTo(Goals.progress(1_000_000_000, 400_000_000).percent))
        assertEquals(0, BigDecimal("50").compareTo(Goals.progress(800_000_000, 400_000_000).percent))
    }

    @Test
    fun `AC-GOL-004-02 link an account from another goal`() {
        val linked = tripFund.copy(linkedGoalId = "japan")
        assertEquals("BR-GOL-002", rejectedRule(Goals.checkLink(linked, goalId = "car")))
        assertEquals("BR-GOL-002", rejectedRule(Goals.checkLink(checking, goalId = "car")))
        assertIs<RuleResult.Ok<*>>(Goals.checkLink(tripFund, goalId = "car"))
        assertIs<RuleResult.Ok<*>>(Goals.checkLink(linked, goalId = "japan"))
    }

    @Test
    fun `AC-GOL-006-01 reached once`() {
        // 2,950,000.00 of 3,000,000.00, then an income of 50,000.00 enters the linked account.
        val before = Goals.evaluateReached(300_000_000, 295_000_000, reachedNotified = false)
        assertFalse(before.notify)
        val after = Goals.evaluateReached(300_000_000, 295_000_000 + 5_000_000, reachedNotified = false)
        assertTrue(after.notify)
        assertTrue(after.reachedNotified)
    }

    @Test
    fun `AC-GOL-006-02 not repeated`() {
        val dropped = Goals.evaluateReached(300_000_000, 250_000_000, reachedNotified = true)
        assertFalse(dropped.notify)
        assertTrue(dropped.reachedNotified)
        val again = Goals.evaluateReached(300_000_000, 310_000_000, dropped.reachedNotified)
        assertFalse(again.notify)
    }

    @Test
    fun `AC-GOL-006-03 half of the target`() {
        // 1,400,000.00 of 3,000,000.00, then an income of 100,000.00 enters the linked account.
        assertFalse(Goals.hasHalf(300_000_000, 140_000_000))
        assertTrue(Goals.hasHalf(300_000_000, 150_000_000))
        // The half of an odd target is not a whole number of cents: 0.03 needs 0.02.
        assertEquals(listOf(false, true), listOf(1L, 2L).map { Goals.hasHalf(3, it) })
        assertTrue(Goals.hasHalf(1, 1))
        assertFalse(Goals.hasHalf(1, 0))
    }

    @Test
    fun `BR-GOL-003 a lowered target below the saved amount makes the goal reached`() {
        assertFalse(Goals.progress(1_000_000_000, 400_000_000).reached)
        assertTrue(Goals.progress(300_000_000, 400_000_000).reached)
        assertTrue(Goals.progress(400_000_000, 400_000_000).reached)
    }

    @Test
    fun `BR-GOL-005 a shared goal is linked to exactly one joint account`() {
        assertIs<RuleResult.Ok<Unit>>(Goals.checkShared(linkedAccounts = 3, jointAccounts = 0))
        assertIs<RuleResult.Ok<Unit>>(Goals.checkShared(linkedAccounts = 1, jointAccounts = 1))
        assertIs<RuleResult.Ok<Unit>>(Goals.checkShared(linkedAccounts = 0, jointAccounts = 0))
        assertEquals("BR-GOL-005", rejectedRule(Goals.checkShared(linkedAccounts = 2, jointAccounts = 1)))
    }

    @Test
    fun `BR-GOL-006 only the owner changes a shared goal`() {
        assertIs<RuleResult.Ok<Unit>>(Goals.checkOwner(true))
        assertEquals("BR-GOL-006", rejectedRule(Goals.checkOwner(false)))
    }
}
