package com.yourfinanceapp.backend.social.application

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.notification.NotificationType
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** A friend request reached its receiver (BR-SOC-003). */
data class FriendRequestSent(val requestId: UUID, val senderId: UUID, val receiverId: UUID)

/** The receiver accepted; the sender is told (BR-SOC-003). A decline publishes nothing. */
data class FriendRequestAccepted(val requestId: UUID, val senderId: UUID, val receiverId: UUID)

/**
 * Observer of the social events (ADR-0029): after the change commits, the other user gets the
 * notification in their own transaction, with their language and preferences (BR-NOT-002, BR-NOT-008).
 */
@Component
class FriendNotifications(private val userTransaction: UserTransaction, private val notifier: Notifier) {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: FriendRequestSent) {
        userTransaction.runSeparately(event.receiverId) { db ->
            val name = nameOf(db, event.senderId) ?: return@runSeparately
            notifier.notify(db, event.receiverId, NotificationType.FRIENDS, Target("friend_request", event.requestId)) {
                NotificationTexts.friendRequestReceived(it, name)
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: FriendRequestAccepted) {
        userTransaction.runSeparately(event.senderId) { db ->
            val name = nameOf(db, event.receiverId) ?: return@runSeparately
            notifier.notify(db, event.senderId, NotificationType.FRIENDS, Target("friend_request", event.requestId)) {
                NotificationTexts.friendRequestAccepted(it, name)
            }
        }
    }

    private fun nameOf(db: JdbcClient, userId: UUID): String? =
        db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(userId).query(String::class.java).list().firstOrNull()
}
