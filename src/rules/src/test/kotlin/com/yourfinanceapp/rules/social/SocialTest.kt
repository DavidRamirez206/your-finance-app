package com.yourfinanceapp.rules.social

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SocialTest {
    private fun detail(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    private val clear = FriendRequestContext(toSelf = false, blockedEitherWay = false, alreadyFriends = false, pendingEitherWay = false, lastDeclinedAt = null)

    @Test
    fun `AC-SOC-001-01 fragments in any order`() {
        assertTrue(UserSearch.matches("perez ana", "Ana", "Pérez", "ana.perez"))
        assertFalse(UserSearch.matches("perez ana", "Ana", "Gómez", "anag"))
    }

    @Test
    fun `AC-SOC-001-02 accents and case`() {
        assertTrue(UserSearch.matches("NUNEZ", "José", "Núñez", "jnunez"))
        assertEquals(listOf("nunez"), UserSearch.fragments("  NÚÑEZ "))
    }

    @Test
    fun `AC-SOC-001-05 rate limit`() {
        assertIs<RuleResult.Ok<Unit>>(UserSearch.allows(29))
        assertEquals("BR-SOC-001" to "too_many_searches", detail(UserSearch.allows(30)))
    }

    @Test
    fun `AC-SOC-003-02 one pending at a time`() {
        assertEquals("BR-SOC-003" to "pending", detail(FriendRequests.checkSend(clear.copy(pendingEitherWay = true), Instant.now())))
        assertEquals("BR-SOC-003" to "already_friends", detail(FriendRequests.checkSend(clear.copy(alreadyFriends = true), Instant.now())))
        assertEquals("BR-SOC-003" to "self", detail(FriendRequests.checkSend(clear.copy(toSelf = true), Instant.now())))
        assertEquals("BR-SOC-003" to "unavailable", detail(FriendRequests.checkSend(clear.copy(blockedEitherWay = true), Instant.now())))
    }

    @Test
    fun `AC-SOC-003-04 seven days after a decline`() {
        val declined = clear.copy(lastDeclinedAt = Instant.parse("2026-03-01T15:00:00Z"))
        assertEquals("BR-SOC-003" to "declined_recently", detail(FriendRequests.checkSend(declined, Instant.parse("2026-03-08T14:59:00Z"))))
        assertIs<RuleResult.Ok<Unit>>(FriendRequests.checkSend(declined, Instant.parse("2026-03-08T15:00:00Z")))
    }

    @Test
    fun `AC-SOC-007-01 reasons`() {
        assertEquals(listOf("spam", "harassment", "sexual_or_violent", "impersonation", "other"), ReportReason.entries.map { it.code })
        assertEquals("BR-SOC-006" to "reason", detail(Reports.check("rude", null)))
        assertEquals(Report(ReportReason.OTHER, null), assertIs<RuleResult.Ok<Report>>(Reports.check("other", "  ")).value)
    }

    @Test
    fun `AC-SOC-007-03 text limit`() {
        assertEquals("BR-SOC-006" to "text", detail(Reports.check("spam", "a".repeat(501))))
        assertIs<RuleResult.Ok<Report>>(Reports.check("spam", "a".repeat(500)))
    }

    @Test
    fun `AC-SOC-008-02 new version`() {
        assertTrue(TermsOfUse.mustAccept(null, 1))
        assertFalse(TermsOfUse.mustAccept(1, 1))
        assertTrue(TermsOfUse.mustAccept(1, 2))
        assertEquals("BR-SOC-007" to "version", detail(TermsOfUse.checkAcceptance(1, 2)))
    }
}
