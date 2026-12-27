package com.yourfinanceapp.backend.notifications.application

import com.yourfinanceapp.backend.common.jobs.isolated
import com.yourfinanceapp.rules.debt.DebtStatus
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.planned.application.PlannedPaymentStore
import com.yourfinanceapp.backend.planned.application.SharedPlanSupport
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.PlannedReminders
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.notification.ReminderTimes
import com.yourfinanceapp.rules.notification.UsageReminder
import com.yourfinanceapp.rules.statistics.OccurrenceState
import com.yourfinanceapp.rules.warranty.Warranties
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
data class RemindersSent(val plannedPayments: Int, val usage: Int, val overdueDebts: Int = 0, val warranties: Int = 0)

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
    private val plans: PlannedPaymentStore,
    private val shared: SharedPlanSupport,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Schedule(
        val userId: UUID, val zone: ZoneId, val plannedAt: LocalTime, val usageAt: LocalTime, val debtsAt: LocalTime, val warrantiesAt: LocalTime,
        val warrantyDays: List<Int> = Warranties.DEFAULT_REMINDER_DAYS,
    )

    private data class Due(
        val occurrenceId: UUID,
        val name: String,
        val type: TransactionType,
        val amountMinor: Long,
        val currency: String,
        val dueDate: LocalDate,
        val shared: Boolean,
    )

    fun run(now: Instant = clock.instant()): RemindersSent {
        val schedules = system.run { db ->
            db.sql(
                """
                select u.id, u.time_zone, p.remind_at, r.remind_at, d.remind_at, w.remind_at, array_to_string(w.remind_days, ',') from app.app_user u
                left join app.notification_preference p on p.user_id = u.id and p.type = ?
                left join app.notification_preference r on r.user_id = u.id and r.type = ?
                left join app.notification_preference d on d.user_id = u.id and d.type = ?
                left join app.notification_preference w on w.user_id = u.id and w.type = ?
                """,
            ).params(PLANNED.code, USAGE.code, DEBTS.code, WARRANTIES.code).query { rs, _ ->
                Schedule(
                    rs.getObject(1, UUID::class.java), zoneOrDefault(rs.getString(2)),
                    rs.getObject(3, LocalTime::class.java) ?: PLANNED.defaultTime!!, rs.getObject(4, LocalTime::class.java) ?: USAGE.defaultTime!!,
                    rs.getObject(5, LocalTime::class.java) ?: DEBTS.defaultTime!!, rs.getObject(6, LocalTime::class.java) ?: WARRANTIES.defaultTime!!,
                    rs.getString(7)?.split(',')?.map { it.trim().toInt() } ?: Warranties.DEFAULT_REMINDER_DAYS,
                )
            }.list()
        }
        var planned = 0
        var usage = 0
        var overdue = 0
        var warranties = 0
        for (schedule in schedules) {
            val local = now.atZone(schedule.zone)
            if (ReminderTimes.reached(local.toLocalTime(), schedule.plannedAt)) {
                planned += isolated(log, "planned-payment reminders", schedule.userId, 0) {
                    users.run(schedule.userId) { db -> remindPlanned(db, schedule.userId, local.toLocalDate()) }
                }
            }
            if (ReminderTimes.reached(local.toLocalTime(), schedule.debtsAt)) {
                overdue += isolated(log, "overdue debts", schedule.userId, 0) { users.run(schedule.userId) { db -> remindOverdue(db, schedule.userId, local.toLocalDate()) } }
            }
            if (ReminderTimes.reached(local.toLocalTime(), schedule.warrantiesAt)) {
                val chosen = local.toLocalDate().atTime(schedule.warrantiesAt).atZone(schedule.zone).toInstant()
                warranties += isolated(log, "warranty reminders", schedule.userId, 0) { users.run(schedule.userId) { db -> remindWarranties(db, schedule.userId, local.toLocalDate(), chosen, schedule.warrantyDays) } }
            }
            if (ReminderTimes.reached(local.toLocalTime(), schedule.usageAt)) {
                usage += isolated(log, "usage reminder", schedule.userId, 0) { users.run(schedule.userId) { db -> remindUsage(db, schedule.userId, local) } }
            }
        }
        log.info("scheduled notifications users={} planned={} usage={} overdue={} warranties={}", schedules.size, planned, usage, overdue, warranties)
        return RemindersSent(planned, usage, overdue, warranties)
    }

    /** FR-PLN-006: pending occurrences whose reminder day is today (BR-PLN-006). */
    private fun remindPlanned(db: JdbcClient, userId: UUID, today: LocalDate): Int {
        val due = db.sql(
            """
            select o.id, o.due_date, o.state, o.reminder_sent, o.principal_minor, o.interest_minor, o.insurance_minor,
              p.reminder, p.name, p.type, p.amount_minor, p.currency, p.split is not null as shared,
              array_to_string(p.reminders, ',') as reminders
            from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id
            where o.state = 'pending' and ((p.reminders is null and not o.reminder_sent and p.reminder <> 'none') or cardinality(p.reminders) > 0)
            order by o.due_date, p.name
            """,
        ).query { rs, _ ->
            val dueDate = rs.getObject("due_date", LocalDate::class.java)
            val state = OccurrenceState.fromCode(rs.getString("state"))
            // DEC-206: with several reminders each one is sent on its day; the key of type, day and occurrence
            // keeps a day from sending twice.
            val isDue = rs.getString("reminders")?.let { list -> PlannedReminders.dueAny(list.split(',').map(ReminderOffset::fromCode), dueDate, state, today) }
                ?: PlannedReminders.due(ReminderOffset.fromCode(rs.getString("reminder")), dueDate, state, rs.getBoolean("reminder_sent"), today)
            val principal = rs.getLong("principal_minor").takeUnless { rs.wasNull() }
            val amount = principal?.let { it + rs.getLong("interest_minor") + rs.getLong("insurance_minor") } ?: rs.getLong("amount_minor")
            if (!isDue) null else Due(rs.getObject("id", UUID::class.java), rs.getString("name"), TransactionType.fromCode(rs.getString("type")), amount, rs.getString("currency").trim(), dueDate, rs.getBoolean("shared"))
        }.list().filterNotNull()
        var sent = 0
        for (occurrence in due) {
            val symbol = notifier.symbol(db, occurrence.currency)
            val key = "${PLANNED.code}:$today:${occurrence.occurrenceId}"
            val entry = notifier.notify(db, userId, PLANNED, Target("occurrence", occurrence.occurrenceId), key, answersOf(occurrence.type, occurrence.shared)) { reader ->
                NotificationTexts.plannedReminder(reader, occurrence.name, reader.money(occurrence.amountMinor, symbol, occurrence.currency), occurrence.dueDate, occurrence.type)
            }
            if (entry != null) sent++
            // Marked even when the type is off: that day's reminder is over either way. The payment of a shared
            // fixed expense reaches every member that day (DEC-145): its key keeps each from getting it twice.
            if (!occurrence.shared) db.sql("update app.occurrence set reminder_sent = true where id = ?").param(occurrence.occurrenceId).update()
        }
        return sent + remindShares(db, userId, today)
    }

    /** BR-NOT-009: an occurrence of the user alone is paid, or received, or skipped; a share is answered in the app. */
    private fun answersOf(type: TransactionType, shared: Boolean): String? = when {
        shared -> null
        type == TransactionType.INCOME -> "receive,skip"
        else -> "pay,skip"
    }

    /** FR-PLN-010, DEC-144: on the payment date, each member's share they have not confirmed yet, to them only. */
    private fun remindShares(db: JdbcClient, userId: UUID, today: LocalDate): Int {
        val due = db.sql(
            """
            select o.id, o.planned_payment_id from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id
            where p.split is not null and o.due_date = ? and o.state <> 'skipped'
              and not exists (select 1 from app.share_payment s where s.occurrence_id = o.id and s.user_id = ?)
            order by o.id
            """,
        ).params(today, userId).query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }.list()
        var sent = 0
        for ((occurrenceId, planId) in due) {
            val plan = plans.read(db, planId)
            val share = shared.shares(db, plan).firstOrNull { it.userId == userId.toString() } ?: continue
            val symbol = notifier.symbol(db, plan.currency)
            val entry = notifier.notify(db, userId, PLANNED, Target("occurrence", occurrenceId), "${PLANNED.code}:share:$today:$occurrenceId") { reader ->
                NotificationTexts.shareReminder(reader, plan.name, reader.money(share.amountMinor, symbol, plan.currency), today)
            }
            if (entry != null) sent++
        }
        return sent
    }

    /** FR-DBT-008, BR-DBT-005: one notification for an active debt once its due date has passed. */
    private fun remindOverdue(db: JdbcClient, userId: UUID, today: LocalDate): Int {
        class Overdue(val id: UUID, val kind: String, val person: String, val outstandingMinor: Long, val currency: String, val dueDate: LocalDate)
        val debts = db.sql(
            """
            select d.id, d.kind, btrim(c.first_name || ' ' || c.last_name), d.outstanding_minor, d.currency, d.due_date
            from app.debt d join app.counterparty c on c.id = d.counterparty_id
            where d.status = 'active' and not d.overdue_notified and d.due_date < ?
            order by d.due_date, d.id
            """,
        ).param(today).query { rs, _ ->
            Overdue(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5).trim(), rs.getObject(6, LocalDate::class.java))
        }.list()
        var sent = 0
        for (debt in debts) {
            if (!Debts.evaluateOverdue(debt.dueDate, today, DebtStatus.ACTIVE, overdueNotified = false).notify) continue
            val symbol = notifier.symbol(db, debt.currency)
            val entry = notifier.notify(db, userId, DEBTS, Target("debt", debt.id), "${DEBTS.code}:${debt.dueDate}:${debt.id}") { reader ->
                NotificationTexts.overdueDebt(reader, debt.person, reader.money(debt.outstandingMinor, symbol, debt.currency), debt.dueDate, lent = debt.kind == "lent")
            }
            if (entry != null) sent++
            // Marked even when the type is off: that due date's notice is over either way.
            db.sql("update app.debt set overdue_notified = true where id = ?").param(debt.id).update()
        }
        return sent
    }

    /**
     * FR-WAR-003, BR-WAR-003: one reminder from 30 days before a warranty expires, at the chosen time (DEC-152);
     * a warranty set with fewer days left is reminded at the next chosen time.
     */
    private fun remindWarranties(db: JdbcClient, userId: UUID, today: LocalDate, chosen: Instant, days: List<Int>): Int {
        class Held(val id: UUID, val product: String?, val expiry: LocalDate, val reminded: Int?)
        val held = db.sql(
            """
            select id, coalesce(warranty_product, note), warranty_months, app.happened_at(occurred_on, recorded_at, recorded_zone), recorded_zone, warranty_reminded_days from app.transaction
            where warranty_months is not null and not deleted and user_id = ? and warranty_set_at <= ?
            order by recorded_at, id
            """,
        ).params(userId, java.sql.Timestamp.from(chosen)).query { rs, _ ->
            val day = rs.getTimestamp(4).toInstant().atZone(ZoneId.of(rs.getString(5))).toLocalDate()
            val reminded = rs.getInt(6).takeUnless { rs.wasNull() }
            Held(rs.getObject(1, UUID::class.java), rs.getString(2), Warranties.expiryDate(day, rs.getInt(3)), reminded)
        }.list()
        var sent = 0
        for (warranty in held) {
            // DEC-204: each reminder the user chose, once; those due together are one, the nearest.
            val reminder = Warranties.reminderToSend(warranty.expiry, today, days, warranty.reminded) ?: continue
            val key = "${WARRANTIES.code}:${warranty.expiry}:${warranty.id}" + if (reminder == Warranties.REMINDER_DAYS.toInt()) "" else ":$reminder"
            val entry = notifier.notify(db, userId, WARRANTIES, Target("transaction", warranty.id), key) { reader ->
                NotificationTexts.warrantyReminder(reader, warranty.product, warranty.expiry)
            }
            if (entry != null) sent++
            // Marked even when the type is off: that reminder is over either way.
            db.sql("update app.transaction set warranty_reminded_days = ?, warranty_reminder_sent = true where id = ?").params(reminder, warranty.id).update()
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
        val DEBTS = NotificationType.DEBTS
        val WARRANTIES = NotificationType.WARRANTIES
    }
}
