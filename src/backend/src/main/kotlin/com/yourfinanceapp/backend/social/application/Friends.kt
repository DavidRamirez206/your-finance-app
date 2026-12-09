package com.yourfinanceapp.backend.social.application

import com.yourfinanceapp.backend.common.web.Outcome
import com.yourfinanceapp.backend.common.web.done
import com.yourfinanceapp.backend.common.web.refused
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.social.FriendRequestContext
import com.yourfinanceapp.rules.social.FriendRequests
import com.yourfinanceapp.rules.social.Reports
import com.yourfinanceapp.rules.social.TermsOfUse
import com.yourfinanceapp.rules.social.UserSearch
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** Public fields of a user (BR-SOC-002). */
data class PublicUser(
    val id: UUID,
    val username: String,
    val firstName: String,
    val lastName: String,
    val profileIcon: String,
    val photoVersion: Int?,
)

/** A page of the user search. */
data class SearchPage(val users: List<PublicUser>, val more: Boolean)

/** How the current user stands with another one, with the pending request when there is one. */
data class Relation(val state: String, val requestId: UUID?)

/**
 * Search, profiles, friend requests, friends, blocks, reports and terms of use (FR-SOC-001 to FR-SOC-008).
 * Every function runs inside the caller's transaction as the current user; writes that the other user
 * also sees run in a transaction that locks both users ([com.yourfinanceapp.backend.common.db.UserTransaction.runForPair]).
 */
