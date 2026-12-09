package com.yourfinanceapp.backend.chat.application

import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.common.web.Outcome
import com.yourfinanceapp.backend.common.web.done
import com.yourfinanceapp.backend.common.web.refused
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.chat.ChatKind
import com.yourfinanceapp.rules.chat.ChatMessages
import com.yourfinanceapp.rules.chat.GroupChats
import com.yourfinanceapp.rules.chat.WriteContext
import java.time.Instant
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service

/** A message as the server stored it: its place and time are the server's (BR-CHT-007). */
data class StoredMessage(val id: UUID, val conversationId: UUID, val position: Long, val receivedAt: Instant, val edited: Boolean, val deleted: Boolean)

/** After commit: a message to deliver live and by push (ADR-0028, DEC-156). */
data class ChatMessageSent(val conversationId: UUID, val messageId: UUID, val authorId: UUID)

/**
 * The chat (FR-CHT-001 to FR-CHT-004, FR-CHT-007, DEC-155): one-to-one chats between friends, free group
 * chats and the membership chats of shared things. Every step runs in the caller's transaction, under row
 * level security; refusals carry the rule and reason the app translates.
 */
@Service
class Chats(
    private val events: ApplicationEventPublisher,
    @Value("\${yfa.chat.terms-version:1}") private val termsVersion: Int,
) {
    private class Conversation(val id: UUID, val kind: ChatKind)

    private fun conversation(db: JdbcClient, id: UUID): Conversation? =
        db.sql("select id, kind from app.conversation where id = ?").param(id)
            .query { rs, _ -> Conversation(rs.getObject(1, UUID::class.java), ChatKind.fromCode(rs.getString(2))) }.list().firstOrNull()

    private fun acceptedTerms(db: JdbcClient, userId: UUID): Int? =
        db.sql("select chat_terms_version from app.app_user where id = ?").param(userId).query { rs, _ -> rs.getObject(1) as Int? }.list().single()

    private fun <T> rejected(result: RuleResult.Rejected): Outcome<T> = refused(result.violation.ruleId, result.violation.detail)

    /** BR-SOC-007: nothing of the chat opens without the current terms. */
    private fun terms(db: JdbcClient, userId: UUID): RuleResult.Rejected? {
        val accepted = acceptedTerms(db, userId)
        return ChatMessages.checkWrite(WriteContext(ChatKind.GROUP, participant = true, acceptedTermsVersion = accepted, currentTermsVersion = termsVersion)) as? RuleResult.Rejected
    }

    /** FR-CHT-001: the one-to-one chat with a friend, created the first time. */
    fun openDirect(db: JdbcClient, userId: UUID, other: UUID): Outcome<UUID> {
        terms(db, userId)?.let { return rejected(it) }
        val friend = db.sql("select app.is_friend(?)").param(other).query(Boolean::class.java).single()
        val blocked = db.sql("select app.is_blocked_between(?, ?)").params(userId, other).query(Boolean::class.java).single()
        val existing = db.sql("select id from app.conversation where direct_key = ?").param(directKey(userId, other)).query(UUID::class.java).list().firstOrNull()
        // An old chat stays readable after the friendship ends (BR-CHT-004); a new one needs a friend.
        if (existing != null) return done(existing)
        ChatMessages.checkWrite(WriteContext(ChatKind.DIRECT, participant = true, friends = friend, blocked = blocked, acceptedTermsVersion = termsVersion, currentTermsVersion = termsVersion))
            .let { if (it is RuleResult.Rejected) return rejected(it) }
        val id = db.sql("select app.open_direct_chat(?)").param(other).query(UUID::class.java).single()
        events.publishEvent(ChatChanged(setOf(other)))
        return done(id)
    }

    /** FR-CHT-002: a free group chat with friends of the creator (BR-CHT-005). */
    fun createGroup(db: JdbcClient, userId: UUID, id: UUID, name: String, people: List<UUID>): Outcome<UUID> {
        terms(db, userId)?.let { return rejected(it) }
        val checkedName = when (val checked = GroupChats.checkName(name)) {
            is RuleResult.Rejected -> return rejected(checked)
            is RuleResult.Ok -> checked.value
        }
        if (conversation(db, id) != null) return done(id)
        val distinct = people.distinct().filter { it != userId }
        val friends = distinct.all { db.sql("select app.is_friend(?)").param(it).query(Boolean::class.java).single() }
        GroupChats.checkAdd(1, distinct.size, friends).let { if (it is RuleResult.Rejected) return rejected(it) }
        db.sql("select app.create_group_chat(?, ?, ?::uuid[])").params(id, checkedName, distinct.toTypedArray()).query { _, _ -> }.list()
        notifyAdded(db, userId, id, distinct)
        return done(id)
    }

    /** BR-CHT-005: the manager renames the group chat. */
    fun rename(db: JdbcClient, userId: UUID, id: UUID, name: String): Outcome<Unit> {
        val group = groupOf(db, id) ?: return refused("BR-CHT-005", "not_found", notFound = true)
        GroupChats.checkManage(managerOf(db, group)?.toString(), userId.toString()).let { if (it is RuleResult.Rejected) return rejected(it) }
        val checkedName = when (val checked = GroupChats.checkName(name)) {
            is RuleResult.Rejected -> return rejected(checked)
            is RuleResult.Ok -> checked.value
        }
        db.sql("update app.conversation set name = ? where id = ?").params(checkedName, id).update()
        events.publishEvent(ChatChanged((people(db, id) - userId).toSet()))
        return done(Unit)
    }

    /** BR-CHT-005: the manager adds friends of theirs, up to 10 people; each is told. */
    fun add(db: JdbcClient, userId: UUID, id: UUID, adding: List<UUID>): Outcome<Unit> {
        val group = groupOf(db, id) ?: return refused("BR-CHT-005", "not_found", notFound = true)
        GroupChats.checkManage(managerOf(db, group)?.toString(), userId.toString()).let { if (it is RuleResult.Rejected) return rejected(it) }
        val current = people(db, id)
        val fresh = adding.distinct().filter { it !in current }
        val friends = fresh.all { db.sql("select app.is_friend(?)").param(it).query(Boolean::class.java).single() }
        GroupChats.checkAdd(current.size, fresh.size, friends).let { if (it is RuleResult.Rejected) return rejected(it) }
        db.sql("select app.add_to_group_chat(?, ?::uuid[])").params(id, fresh.toTypedArray()).query { _, _ -> }.list()
        notifyAdded(db, userId, id, fresh)
        return done(Unit)
    }

    /** BR-CHT-005: anyone leaves; the manager removes others. Leaving hands the chat over or deletes it. */
    fun leave(db: JdbcClient, userId: UUID, id: UUID, person: UUID): Outcome<Unit> {
        val group = groupOf(db, id) ?: return refused("BR-CHT-005", "not_found", notFound = true)
        val people = people(db, id)
        if (person !in people) return refused("BR-CHT-005", "not_found", notFound = true)
        if (person != userId) {
            GroupChats.checkManage(managerOf(db, group)?.toString(), userId.toString()).let { if (it is RuleResult.Rejected) return rejected(it) }
        }
        db.sql("select app.leave_group_chat(?, ?)").params(id, person).query { _, _ -> }.list()
        events.publishEvent(ChatChanged((people - userId).toSet()))
        return done(Unit)
    }

    /**
     * FR-CHT-001, FR-CHT-007: a message with the id the device gave it. The same id again answers with the
     * stored message and changes nothing; beyond the limit the answer carries the seconds to wait (BR-CHT-002).
     */
    fun send(db: JdbcClient, userId: UUID, id: UUID, conversationId: UUID, text: String): Outcome<StoredMessage> {
        stored(db, id)?.let { previous ->
            return if (previous.conversationId == conversationId) done(previous) else refused("BR-CHT-007", "id_taken")
        }
        terms(db, userId)?.let { return rejected(it) }
        val chat = conversation(db, conversationId) ?: return refused("BR-CHT-004", "not_participant", notFound = true)
        val clean = when (val checked = ChatMessages.checkText(text)) {
            is RuleResult.Rejected -> return rejected(checked)
            is RuleResult.Ok -> checked.value
        }
        if (!db.sql("select app.can_write(?)").param(chat.id).query(Boolean::class.java).single()) return refusedWrite(db, userId, chat)
        val now = db.sql("select now()").query(java.sql.Timestamp::class.java).single().toInstant()
        val recent = db.sql("select app.my_recent_messages(?)").param(LIMIT_SECONDS).query(java.sql.Timestamp::class.java).list().map { it.toInstant() }
        val wait = ChatMessages.waitSeconds(recent, now)
        if (wait > 0) return refused("BR-CHT-002", "too_many", details = mapOf("retryAfterSeconds" to wait))
        db.sql(
            """
            insert into app.chat_message (id, conversation_id, author_id, author_name, kind, body)
            select ?, ?, u.id, u.first_name || ' ' || u.last_name, 'text', ? from app.app_user u where u.id = ?
            """,
        ).params(id, chat.id, clean, userId).update()
        db.sql("update app.conversation set updated_at = now() where id = ?").param(chat.id).update()
        // ADR-0028: ids only; the instances read the message after commit.
        db.sql("select pg_notify('chat', ?)").param("${chat.id}:$id").query { _, _ -> }.list()
        events.publishEvent(ChatMessageSent(chat.id, id, userId))
        return done(stored(db, id)!!)
    }

    /** BR-CHT-003: the author edits during 15 minutes after the server received it; it shows "edited". */
    fun edit(db: JdbcClient, userId: UUID, id: UUID, text: String): Outcome<StoredMessage> {
        val clean = when (val checked = ChatMessages.checkText(text)) {
            is RuleResult.Rejected -> return rejected(checked)
            is RuleResult.Ok -> checked.value
        }
        return change(db, userId, id) { db.sql("update app.chat_message set body = ?, edited = true where id = ?").params(clean, id).update() }
    }

    /** BR-CHT-003, DEC-155: everyone sees "Message deleted"; the text stays hidden on the server for reports. */
    fun delete(db: JdbcClient, userId: UUID, id: UUID): Outcome<StoredMessage> =
        change(db, userId, id) { db.sql("update app.chat_message set deleted = true where id = ?").param(id).update() }

    private fun change(db: JdbcClient, userId: UUID, id: UUID, write: () -> Unit): Outcome<StoredMessage> {
        class Row(val author: UUID?, val receivedAt: Instant, val deleted: Boolean, val conversationId: UUID)
        val row = db.sql("select author_id, received_at, deleted, conversation_id from app.chat_message where id = ? and kind = 'text'").param(id).query { rs, _ ->
            Row(rs.getObject(1, UUID::class.java), rs.getTimestamp(2).toInstant(), rs.getBoolean(3), rs.getObject(4, UUID::class.java))
        }.list().firstOrNull() ?: return refused("BR-CHT-003", "not_found", notFound = true)
        val now = db.sql("select now()").query(java.sql.Timestamp::class.java).single().toInstant()
        ChatMessages.checkChange(row.author?.toString(), userId.toString(), row.receivedAt, row.deleted, now).let { if (it is RuleResult.Rejected) return rejected(it) }
        write()
        db.sql("select pg_notify('chat', ?)").param("${row.conversationId}:$id").query { _, _ -> }.list()
        events.publishEvent(ChatChanged((participants(db, row.conversationId) - userId).toSet()))
        return done(stored(db, id)!!)
    }

    /** Everyone who sees a chat: its people, or the members of its shared thing. */
    fun participants(db: JdbcClient, conversationId: UUID): List<UUID> = db.sql(
        """
        select m.user_id from app.conversation_member m where m.conversation_id = ?
        union
        select s.user_id from app.conversation c join app.membership s on s.kind = c.thing_kind and s.thing_id = c.thing_id where c.id = ?
        """,
    ).params(conversationId, conversationId).query(UUID::class.java).list()

    private fun refusedWrite(db: JdbcClient, userId: UUID, chat: Conversation): Outcome<Nothing> {
        val participant = db.sql("select app.in_conversation(?)").param(chat.id).query(Boolean::class.java).single()
        if (!participant || chat.kind != ChatKind.DIRECT) return refused("BR-CHT-004", "not_participant", notFound = !participant)
        val other = (people(db, chat.id) - userId).firstOrNull()
        val blocked = other != null && db.sql("select app.is_blocked_between(?, ?)").params(userId, other).query(Boolean::class.java).single()
        return refused("BR-CHT-004", if (blocked) "blocked" else "not_friends")
    }

    private fun stored(db: JdbcClient, id: UUID): StoredMessage? =
        db.sql("select id, conversation_id, position, received_at, edited, deleted from app.chat_message where id = ?").param(id).query { rs, _ ->
            StoredMessage(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getLong(3), rs.getTimestamp(4).toInstant(), rs.getBoolean(5), rs.getBoolean(6))
        }.list().firstOrNull()

    private fun groupOf(db: JdbcClient, id: UUID): Conversation? = conversation(db, id)?.takeIf { it.kind == ChatKind.GROUP }

    private fun managerOf(db: JdbcClient, group: Conversation): UUID? =
        db.sql("select user_id from app.conversation_member where conversation_id = ? and role = 'manager'").param(group.id).query(UUID::class.java).list().firstOrNull()

    private fun people(db: JdbcClient, id: UUID): List<UUID> =
        db.sql("select user_id from app.conversation_member where conversation_id = ? order by joined_at, user_id").param(id).query(UUID::class.java).list()

    /** BR-CHT-005: being added needs no acceptance; the person is told (DEC-156: the list as well). */
    private fun notifyAdded(db: JdbcClient, userId: UUID, id: UUID, added: List<UUID>) {
        if (added.isEmpty()) return
        val name = db.sql("select name from app.conversation where id = ?").param(id).query(String::class.java).single()
        val adder = db.sql("select first_name || ' ' || last_name from app.app_user where id = ?").param(userId).query(String::class.java).single()
        events.publishEvent(AddedToGroupChat(id, name, adder, added))
        events.publishEvent(ChatChanged((people(db, id) - userId).toSet()))
    }

    companion object {
        val LIMIT_SECONDS = ChatMessages.LIMIT_WINDOW.seconds.toInt()

        fun directKey(a: UUID, b: UUID): String = if (a.toString() < b.toString()) "$a:$b" else "$b:$a"

        /** A database refusal of one of the chat functions, for the rare race the checks above did not see. */
        fun isRefusal(e: DataAccessException): Boolean = e.mostSpecificCause.message?.startsWith("BR-CHT-") == true
    }
}

/** After commit: the devices of [affectedUsers] download the change of a chat (BR-NOT-008). */
data class ChatChanged(override val affectedUsers: Set<UUID>) : ChangesForOthers

/** After commit: people added to a group chat are told (BR-CHT-005). */
data class AddedToGroupChat(val conversationId: UUID, val name: String, val adder: String, val added: List<UUID>)
