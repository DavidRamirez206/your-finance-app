package com.yourfinanceapp.backend.sharing.application

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.notification.NotificationType
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** A friend was invited to a shared thing; the other members see the pending invitation too. */
data class InvitationSent(val invitationId: UUID, val thing: Thing, val inviterId: UUID, val inviteeId: UUID, val otherMembers: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = otherMembers + inviteeId - inviterId
}

/** The invitee answered; [affectedUsers] are the members and the inviter. */
data class InvitationAnswered(
    val invitationId: UUID,
    val thing: Thing,
    val inviterId: UUID,
    val inviteeId: UUID,
    val accepted: Boolean,
    override val affectedUsers: Set<UUID>,
) : ChangesForOthers

/** Members or invitations of a thing changed without a notification: cancelled, left, removed. */
data class MembershipChanged(val thing: Thing, override val affectedUsers: Set<UUID>) : ChangesForOthers

/** [person] left [thing], named [name]; [others] stay in it (BR-SHP-004). The change notice goes with [MembershipChanged]. */
data class MemberLeft(val thing: Thing, val name: String, val person: String, val others: Set<UUID>)

/** The owner removed [member] from [thing], named [name] (BR-SHP-004). */
data class AccessRemoved(val thing: Thing, val name: String, val member: UUID)

/** The owner deleted [thing], named [name]; [members] lost it. The thing no longer exists. */
data class SharedThingDeleted(val thing: Thing, val name: String, val ownerId: UUID, val members: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = members
}

/** A deletion handed over shared things and cancelled invitations (BR-SHR-006). */
data class SharedThingsHandedOver(override val affectedUsers: Set<UUID>) : ChangesForOthers

/**
 * Observer of invitations (ADR-0029): after commit, the invitee is told of the invitation and the inviter
 * of an acceptance, each in their own transaction, language and preferences (sharing type, BR-NOT-002).
 */
@Component
class SharingNotifications(private val userTransaction: UserTransaction, private val notifier: Notifier) {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: InvitationSent) {
        userTransaction.runSeparately(event.inviteeId) { db ->
            val name = nameOf(db, event.inviterId) ?: return@runSeparately
            val thing = thingName(db, event.thing) ?: return@runSeparately
            notifier.notify(db, event.inviteeId, NotificationType.SHARING, Target("invitation", event.invitationId)) {
                NotificationTexts.invitationReceived(it, name, event.thing.kind, thing)
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: InvitationAnswered) {
        if (!event.accepted) return
        userTransaction.runSeparately(event.inviterId) { db ->
            val name = nameOf(db, event.inviteeId) ?: return@runSeparately
            val thing = thingName(db, event.thing) ?: return@runSeparately
            notifier.notify(db, event.inviterId, NotificationType.SHARING, Target(event.thing.kind, event.thing.id)) {
                NotificationTexts.invitationAccepted(it, name, thing)
            }
        }
    }

    /** BR-SHP-003, FR-ACC-021: every member learns that the owner deleted the thing. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SharedThingDeleted) {
        for (user in event.members) {
            userTransaction.runSeparately(user) { db ->
                val owner = nameOf(db, event.ownerId)
                notifier.notify(db, user, NotificationType.SHARING, null) { NotificationTexts.thingDeleted(it, owner, event.thing.kind, event.name) }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: MemberLeft) {
        for (user in event.others) {
            userTransaction.runSeparately(user) { db ->
                notifier.notify(db, user, NotificationType.SHARING, Target(event.thing.kind, event.thing.id)) {
                    NotificationTexts.memberLeft(it, event.person, event.name)
                }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: AccessRemoved) {
        userTransaction.runSeparately(event.member) { db ->
            notifier.notify(db, event.member, NotificationType.SHARING, null) { NotificationTexts.accessRemoved(it, event.thing.kind, event.name) }
        }
    }

    private fun nameOf(db: JdbcClient, userId: UUID): String? =
        db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(userId).query(String::class.java).list().firstOrNull()

    private fun thingName(db: JdbcClient, thing: Thing): String? =
        db.sql("select app.thing_name(?, ?)").params(thing.kind, thing.id).query(String::class.java).list().firstOrNull()
}

/**
 * The people who share something with a user or have an invitation with them: before the user's data or
 * profile goes, they are found so their devices download what changed (BR-SHR-006). Other users: the
 * system role reads them.
 */
@Component
class SharingCircle(private val system: SystemDatabase) {
    fun of(userId: UUID): Set<UUID> = system.run { db ->
        db.sql(
            """
            select o.user_id from app.membership m join app.membership o on o.kind = m.kind and o.thing_id = m.thing_id
            where m.user_id = :u and o.user_id <> :u
            union select invitee_id from app.invitation where inviter_id = :u and state = 'pending'
            union select inviter_id from app.invitation where invitee_id = :u and state = 'pending'
            """,
        ).param("u", userId).query(UUID::class.java).list().toSet()
    }
}
