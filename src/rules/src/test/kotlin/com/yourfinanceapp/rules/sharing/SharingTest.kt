package com.yourfinanceapp.rules.sharing

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class SharingTest {
    private val fine = InvitationContext(inviterIsOwner = true, toSelf = false, isFriend = true, blockedEitherWay = false, alreadyMember = false, alreadyInvited = false, people = 1)

    private fun refused(context: InvitationContext): Pair<String, String> =
        assertIs<RuleResult.Rejected>(Memberships.checkInvite(context)).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-SHR-001-01 only friends are invited`() {
        assertIs<RuleResult.Ok<Unit>>(Memberships.checkInvite(fine))
        assertEquals("BR-SHR-003" to "not_friend", refused(fine.copy(isFriend = false)))
    }

    @Test
    fun `AC-SHR-001-02 ten people at most`() {
        // The owner, 7 members and 2 pending invitations.
        assertEquals("BR-SHR-002" to "full", refused(fine.copy(people = 10)))
        assertIs<RuleResult.Ok<Unit>>(Memberships.checkInvite(fine.copy(people = 9)))
    }

    @Test
    fun `AC-SHR-001-04 blocked users are not invited`() {
        // Blocked either way: the same answer as for someone unknown, even between friends.
        assertEquals("BR-SHR-003" to "unavailable", refused(fine.copy(blockedEitherWay = true)))
    }

    @Test
    fun `BR-SHR-001 only the owner invites, once per person`() {
        assertEquals("BR-SHR-001" to "not_owner", refused(fine.copy(inviterIsOwner = false)))
        assertEquals("BR-SHR-001" to "self", refused(fine.copy(toSelf = true)))
        assertEquals("BR-SHR-001" to "already_member", refused(fine.copy(alreadyMember = true)))
        assertEquals("BR-SHR-001" to "already_invited", refused(fine.copy(alreadyInvited = true)))
    }

    @Test
    fun `AC-SHR-002-02 an answered invitation cannot be answered again`() {
        assertIs<RuleResult.Ok<Unit>>(Memberships.checkAnswer("pending"))
        for (state in listOf("accepted", "declined", "cancelled")) {
            assertEquals("BR-SHR-001", assertIs<RuleResult.Rejected>(Memberships.checkAnswer(state)).violation.ruleId)
        }
    }

    @Test
    fun `BR-GRP-004 five groups at most`() {
        assertIs<RuleResult.Ok<Unit>>(Memberships.checkJoinGroup(4))
        assertEquals("BR-GRP-004", assertIs<RuleResult.Rejected>(Memberships.checkJoinGroup(5)).violation.ruleId)
    }

    @Test
    fun `AC-SHR-003-01 ownership passes to the longest-standing member`() {
        val luis = "luis" to Instant.parse("2026-03-01T10:00:00Z")
        val marta = "marta" to Instant.parse("2026-03-05T10:00:00Z")
        assertEquals("luis", Memberships.successor(listOf(marta, luis)))
    }

    @Test
    fun `AC-SHR-003-02 nobody left`() {
        assertNull(Memberships.successor(emptyList()))
    }

    @Test
    fun `BR-SHR-004 a tie is broken the same way everywhere`() {
        val at = Instant.parse("2026-03-01T10:00:00Z")
        assertEquals("a", Memberships.successor(listOf("b" to at, "a" to at)))
    }
}
