package com.yourfinanceapp.backend.common.events

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.notifications.application.PushSender
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * A domain event whose change appears in other users' change feeds (ADR-0029): [affectedUsers] are those
 * users, never the one who made the change.
 */
interface ChangesForOthers {
    val affectedUsers: Set<UUID>
}

/**
 * Observer that tells the affected users' devices to download (FR-XCT-012, BR-NOT-008). The message has no
 * text, is not a notification and no preference stops it. It leaves only after the change commits; one
 * that is lost (the instance stops, the push service fails) is repaired by the next opening or by the
 * 12-hour safety sync of the device.
 */
/** ADR-0039: a live connection that hears, at once, that a user has changes to download. */
interface LiveChanges {
    fun changed(users: Collection<UUID>)
}

@Component
class ChangeNotices(private val sender: PushSender, private val system: SystemDatabase, private val live: List<LiveChanges> = emptyList()) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: ChangesForOthers) = announce(event.affectedUsers)

    /** One message per user, to all of the user's devices; a burst for the same user collapses into one. */
    fun announce(users: Collection<UUID>) {
        // ADR-0039: the devices with the app open hear it first; the data message reaches the rest.
        for (channel in live) {
            try { channel.changed(users) } catch (e: RuntimeException) { log.warn("live change notice not sent error={}", e.javaClass.simpleName) }
        }
        for (user in users.toSet()) {
            try {
                // The devices of another user: only the system role reads them.
                val tokens = system.run { db ->
                    db.sql("select push_token from app.device where user_id = ? and push_token is not null").param(user).query(String::class.java).list()
                }
                if (tokens.isEmpty()) continue
                val gone = sender.sendChangeNotice(tokens, user.toString())
                if (gone.isNotEmpty()) {
                    system.run { db ->
                        db.sql("update app.device set push_token = null where user_id = ? and push_token in (${gone.joinToString { "?" }})")
                            .params(listOf(user) + gone).update()
                    }
                }
            } catch (e: RuntimeException) {
                // At most once: the safety sync brings the change anyway.
                log.warn("change notice not sent error={}", e.javaClass.simpleName)
            }
        }
    }
}
