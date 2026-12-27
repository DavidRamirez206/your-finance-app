package com.yourfinanceapp.rules.goal

import com.yourfinanceapp.rules.RuleResult
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChallengeRulesTest {
    private val today = LocalDate.of(2026, 12, 13)

    private fun reason(r: RuleResult<*>) = (r as RuleResult.Rejected).violation.let { "${it.ruleId} ${it.detail}" }

    @Test
    fun `BR-GOL-007 the name has 1 to 30 characters, trimmed`() {
        assertEquals(RuleResult.ok("Trip"), Challenges.checkName("  Trip "))
        assertEquals("BR-GOL-007 name", reason(Challenges.checkName("   ")))
        assertEquals(RuleResult.ok("a".repeat(30)), Challenges.checkName("a".repeat(30)))
        assertEquals("BR-GOL-007 name", reason(Challenges.checkName("a".repeat(31))))
    }

    @Test
    fun `BR-GOL-007 the end date is from 7 days to 12 months ahead, both included`() {
        assertEquals("BR-GOL-007 end_date", reason(Challenges.checkEndDate(today.plusDays(6), today)))
        assertEquals(RuleResult.ok(today.plusDays(7)), Challenges.checkEndDate(today.plusDays(7), today))
        assertEquals(RuleResult.ok(today.plusMonths(12)), Challenges.checkEndDate(today.plusMonths(12), today))
        assertEquals("BR-GOL-007 end_date", reason(Challenges.checkEndDate(today.plusMonths(12).plusDays(1), today)))
    }

    @Test
    fun `BR-GOL-007 1 to 9 friends, goals not reached and free, only the creator manages`() {
        assertEquals("BR-GOL-007 nobody", reason(Challenges.checkInvitees(0)))
        assertEquals(RuleResult.ok(Unit), Challenges.checkInvitees(9))
        assertEquals("BR-GOL-007 too_many", reason(Challenges.checkInvitees(10)))
        assertEquals("BR-GOL-007 goal_reached", reason(Challenges.checkGoal(reached = true, inOpenChallenge = false)))
        assertEquals("BR-GOL-007 goal_taken", reason(Challenges.checkGoal(reached = false, inOpenChallenge = true)))
        assertEquals(RuleResult.ok(Unit), Challenges.checkGoal(reached = false, inOpenChallenge = false))
        assertEquals("BR-GOL-007 not_creator", reason(Challenges.checkCreator(isCreator = false, closed = false)))
        assertEquals("BR-GOL-007 closed", reason(Challenges.checkCreator(isCreator = true, closed = true)))
        assertEquals(RuleResult.ok(Unit), Challenges.checkCreator(isCreator = true, closed = false))
        assertEquals("BR-GOL-007 creator_cancels", reason(Challenges.checkLeave(isCreator = true)))
        assertEquals(RuleResult.ok(Unit), Challenges.checkLeave(isCreator = false))
    }

    @Test
    fun `BR-GOL-008 the percentage is rounded down and at most 100`() {
        assertEquals(0, Challenges.percent(-5, 1000))
        assertEquals(33, Challenges.percent(1, 3))
        assertEquals(99, Challenges.percent(999, 1000))
        assertEquals(100, Challenges.percent(1000, 1000))
        assertEquals(100, Challenges.percent(5000, 1000))
        assertEquals(100, Challenges.percent(Long.MAX_VALUE, 1))
    }

    @Test
    fun `AC-GOL-011-01 everyone starts at 0 and advances by what they save of what was missing`() {
        // Ana joined with 900,000.00 of 1,000,000.00 and saves 20,000.00; Luis with nothing of 300,000.00 and saves 100,000.00.
        val ana = Challenges.share(900_000_00, 1_000_000_00)
        assertEquals(0, Challenges.progress(900_000_00, 1_000_000_00, ana))
        assertEquals(20, Challenges.progress(920_000_00, 1_000_000_00, ana))
        assertEquals(33, Challenges.progress(100_000_00, 300_000_00, Challenges.share(0, 300_000_00)))
        // Taking money out does not go below 0; reaching the goal is always 100, a cent less is 99.
        assertEquals(0, Challenges.progress(800_000_00, 1_000_000_00, ana))
        assertEquals(100, Challenges.progress(1_000_000_00, 1_000_000_00, ana))
        assertEquals(99, Challenges.progress(99_999_999_998, 99_999_999_999, ana))
        // Half of what was missing is 50, also when the start is not an exact fraction.
        assertEquals(50, Challenges.progress(200, 300, Challenges.share(100, 300)))
        assertEquals(0, Challenges.progress(99, 100, Challenges.share(100, 100)))
    }

    @Test
    fun `BR-GOL-008 highest first and the same percentage shares the place`() {
        val s = Challenges.standings(listOf(ChallengeEntry("b", 40), ChallengeEntry("a", 80), ChallengeEntry("c", 80), ChallengeEntry("d", 10)))
        assertEquals(listOf("a" to 1, "c" to 1, "b" to 3, "d" to 4), s.map { it.userId to it.place })
        assertEquals(emptyList(), Challenges.standings(emptyList()))
    }

    @Test
    fun `BR-GOL-008 the challenge closes once its end date is over`() {
        assertFalse(Challenges.closes(today.plusDays(1), today))
        assertFalse(Challenges.closes(today, today))
        assertTrue(Challenges.closes(today.minusDays(1), today))
    }
}
