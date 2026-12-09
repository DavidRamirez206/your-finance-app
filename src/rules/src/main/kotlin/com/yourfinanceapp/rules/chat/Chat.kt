package com.yourfinanceapp.rules.chat

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.social.TermsOfUse
import com.yourfinanceapp.rules.text.TextKind
import com.yourfinanceapp.rules.text.TextLimits
import java.time.Duration
import java.time.Instant

/** The three kinds of chat (DEC-110). */
enum class ChatKind(val code: String) {
    DIRECT("direct"),
    GROUP("group"),
    MEMBERSHIP("membership"),
    ;

    companion object {
        fun fromCode(code: String): ChatKind = entries.first { it.code == code }
    }
}

/** What decides whether a user writes in a chat (BR-CHT-004, BR-SOC-007). */
data class WriteContext(
    val kind: ChatKind,
    /** A participant of the group chat or a member of the shared thing; for a one-to-one chat, one of the two. */
    val participant: Boolean,
    /** One-to-one only: the two are friends. */
    val friends: Boolean = false,
    /** One-to-one only: either blocked the other. */
    val blocked: Boolean = false,
    val acceptedTermsVersion: Int?,
    val currentTermsVersion: Int,
)

/** Chat messages (BR-CHT-001 to BR-CHT-004, BR-CHT-007, DEC-155). */
object ChatMessages {
    /** BR-CHT-003: the author changes a message during 15 minutes after the server received it. */
    val EDIT_WINDOW: Duration = Duration.ofMinutes(15)

    /** BR-CHT-002: at most 30 messages in any 60 seconds, across all chats, by the server's clock. */
    const val LIMIT = 30
    val LIMIT_WINDOW: Duration = Duration.ofSeconds(60)

    /** DEC-157: the socket refreshes the chat on screen this often; a presence older than [PRESENCE_TTL] stops counting. */
    val PRESENCE_REFRESH: Duration = Duration.ofSeconds(30)
    val PRESENCE_TTL: Duration = PRESENCE_REFRESH.multipliedBy(2)

    /** DEC-157: the hidden text of a deleted message is kept this long for reports. */
    val DELETED_TEXT_KEPT: Duration = Duration.ofDays(30)

    /** BR-CHT-001: 1 to 1,000 code points after trimming, with the text rules of BR-XCT-020. */
    fun checkText(text: String): RuleResult<String> = TextLimits.checkRequired(text, TextLimits.MESSAGE, "BR-CHT-001", TextKind.NOTE)

    /** BR-SOC-007 then BR-CHT-004: whether the user may open and write in the chat. */
    fun checkWrite(context: WriteContext): RuleResult<Unit> = when {
        TermsOfUse.mustAccept(context.acceptedTermsVersion, context.currentTermsVersion) -> RuleResult.rejected("BR-SOC-007", "terms")
        !context.participant -> RuleResult.rejected("BR-CHT-004", "not_participant")
        context.kind == ChatKind.DIRECT && context.blocked -> RuleResult.rejected("BR-CHT-004", "blocked")
        context.kind == ChatKind.DIRECT && !context.friends -> RuleResult.rejected("BR-CHT-004", "not_friends")
        else -> RuleResult.ok(Unit)
    }

    /**
     * BR-CHT-002: the seconds the next message has to wait, or 0 when it can go now. [recent] are the times
     * the server received the user's messages; the window moves with [now].
     */
    fun waitSeconds(recent: Collection<Instant>, now: Instant): Long {
        val inWindow = recent.filter { it.isAfter(now.minus(LIMIT_WINDOW)) }.sorted()
        if (inWindow.size < LIMIT) return 0
        val freesAt = inWindow[inWindow.size - LIMIT].plus(LIMIT_WINDOW)
        val millis = Duration.between(now, freesAt).toMillis()
        return maxOf(1L, (millis + 999) / 1000)
    }

    /** BR-CHT-003: only the author, only an undeleted message, only during 15 minutes after its receipt. */
    fun checkChange(authorId: String?, userId: String, receivedAt: Instant, deleted: Boolean, now: Instant): RuleResult<Unit> = when {
        authorId != userId -> RuleResult.rejected("BR-CHT-003", "not_author")
        deleted -> RuleResult.rejected("BR-CHT-003", "deleted")
        !now.isBefore(receivedAt.plus(EDIT_WINDOW)) -> RuleResult.rejected("BR-CHT-003", "too_late")
        else -> RuleResult.ok(Unit)
    }
}

/** Free group chats (BR-CHT-005). */
object GroupChats {
    /** People in a group chat, the creator included. */
    const val MAX_PEOPLE = 10

    fun checkName(name: String): RuleResult<String> = TextLimits.checkRequired(name, TextLimits.NAME, "BR-CHT-005")

    /** The manager adds only their own friends, up to 10 people. */
    fun checkAdd(peopleNow: Int, adding: Int, allFriendsOfManager: Boolean): RuleResult<Unit> = when {
        adding <= 0 -> RuleResult.rejected("BR-CHT-005", "nobody")
        !allFriendsOfManager -> RuleResult.rejected("BR-CHT-005", "not_friend")
        peopleNow + adding > MAX_PEOPLE -> RuleResult.rejected("BR-CHT-005", "full")
        else -> RuleResult.ok(Unit)
    }

    /** Only the manager renames the chat and removes people. */
    fun checkManage(managerId: String?, userId: String): RuleResult<Unit> =
        if (managerId == userId) RuleResult.ok(Unit) else RuleResult.rejected("BR-CHT-005", "not_manager")

    /** When the manager leaves, the longest-standing member takes over; null when nobody is left. */
    fun nextManager(membersByJoin: List<String>, leaving: String): String? = membersByJoin.firstOrNull { it != leaving }
}

/** State of a message written on the device (BR-CHT-008). */
enum class PendingState { PENDING, WAITING, NOT_SENT }

/** A message on the device that the server has not stored yet. */
data class PendingMessage(val id: String, val writtenAt: Long, val state: PendingState, val waitUntil: Instant? = null)

/** BR-CHT-008: messages written without a connection go in the order written, each on its own. */
object PendingMessages {
    /**
     * The messages to send now, in the order written: pending ones and waiting ones whose time came, up to
     * the first one still waiting, so a later message never goes before it. "Not sent" ones are skipped.
     */
    fun due(messages: Collection<PendingMessage>, now: Instant): List<PendingMessage> = messages
        .filter { it.state != PendingState.NOT_SENT }
        .sortedBy { it.writtenAt }
        .takeWhile { it.state == PendingState.PENDING || !now.isBefore(it.waitUntil ?: now) }

    /** Until it is sent, a message can be changed or removed on the device; not one marked "Not sent". */
    fun canChange(message: PendingMessage): Boolean = message.state != PendingState.NOT_SENT
}
