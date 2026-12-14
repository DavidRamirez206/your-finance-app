package com.yourfinanceapp.backend.notifications.application

import com.yourfinanceapp.backend.common.commands.MalformedPayload
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.ReminderTimes
import com.yourfinanceapp.rules.warranty.Warranties
import java.time.LocalTime
import java.util.UUID
import org.springframework.stereotype.Component

data class MarkReadPayload(val ids: List<UUID> = emptyList(), val all: Boolean = false)

/** Types to turn on or off, and times of reminder types (`HH:mm`); what is left out keeps its value. */
data class PreferencesPayload(
    val preferences: Map<String, Boolean> = emptyMap(),
    val reminderTimes: Map<String, LocalTime> = emptyMap(),
    /** DEC-204: the days before expiry of each warranty reminder. */
    val reminderDays: Map<String, List<Int>> = emptyMap(),
)

/** FR-NOT-001, BR-NOT-004: opening an entry marks it read; "mark all as read" marks every one. */
@Component
class MarkNotificationsReadHandler(private val ledger: TransactionLedger) : CommandHandler {
    private companion object {
        const val MAX_IDS = 500
    }

    override val type = "MarkNotificationsRead"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, MarkReadPayload::class.java)
        val db = context.db
        // The device sends one id at a time; a longer list is not a request the app makes.
        if (payload.ids.size > MAX_IDS) throw MalformedPayload(IllegalArgumentException("too many ids"))
        val marked = when {
            payload.all -> db.sql("update app.notification set read = true where not read").update()
            payload.ids.isEmpty() -> 0
            else -> db.sql("update app.notification set read = true where not read and id in (${payload.ids.joinToString { "?" }})")
                .params(payload.ids).update()
        }
        return mapOf("marked" to marked)
    }
}

data class ClearPayload(val until: java.time.Instant? = null)

/**
 * FR-NOT-007 (DEC-212): clears the inbox. The entries created until [ClearPayload.until] (the device's moment of
 * clearing, never later than now) leave it read and cleared; a notification that arrived meanwhile stays.
 */
@Component
class ClearNotificationsHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "ClearNotifications"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ClearPayload::class.java)
        val now = java.time.Instant.now()
        val until = payload.until?.takeIf { it.isBefore(now) } ?: now
        val cleared = context.db.sql(
            "update app.notification set cleared = true, read = true where not cleared and created_at <= ?",
        ).params(java.sql.Timestamp.from(until)).update()
        return mapOf("cleared" to cleared)
    }
}

/** FR-NOT-003: turns notification types on or off and sets the time of reminder types (BR-NOT-005). */
@Component
class UpdateNotificationPreferencesHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "UpdateNotificationPreferences"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, PreferencesPayload::class.java)
        val db = context.db
        val known = db.sql("select code from app.notification_type").query(String::class.java).list().toSet()
        if (!known.containsAll(payload.preferences.keys)) throw CommandRejected("BR-NOT-001", "unknown_type")
        for ((code, time) in payload.reminderTimes) {
            val type = NotificationType.entries.firstOrNull { it.code == code } ?: throw CommandRejected("BR-NOT-001", "unknown_type")
            // BR-NOT-006: only scheduled types have a time; BR-NOT-005: on the hour.
            ReminderTimes.check(type, time).orReject()
        }
        // DEC-204: only warranties choose their reminders, one to three.
        val days = payload.reminderDays.mapValues { (code, list) ->
            if (code != NotificationType.WARRANTIES.code) throw CommandRejected("BR-NOT-001", "unknown_type")
            Warranties.checkReminderDays(list).orReject()
        }
        for ((code, list) in days) {
            db.sql(
                """
                insert into app.notification_preference (user_id, type, enabled, remind_at, remind_days)
                select ?, code, true, default_remind_at, ?::smallint[] from app.notification_type where code = ?
                on conflict (user_id, type) do update set remind_days = excluded.remind_days
                """,
            ).params(context.userId, list.joinToString(",", "{", "}"), code).update()
        }
        for ((code, enabled) in payload.preferences) {
            db.sql(
                """
                insert into app.notification_preference (user_id, type, enabled, remind_at)
                select ?, code, ?, default_remind_at from app.notification_type where code = ?
                on conflict (user_id, type) do update set enabled = excluded.enabled
                """,
            ).params(context.userId, enabled, code).update()
        }
        for ((code, time) in payload.reminderTimes) {
            db.sql(
                """
                insert into app.notification_preference (user_id, type, enabled, remind_at) values (?, ?, true, ?)
                on conflict (user_id, type) do update set remind_at = excluded.remind_at
                """,
            ).params(context.userId, code, time).update()
        }
        return emptyMap()
    }
}
