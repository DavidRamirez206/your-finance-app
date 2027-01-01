package com.yourfinanceapp.backend.notifications.application

import com.yourfinanceapp.backend.common.jobs.isolated
import com.yourfinanceapp.rules.debt.DebtReminders
import com.yourfinanceapp.rules.debt.DebtStatus
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.planned.application.PlannedPaymentStore
import com.yourfinanceapp.backend.planned.application.SharedPlanSupport
import com.yourfinanceapp.backend.streaks.StreakReader
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.notification.NotificationKeys
import com.yourfinanceapp.rules.notification.NotificationTexts
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.PlannedReminders
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.notification.ReminderTimes
import com.yourfinanceapp.rules.notification.ReminderWindow
import com.yourfinanceapp.rules.notification.UsageReminder
import com.yourfinanceapp.rules.statistics.OccurrenceState
import com.yourfinanceapp.rules.warranty.Warranties
import java.sql.ResultSet
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service

/** What one run sent, and for how many users something failed. */
data class RemindersSent(val plannedPayments: Int, val usage: Int, val overdueDebts: Int = 0, val warranties: Int = 0, val failed: Int = 0, val debts: Int = 0) {
    val total get() = plannedPayments + usage + overdueDebts + warranties + debts
}

/**
 * Scheduled notifications (BR-NOT-006), sent by the server at the moment they are due (ADR-0043): what each user has at
 * that time of their day, in their time zone. The reminders of planned payments and debts come at the time of the type or at
 * their own one (BR-NOT-005, DEC-311, DEC-331); overdue debts, warranties and the app usage reminder at the time of their type. Each
 * one carries the key of what it tells ([NotificationKeys]), so a repeated or late run never sends it twice, and the
 * phone, which raises the same ones by itself, shows it once (BR-NOT-010).
 */
