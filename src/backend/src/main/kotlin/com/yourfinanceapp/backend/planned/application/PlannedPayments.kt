package com.yourfinanceapp.backend.planned.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.notification.PlannedReminders
import com.yourfinanceapp.rules.notification.ReminderTimes
import com.yourfinanceapp.rules.planned.CheckedPlanned
import com.yourfinanceapp.rules.planned.Horizon
import com.yourfinanceapp.rules.planned.OccurrenceIds
import com.yourfinanceapp.rules.planned.PlannedDraft
import com.yourfinanceapp.rules.planned.PlannedPayments
import com.yourfinanceapp.rules.planned.PlanSplit
import com.yourfinanceapp.rules.planned.RecurrenceSpec
import com.yourfinanceapp.rules.planned.SharedPlans
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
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
    /** Null on a planned transfer (BR-PLN-019). */
    val categoryId: UUID? = null,
    val accountId: UUID,
    val amountMinor: Long,
    val currency: String,
    val paymentMethod: String? = null,
    val counterpartyId: UUID? = null,
    val tagIds: List<UUID> = emptyList(),
    val paymentDate: LocalDate,
    val reminder: String = "none",
    /** DEC-206: one to three reminders; null keeps the single [reminder]. */
    val reminders: List<String>? = null,
    /**
     * DEC-311: the time of its reminders, `HH:mm`, or empty to follow the time of planned-payment reminders. Null, as an
     * app that does not know it sends it, leaves the one it has.
     */
    val remindAt: String? = null,
    /** Null for a one-time planned payment. */
    val recurrence: RecurrencePayload? = null,
    /** FR-PLN-009: equal or per_person on a shared fixed expense charged to a joint account; null otherwise. */
    val split: String? = null,
    /** BR-PLN-015: member id to amount, when [split] is per_person. */
    val perPerson: Map<UUID, Long>? = null,
    /** BR-ACC-030: the card this planned payment is the handling fee of. */
    val cardId: UUID? = null,
    /** BR-PLN-019: where a planned transfer goes; [accountId] is where it leaves from. */
    val destinationAccountId: UUID? = null,
    /** BR-TRX-028: the debit card it is paid with. */
    val debitCardId: UUID? = null,
)

/** A stored planned payment, as far as the commands need it. */
class StoredPlanned(
    val id: UUID,
    val type: String,
    val name: String,
    val description: String?,
    /** Null only on a shared fixed expense passed to a new owner who has not chosen one yet (DEC-148). */
    val categoryId: UUID?,
    val accountId: UUID,
    val amountMinor: Long,
    val currency: String,
    val paymentMethod: String,
    val counterpartyId: UUID?,
    val paymentDate: LocalDate,
    val recurrence: RecurrenceSpec?,
    val installmentPlanId: UUID?,
    val tagIds: List<UUID>,
    val userId: UUID,
    /** FR-PLN-009: the split of a shared fixed expense; null on any other planned payment. */
    val split: String?,
    val perPerson: Map<UUID, Long>,
    val cardId: UUID?,
    val destinationAccountId: UUID?,
    val debitCardId: UUID?,
)

/** Planned payments and their occurrences (PLN, ADR-0024). */
@Component
class PlannedPaymentStore(private val ledger: TransactionLedger, private val mapper: ObjectMapper) {
    private val perPersonType = object : TypeReference<Map<String, Long>>() {}

    /**
     * A planned payment the current user can read without locking it: their own, or the shared fixed
     * expense of a joint account they are in (FR-PLN-009).
     */
    fun read(db: JdbcClient, id: UUID): StoredPlanned =
        db.sql("select * from app.planned_payment where id = ?").param(id).query { rs, _ -> read(db, rs) }.list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")

