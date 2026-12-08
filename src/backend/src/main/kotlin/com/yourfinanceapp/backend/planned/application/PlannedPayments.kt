package com.yourfinanceapp.backend.planned.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.planned.CheckedPlanned
import com.yourfinanceapp.rules.planned.Horizon
import com.yourfinanceapp.rules.planned.OccurrenceIds
import com.yourfinanceapp.rules.planned.PlannedDraft
import com.yourfinanceapp.rules.planned.PlannedPayments
import com.yourfinanceapp.rules.planned.RecurrenceSpec
import java.sql.ResultSet
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** A recurrence as sent by the app; weekdays are codes 0 (Sunday) to 6 (Saturday). */
data class RecurrencePayload(
    val unit: String,
    val every: Int = 1,
    val weekdays: List<Int>? = null,
    val monthlyMode: String? = null,
    val monthDay: Int? = null,
    val ordinal: Int? = null,
    val weekday: Int? = null,
    val end: String = "never",
    val untilDate: LocalDate? = null,
    val count: Int? = null,
) {
    fun spec(): RecurrenceSpec {
        if (weekdays.orEmpty().any { it !in 0..6 }) throw CommandRejected("BR-PLN-004")
        return RecurrenceSpec(
            unit, every, weekdays?.takeIf { it.isNotEmpty() }?.fold(0) { mask, code -> mask or (1 shl code) },
            monthlyMode, monthDay, ordinal, weekday, end, untilDate, count,
        )
    }
}

/** FR-PLN-001, FR-PLN-003: the whole planned payment as the user left it. */
data class PlannedPaymentPayload(
    val id: UUID,
    val type: String,
    val name: String,
    val description: String? = null,
    val categoryId: UUID,
    val accountId: UUID,
    val amountMinor: Long,
    val currency: String,
    val paymentMethod: String? = null,
    val counterpartyId: UUID? = null,
    val tagIds: List<UUID> = emptyList(),
    val paymentDate: LocalDate,
    val reminder: String = "none",
    /** Null for a one-time planned payment. */
    val recurrence: RecurrencePayload? = null,
)

/** A stored planned payment, as far as the commands need it. */
class StoredPlanned(
    val id: UUID,
    val type: String,
    val name: String,
    val description: String?,
    val categoryId: UUID,
    val accountId: UUID,
    val amountMinor: Long,
    val currency: String,
    val paymentMethod: String,
    val counterpartyId: UUID?,
    val paymentDate: LocalDate,
    val recurrence: RecurrenceSpec?,
    val installmentPlanId: UUID?,
    val tagIds: List<UUID>,
)

/** Planned payments and their occurrences (PLN, ADR-0024). */
@Component
class PlannedPaymentStore(private val ledger: TransactionLedger) {

    /** The user's day when the command was recorded: what "today" means for its rules. */
    fun today(context: CommandContext): LocalDate = context.request.recordedAt.atZone(ZoneId.of(context.request.recordedZone)).toLocalDate()

    fun lock(db: JdbcClient, id: UUID): StoredPlanned =
        db.sql("select * from app.planned_payment where id = ? for update").param(id).query { rs, _ -> read(db, rs) }.list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")

    private fun read(db: JdbcClient, rs: ResultSet): StoredPlanned {
        val id = rs.getObject("id", UUID::class.java)
        val recurrence = rs.getString("rec_unit")?.let { unit ->
            RecurrenceSpec(
                unit = unit, every = rs.getInt("rec_every"), weekdays = rs.getObject("rec_weekdays")?.let { (it as Number).toInt() },
                monthlyMode = rs.getString("rec_monthly_mode"), monthDay = rs.getObject("rec_month_day")?.let { (it as Number).toInt() },
                ordinal = rs.getObject("rec_ordinal")?.let { (it as Number).toInt() }, weekday = rs.getObject("rec_weekday")?.let { (it as Number).toInt() },
                end = rs.getString("rec_end"), untilDate = rs.getObject("rec_until", LocalDate::class.java), count = rs.getObject("rec_count")?.let { (it as Number).toInt() },
            )
        }
        return StoredPlanned(
            id, rs.getString("type"), rs.getString("name"), rs.getString("description"), rs.getObject("category_id", UUID::class.java),
            rs.getObject("account_id", UUID::class.java), rs.getLong("amount_minor"), rs.getString("currency").trim(), rs.getString("payment_method"),
            rs.getObject("counterparty_id", UUID::class.java), rs.getObject("payment_date", LocalDate::class.java), recurrence,
            rs.getObject("installment_plan_id", UUID::class.java),
            db.sql("select tag_id from app.planned_payment_tag where planned_payment_id = ? order by tag_id").param(id).query(UUID::class.java).list(),
        )
    }

    /** BR-PLN-001 to BR-PLN-006 against the stored account, category, payer or payee and tags. */
    fun check(db: JdbcClient, payload: PlannedPaymentPayload, today: LocalDate, paymentDateChanged: Boolean): CheckedPlanned {
        val type = TransactionType.entries.firstOrNull { it.code == payload.type } ?: throw CommandRejected("BR-PLN-001")
        val accountType = db.sql("select type from app.account where id = ?").param(payload.accountId).query(String::class.java).list().firstOrNull()
            ?.let(AccountType::fromCode) ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (payload.counterpartyId != null) {
            val known = db.sql("select count(*) from app.counterparty where id = ?").param(payload.counterpartyId).query(Long::class.java).single()
            if (known == 0L) throw CommandRejected("BR-XCT-008", "not_found")
        }
        ledger.requireTags(db, payload.tagIds)
        return PlannedPayments.check(
            PlannedDraft(
                type = type, name = payload.name, description = payload.description, amountMinor = payload.amountMinor,
                accountType = accountType, categoryType = ledger.categoryType(db, payload.categoryId),
                paymentMethod = payload.paymentMethod?.let { PaymentMethod.fromCode(it) ?: throw CommandRejected("BR-TRX-005") },
                tagIds = payload.tagIds.map(UUID::toString), hasCounterparty = payload.counterpartyId != null,
                paymentDate = payload.paymentDate, reminder = payload.reminder, recurrence = payload.recurrence?.spec(),
            ),
            today, paymentDateChanged,
        ).orReject()
    }

