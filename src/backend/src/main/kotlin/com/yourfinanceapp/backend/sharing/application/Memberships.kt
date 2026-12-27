package com.yourfinanceapp.backend.sharing.application

import com.yourfinanceapp.backend.common.web.Outcome
import com.yourfinanceapp.backend.groups.application.PendingSharesCancelled
import com.yourfinanceapp.backend.planned.application.SharedPlanHandOver
import com.yourfinanceapp.backend.common.web.done
import com.yourfinanceapp.backend.common.web.refused
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.account.JointAccounts
import com.yourfinanceapp.rules.goal.Challenges
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.sharing.InvitationContext
import com.yourfinanceapp.rules.sharing.Memberships as Rules
import com.yourfinanceapp.rules.sharing.ShareKind
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** A shared thing: its kind and its id (ADR-0030). */
data class Thing(val kind: String, val id: UUID)

/** An invitation as its two people and its thing. */
data class InvitationParties(val thing: Thing, val inviterId: UUID, val inviteeId: UUID)

/**
 * Invitations, answers, leaving and removing members of every shared thing (FR-SHR-001 to FR-SHR-003).
 * Each function runs in the caller's transaction as the current user, which has already locked the users
 * and the thing involved; row level security and the database triggers check everything again.
 */
@Component
class Memberships(private val events: ApplicationEventPublisher, private val sharedPlans: SharedPlanHandOver) {

    /** Kinds whose domain is built: their things exist in the database (`app.share_table`). */
    fun available(kind: String?): Boolean = ShareKind.of(kind) in setOf(ShareKind.LIST, ShareKind.GROUP, ShareKind.ACCOUNT, ShareKind.CHALLENGE)

    /**
     * FR-ACC-016, BR-ACC-018: the owner's first invitation to an account makes it shared: the owner becomes
     * its owner member. Debt accounts, accounts shared with a group and those with pockets are refused.
     */
    private fun shareAccount(db: JdbcClient, account: UUID): Outcome<Unit> {
        data class Row(val type: AccountType, val owned: Boolean, val grouped: Boolean, val pockets: Int)
        val row = db.sql(
            "select type, user_id = app.current_user_id(), exists (select 1 from app.grp_shared_account g where g.account_id = a.id), (select count(*) from app.pocket p where p.account_id = a.id) from app.account a where id = ?",
        ).param(account).query { rs, _ -> Row(AccountType.fromCode(rs.getString(1)), rs.getBoolean(2), rs.getBoolean(3), rs.getInt(4)) }.list().firstOrNull()
            ?: return refused("BR-SHR-001", "not_found", notFound = true)
        if (!row.owned) return done(Unit)
        (JointAccounts.checkShareable(row.type, row.grouped, row.pockets) as? RuleResult.Rejected)?.let { return refused(it.violation.ruleId, it.violation.detail) }
        db.sql("select app.share_account(?)").param(account).query { _, _ -> 0 }.list()
        return done(Unit)
    }

    /** FR-SHR-007: the system adds [event] of [author] to the activity of [thing]. */
    private fun post(db: JdbcClient, thing: Thing, author: UUID, event: String) {
        db.sql("select app.post_event(?, ?, ?, ?)").params(thing.kind, thing.id, author, event).query { _, _ -> 0 }.list()
    }

    fun parties(db: JdbcClient, invitationId: UUID): InvitationParties? =
        db.sql("select kind, thing_id, inviter_id, invitee_id from app.invitation where id = ?").param(invitationId).query { rs, _ ->
            InvitationParties(Thing(rs.getString(1), rs.getObject(2, UUID::class.java)), rs.getObject(3, UUID::class.java), rs.getObject(4, UUID::class.java))
        }.list().firstOrNull()

    /** Everyone in the thing (the owner included), as the current user sees it. */
    fun members(db: JdbcClient, thing: Thing): Set<UUID> =
        db.sql("select user_id from app.membership where kind = ? and thing_id = ?").params(thing.kind, thing.id).query(UUID::class.java).set()