    /** BR-PLN-017: a shared fixed expense is changed only by its owner; the others are told why. */
    fun lockOwn(db: JdbcClient, id: UUID, userId: UUID): StoredPlanned {
        val owner = db.sql("select user_id from app.planned_payment where id = ?").param(id).query(UUID::class.java).list().firstOrNull()
        if (owner != null && owner != userId) SharedPlans.checkOwner(false).orRefuse()
        return lock(db, id)
    }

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
            rs.getObject("user_id", UUID::class.java), rs.getString("split"),
            rs.getString("per_person")?.let { json -> mapper.readValue(json, perPersonType).mapKeys { UUID.fromString(it.key) } }.orEmpty(),
            rs.getObject("card_id", UUID::class.java), rs.getObject("destination_account_id", UUID::class.java),
            rs.getObject("debit_card_id", UUID::class.java),
        )
    }

    /** BR-PLN-001 to BR-PLN-006 against the stored account, category, payer or payee and tags. */
    fun check(db: JdbcClient, payload: PlannedPaymentPayload, today: LocalDate, paymentDateChanged: Boolean): CheckedPlanned {
        val type = TransactionType.entries.firstOrNull { it.code == payload.type } ?: throw CommandRejected("BR-PLN-001")
        fun account(id: UUID) = db.sql("select type, currency from app.account where id = ?").param(id)
            .query { rs, _ -> AccountType.fromCode(rs.getString(1)) to rs.getString(2).trim() }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val (accountType, accountCurrency) = account(payload.accountId)
        if (type != TransactionType.TRANSFER && payload.destinationAccountId != null) throw CommandRejected("BR-PLN-019", "destination")
        if (payload.counterpartyId != null) {
            val known = db.sql("select count(*) from app.counterparty where id = ?").param(payload.counterpartyId).query(Long::class.java).single()
            if (known == 0L) throw CommandRejected("BR-XCT-008", "not_found")
        }
        ledger.requireTags(db, payload.tagIds)
        return PlannedPayments.check(
            PlannedDraft(
                type = type, name = payload.name, description = payload.description, amountMinor = payload.amountMinor,
                accountType = accountType, categoryType = ledger.categoryType(db, payload.categoryId, type),
                paymentMethod = payload.paymentMethod?.let { PaymentMethod.fromCode(it) ?: throw CommandRejected("BR-TRX-005") },
                tagIds = payload.tagIds.map(UUID::toString), hasCounterparty = payload.counterpartyId != null,
                paymentDate = payload.paymentDate, reminder = payload.reminder, recurrence = payload.recurrence?.spec(), reminders = payload.reminders,
                destinationType = payload.destinationAccountId?.let { account(it).first }, sameAccount = payload.destinationAccountId == payload.accountId,
                inAccountCurrency = payload.currency == accountCurrency,
            ),
            today, paymentDateChanged,
        ).orReject()
    }

    /** Writes the row and its tags; [insert] for a new planned payment. */
    fun write(db: JdbcClient, userId: UUID, payload: PlannedPaymentPayload, checked: CheckedPlanned, insert: Boolean, recordedAt: Instant) {
        val remindersBefore = reminderSettings(db, payload.id)
        val draft = checked.draft
        val r = draft.recurrence
        val values = listOf(
            draft.type.code, draft.name, draft.description, payload.categoryId, payload.accountId, draft.amountMinor, payload.currency,
            draft.paymentMethod!!.code, payload.counterpartyId, if (r == null) "one_time" else "recurring", draft.paymentDate, draft.reminder,
            r?.unit, r?.every, r?.weekdays, r?.monthlyMode, r?.monthDay, r?.ordinal, r?.weekday, r?.end, r?.untilDate, r?.count,
        )
        val shared = listOf(payload.destinationAccountId, payload.split, payload.perPerson?.takeIf { payload.split == PlanSplit.PER_PERSON.code }?.let { amounts -> mapper.writeValueAsString(amounts.mapKeys { it.key.toString() }) })
        val before = if (insert) null else db.sql("select debit_card_id from app.planned_payment where id = ? and account_id = ? and debit_card_id is not null").params(payload.id, payload.accountId).query(UUID::class.java).list().firstOrNull()
        val card = ledger.debitCard(db, payload.debitCardId, payload.accountId, draft.paymentMethod, kept = before)
        if (insert) {
            db.sql(
                """
                insert into app.planned_payment (type, name, description, category_id, account_id, amount_minor, currency, payment_method,
                  counterparty_id, frequency, payment_date, reminder, rec_unit, rec_every, rec_weekdays, rec_monthly_mode, rec_month_day,
                  rec_ordinal, rec_weekday, rec_end, rec_until, rec_count, destination_account_id, split, per_person, debit_card_id, id, user_id, card_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                """,
            ).params(values + shared + listOf(card, payload.id, userId, payload.cardId)).update()
        } else {
            db.sql(
                """
                update app.planned_payment set type = ?, name = ?, description = ?, category_id = ?, account_id = ?, amount_minor = ?,
                  currency = ?, payment_method = ?, counterparty_id = ?, frequency = ?, payment_date = ?, reminder = ?, rec_unit = ?,
                  rec_every = ?, rec_weekdays = ?, rec_monthly_mode = ?, rec_month_day = ?, rec_ordinal = ?, rec_weekday = ?, rec_end = ?,
                  rec_until = ?, rec_count = ?, destination_account_id = ?, split = ?, per_person = ?::jsonb, debit_card_id = ?
                where id = ?
                """,
            ).params(values + shared + listOf(card, payload.id)).update()
        }
        replaceTags(db, userId, payload.id, payload.tagIds)
        writeReminders(db, payload, remindersBefore, recordedAt)
    }

    /**
     * DEC-206: the list of reminders, and in "reminder" the earliest one, for app versions that know only one.
     * Without a list (an older app) the single reminder stands alone. DEC-311: their time, and when the user set them,
     * if this change set them ([before] is what they were).
     */
    private fun writeReminders(db: JdbcClient, payload: PlannedPaymentPayload, before: String?, recordedAt: Instant) {
        val id = payload.id
        if (payload.reminders == null) {
            db.sql("update app.planned_payment set reminders = null where id = ?").param(id).update()
        } else {
            val offsets = PlannedReminders.check(payload.reminders).orReject()
            db.sql("update app.planned_payment set reminders = ?::text[], reminder = ? where id = ?")
                .params(offsets.joinToString(",", "{", "}") { it.code }, offsets.firstOrNull()?.code ?: "none", id).update()
        }
        // A shared fixed expense reminds each member at their own time (DEC-145).
        val time = if (payload.split != null) "" else payload.remindAt
        if (time != null) db.sql("update app.planned_payment set remind_at = ? where id = ?").params(ownTime(time), id).update()
        if (reminderSettings(db, id) != before) {
            db.sql("update app.planned_payment set remind_set_at = ? where id = ?").params(java.sql.Timestamp.from(recordedAt), id).update()
        }
    }

    private fun ownTime(text: String): LocalTime? {
        if (text.isEmpty()) return null
        val time = try {
            LocalTime.parse(text)
        } catch (e: DateTimeParseException) {
            throw CommandRejected("BR-NOT-005", "not a time")
        }
        return ReminderTimes.check(time).orReject()
    }

    /** What decides when the planned payment reminds: its dates, its reminders and their time; null before it exists. */
    private fun reminderSettings(db: JdbcClient, id: UUID): String? = db.sql(
        """
        select row(payment_date, frequency, rec_unit, rec_every, rec_weekdays, rec_monthly_mode, rec_month_day, rec_ordinal, rec_weekday,
          reminder, reminders, remind_at)::text
        from app.planned_payment where id = ?
        """,
    ).param(id).query(String::class.java).list().firstOrNull()

    /** BR-PLN-011, BR-PLN-014: the editable fields of an installment plan's planned payment. */
    fun updateInstallmentPayment(db: JdbcClient, userId: UUID, payload: PlannedPaymentPayload, stored: StoredPlanned, recordedAt: Instant) {
        if (payload.counterpartyId != null) {
            val known = db.sql("select count(*) from app.counterparty where id = ?").param(payload.counterpartyId).query(Long::class.java).single()
            if (known == 0L) throw CommandRejected("BR-XCT-008", "not_found")
        }
        ledger.requireTags(db, payload.tagIds)
        val (name, description) = PlannedPayments.checkInstallmentEdit(
            payload.name, payload.description, ledger.categoryType(db, payload.categoryId, TransactionType.EXPENSE), payload.reminder, payload.tagIds.map(UUID::toString),
        ).orReject()
        val remindersBefore = reminderSettings(db, stored.id)
        db.sql(
            """
            update app.planned_payment set name = ?, name_auto = name_auto and name = ?, description = ?, category_id = ?,
              counterparty_id = ?, reminder = ?
            where id = ?
            """,
        ).params(name, name, description, payload.categoryId, payload.counterpartyId, payload.reminder, stored.id).update()
        replaceTags(db, userId, stored.id, payload.tagIds)
        writeReminders(db, payload, remindersBefore, recordedAt)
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
        // DEC-194: a disabled account produces no more occurrences.
        if (db.sql("select disabled from app.account where id = ?").param(payment.accountId).query(Boolean::class.java).list().firstOrNull() == true) return 0
        if (regenerate) {
            // A member's confirmed share keeps its occurrence (BR-PLN-017).
            db.sql(
                """
                delete from app.occurrence o where o.planned_payment_id = ? and o.state = 'pending' and o.due_date >= ?
                  and not exists (select 1 from app.share_payment s where s.occurrence_id = o.id)
                """,
            ).params(payment.id, today).update()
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
        db.sql("select id from app.planned_payment where user_id = ? and frequency = 'recurring' and installment_plan_id is null order by id")
            .param(userId).query(UUID::class.java).list().sumOf { extend(db, userId, lock(db, it), today) }
}
