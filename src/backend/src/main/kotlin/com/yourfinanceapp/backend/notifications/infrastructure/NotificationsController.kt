package com.yourfinanceapp.backend.notifications.infrastructure

import com.yourfinanceapp.rules.warranty.Warranties
import com.yourfinanceapp.rules.notification.NotificationType
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.DeleteMapping
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.notifications.application.ReminderTimesChanged
import jakarta.servlet.http.HttpServletRequest
import java.time.DateTimeException
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/** A type with its state and, for a scheduled type, its time (BR-NOT-005, BR-NOT-006). */
data class NotificationPreference(val type: String, val enabled: Boolean, val reminderTime: LocalTime?, val reminderDays: List<Int>? = null)

/** A device of the user: [id] identifies the installation, [timeZone] is the device's IANA zone. */
data class DevicePayload(val id: UUID, val pushToken: String? = null, val timeZone: String)

@RestController
class NotificationsController(private val users: UserTransaction, private val system: SystemDatabase, private val events: ApplicationEventPublisher) {
    /** BR-NOT-001, BR-NOT-005: every type, in catalog order, with the user's state and reminder time. */
    @GetMapping("/v1/notification-preferences")
    fun preferences(request: HttpServletRequest): List<NotificationPreference> = users.run(CurrentUser.of(request)) { db ->
        db.sql(
            """
            select t.code, coalesce(p.enabled, true), coalesce(p.remind_at, t.default_remind_at), array_to_string(p.remind_days, ',') from app.notification_type t
            left join app.notification_preference p on p.type = t.code
            where t.code = any(string_to_array(?, ','))
            order by t.position
            """,
            // The catalog keeps the row of the withdrawn chat (DEC-217): only the types in force are listed.
        ).param(NotificationType.entries.joinToString(",") { it.code }).query { rs, _ ->
            val code = rs.getString(1)
            // DEC-204: warranties tell their reminders, 30 days when the user chose none.
            val days = if (code != NotificationType.WARRANTIES.code) null
            else rs.getString(4)?.split(',')?.map { it.trim().toInt() } ?: Warranties.DEFAULT_REMINDER_DAYS
            NotificationPreference(code, rs.getBoolean(2), rs.getObject(3, LocalTime::class.java), days)
        }.list()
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
            ZoneId.of(device.timeZone).id.takeIf { it.length <= MAX_ZONE } ?: return ResponseEntity.badRequest().build()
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
            val moved = db.sql("update app.app_user set time_zone = ? where id = ? and time_zone <> ?").params(zone, userId, zone).update()
            if (moved > 0) events.publishEvent(ReminderTimesChanged)
        }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build()
    }

    /**
     * DEC-159: signing out forgets this installation for the signed-in user, so the phone gets no more of
     * that user's pushes. Forgetting one that is not there is not an error.
     */
    @DeleteMapping("/v1/devices/{installationId}")
    fun forget(@PathVariable installationId: UUID, request: HttpServletRequest): ResponseEntity<Void> {
        val userId = CurrentUser.of(request)
        val id = UUID.nameUUIDFromBytes("device:$userId:$installationId".toByteArray())
        users.run(userId) { db -> db.sql("delete from app.device where id = ?").param(id).update() }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build()
    }

    private companion object {
        const val MAX_TOKEN = 4096
        const val MAX_ZONE = 64
    }
}
