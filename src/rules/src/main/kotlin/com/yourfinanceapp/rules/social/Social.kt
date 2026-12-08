package com.yourfinanceapp.rules.social

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.Search
import java.time.Duration
import java.time.Instant

/**
 * BR-SOC-001: the user search. Fragments follow the search rule of the whole app (BR-XCT-012, DEC-092)
 * over first name, last name and username; results come [PAGE_SIZE] at a time, ordered by username, and a
 * user makes at most [PER_MINUTE] searches a minute.
 */
object UserSearch {
    const val PAGE_SIZE = 20
    const val PER_MINUTE = 30

    /** The fragments the database matches, each a substring of a name or the username. */
    fun fragments(query: String): List<String> = Search.fragments(query)

    /** BR-SOC-001: [searchesInLastMinute] already made in the last 60 seconds, this one not counted. */
    fun allows(searchesInLastMinute: Int): RuleResult<Unit> =
        if (searchesInLastMinute < PER_MINUTE) RuleResult.ok(Unit) else RuleResult.rejected("BR-SOC-001", "too_many_searches")

    /** BR-SOC-001: the reference match the database query is tested against. */
    fun matches(query: String, firstName: String, lastName: String, username: String): Boolean =
        Search.matches(query, listOf(firstName, lastName, username))
}

/** What stands between two users when one of them sends a friend request. */
data class FriendRequestContext(
    val toSelf: Boolean,
    val blockedEitherWay: Boolean,
    val alreadyFriends: Boolean,
    val pendingEitherWay: Boolean,
    /** When the receiver last declined a request of this sender, if ever. */
    val lastDeclinedAt: Instant?,
)

/**
 * BR-SOC-003: at most one pending request between two users; none to oneself, to a friend, or where either
 * blocked the other; after a decline the sender waits [WAIT_AFTER_DECLINE] from the decline.
 */
object FriendRequests {
    val WAIT_AFTER_DECLINE: Duration = Duration.ofDays(7)

    fun checkSend(context: FriendRequestContext, now: Instant): RuleResult<Unit> = when {
        context.toSelf -> RuleResult.rejected("BR-SOC-003", "self")
        // A block is never named: the answer is the one of a user that cannot be reached.
        context.blockedEitherWay -> RuleResult.rejected("BR-SOC-003", "unavailable")
        context.alreadyFriends -> RuleResult.rejected("BR-SOC-003", "already_friends")
        context.pendingEitherWay -> RuleResult.rejected("BR-SOC-003", "pending")
        context.lastDeclinedAt != null && now.isBefore(context.lastDeclinedAt.plus(WAIT_AFTER_DECLINE)) ->
            RuleResult.rejected("BR-SOC-003", "declined_recently")
        else -> RuleResult.ok(Unit)
    }
}

/** BR-SOC-006: the reasons of a report. */
enum class ReportReason(val code: String) {
    SPAM("spam"),
    HARASSMENT("harassment"),
    SEXUAL_OR_VIOLENT("sexual_or_violent"),
    IMPERSONATION("impersonation"),
    OTHER("other"),
    ;

    companion object {
        fun fromCode(code: String?): ReportReason? = entries.firstOrNull { it.code == code }
    }
}

/** A report ready to store: reason and optional text, trimmed. */
data class Report(val reason: ReportReason, val text: String?)

/** BR-SOC-006: one reason; an optional text of up to [TEXT_MAX] characters, also for "other". */
object Reports {
    const val TEXT_MAX = 500

    fun check(reason: String?, text: String?): RuleResult<Report> {
        val checked = ReportReason.fromCode(reason) ?: return RuleResult.rejected("BR-SOC-006", "reason")
        val trimmed = when (val checked = com.yourfinanceapp.rules.text.TextLimits.checkOptional(text, TEXT_MAX, "BR-SOC-006")) {
            is RuleResult.Ok -> checked.value
            is RuleResult.Rejected -> return if (com.yourfinanceapp.rules.text.TextLimits.isTextRule(checked.violation.ruleId)) checked else RuleResult.rejected("BR-SOC-006", "text")
        }
        return RuleResult.ok(Report(checked, trimmed))
    }
}

/** BR-SOC-007: the chat needs the current version of the terms of use accepted. */
object TermsOfUse {
    fun mustAccept(acceptedVersion: Int?, currentVersion: Int): Boolean = acceptedVersion == null || acceptedVersion < currentVersion

    fun checkAcceptance(version: Int, currentVersion: Int): RuleResult<Int> =
        if (version == currentVersion) RuleResult.ok(version) else RuleResult.rejected("BR-SOC-007", "version")
}
