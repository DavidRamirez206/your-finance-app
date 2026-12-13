package com.yourfinanceapp.rules.sharing

import com.yourfinanceapp.rules.RuleResult
import java.time.Duration
import java.time.Instant

/** The kinds of shared thing that use the common membership (ADR-0030). */
enum class ShareKind(val code: String) {
    LIST("list"),
    GROUP("group"),
    ACCOUNT("account"),
    GOAL("goal"),
    SHARED_PLAN("shared_plan"),

    /** DEC-210: a savings challenge between friends. */
    CHALLENGE("challenge");

    companion object {
        fun of(code: String?): ShareKind? = entries.firstOrNull { it.code == code }
    }
}

/** What the owner's invitation of one friend meets (BR-SHR-001 to BR-SHR-003). */
data class InvitationContext(
    val inviterIsOwner: Boolean,
    val toSelf: Boolean,
    val isFriend: Boolean,
    val blockedEitherWay: Boolean,
    val alreadyMember: Boolean,
    val alreadyInvited: Boolean,
    /** Owner and members plus pending invitations, before this one. */
    val people: Int,
    /** BR-SHR-008: when this person last declined an invitation to this thing; unknown on the device. */
    val lastDeclinedAt: Instant? = null,
)

/** BR-SHR-009: what the owner is warned of before leaving a thing nobody else is in. */
data class LeaveWarning(val pendingInvitations: Int)

/** BR-SHR-001 to BR-SHR-004: invitations, answers and succession of every shared thing. */
object Memberships {
    /** BR-SHR-002: people of one thing, the owner and pending invitations included. */
    const val MAX_PEOPLE = 10

    /** BR-SHR-008: a decline holds back a new invitation to the same thing for this long. */
    val WAIT_AFTER_DECLINE: Duration = Duration.ofDays(7)

    /** BR-SHR-001 to BR-SHR-003 and BR-SHR-008, checked in this order. */
    fun checkInvite(context: InvitationContext, now: Instant): RuleResult<Unit> = when {
        !context.inviterIsOwner -> RuleResult.rejected("BR-SHR-001", "not_owner")
        context.toSelf -> RuleResult.rejected("BR-SHR-001", "self")
        context.blockedEitherWay -> RuleResult.rejected("BR-SHR-003", "unavailable")
        !context.isFriend -> RuleResult.rejected("BR-SHR-003", "not_friend")
        context.alreadyMember -> RuleResult.rejected("BR-SHR-001", "already_member")
        context.alreadyInvited -> RuleResult.rejected("BR-SHR-001", "already_invited")
        context.lastDeclinedAt != null && now.isBefore(context.lastDeclinedAt.plus(WAIT_AFTER_DECLINE)) ->
            RuleResult.rejected("BR-SHR-008", "declined_recently")
        context.people >= MAX_PEOPLE -> RuleResult.rejected("BR-SHR-002", "full")
        else -> RuleResult.ok(Unit)
    }

    /** BR-GRP-004: groups a user belongs to, as owner or member. */
    const val MAX_GROUPS = 5

    /** BR-GRP-004: joining one more group with [groups] already. */
    fun checkJoinGroup(groups: Int): RuleResult<Unit> =
        if (groups < MAX_GROUPS) RuleResult.ok(Unit) else RuleResult.rejected("BR-GRP-004", "too_many_groups")

    /**
     * BR-SHR-008: how an invitation's state reads for [viewerIsInvitee]: a decline is `closed` to everyone
     * but the invitee.
     */
    fun visibleState(state: String, viewerIsInvitee: Boolean): String =
        if (state == "declined" && !viewerIsInvitee) "closed" else state

    /**
     * BR-SHR-009: the warning before [userId] leaves, or null when it is not needed: only for the owner of a
     * thing whose [members] (owner included, as `user id to role`) are the owner alone.
     */
    fun leaveWarning(userId: String, members: List<Pair<String, String>>, pendingInvitations: Int): LeaveWarning? =
        if (members.size == 1 && members.single() == (userId to "owner")) LeaveWarning(pendingInvitations) else null

    /** BR-SHR-001: only a pending invitation changes, once. */
    fun checkAnswer(state: String): RuleResult<Unit> =
        if (state == "pending") RuleResult.ok(Unit) else RuleResult.rejected("BR-SHR-001", "not_pending")

    /**
     * BR-SHR-004: who owns the thing when the owner leaves: the member who accepted earliest (ties by id, so
     * every server agrees), or nobody when no member is left and the thing is deleted.
     */
    fun successor(members: List<Pair<String, Instant>>): String? =
        members.minWithOrNull(compareBy<Pair<String, Instant>>({ it.second }, { it.first }))?.first
}
