package com.yourfinanceapp.backend.notifications

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.transactions.TransactionLedger
import jakarta.servlet.http.HttpServletRequest
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.ReminderTimes
import java.time.DateTimeException
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class MarkReadPayload(val ids: List<UUID> = emptyList(), val all: Boolean = false)

/** Types to turn on or off, and times of reminder types (`HH:mm`); what is left out keeps its value. */
data class PreferencesPayload(val preferences: Map<String, Boolean> = emptyMap(), val reminderTimes: Map<String, LocalTime> = emptyMap())

/** FR-NOT-001, BR-NOT-004: opening an entry marks it read; "mark all as read" marks every one. */
@Component
class MarkNotificationsReadHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "MarkNotificationsRead"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, MarkReadPayload::class.java)
        val db = context.db
        val marked = when {
            payload.all -> db.sql("update app.notification set read = true where not read").update()
            payload.ids.isEmpty() -> 0
            else -> db.sql("update app.notification set read = true where not read and id in (${payload.ids.joinToString { "?" }})")
                .params(payload.ids).update()
        }
        return mapOf("marked" to marked)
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

/** A type with its state and, for a scheduled type, its time (BR-NOT-005, BR-NOT-006). */
data class NotificationPreference(val type: String, val enabled: Boolean, val reminderTime: LocalTime?)

/** A device of the user: [id] identifies the installation, [timeZone] is the device's IANA zone. */
data class DevicePayload(val id: UUID, val pushToken: String? = null, val timeZone: String)

@RestController
class NotificationsController(private val users: UserTransaction, private val system: SystemDatabase) {
    /** BR-NOT-001, BR-NOT-005: every type, in catalog order, with the user's state and reminder time. */
    @GetMapping("/v1/notification-preferences")
    fun preferences(request: HttpServletRequest): List<NotificationPreference> = users.run(CurrentUser.of(request)) { db ->
        db.sql(
            """
            select t.code, coalesce(p.enabled, true), coalesce(p.remind_at, t.default_remind_at) from app.notification_type t
            left join app.notification_preference p on p.type = t.code
            order by t.position
            """,
        ).query { rs, _ -> NotificationPreference(rs.getString(1), rs.getBoolean(2), rs.getObject(3, LocalTime::class.java)) }.list()
    }

    /**
     * Registers a device for pushes (ADR-0012) and takes its time zone as the user's, for reminders at
     * local times. A push token belongs to one user only: a phone that changes of user stops receiving the
     * previous user's notifications.
     */
    @PostMapping("/v1/devices")
    fun register(@RequestBody device: DevicePayload, request: HttpServletRequest): ResponseEntity<Void> {
        val userId = CurrentUser.of(request)
        val zone = try {
            ZoneId.of(device.timeZone).id
        } catch (e: DateTimeException) {
            return ResponseEntity.badRequest().build()
        }
        val token = device.pushToken?.takeIf { it.isNotBlank() && it.length <= MAX_TOKEN }
        // The same installation signed in by another user is another device row.
        val id = UUID.nameUUIDFromBytes("device:$userId:${device.id}".toByteArray())
        if (token != null) {
            system.run { db -> db.sql("update app.device set push_token = null where push_token = ? and user_id <> ?").params(token, userId).update() }
        }
        users.run(userId) { db ->
            db.sql(
                """
                insert into app.device (id, user_id, push_token, time_zone) values (?, ?, ?, ?)
                on conflict (id) do update set push_token = excluded.push_token, time_zone = excluded.time_zone, last_seen_at = now()
                """,
            ).params(id, userId, token, zone).update()
            db.sql("update app.app_user set time_zone = ? where id = ? and time_zone <> ?").params(zone, userId, zone).update()
        }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build()
    }

    private companion object {
        const val MAX_TOKEN = 4096
    }
}