    /** FR-SHR-001, BR-SHR-001 to BR-SHR-003: all the friends are invited, or none. */
    fun invite(db: JdbcClient, userId: UUID, thing: Thing, invitees: List<UUID>): Outcome<List<UUID>> {
        if (!available(thing.kind)) return refused("BR-SHR-001", "kind")
        if (invitees.isEmpty()) return refused("BR-SHR-001", "nobody")
        if (thing.kind == ShareKind.ACCOUNT.code) (shareAccount(db, thing.id) as? Outcome.Refused)?.let { return it }
        val members = members(db, thing)
        if (userId !in members) return refused("BR-SHR-001", "not_found", notFound = true)
        val owner = isOwner(db, thing)
        val now = db.sql("select now()").query(java.sql.Timestamp::class.java).single().toInstant()
        var people = members.size + db.sql("select count(*) from app.invitation where kind = ? and thing_id = ? and state = 'pending'")
            .params(thing.kind, thing.id).query(Int::class.java).single()
        for (invitee in invitees.distinct()) {
            val context = InvitationContext(
                inviterIsOwner = owner, toSelf = invitee == userId,
                isFriend = db.sql("select app.is_friend(?)").param(invitee).query(Boolean::class.java).single(),
                blockedEitherWay = db.sql("select app.is_blocked_between(?, ?)").params(userId, invitee).query(Boolean::class.java).single(),
                alreadyMember = invitee in members,
                alreadyInvited = db.sql("select exists (select 1 from app.invitation where kind = ? and thing_id = ? and invitee_id = ? and state = 'pending')")
                    .params(thing.kind, thing.id, invitee).query(Boolean::class.java).single(),
                people = people,
                lastDeclinedAt = db.sql(
                    "select max(answered_at) from app.invitation where kind = ? and thing_id = ? and invitee_id = ? and state = 'declined'",
                ).params(thing.kind, thing.id, invitee).query(java.sql.Timestamp::class.java).optional().orElse(null)?.toInstant(),
            )
            (Rules.checkInvite(context, now) as? RuleResult.Rejected)?.let { return refused(it.violation.ruleId, it.violation.detail) }
            people++
        }
        val ids = invitees.distinct().map { invitee ->
            UUID.randomUUID().also { id ->
                db.sql("insert into app.invitation (id, kind, thing_id, inviter_id, invitee_id) values (?, ?, ?, ?, ?)")
                    .params(id, thing.kind, thing.id, userId, invitee).update()
                events.publishEvent(InvitationSent(id, thing, userId, invitee, members - userId))
            }
        }
        return done(ids)
    }

    /**
     * FR-SHR-002: the invitee accepts (and is a member from now) or declines. A challenge is accepted only
     * with a goal, through JoinChallenge ([joining], FR-GOL-010).
     */
    fun answer(db: JdbcClient, userId: UUID, invitationId: UUID, accept: Boolean, joining: Boolean = false): Outcome<Unit> {
        val (thing, inviter, invitee) = parties(db, invitationId) ?: return refused("BR-SHR-001", "not_found", notFound = true)
        if (invitee != userId) return refused("BR-SHR-001", "not_found", notFound = true)
        if (accept && thing.kind == ShareKind.CHALLENGE.code && !joining) return refused(Challenges.RULE, "goal_needed")
        val state = db.sql("select state from app.invitation where id = ? for update").param(invitationId).query(String::class.java).single()
        (Rules.checkAnswer(state) as? RuleResult.Rejected)?.let { return refused(it.violation.ruleId, it.violation.detail) }
        if (accept && thing.kind == ShareKind.GROUP.code) {
            val groups = db.sql("select count(*) from app.membership where user_id = ? and kind = 'group'").param(userId).query(Int::class.java).single()
            (Rules.checkJoinGroup(groups) as? RuleResult.Rejected)?.let { return refused(it.violation.ruleId, it.violation.detail) }
        }
        db.sql("update app.invitation set state = ?, answered_at = now() where id = ?").params(if (accept) "accepted" else "declined", invitationId).update()
        if (accept) {
            db.sql("insert into app.membership (kind, thing_id, user_id) values (?, ?, ?)").params(thing.kind, thing.id, userId).update()
            post(db, thing, userId, "joined")
        }
        // The members (the inviter among them) learn the answer; the invitation itself shows it to the inviter.
        val members = members(db, thing) + inviter - userId
        events.publishEvent(InvitationAnswered(invitationId, thing, inviter, userId, accept, members))
        return done(Unit)
    }

    /** BR-SHR-001: the owner cancels a pending invitation; the invitee can no longer accept it. */
    fun cancel(db: JdbcClient, userId: UUID, invitationId: UUID): Outcome<Unit> {
        val (thing, inviter, invitee) = parties(db, invitationId) ?: return refused("BR-SHR-001", "not_found", notFound = true)
        if (inviter != userId && !isOwner(db, thing)) return refused("BR-SHR-001", "not_owner")
        val changed = db.sql("update app.invitation set state = 'cancelled', answered_at = now() where id = ? and state = 'pending'").param(invitationId).update()
        if (changed == 0) return refused("BR-SHR-001", "not_pending")
        events.publishEvent(MembershipChanged(thing, members(db, thing) + invitee - userId))
        return done(Unit)
    }

