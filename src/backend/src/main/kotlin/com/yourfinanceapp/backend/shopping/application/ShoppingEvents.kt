package com.yourfinanceapp.backend.shopping.application

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.notification.NotificationType
import java.time.Clock
import java.time.Duration
import java.util.UUID
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** Items of a list were added, changed, checked off or removed by [editorId]. */
data class ListItemsChanged(val listId: UUID, val editorId: UUID, val others: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = others
}

/** The owner deleted the list; [members] lost it. The name is kept, the list no longer exists. */
data class ListDeleted(val listId: UUID, val name: String, val ownerId: UUID, val members: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = members
}

/**
 * Observer of shopping lists (ADR-0029, BR-SHP-004): after commit, every other person of the list is told,
 * in their own transaction, language and preferences (sharing type). Changes of items are grouped: one
 * notification per editor and list in each 10-minute window.
 */
@Component
class ShoppingNotifications(private val userTransaction: UserTransaction, private val notifier: Notifier, private val clock: Clock) {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: ListItemsChanged) {
        val window = clock.instant().epochSecond / GROUPING.seconds
        for (user in event.others) {
            userTransaction.runSeparately(user) { db ->
                val editor = db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(event.editorId)
                    .query(String::class.java).list().firstOrNull() ?: return@runSeparately
                val list = db.sql("select name from app.shopping_list where id = ?").param(event.listId)
                    .query(String::class.java).list().firstOrNull() ?: return@runSeparately
                notifier.notify(db, user, NotificationType.SHARING, Target("list", event.listId), "list_items:${event.listId}:${event.editorId}:$window") {
                    NotificationTexts.listItemsChanged(it, editor, list)
                }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: ListDeleted) {
        for (user in event.members) {
            userTransaction.runSeparately(user) { db ->
                val owner = db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(event.ownerId)
                    .query(String::class.java).list().firstOrNull()
                notifier.notify(db, user, NotificationType.SHARING, null) { NotificationTexts.thingDeleted(it, owner, event.name) }
            }
        }
    }

    companion object {
        /** BR-SHP-004: changes of items by one editor in one list are told once per this window. */
        val GROUPING: Duration = Duration.ofMinutes(10)
    }
}