@Component
class Friends(
    private val events: ApplicationEventPublisher,
    @Value("\${yfa.chat.terms-version:1}") private val termsVersion: Int,
) {
    private fun now(db: JdbcClient): Instant = db.sql("select now()").query(Timestamp::class.java).single().toInstant()

    private fun publicUsers(db: JdbcClient, sql: String, vararg params: Any): List<PublicUser> =
        db.sql(sql).params(*params).query { rs, _ ->
            PublicUser(
                rs.getObject("id", UUID::class.java), rs.getString("username"), rs.getString("first_name"),
                rs.getString("last_name"), rs.getString("profile_icon"), rs.getObject("profile_photo_version") as Int?,
            )
        }.list()

    /** FR-SOC-001, BR-SOC-001: an empty query lists nobody; every non-empty one counts against the limit. */
    fun search(db: JdbcClient, userId: UUID, query: String, page: Int): Outcome<SearchPage> {
        val fragments = UserSearch.fragments(query)
        if (fragments.isEmpty()) return done(SearchPage(emptyList(), false))
        db.sql("delete from app.user_search where user_id = ? and searched_at < now() - interval '1 day'").param(userId).update()
        val recent = db.sql("select count(*) from app.user_search where user_id = ? and searched_at > now() - interval '1 minute'")
            .param(userId).query(Int::class.java).single()
        if (UserSearch.allows(recent) is RuleResult.Rejected) return refused("BR-SOC-001", "too_many_searches")
        db.sql("insert into app.user_search (user_id) values (?)").param(userId).update()
        val size = UserSearch.PAGE_SIZE
        val found = publicUsers(
            // Fragments never hold spaces, so one text carries them all.
            db, "select * from app.search_users(string_to_array(?, ' '), ?, ?)",
            fragments.joinToString(" "), size + 1, page.coerceAtLeast(0) * size,
        )
        return done(SearchPage(found.take(size), found.size > size))
    }

    /** FR-SOC-002, BR-SOC-002: nothing for a user blocked either way. */
    fun profile(db: JdbcClient, userId: UUID, other: UUID): Outcome<Pair<PublicUser, Relation>> {
        val user = publicUsers(db, "select * from app.public_user(?)", other).firstOrNull() ?: return refused("BR-SOC-002", "unavailable", notFound = true)
        return done(user to relation(db, userId, other))
    }

    private fun relation(db: JdbcClient, userId: UUID, other: UUID): Relation {
        if (userId == other) return Relation("self", null)
        if (isFriend(db, other)) return Relation("friend", null)
        val pending = db.sql("select id, sender_id from app.friend_request where state = 'pending' and ((sender_id = ? and receiver_id = ?) or (sender_id = ? and receiver_id = ?))")
            .params(userId, other, other, userId)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }.list().firstOrNull()
            ?: return Relation("none", null)
        return Relation(if (pending.second == userId) "request_sent" else "request_received", pending.first)
    }

    private fun isFriend(db: JdbcClient, other: UUID): Boolean = db.sql("select app.is_friend(?)").param(other).query(Boolean::class.java).single()

    private fun blockedBetween(db: JdbcClient, a: UUID, b: UUID): Boolean =
        db.sql("select app.is_blocked_between(?, ?)").params(a, b).query(Boolean::class.java).single()

    /** FR-SOC-003, BR-SOC-003. An unknown user gets the answer of a blocked one. */
    fun send(db: JdbcClient, userId: UUID, other: UUID): Outcome<UUID> {
        val exists = db.sql("select app.username_of(?) is not null").param(other).query(Boolean::class.java).single()
        if (!exists) return refused("BR-SOC-003", "unavailable")
        val pending = db.sql("select exists (select 1 from app.friend_request where state = 'pending' and ((sender_id = ? and receiver_id = ?) or (sender_id = ? and receiver_id = ?)))")
            .params(userId, other, other, userId).query(Boolean::class.java).single()
        val declinedAt = db.sql("select max(answered_at) from app.friend_request where sender_id = ? and receiver_id = ? and state = 'declined'")
            .params(userId, other).query { rs, _ -> rs.getTimestamp(1)?.toInstant() }.list().single()
        val context = FriendRequestContext(
            toSelf = userId == other, blockedEitherWay = blockedBetween(db, userId, other),
            alreadyFriends = userId != other && isFriend(db, other), pendingEitherWay = pending, lastDeclinedAt = declinedAt,
        )
        (FriendRequests.checkSend(context, now(db)) as? RuleResult.Rejected)?.let { return refused(it.violation.ruleId, it.violation.detail) }
        val id = UUID.randomUUID()
        db.sql("insert into app.friend_request (id, sender_id, receiver_id) values (?, ?, ?)").params(id, userId, other).update()
        events.publishEvent(FriendRequestSent(id, userId, other))
        return done(id)
    }

    /** The two users of a request the current user takes part in, to lock both before changing it. */
    fun partiesOf(db: JdbcClient, requestId: UUID): Pair<UUID, UUID>? =
        db.sql("select sender_id, receiver_id from app.friend_request where id = ?").param(requestId)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }.list().firstOrNull()

    /** FR-SOC-004, BR-SOC-003: accepting makes both friends and tells the sender; declining tells nobody. */
    fun answer(db: JdbcClient, userId: UUID, requestId: UUID, accept: Boolean): Outcome<Unit> {
        val (sender, receiver, state) = db.sql("select sender_id, receiver_id, state from app.friend_request where id = ? for update").param(requestId)
            .query { rs, _ -> Triple(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getString(3)) }.list().firstOrNull()
            ?: return refused("BR-SOC-003", "not_found", notFound = true)
        if (receiver != userId || state != "pending") return refused("BR-SOC-003", "not_pending")
        db.sql("update app.friend_request set state = ?, answered_at = now() where id = ?").params(if (accept) "accepted" else "declined", requestId).update()
        if (accept) {
            db.sql("insert into app.friendship (id, user_low, user_high) values (?, least(?::uuid, ?::uuid), greatest(?::uuid, ?::uuid)) on conflict (user_low, user_high) do nothing")
                .params(UUID.randomUUID(), sender, receiver, sender, receiver).update()
            events.publishEvent(FriendRequestAccepted(requestId, sender, receiver))
        } else {
            events.publishEvent(FriendRequestDeclined(requestId, sender))
        }
        return done(Unit)
    }

    /** FR-SOC-003: the sender cancels a pending request. */
    fun cancel(db: JdbcClient, userId: UUID, requestId: UUID): Outcome<Unit> {
        val receiver = db.sql("update app.friend_request set state = 'cancelled', answered_at = now() where id = ? and sender_id = ? and state = 'pending' returning receiver_id")
            .params(requestId, userId).query(UUID::class.java).list().firstOrNull() ?: return refused("BR-SOC-003", "not_pending")
        events.publishEvent(FriendRequestCancelled(requestId, receiver))
        return done(Unit)
    }

    /** FR-SOC-005, BR-SOC-004: the friendship ends for both; what they share stays. */
    fun unfriend(db: JdbcClient, userId: UUID, other: UUID): Outcome<Unit> {
        if (endFriendship(db, userId, other)) events.publishEvent(FriendshipEnded(userId, other))
        return done(Unit)
    }

    private fun endFriendship(db: JdbcClient, userId: UUID, other: UUID): Boolean =
        db.sql("delete from app.friendship where user_low = least(?::uuid, ?::uuid) and user_high = greatest(?::uuid, ?::uuid)")
            .params(userId, other, userId, other).update() > 0

    /**
     * FR-SOC-006, BR-SOC-005: no friendship, no pending request and no pending invitation between them any
     * more. Group chats and shared things are not touched.
     */
    fun block(db: JdbcClient, userId: UUID, other: UUID): Outcome<Unit> {
        if (userId == other) return refused("BR-SOC-005", "self")
        db.sql("select app.username_of(?)").param(other).query(String::class.java).list().firstOrNull()
            ?: return refused("BR-SOC-005", "not_found", notFound = true)
        db.sql("insert into app.user_block (id, blocker_id, blocked_id) values (?, ?, ?) on conflict (blocker_id, blocked_id) do nothing")
            .params(UUID.randomUUID(), userId, other).update()
        endFriendship(db, userId, other)
        db.sql(
            """
            update app.friend_request set state = 'cancelled', answered_at = now()
            where state = 'pending' and ((sender_id = ? and receiver_id = ?) or (sender_id = ? and receiver_id = ?))
            """,
        ).params(userId, other, other, userId).update()
        // Pending invitations to shared things between them, either way (ADR-0030).
        db.sql(
            """
            update app.invitation set state = 'cancelled', answered_at = now()
            where state = 'pending' and ((inviter_id = ? and invitee_id = ?) or (inviter_id = ? and invitee_id = ?))
            """,
        ).params(userId, other, other, userId).update()
        events.publishEvent(UserBlocked(userId, other))
        return done(Unit)
    }

    /** FR-SOC-006: unblocking does not make them friends again; nothing changes for the other user. */
    fun unblock(db: JdbcClient, userId: UUID, other: UUID): Outcome<Unit> {
        db.sql("delete from app.user_block where blocker_id = ? and blocked_id = ?").params(userId, other).update()
        return done(Unit)
    }

    /** FR-SOC-007, BR-SOC-006: stored for the product owner; the reported user is not told. */
    fun report(db: JdbcClient, userId: UUID, other: UUID, reason: String?, text: String?): Outcome<UUID> {
        val report = when (val checked = Reports.check(reason, text)) {
            is RuleResult.Rejected -> return refused(checked.violation.ruleId, checked.violation.detail)
            is RuleResult.Ok -> checked.value
        }
        if (userId == other) return refused("BR-SOC-006", "self")
        val username = db.sql("select app.username_of(?)").param(other).query(String::class.java).list().firstOrNull()
            ?: return refused("BR-SOC-006", "not_found", notFound = true)
        val id = UUID.randomUUID()
        db.sql("insert into app.user_report (id, reporter_id, reported_user_id, reported_username, reason, text) values (?, ?, ?, ?, ?, ?)")
            .params(id, userId, other, username, report.reason.code, report.text).update()
        return done(id)
    }

    /**
     * BR-SOC-006: a message of any chat the user sees, also one already deleted (DEC-155); the report keeps
     * the text as it is now, whatever happens to the message later.
     */
    fun reportMessage(db: JdbcClient, userId: UUID, messageId: UUID, reason: String?, text: String?): Outcome<UUID> {
        val report = when (val checked = Reports.check(reason, text)) {
            is RuleResult.Rejected -> return refused(checked.violation.ruleId, checked.violation.detail)
            is RuleResult.Ok -> checked.value
        }
        class Message(val author: UUID?, val body: String?)
        val message = db.sql("select author_id, body from app.chat_message where id = ? and kind = 'text'").param(messageId)
            .query { rs, _ -> Message(rs.getObject(1, UUID::class.java), rs.getString(2)) }.list().firstOrNull()
            ?: return refused("BR-SOC-006", "not_found", notFound = true)
        val author = message.author ?: return refused("BR-SOC-006", "not_found", notFound = true)
        if (author == userId) return refused("BR-SOC-006", "self")
        val username = db.sql("select app.username_of(?)").param(author).query(String::class.java).list().firstOrNull()
            ?: return refused("BR-SOC-006", "not_found", notFound = true)
        val id = UUID.randomUUID()
        db.sql("insert into app.user_report (id, reporter_id, reported_user_id, reported_username, message_id, reported_text, reason, text) values (?, ?, ?, ?, ?, ?, ?, ?)")
            .params(id, userId, author, username, messageId, message.body, report.reason.code, report.text).update()
        return done(id)
    }

    /** BR-SOC-007: the version in force and the one the user accepted. */
    fun terms(db: JdbcClient, userId: UUID): Map<String, Any?> {
        val accepted = db.sql("select chat_terms_version from app.app_user where id = ?").param(userId).query { rs, _ -> rs.getObject(1) as Int? }.list().single()
        return mapOf("currentVersion" to termsVersion, "acceptedVersion" to accepted, "mustAccept" to TermsOfUse.mustAccept(accepted, termsVersion))
    }

    /** FR-SOC-008, BR-SOC-007: only the version in force can be accepted. */
    fun acceptTerms(db: JdbcClient, userId: UUID, version: Int): Outcome<Unit> {
        (TermsOfUse.checkAcceptance(version, termsVersion) as? RuleResult.Rejected)?.let { return refused(it.violation.ruleId, it.violation.detail) }
        db.sql("update app.app_user set chat_terms_version = ?, chat_terms_accepted_at = now() where id = ?").params(version, userId).update()
        return done(Unit)
    }
}
