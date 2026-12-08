package com.yourfinanceapp.backend.notifications

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.PlannedReminders
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.notification.ReminderTimes
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service

/**
 * FR-PLN-006: reminders of pending occurrences on the reminder day (BR-PLN-006), at the planned-payment
 * reminder time the user chose (BR-NOT-005, 09:00 by default) in the user's time zone. Called every
 * 15 minutes; the first run at or after that time sends them, and `reminder_sent` keeps every later run
 * from sending them again.
 */
@Service
class RemindersJob(
    private val system: SystemDatabase,
    private val users: UserTransaction,
    private val notifier: Notifier,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Due(
        val occurrenceId: UUID,
        val name: String,
        val income: Boolean,
        val amountMinor: Long,
        val currency: String,
        val dueDate: LocalDate,
    )

    /** Returns how many reminders were sent. */
    fun run(now: Instant = clock.instant()): Int {
        val candidates = system.run { db ->
            db.sql(
                """
                select distinct u.id, u.time_zone, n.remind_at from app.occurrence o
                join app.planned_payment p on p.id = o.planned_payment_id
                join app.app_user u on u.id = o.user_id
                left join app.notification_preference n on n.user_id = u.id and n.type = ?
                where o.state = 'pending' and not o.reminder_sent and p.reminder <> 'none'
                """,
            ).param(TYPE.code).query { rs, _ ->
                Triple(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getObject(3, LocalTime::class.java) ?: TYPE.defaultTime!!)
            }.list()
        }
        var sent = 0
        for ((userId, zone, time) in candidates) {
            val local = now.atZone(ZoneId.of(zone))
            if (!ReminderTimes.reached(local.toLocalTime(), time)) continue
            sent += users.run(userId) { db -> remind(db, userId, local.toLocalDate()) }
        }
        log.info("reminders job users={} sent={}", candidates.size, sent)
        return sent
    }

    private fun remind(db: JdbcClient, userId: UUID, today: LocalDate): Int {
        val due = db.sql(
            """
            select o.id, o.due_date, o.state, o.reminder_sent, o.principal_minor, o.interest_minor,
              p.reminder, p.name, p.type, p.amount_minor, p.currency
            from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id
            where o.state = 'pending' and not o.reminder_sent and p.reminder <> 'none'
            order by o.due_date, p.name
            """,
        ).query { rs, _ ->
            val dueDate = rs.getObject("due_date", LocalDate::class.java)
            val isDue = PlannedReminders.due(
                ReminderOffset.fromCode(rs.getString("reminder")), dueDate, OccurrenceState.fromCode(rs.getString("state")),
                rs.getBoolean("reminder_sent"), today,
            )
            val principal = rs.getLong("principal_minor").takeUnless { rs.wasNull() }
            val amount = principal?.let { it + rs.getLong("interest_minor") } ?: rs.getLong("amount_minor")
            if (!isDue) null else Due(rs.getObject("id", UUID::class.java), rs.getString("name"), rs.getString("type") == "income", amount, rs.getString("currency").trim(), dueDate)
        }.list().filterNotNull()
        for (occurrence in due) {
            val symbol = notifier.symbol(db, occurrence.currency)
            notifier.notify(db, userId, TYPE, Target("occurrence", occurrence.occurrenceId)) { reader ->
                NotificationTexts.plannedReminder(reader, occurrence.name, reader.money(occurrence.amountMinor, symbol), occurrence.dueDate, occurrence.income)
            }
            // Marked even when the type is off: that day's reminder is over either way.
            db.sql("update app.occurrence set reminder_sent = true where id = ?").param(occurrence.occurrenceId).update()
        }
        return due.size
    }

    private companion object {
        val TYPE = NotificationType.PLANNED_PAYMENTS
    }
}
