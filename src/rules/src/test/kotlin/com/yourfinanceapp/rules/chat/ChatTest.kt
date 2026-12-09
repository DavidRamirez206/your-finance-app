package com.yourfinanceapp.rules.chat

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ChatTest {
    private fun rule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private fun reason(result: RuleResult<*>): String? = assertIs<RuleResult.Rejected>(result).violation.detail
    private fun t(text: String) = Instant.parse(text)

    private fun direct(friends: Boolean = true, blocked: Boolean = false, accepted: Int? = 1) =
        WriteContext(ChatKind.DIRECT, participant = true, friends = friends, blocked = blocked, acceptedTermsVersion = accepted, currentTermsVersion = 1)

    @Test
    fun `AC-CHT-001-02 one thousand code points, never more, never only spaces`() {
        assertIs<RuleResult.Ok<String>>(ChatMessages.checkText("a".repeat(1000)))
        assertEquals("BR-CHT-001", rule(ChatMessages.checkText("a".repeat(1001))))
        assertEquals("BR-CHT-001", rule(ChatMessages.checkText("   ")))
        // Code points: 1,000 emoji of two UTF-16 units each still fit.
        assertIs<RuleResult.Ok<String>>(ChatMessages.checkText("😀".repeat(1000)))
        // Line breaks are allowed in a message (BR-XCT-020).
        assertEquals("line one\nline two", (ChatMessages.checkText(" line one\nline two ") as RuleResult.Ok).value)
    }

    @Test
    fun `AC-CHT-001-03 one to one needs friends without a block`() {
        assertIs<RuleResult.Ok<Unit>>(ChatMessages.checkWrite(direct()))
        assertEquals("not_friends", reason(ChatMessages.checkWrite(direct(friends = false))))
        assertEquals("blocked", reason(ChatMessages.checkWrite(direct(blocked = true))))
        // In group and membership chats a block changes nothing; leaving does.
        assertIs<RuleResult.Ok<Unit>>(ChatMessages.checkWrite(WriteContext(ChatKind.GROUP, participant = true, blocked = true, acceptedTermsVersion = 1, currentTermsVersion = 1)))
        assertEquals("not_participant", reason(ChatMessages.checkWrite(WriteContext(ChatKind.MEMBERSHIP, participant = false, acceptedTermsVersion = 1, currentTermsVersion = 1))))
    }

    @Test
    fun `AC-SOC-008-01 without the current terms the chat does not open`() {
        assertEquals("BR-SOC-007", rule(ChatMessages.checkWrite(direct(accepted = null))))
        assertEquals("BR-SOC-007", rule(ChatMessages.checkWrite(direct(accepted = 1).copy(currentTermsVersion = 2))))
    }

    @Test
    fun `AC-CHT-001-04 thirty in any sixty seconds, then the wait until the window frees`() {
        val now = t("2026-03-10T10:01:00Z")
        val thirty = (0 until 30).map { t("2026-03-10T10:00:20Z").plusSeconds(it.toLong()) }
        assertEquals(20, ChatMessages.waitSeconds(thirty, now))
        assertEquals(0, ChatMessages.waitSeconds(thirty.drop(1), now))
        // Older than 60 seconds no longer count.
        assertEquals(0, ChatMessages.waitSeconds(thirty, t("2026-03-10T10:01:21Z")))
        assertEquals(1, ChatMessages.waitSeconds(thirty, t("2026-03-10T10:01:19.500Z")))
    }

    @Test
    fun `AC-CHT-004-01 the author changes it until 15 minutes after its receipt`() {
        val received = t("2026-03-10T10:00:00Z")
        assertIs<RuleResult.Ok<Unit>>(ChatMessages.checkChange("ana", "ana", received, deleted = false, now = t("2026-03-10T10:14:59Z")))
        assertEquals("too_late", reason(ChatMessages.checkChange("ana", "ana", received, deleted = false, now = t("2026-03-10T10:15:00Z"))))
        // AC-CHT-004-03: only the author; a deleted message does not change again.
        assertEquals("not_author", reason(ChatMessages.checkChange("ana", "luis", received, deleted = false, now = received)))
        assertEquals("deleted", reason(ChatMessages.checkChange("ana", "ana", received, deleted = true, now = received)))
        assertEquals(ChatKind.MEMBERSHIP, ChatKind.fromCode("membership"))
    }

    @Test
    fun `AC-CHT-002-03 ten people at most, only the manager's friends`() {
        assertIs<RuleResult.Ok<Unit>>(GroupChats.checkAdd(3, 7, allFriendsOfManager = true))
        assertEquals("full", reason(GroupChats.checkAdd(10, 1, allFriendsOfManager = true)))
        // AC-CHT-002-02.
        assertEquals("not_friend", reason(GroupChats.checkAdd(3, 1, allFriendsOfManager = false)))
        assertEquals("nobody", reason(GroupChats.checkAdd(3, 0, allFriendsOfManager = true)))
        assertEquals("BR-CHT-005", rule(GroupChats.checkName(" ")))
        assertEquals("Trip", (GroupChats.checkName(" Trip ") as RuleResult.Ok).value)
        assertEquals("BR-CHT-005", rule(GroupChats.checkManage("ana", "luis")))
        assertIs<RuleResult.Ok<Unit>>(GroupChats.checkManage("ana", "ana"))
    }

    @Test
    fun `AC-CHT-002-04 the longest-standing member takes over`() {
        assertEquals("luis", GroupChats.nextManager(listOf("ana", "luis", "marta"), "ana"))
        assertNull(GroupChats.nextManager(listOf("ana"), "ana"))
    }

    @Test
    fun `BR-CHT-008 pending messages go in the order written, waiting ones when their time comes`() {
        val now = t("2026-03-10T10:00:30Z")
        val messages = listOf(
            PendingMessage("b", 2, PendingState.PENDING),
            PendingMessage("a", 1, PendingState.PENDING),
            PendingMessage("w", 5, PendingState.WAITING, waitUntil = t("2026-03-10T10:00:40Z")),
            PendingMessage("x", 3, PendingState.NOT_SENT),
            PendingMessage("v", 4, PendingState.WAITING, waitUntil = t("2026-03-10T10:00:30Z")),
            PendingMessage("c", 6, PendingState.PENDING),
        )
        // A message still waiting holds back the ones written after it.
        assertEquals(listOf("a", "b", "v"), PendingMessages.due(messages, now).map { it.id })
        assertEquals(listOf("a", "b", "v", "w", "c"), PendingMessages.due(messages, t("2026-03-10T10:00:40Z")).map { it.id })
        assertEquals(false, PendingMessages.canChange(messages[3]))
        assertEquals(true, PendingMessages.canChange(messages[0]))
    }

    @Test
    fun `BR-CHT-008 a waiting message without a time goes at once`() {
        val now = t("2026-03-10T10:00:30Z")
        assertEquals(listOf("w"), PendingMessages.due(listOf(PendingMessage("w", 1, PendingState.WAITING)), now).map { it.id })
    }
}