@Service
class RemindersJob(
    private val system: SystemDatabase,
    private val users: UserTransaction,
    private val notifier: Notifier,
    private val clock: Clock,
    private val plans: PlannedPaymentStore,
    private val shared: SharedPlanSupport,
    private val streaks: StreakReader,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private class Schedule(
        val userId: UUID, val zone: ZoneId, val plannedAt: LocalTime, val usageAt: LocalTime, val debtsAt: LocalTime, val warrantiesAt: LocalTime,
        val warrantyDays: List<Int>,
        /** When the user's planned payments with a time of their own remind, about these days (DEC-311). */
        val own: List<Instant>,
        /** When their debts with a time of their own do (DEC-331). */
        val ownDebts: List<Instant>,
    )

    private class Due(
        val occurrenceId: UUID,
        val name: String,
        val type: TransactionType,
        val amountMinor: Long,
        val currency: String,
        val dueDate: LocalDate,
        val shared: Boolean,
    )

    /** The first moment after [after] at which someone has something scheduled, by the times they chose; null without users. */
    fun next(after: Instant): Instant? {
        val from = after.plusNanos(1)
        val schedules = system.run { db -> schedules(db, after) }
        val ofTypes = schedules.flatMap { s -> listOf(s.plannedAt, s.usageAt, s.debtsAt, s.warrantiesAt).map { s.zone to it } }.distinct()
            .map { (zone, time) -> ReminderTimes.momentOf(ReminderTimes.nextDay(from, time, zone), time, zone) }
        return (ofTypes + schedules.flatMap { it.own + it.ownDebts }.filter { it.isAfter(after) }).minOrNull()
    }

    /** Sends what came due after [since] and until [now]; without [since], everything due today until now. */
    fun run(now: Instant = clock.instant(), since: Instant? = null): RemindersSent {
        var planned = 0
        var usage = 0
        var debts = 0
        var overdue = 0
        var warranties = 0
        var failed = 0
        fun part(name: String, userId: UUID, send: (JdbcClient) -> Int): Int =
            isolated<Int?>(log, name, userId, null) { users.run(userId) { db -> send(db) } } ?: 0.also { failed++ }
        for (schedule in system.run { db -> schedules(db, now) }) {
            val userId = schedule.userId
            val window = ReminderWindow(since, now, schedule.zone)
            for (day in window.days) {
                fun own(moments: List<Instant>) = moments.any { it in window && window.dayOf(it) == day }
                if (window.reaches(day, schedule.plannedAt) || own(schedule.own)) {
                    planned += part("planned-payment reminders", userId) { db -> remindPlanned(db, userId, day, schedule.plannedAt, window) }
                }
                if (window.reaches(day, schedule.debtsAt) || own(schedule.ownDebts)) {
                    debts += part("debt reminders", userId) { db -> remindDebts(db, userId, day, schedule.debtsAt, window) }
                }
                if (window.reaches(day, schedule.debtsAt)) overdue += part("overdue debts", userId) { db -> remindOverdue(db, userId, day) }
                if (window.reaches(day, schedule.warrantiesAt)) {
                    val chosen = ReminderTimes.momentOf(day, schedule.warrantiesAt, schedule.zone)
                    warranties += part("warranty reminders", userId) { db -> remindWarranties(db, userId, day, chosen, schedule.warrantyDays) }
                }
                if (window.reaches(day, schedule.usageAt)) usage += part("usage reminder", userId) { db -> remindUsage(db, userId, day, schedule.zone) }
            }
        }
        val sent = RemindersSent(planned, usage, overdue, warranties, failed, debts)
        // Some moments have nothing to send, as when everything was paid: they say nothing either.
        if (sent.total + failed > 0) log.info("scheduled notifications planned={} usage={} debts={} overdue={} warranties={} failed={}", planned, usage, debts, overdue, warranties, failed)
        return sent
    }

    /** A pending payment with a time of its own: what says when it reminds. */
    private class Own(val time: LocalTime, val dueDate: LocalDate, val offsets: List<ReminderOffset>, val setAt: Instant?)

    /** A debt with a time of its own, which reminds as [Own] does. */
    private class OwnDebt(val time: LocalTime, val dueDate: LocalDate, val dayAfter: Boolean, val reminders: String?, val setAt: Instant)

    /** The times of every user and, of the payments and debts with one of their own, when those due around [now] remind. */
    private fun schedules(db: JdbcClient, now: Instant): List<Schedule> {
        val around = now.atZone(ZoneOffset.UTC).toLocalDate()
        val own = db.sql(
            """
            select p.user_id, p.remind_at, o.due_date, array_to_string(p.reminders, ','), p.reminder, p.remind_set_at
            from app.planned_payment p join app.occurrence o on o.planned_payment_id = p.id
            where p.remind_at is not null and p.split is null and o.state = 'pending' and o.due_date between ? and ?
            """,
        ).params(around.minusDays(2 + PlannedReminders.DAYS_AFTER), around.plusDays(FARTHEST_REMINDER + 2)).query { rs, _ ->
            rs.getObject(1, UUID::class.java) to Own(
                rs.getObject(2, LocalTime::class.java), rs.getObject(3, LocalDate::class.java), PlannedReminders.stored(rs.getString(4), rs.getString(5)),
                rs.getTimestamp(6)?.toInstant(),
            )
        }.list().groupBy({ it.first }, { it.second })
        val ownDebts = db.sql(
            """
            select d.user_id, d.remind_at, coalesce(o.due_date, d.due_date), o.due_date < d.due_date, array_to_string(d.reminders, ','), coalesce(d.remind_set_at, d.created_at)
            $DEBTS_DUE and d.remind_at is not null
            """,
        ).params(around.minusDays(2 + PlannedReminders.DAYS_AFTER), around.plusDays(FARTHEST_REMINDER + 2)).query { rs, _ ->
            rs.getObject(1, UUID::class.java) to
                OwnDebt(rs.getObject(2, LocalTime::class.java), rs.getObject(3, LocalDate::class.java), rs.getBoolean(4), rs.getString(5), rs.getTimestamp(6).toInstant())
        }.list().groupBy({ it.first }, { it.second })
        return db.sql(
            """
            select u.id, u.time_zone, p.remind_at, r.remind_at, d.remind_at, w.remind_at, array_to_string(w.remind_days, ',') from app.app_user u
            left join app.notification_preference p on p.user_id = u.id and p.type = ?
            left join app.notification_preference r on r.user_id = u.id and r.type = ?
            left join app.notification_preference d on d.user_id = u.id and d.type = ?
            left join app.notification_preference w on w.user_id = u.id and w.type = ?
            """,
        ).params(PLANNED.code, USAGE.code, DEBTS.code, WARRANTIES.code).query { rs, _ ->
            val userId = rs.getObject(1, UUID::class.java)
            val zone = zoneOrDefault(rs.getString(2))
            Schedule(
                userId, zone,
                rs.getObject(3, LocalTime::class.java) ?: PLANNED.defaultTime!!, rs.getObject(4, LocalTime::class.java) ?: USAGE.defaultTime!!,
                rs.getObject(5, LocalTime::class.java) ?: DEBTS.defaultTime!!, rs.getObject(6, LocalTime::class.java) ?: WARRANTIES.defaultTime!!,
                rs.getString(7)?.split(',')?.map { it.trim().toInt() } ?: Warranties.DEFAULT_REMINDER_DAYS,
                own[userId].orEmpty().flatMap { PlannedReminders.all(it.offsets, it.dueDate, OccurrenceState.PENDING, it.time, zone, it.setAt, shared = false) }.distinct(),
                ownDebts[userId].orEmpty().flatMap { DebtReminders.moments(DebtReminders.stored(it.reminders), it.dueDate, it.time, zone, it.setAt, it.dayAfter) }.distinct(),
            )
        }.list()
    }

    /** FR-PLN-006: pending occurrences with a reminder on [day], the one of the day after included, whose moment is in [window] (BR-PLN-006, DEC-206, DEC-311, DEC-318). */
    private fun remindPlanned(db: JdbcClient, userId: UUID, day: LocalDate, typeTime: LocalTime, window: ReminderWindow): Int {
        val due = db.sql(
            """
            select o.id, o.due_date, o.principal_minor, o.interest_minor, o.insurance_minor, p.reminder, p.name, p.type, p.amount_minor, p.currency,
              p.split is not null as shared, array_to_string(p.reminders, ',') as reminders, p.remind_at, p.remind_set_at
            from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id
            where o.state = 'pending' and o.due_date between ? and ?
            order by o.due_date, p.name, o.id
            """,
        ).params(day.minusDays(PlannedReminders.DAYS_AFTER), day.plusDays(FARTHEST_REMINDER)).query { rs, _ ->
            val dueDate = rs.getObject("due_date", LocalDate::class.java)
            val isShared = rs.getBoolean("shared")
            // A shared fixed expense reaches each member at the time of their own type (DEC-145).
            val time = rs.getObject("remind_at", LocalTime::class.java)?.takeUnless { isShared } ?: typeTime
            val moments = PlannedReminders.all(
                PlannedReminders.stored(rs.getString("reminders"), rs.getString("reminder")), dueDate, OccurrenceState.PENDING, time, window.zone,
                rs.getTimestamp("remind_set_at")?.toInstant(), isShared,
            )
            if (moments.none { it in window && it.atZone(window.zone).toLocalDate() == day }) return@query null
            val principal = rs.getLong("principal_minor").takeUnless { rs.wasNull() }
            val amount = principal?.let { it + rs.getLong("interest_minor") + rs.getLong("insurance_minor") } ?: rs.getLong("amount_minor")
            Due(rs.getObject("id", UUID::class.java), rs.getString("name"), TransactionType.fromCode(rs.getString("type")), amount, rs.getString("currency").trim(), dueDate, isShared)
        }.list().filterNotNull()
        val endOfDay = endOf(day, window.zone)
        val sent = due.count { occurrence ->
            val symbol = notifier.symbol(db, occurrence.currency)
            notifier.notify(
                db, userId, PLANNED, Target("occurrence", occurrence.occurrenceId), NotificationKeys.planned(day, occurrence.occurrenceId.toString()),
                answersOf(occurrence.type, occurrence.shared), endOfDay,
            ) { reader ->
                NotificationTexts.plannedReminder(
                    reader, occurrence.name, reader.money(occurrence.amountMinor, symbol, occurrence.currency), occurrence.dueDate, occurrence.type, day,
                    occurrence.occurrenceId.toString(),
                )
            } != null
        }
        return sent + if (window.reaches(day, typeTime)) remindShares(db, userId, day, endOfDay) else 0
    }

    /** BR-NOT-009: an occurrence of the user alone is paid, or received, or skipped; a share is answered in the app. */
    private fun answersOf(type: TransactionType, shared: Boolean): String? = when {
        shared -> null
        type == TransactionType.INCOME -> "receive,skip"
        else -> "pay,skip"
    }

    /** FR-PLN-010, DEC-144: on the payment date, each member's share they have not confirmed yet, to them only. */
    private fun remindShares(db: JdbcClient, userId: UUID, today: LocalDate, endOfDay: Instant): Int {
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
            val key = NotificationKeys.share(today, occurrenceId.toString())
            val entry = notifier.notify(db, userId, PLANNED, Target("occurrence", occurrenceId), key, expiresAt = endOfDay) { reader ->
                NotificationTexts.shareReminder(reader, plan.name, reader.money(share.amountMinor, symbol, plan.currency))
            }
            if (entry != null) sent++
        }
        return sent
    }

    /** An active debt, or an installment of a bank loan, as its notifications tell it. */
    private class Owed(val id: UUID, val lent: Boolean, val person: String, val amountMinor: Long, val currency: String, val dueDate: LocalDate)

    private fun owed(rs: ResultSet) =
        Owed(rs.getObject(1, UUID::class.java), rs.getString(2) == "lent", rs.getString(3), rs.getLong(4), rs.getString(5).trim(), rs.getObject(6, LocalDate::class.java))

    /**
     * FR-DBT-022: active debts with a reminder on [day], at their own time or at the one of debts, whose moment is in [window]
     * (BR-DBT-023). Of a bank loan each pending installment is told apart, and opens it to be paid.
     */
    private fun remindDebts(db: JdbcClient, userId: UUID, day: LocalDate, typeTime: LocalTime, window: ReminderWindow): Int {
        val due = db.sql(
            """
            select coalesce(o.id, d.id), d.kind, (select btrim(c.first_name || ' ' || c.last_name) from app.counterparty c where c.id = d.counterparty_id),
              case when o.id is null then d.outstanding_minor else coalesce(o.principal_minor, 0) + coalesce(o.interest_minor, 0) + o.insurance_minor end,
              d.currency, coalesce(o.due_date, d.due_date) as due_on, o.id is not null, array_to_string(d.reminders, ','), d.remind_at, coalesce(d.remind_set_at, d.created_at),
              o.due_date < d.due_date
            $DEBTS_DUE
            order by due_on, d.id
            """,
        ).params(day.minusDays(PlannedReminders.DAYS_AFTER), day.plusDays(FARTHEST_REMINDER)).query { rs, _ ->
            val owed = owed(rs)
            val moments = DebtReminders.moments(
                DebtReminders.stored(rs.getString(8)), owed.dueDate, rs.getObject(9, LocalTime::class.java) ?: typeTime, window.zone, rs.getTimestamp(10).toInstant(), dayAfter = rs.getBoolean(11),
            )
            (owed to rs.getBoolean(7)).takeIf { moments.any { it in window && window.dayOf(it) == day } }
        }.list().filterNotNull()
        return due.count { (owed, installment) ->
            val symbol = notifier.symbol(db, owed.currency)
            val id = owed.id.toString()
            notifier.notify(
                db, userId, DEBTS, Target(if (installment) "occurrence" else "debt", owed.id), NotificationKeys.debt(day, id), expiresAt = endOf(day, window.zone),
            ) { reader ->
                val amount = reader.money(owed.amountMinor, symbol, owed.currency)
                if (installment) NotificationTexts.installmentReminder(reader, owed.person, amount, owed.dueDate, day, id)
                else NotificationTexts.debtReminder(reader, owed.person, amount, owed.dueDate, owed.lent, day, id)
            } != null
        }
    }

    /** FR-DBT-008, BR-DBT-005: one notification for an active debt once its due date has passed. */
    private fun remindOverdue(db: JdbcClient, userId: UUID, today: LocalDate): Int {
        val debts = db.sql(
            """
            select d.id, d.kind, btrim(c.first_name || ' ' || c.last_name), d.outstanding_minor, d.currency, d.due_date
            from app.debt d join app.counterparty c on c.id = d.counterparty_id
            where d.status = 'active' and not d.overdue_notified and d.due_date < ?
            order by d.due_date, d.id
            """,
        ).param(today).query { rs, _ -> owed(rs) }.list()
        var sent = 0
        for (debt in debts) {
            if (!Debts.evaluateOverdue(debt.dueDate, today, DebtStatus.ACTIVE, overdueNotified = false).notify) continue
            val symbol = notifier.symbol(db, debt.currency)
            val entry = notifier.notify(db, userId, DEBTS, Target("debt", debt.id), NotificationKeys.overdue(debt.dueDate, debt.id.toString())) { reader ->
                NotificationTexts.overdueDebt(reader, debt.person, reader.money(debt.amountMinor, symbol, debt.currency), debt.dueDate, debt.lent)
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
            val key = NotificationKeys.warranty(warranty.expiry, warranty.id.toString(), reminder)
            val entry = notifier.notify(db, userId, WARRANTIES, Target("transaction", warranty.id), key) { reader ->
                NotificationTexts.warrantyReminder(reader, warranty.product, warranty.expiry, today)
            }
            if (entry != null) sent++
            // Marked even when the type is off: that reminder is over either way.
            db.sql("update app.transaction set warranty_reminded_days = ?, warranty_reminder_sent = true where id = ?").params(reminder, warranty.id).update()
        }
        return sent
    }

    /** BR-NOT-003: one reminder on a local day in which the user recorded nothing; what others record in a joint account is theirs. */
    private fun remindUsage(db: JdbcClient, userId: UUID, day: LocalDate, zone: ZoneId): Int {
        val end = endOf(day, zone)
        val recorded = db.sql("select count(*) from app.transaction where user_id = ? and recorded_at >= ? and recorded_at < ?")
            .params(userId, java.sql.Timestamp.from(day.atStartOfDay(zone).toInstant()), java.sql.Timestamp.from(end)).query(Int::class.java).single()
        if (!UsageReminder.due(recorded, sentToday = false)) return 0
        val streak = streaks.atRisk(db, userId, day)
        val entry = notifier.notify(db, userId, USAGE, null, NotificationKeys.usage(day), expiresAt = end) { reader -> NotificationTexts.usageReminder(reader, day, streak) }
        return if (entry != null) 1 else 0
    }

    private fun endOf(day: LocalDate, zone: ZoneId): Instant = day.plusDays(1).atStartOfDay(zone).toInstant()

    /** A zone the runtime no longer knows falls back to the default of new users instead of failing the run. */
    private fun zoneOrDefault(id: String): ZoneId = try {
        ZoneId.of(id)
    } catch (e: java.time.DateTimeException) {
        log.warn("unknown time zone in a profile, default used")
        ZoneId.of(DEFAULT_ZONE)
    }

    private companion object {
        const val DEFAULT_ZONE = "America/Bogota"

        /**
         * BR-DBT-023: what the active debts have due between two days: each debt itself or, of a bank loan, each of its pending
         * installments ([o]). That the last one was not paid is told as any overdue debt (FR-DBT-008).
         */
        const val DEBTS_DUE = """
            from app.debt d left join
              (app.installment_plan l join app.planned_payment p on p.installment_plan_id = l.id join app.occurrence o on o.planned_payment_id = p.id and o.state = 'pending')
              on d.source = 'bank_loan' and l.user_id = d.user_id and l.debt_id = d.id
            where d.status = 'active' and (d.source = 'person' or o.id is not null) and coalesce(o.due_date, d.due_date) between ? and ?
        """

        /** The most days before a due date that something reminds. */
        val FARTHEST_REMINDER = ReminderOffset.entries.maxOf { it.daysBefore ?: 0 }
        val PLANNED = NotificationType.PLANNED_PAYMENTS
        val USAGE = NotificationType.USAGE_REMINDER
        val DEBTS = NotificationType.DEBTS
        val WARRANTIES = NotificationType.WARRANTIES
    }
}
