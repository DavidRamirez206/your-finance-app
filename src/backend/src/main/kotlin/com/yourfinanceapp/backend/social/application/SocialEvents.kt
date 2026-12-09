package com.yourfinanceapp.backend.social.application

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangeNotices
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.profile.application.PublicProfileChanged
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.notification.NotificationType
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** A friend request reached its receiver (BR-SOC-003). */
data class FriendRequestSent(val requestId: UUID, val senderId: UUID, val receiverId: UUID) : ChangesForOthers {
    override val affectedUsers get() = setOf(receiverId)
}

/** The receiver accepted; the sender is told (BR-SOC-003). */
data class FriendRequestAccepted(val requestId: UUID, val senderId: UUID, val receiverId: UUID) : ChangesForOthers {
    override val affectedUsers get() = setOf(senderId)
}

/** The receiver declined: the sender's request closes, and nobody is notified (BR-SOC-003). */
data class FriendRequestDeclined(val requestId: UUID, val senderId: UUID) : ChangesForOthers {
    override val affectedUsers get() = setOf(senderId)
}

/** The sender cancelled a pending request: it leaves the receiver's list. */
data class FriendRequestCancelled(val requestId: UUID, val receiverId: UUID) : ChangesForOthers {
    override val affectedUsers get() = setOf(receiverId)
}

/** A friendship ended, by unfriending (BR-SOC-004). */
data class FriendshipEnded(val userId: UUID, val formerFriendId: UUID) : ChangesForOthers {
    override val affectedUsers get() = setOf(formerFriendId)
}

/** A block removed friendship, requests and invitations between both users (BR-SOC-005); the blocked user is not told why. */
data class UserBlocked(val blockerId: UUID, val blockedId: UUID) : ChangesForOthers {
    override val affectedUsers get() = setOf(blockedId)
}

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

/**
 * The users who see a given user in a friendship, a friend request or a block of theirs: the rows the
 * database touches when that user's public fields change, or removes when the profile is deleted
 * (BR-SOC-002, BR-SET-007). They are other users, so the system role finds them.
 */
@Component
class SocialCircle(private val system: SystemDatabase) {
    fun of(userId: UUID): Set<UUID> = system.run { db ->
        db.sql(
            """
            select case when user_low = :u then user_high else user_low end from app.friendship where :u in (user_low, user_high)
            union select case when sender_id = :u then receiver_id else sender_id end from app.friend_request where :u in (sender_id, receiver_id)
            union select blocker_id from app.user_block where blocked_id = :u
            """,
        ).param("u", userId).query(UUID::class.java).list().toSet()
    }
}

/** A user's public fields changed: everyone in the user's social circle downloads them. */
@Component
class PublicProfileNotices(private val circle: SocialCircle, private val notices: ChangeNotices) {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: PublicProfileChanged) = notices.announce(circle.of(event.userId))
}
