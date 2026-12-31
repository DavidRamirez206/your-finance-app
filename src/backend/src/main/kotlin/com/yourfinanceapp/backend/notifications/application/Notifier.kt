package com.yourfinanceapp.backend.notifications.application

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.rules.money.NumberFormat
import com.yourfinanceapp.rules.notification.Delivery
import com.yourfinanceapp.rules.notification.NotificationKeys
import com.yourfinanceapp.rules.notification.NotificationText
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.Reader
import java.time.Instant
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/** The record a notification leads to. */
data class Target(val type: String, val id: UUID)

/**
 * Writes inbox entries and pushes them (FR-NOT-001, FR-NOT-004). Runs inside the user's transaction: the
 * push leaves only after that transaction commits, so a rolled-back change never notifies.
 */
@Component
class Notifier(private val sender: PushSender, private val system: SystemDatabase) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * BR-NOT-002: nothing at all when the type is off. A notification the phone also raises carries a [dedupeKey]
     * ([NotificationKeys]): its id comes from it, so both write the same entry, and one that is already there is
     * neither written nor pushed again (BR-NOT-010). [answers] are offered on the push itself (BR-NOT-009). A push that
     * could not reach the phone before [expiresAt] is dropped. Returns the inbox entry, or null.
     */
    fun notify(
        db: JdbcClient,
        userId: UUID,
        type: NotificationType,
        target: Target?,
        dedupeKey: String? = null,
        answers: String? = null,
        expiresAt: Instant? = null,
        text: (Reader) -> NotificationText,
    ): UUID? {
        val enabled = db.sql("select enabled from app.notification_preference where type = ?").param(type.code)
            .query(Boolean::class.java).list().firstOrNull() ?: type.enabledByDefault
        if (!Delivery.shouldDeliver(enabled)) return null
        val reader = db.sql("select language, hide_amounts, number_format from app.app_user where id = ?").param(userId).query { rs, _ ->
            Reader(rs.getString(1), rs.getBoolean(2), NumberFormat.entries.first { it.code == rs.getString(3) })
        }.single()
        val content = text(reader)
        val id = dedupeKey?.let { UUID.fromString(NotificationKeys.idOf(userId.toString(), it)) } ?: UUID.randomUUID()
        val written = db.sql(
            """
            insert into app.notification (id, user_id, type, title, body, target_type, target_id, dedupe_key) values (?, ?, ?, ?, ?, ?, ?, ?)
            on conflict do nothing
            """,
        ).params(id, userId, type.code, content.title, content.body, target?.type, target?.id, dedupeKey).update()
        if (written == 0) return null
        val tokens = db.sql("select push_token from app.device where push_token is not null order by last_seen_at desc")
            .query(String::class.java).list()
        if (tokens.isNotEmpty()) {
            val push = Push(id.toString(), type.code, content.title, content.body, target?.type, target?.id?.toString(), answers, expiresAt)
            afterCommit { deliver(userId, tokens, push) }
        }
        return id
    }

    /** The currency symbol a text shows, or the code when it has none (BR-CUR-003). */
    fun symbol(db: JdbcClient, currency: String): String =
        db.sql("select symbol from app.currency where code = ?").param(currency).query(String::class.java).list().firstOrNull()?.ifBlank { null } ?: currency

    private fun deliver(userId: UUID, tokens: List<String>, push: Push) {
        try {
            val gone = sender.send(tokens, push)
            if (gone.isNotEmpty()) {
                // Its own connection: the user's transaction has already ended.
                system.run { db ->
                    db.sql("update app.device set push_token = null where user_id = ? and push_token in (${gone.joinToString { "?" }})").params(listOf(userId) + gone).update()
                }
            }
        } catch (e: RuntimeException) {
            // The inbox entry stays; the push is lost, and the device shows the entry at its next download.
            log.warn("push not delivered type={} error={}", push.type, e.javaClass.simpleName)
        }
    }

    private fun afterCommit(action: () -> Unit) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return action()
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() = action()
        })
    }
}
