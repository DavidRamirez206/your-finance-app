package com.yourfinanceapp.backend.notifications.application

import com.yourfinanceapp.backend.common.jobs.isolated
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.PlannedReminders
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.notification.ReminderTimes
import com.yourfinanceapp.rules.notification.UsageReminder
import com.yourfinanceapp.rules.statistics.OccurrenceState
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service

/** What one run sent. */
data class RemindersSent(val plannedPayments: Int, val usage: Int)

/**
 * Scheduled notifications (BR-NOT-006), called by the hourly job. For each user, in the user's time zone,
 * every scheduled type whose chosen time (BR-NOT-005) has been reached that day sends what it has due:
 * planned-payment reminders (FR-PLN-006) and the app usage reminder (FR-NOT-005). Each notification
 * carries a key of type, local date and item, so a repeated or late run never sends it twice.
 */
@Service
class RemindersJob(
    private val system: SystemDatabase,
    private val users: UserTransaction,
    private val notifier: Notifier,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Schedule(val userId: UUID, val zone: ZoneId, val plannedAt: LocalTime, val usageAt: LocalTime)

    private data class Due(
        val occurrenceId: UUID,
        val name: String,
        val income: Boolean,
        val amountMinor: Long,
        val currency: String,
        val dueDate: LocalDate,
    )

    fun run(now: Instant = clock.instant()): RemindersSent {
        val schedules = system.run { db ->
            db.sql(
                """
                select u.id, u.time_zone, p.remind_at, r.remind_at from app.app_user u
                left join app.notification_preference p on p.user_id = u.id and p.type = ?
                left join app.notification_preference r on r.user_id = u.id and r.type = ?
                """,
            ).params(PLANNED.code, USAGE.code).query { rs, _ ->
                Schedule(
                    rs.getObject(1, UUID::class.java), zoneOrDefault(rs.getString(2)),
                    rs.getObject(3, LocalTime::class.java) ?: PLANNED.defaultTime!!, rs.getObject(4, LocalTime::class.java) ?: USAGE.defaultTime!!,
                )
            }.list()
        }
        var planned = 0
        var usage = 0
        for (schedule in schedules) {
            val local = now.atZone(schedule.zone)
            if (ReminderTimes.reached(local.toLocalTime(), schedule.plannedAt)) {
                planned += isolated(log, "planned-payment reminders", schedule.userId, 0) {
                    users.run(schedule.userId) { db -> remindPlanned(db, schedule.userId, local.toLocalDate()) }
                }
            }
            if (ReminderTimes.reached(local.toLocalTime(), schedule.usageAt)) {
                usage += isolated(log, "usage reminder", schedule.userId, 0) { users.run(schedule.userId) { db -> remindUsage(db, schedule.userId, local) } }
            }
        }
        log.info("scheduled notifications users={} planned={} usage={}", schedules.size, planned, usage)
        return RemindersSent(planned, usage)
    }

    /** FR-PLN-006: pending occurrences whose reminder day is today (BR-PLN-006). */
    private fun remindPlanned(db: JdbcClient, userId: UUID, today: LocalDate): Int {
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
        var sent = 0
        for (occurrence in due) {
            val symbol = notifier.symbol(db, occurrence.currency)
            val key = "${PLANNED.code}:$today:${occurrence.occurrenceId}"
            val entry = notifier.notify(db, userId, PLANNED, Target("occurrence", occurrence.occurrenceId), key) { reader ->
                NotificationTexts.plannedReminder(reader, occurrence.name, reader.money(occurrence.amountMinor, symbol), occurrence.dueDate, occurrence.income)
            }
            if (entry != null) sent++
            // Marked even when the type is off: that day's reminder is over either way.
            db.sql("update app.occurrence set reminder_sent = true where id = ?").param(occurrence.occurrenceId).update()
        }
        return sent
    }

    /** BR-NOT-003: one reminder on a local day without recorded transactions. */
    private fun remindUsage(db: JdbcClient, userId: UUID, local: ZonedDateTime): Int {
        val day = local.toLocalDate()
        val start = day.atStartOfDay(local.zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(local.zone).toInstant()
        val recorded = db.sql("select count(*) from app.transaction where recorded_at >= ? and recorded_at < ?")
            .params(java.sql.Timestamp.from(start), java.sql.Timestamp.from(end)).query(Int::class.java).single()
        if (!UsageReminder.due(recorded, sentToday = false)) return 0
        val entry = notifier.notify(db, userId, USAGE, null, "${USAGE.code}:$day") { reader -> NotificationTexts.usageReminder(reader) }
        return if (entry != null) 1 else 0
    }

    /** A zone the runtime no longer knows falls back to the default of new users instead of failing the run. */
    private fun zoneOrDefault(id: String): ZoneId = try {
        ZoneId.of(id)
    } catch (e: java.time.DateTimeException) {
        log.warn("unknown time zone in a profile, default used")
        ZoneId.of(DEFAULT_ZONE)
    }

    private companion object {
        const val DEFAULT_ZONE = "America/Bogota"
        val PLANNED = NotificationType.PLANNED_PAYMENTS
        val USAGE = NotificationType.USAGE_REMINDER
    }
}