    /** Writes the row and its tags; [insert] for a new planned payment. */
    fun write(db: JdbcClient, userId: UUID, payload: PlannedPaymentPayload, checked: CheckedPlanned, insert: Boolean) {
        val draft = checked.draft
        val r = draft.recurrence
        val values = listOf(
            draft.type.code, draft.name, draft.description, payload.categoryId, payload.accountId, draft.amountMinor, payload.currency,
            draft.paymentMethod!!.code, payload.counterpartyId, if (r == null) "one_time" else "recurring", draft.paymentDate, draft.reminder,
            r?.unit, r?.every, r?.weekdays, r?.monthlyMode, r?.monthDay, r?.ordinal, r?.weekday, r?.end, r?.untilDate, r?.count,
        )
        if (insert) {
            db.sql(
                """
                insert into app.planned_payment (type, name, description, category_id, account_id, amount_minor, currency, payment_method,
                  counterparty_id, frequency, payment_date, reminder, rec_unit, rec_every, rec_weekdays, rec_monthly_mode, rec_month_day,
                  rec_ordinal, rec_weekday, rec_end, rec_until, rec_count, id, user_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
            ).params(values + listOf(payload.id, userId)).update()
        } else {
            db.sql(
                """
                update app.planned_payment set type = ?, name = ?, description = ?, category_id = ?, account_id = ?, amount_minor = ?,
                  currency = ?, payment_method = ?, counterparty_id = ?, frequency = ?, payment_date = ?, reminder = ?, rec_unit = ?,
                  rec_every = ?, rec_weekdays = ?, rec_monthly_mode = ?, rec_month_day = ?, rec_ordinal = ?, rec_weekday = ?, rec_end = ?,
                  rec_until = ?, rec_count = ?
                where id = ?
                """,
            ).params(values + listOf(payload.id)).update()
        }
        replaceTags(db, userId, payload.id, payload.tagIds)
    }

    /** BR-PLN-011, BR-PLN-014: the editable fields of an installment plan's planned payment. */
    fun updateInstallmentPayment(db: JdbcClient, userId: UUID, payload: PlannedPaymentPayload, stored: StoredPlanned) {
        if (payload.counterpartyId != null) {
            val known = db.sql("select count(*) from app.counterparty where id = ?").param(payload.counterpartyId).query(Long::class.java).single()
            if (known == 0L) throw CommandRejected("BR-XCT-008", "not_found")
        }
        ledger.requireTags(db, payload.tagIds)
        val (name, description) = PlannedPayments.checkInstallmentEdit(
            payload.name, payload.description, ledger.categoryType(db, payload.categoryId), payload.reminder, payload.tagIds.map(UUID::toString),
        ).orReject()
        db.sql(
            """
            update app.planned_payment set name = ?, name_auto = name_auto and name = ?, description = ?, category_id = ?,
              counterparty_id = ?, reminder = ?
            where id = ?
            """,
        ).params(name, name, description, payload.categoryId, payload.counterpartyId, payload.reminder, stored.id).update()
        replaceTags(db, userId, stored.id, payload.tagIds)
    }

    fun replaceTags(db: JdbcClient, userId: UUID, id: UUID, tagIds: List<UUID>) {
        db.sql("delete from app.planned_payment_tag where planned_payment_id = ?").param(id).update()
        for (tag in tagIds.distinct()) {
            db.sql("insert into app.planned_payment_tag (user_id, planned_payment_id, tag_id) values (?, ?, ?)").params(userId, id, tag).update()
        }
    }

    /**
     * ADR-0024: creates the occurrences that are missing. Regenerating, after the schedule changed, first
     * removes the pending occurrences due [today] or later. Installment plans keep theirs (BR-PLN-011).
     * Returns how many were created.
     */
    fun extend(db: JdbcClient, userId: UUID, payment: StoredPlanned, today: LocalDate, regenerate: Boolean = false): Int {
        if (payment.installmentPlanId != null) return 0
        if (regenerate) {
            db.sql("delete from app.occurrence where planned_payment_id = ? and state = 'pending' and due_date >= ?").params(payment.id, today).update()
        }
        val existing = db.sql("select due_date from app.occurrence where planned_payment_id = ?").param(payment.id).query(LocalDate::class.java).list()
        val recurrence = payment.recurrence?.let { PlannedPayments.build(it).orReject() }
        val dates = Horizon.dueDates(recurrence, payment.paymentDate, today, existing, regenerate)
        return dates.sumOf { date ->
            db.sql("insert into app.occurrence (id, user_id, planned_payment_id, due_date) values (?, ?, ?, ?) on conflict do nothing")
                .params(UUID.fromString(OccurrenceIds.of(payment.id.toString(), date)), userId, payment.id, date).update()
        }
    }

    /** The daily completion of every recurring planned payment of the user in the current transaction. */
    fun extendAll(db: JdbcClient, userId: UUID, today: LocalDate): Int =
        db.sql("select id from app.planned_payment where frequency = 'recurring' and installment_plan_id is null order by id")
            .query(UUID::class.java).list().sumOf { extend(db, userId, lock(db, it), today) }
}
