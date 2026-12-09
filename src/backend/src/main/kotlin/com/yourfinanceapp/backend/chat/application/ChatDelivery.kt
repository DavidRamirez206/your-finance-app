package com.yourfinanceapp.backend.chat.application

import com.yourfinanceapp.rules.chat.ChatMessages
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.notifications.application.ChatPush
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.PushSender
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.notification.NotificationType
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * After a message commits (FR-CHT-006, ADR-0028, DEC-156): the participants without that chat open get a
 * high-priority push, one per chat, unless they turned chat notifications off. Those with it open get it
 * through the socket of the instance that holds it ([ChatListener]).
 */
@Component
class ChatPushes(private val system: SystemDatabase, private val sender: PushSender, private val users: UserTransaction, private val notifier: Notifier) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: ChatMessageSent) {
        try {
            deliver(event)
        } catch (e: RuntimeException) {
            // The message is stored; the participant sees it at the next download.
            log.warn("chat push not sent error={}", e.javaClass.simpleName)
        }
    }

    private fun deliver(event: ChatMessageSent) {
        class Recipient(val userId: UUID, val tokens: List<String>)
        val (push, recipients) = system.run { db ->
            val message = db.sql(
                """
                select coalesce(m.author_name, ''), coalesce(m.body, ''), c.kind, c.name, c.thing_kind, c.thing_id
                from app.chat_message m join app.conversation c on c.id = m.conversation_id where m.id = ?
                """,
            ).param(event.messageId).query { rs, _ ->
                val author = rs.getString(1)
                val body = rs.getString(2)
                when (rs.getString(3)) {
                    "direct" -> author to body
                    "group" -> rs.getString(4) to "$author: $body"
                    // The system role reads the shared thing's name directly (thing_name asks for a member).
                    else -> db.sql("select app.share_table(?)").param(rs.getString(5)).query(String::class.java).single().let { table ->
                        db.sql("select name::text from app.\"$table\" where id = ?").param(rs.getObject(6, UUID::class.java)).query(String::class.java).single()
                    } to "$author: $body"
                }
            }.single()
            val people = db.sql(
                """
                select user_id from app.conversation_member where conversation_id = ?
                union
                select s.user_id from app.conversation c join app.membership s on s.kind = c.thing_kind and s.thing_id = c.thing_id where c.id = ?
                except
                select user_id from app.chat_presence where conversation_id = ? and seen_at > now() - make_interval(secs => ?)
                """,
            ).params(event.conversationId, event.conversationId, event.conversationId, ChatMessages.PRESENCE_TTL.seconds.toInt()).query(UUID::class.java).list() - event.authorId
            val recipients = people.filter { person ->
                db.sql("select coalesce((select enabled from app.notification_preference where user_id = ? and type = ?), true)")
                    .params(person, NotificationType.CHAT.code).query(Boolean::class.java).single()
            }.map { person ->
                Recipient(person, db.sql("select push_token from app.device where user_id = ? and push_token is not null").param(person).query(String::class.java).list())
            }
            ChatPush(event.conversationId.toString(), event.messageId.toString(), message.first, message.second) to recipients
        }
        for (recipient in recipients.filter { it.tokens.isNotEmpty() }) {
            val gone = sender.sendChat(recipient.tokens, push)
            if (gone.isNotEmpty()) {
                system.run { db ->
                    db.sql("update app.device set push_token = null where user_id = ? and push_token in (${gone.joinToString { "?" }})").params(listOf(recipient.userId) + gone).update()
                }
            }
        }
    }

    /** BR-CHT-005, DEC-156: being added to a group chat goes to the list and by push. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: AddedToGroupChat) {
        for (person in event.added) {
            try {
                users.run(person) { db ->
                    notifier.notify(db, person, NotificationType.CHAT, Target("conversation", event.conversationId)) { reader ->
                        NotificationTexts.addedToGroupChat(reader, event.adder, event.name)
                    }
                }
            } catch (e: RuntimeException) {
                log.warn("group chat notice not sent error={}", e.javaClass.simpleName)
            }
        }
    }
}