    /** FR-SHR-003, BR-SHR-004: the current user leaves; an owner's thing passes to the longest-standing member. */
    fun leave(db: JdbcClient, userId: UUID, thing: Thing): Outcome<Unit> {
        if (!available(thing.kind)) return refused("BR-SHR-001", "kind")
        val members = members(db, thing)
        if (userId !in members) return refused("BR-SHR-001", "not_found", notFound = true)
        // BR-GOL-007: the creator of a challenge cancels it instead of leaving.
        if (thing.kind == ShareKind.CHALLENGE.code) {
            (Challenges.checkLeave(isOwner(db, thing)) as? RuleResult.Rejected)?.let { return refused(it.violation.ruleId, it.violation.detail) }
        }
        if (thing.kind == ShareKind.ACCOUNT.code) {
            // BR-ACC-026 (DEC-137): their planned payments on the account with occurrences still pending.
            // Shared fixed expenses do not count: they pass to the account's new owner (DEC-148).
            val active = db.sql(
                "select count(*) from app.planned_payment p where p.user_id = ? and p.account_id = ? and p.split is null " +
                    "and exists (select 1 from app.occurrence o where o.planned_payment_id = p.id and o.state = 'pending')",
            ).params(userId, thing.id).query(Int::class.java).single()
            (JointAccounts.checkLeave(active) as? RuleResult.Rejected)?.let {
                return refused(it.violation.ruleId, it.violation.detail, details = mapOf("plannedPayments" to active))
            }
        }
        if (members.size > 1) post(db, thing, userId, "left")
        val payers = pendingSharePayers(db, thing, userId)
        val name = thingName(db, thing)
        val person = db.sql("select first_name || ' ' || last_name from app.app_user where id = ?").param(userId).query(String::class.java).single()
        val handed = if (thing.kind == ShareKind.ACCOUNT.code) sharedPlans.before(db, thing.id) else emptyList()
        db.sql("select app.leave(?, ?)").params(thing.kind, thing.id).query { _, _ -> 0 }.list()
        sharedPlans.after(handed)
        events.publishEvent(MembershipChanged(thing, members - userId))
        // BR-SHP-004: whoever stays learns of the departure; nobody is left when the thing was deleted.
        events.publishEvent(MemberLeft(thing, name, person, members - userId))
        if (payers.isNotEmpty()) events.publishEvent(PendingSharesCancelled(thing.id, userId, payers))
        return done(Unit)
    }

    /** FR-SHR-003: the owner removes a member; what the member contributed stays. */
    fun remove(db: JdbcClient, userId: UUID, thing: Thing, member: UUID): Outcome<Unit> {
        if (!available(thing.kind)) return refused("BR-SHR-001", "kind")
        val members = members(db, thing)
        if (userId !in members) return refused("BR-SHR-001", "not_found", notFound = true)
        if (!isOwner(db, thing)) return refused("BR-SHR-001", "not_owner")
        if (member == userId) return refused("BR-SHR-001", "self")
        if (member !in members) return refused("BR-SHR-001", "not_member")
        post(db, thing, member, "left")
        val payers = pendingSharePayers(db, thing, member)
        // The only owner is the user, who does not remove themselves: the member is a member.
        db.sql("delete from app.membership where kind = ? and thing_id = ? and user_id = ?").params(thing.kind, thing.id, member).update()
        events.publishEvent(MembershipChanged(thing, members - userId))
        events.publishEvent(AccessRemoved(thing, thingName(db, thing), member))
        if (payers.isNotEmpty()) events.publishEvent(PendingSharesCancelled(thing.id, member, payers))
        return done(Unit)
    }

    /** DEC-139: in a group, who asked [member] for a share they have not answered; it is cancelled when they go. */
    private fun pendingSharePayers(db: JdbcClient, thing: Thing, member: UUID): Set<UUID> =
        db.sql("select app.pending_share_payers(?, ?) where ? = 'group'").params(thing.id, member, thing.kind).query(UUID::class.java).set()

    /** The thing's name; it exists while someone is in it. */
    private fun thingName(db: JdbcClient, thing: Thing): String =
        db.sql("select coalesce(app.thing_name(?, ?), '')").params(thing.kind, thing.id).query(String::class.java).single()

    private fun isOwner(db: JdbcClient, thing: Thing): Boolean =
        db.sql("select app.is_owner(?, ?)").params(thing.kind, thing.id).query(Boolean::class.java).single()
}
