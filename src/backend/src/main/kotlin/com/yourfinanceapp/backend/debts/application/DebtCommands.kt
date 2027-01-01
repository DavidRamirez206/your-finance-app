package com.yourfinanceapp.backend.debts.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.currencies.application.StoredRates
import com.yourfinanceapp.backend.notifications.application.ownTime
import com.yourfinanceapp.backend.transactions.application.LedgerAccount
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.debt.DebtAction
import com.yourfinanceapp.rules.debt.DebtInterest
import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.debt.DebtMovement
import com.yourfinanceapp.rules.debt.DebtReminders
import com.yourfinanceapp.rules.debt.DebtSource
import com.yourfinanceapp.rules.debt.DebtState
import com.yourfinanceapp.rules.debt.DebtStatus
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.rules.debt.LinkedDebts
import com.yourfinanceapp.rules.debt.DueDates
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.OriginalAmount
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.text.TextLimits
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * A debt with a person (FR-DBT-001, FR-DBT-002). [amountMinor] is in the debt's [currency], by default the
 * account's; when they differ, [accountAmountMinor] is what moves in the account (BR-DBT-003).
 */
data class CreateDebtPayload(
    val id: UUID,
    val transactionId: UUID,
    val kind: String,
    val source: String = "person",
    val counterpartyId: UUID? = null,
    val accountId: UUID,
    val currency: String? = null,
    val amountMinor: Long,
    val accountAmountMinor: Long? = null,
    val dueDate: LocalDate? = null,
    val note: String? = null,
    val tagIds: List<UUID> = emptyList(),
    /** FR-DBT-010: a lent debt offered to the friend the counterparty is linked to. */
    val linked: Boolean = false,
    /** DEC-172: the terms of a bank loan. */
    val interestRate: java.math.BigDecimal? = null,
    val rateType: String? = null,
    val termMonths: Int? = null,
    /** BR-DBT-021: what the bank charges each month for the insurance of the loan; 0 without one. */
    val insuranceMinor: Long = 0,
    /** BR-DBT-018: what each month costs, in percent; null without interest. */
    val monthlyRate: java.math.BigDecimal? = null,
    /** BR-DBT-020: it was owed before the user recorded it: no balance changes and there is no movement. */
    val existed: Boolean = false,
    /** BR-DBT-023: what reminds of it before its due date; null, from an app that does not ask for it, leaves it to one day before. */
    val reminders: List<String>? = null,
    /** DEC-331: the time of its reminders, `HH:mm`; null or empty, the one of debts. */
    val remindAt: String? = null,
)

/** A repayment or an increase of an active debt (FR-DBT-004). */
data class DebtRecordPayload(
    val id: UUID,
    val debtId: UUID,
    val transactionId: UUID,
    val action: String,
    val accountId: UUID,
    val amountMinor: Long,
    val accountAmountMinor: Long? = null,
    val note: String? = null,
    val tagIds: List<UUID> = emptyList(),
)

data class ExtendDueDatePayload(val debtId: UUID, val dueDate: LocalDate)

/** FR-DBT-022: what reminds of a debt before its due date, none when the list is empty, and their own time as in [CreateDebtPayload]. */
data class SetDebtRemindersPayload(val debtId: UUID, val reminders: List<String>, val remindAt: String? = null)

/** FR-DBT-018: gives up what is still owed or, with [undo], takes it back. */
data class ForgiveDebtPayload(val debtId: UUID, val undo: Boolean = false)

/** FR-DBT-019: deletes a debt that existed before it was recorded. */
data class DeleteDebtPayload(val debtId: UUID)

data class DebtMovementPayload(val transactionId: UUID)

/** The reminders as the database keeps them: a list, empty for none (BR-DBT-023). */
private fun List<ReminderOffset>.stored(): String = joinToString(",", "{", "}") { it.code }

/** A debt read under a row lock. */
class StoredDebt(val id: UUID, val kind: DebtKind, val currency: String, val outstandingMinor: Long, val status: DebtStatus, val dueDate: LocalDate?, val originTransactionId: UUID?) {
    val state get() = DebtState(outstandingMinor, status)
}

/**
 * What every debt movement shares: it is a transaction of origin `debt`, without category or payment
 * method (BR-DBT-001, BR-DBT-010), that follows the latest-transaction rule and the balance checks of its
 * account (BR-DBT-006).
 */
@Component
class DebtMovements(private val ledger: TransactionLedger, private val rates: StoredRates) {
    fun lockDebt(db: JdbcClient, id: UUID): StoredDebt =
        db.sql("select kind, currency, outstanding_minor, status, due_date, origin_transaction_id from app.debt where id = ? for update")
            .param(id)
            .query { rs, _ ->
                StoredDebt(
                    id, DebtKind.fromCode(rs.getString(1)), rs.getString(2).trim(), rs.getLong(3), DebtStatus.fromCode(rs.getString(4)),
                    rs.getObject(5, LocalDate::class.java), rs.getObject(6, UUID::class.java),
                )
            }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")

    fun lockAccount(db: JdbcClient, id: UUID): LedgerAccount =
        ledger.lockAccounts(db, listOf(id))[id] ?: throw CommandRejected("BR-XCT-008", "not_found")

    /** BR-TRX-027: what moved in the debt's currency, kept by the movement of an account in another one. */
    fun original(debtCurrency: String, account: LedgerAccount, amountMinor: Long): OriginalAmount? =
        if (debtCurrency == account.currency) null else OriginalAmount(amountMinor, debtCurrency)

    /** BR-DBT-003: the amount in the account, converted by the device with the rate of the day. */
    fun accountAmount(debtCurrency: String, account: LedgerAccount, amountMinor: Long, accountAmountMinor: Long?): Long =
        if (debtCurrency == account.currency) {
            amountMinor
        } else {
            val converted = accountAmountMinor ?: throw CommandRejected("BR-DBT-003", "account_amount")
            Money.checkAmount(converted).orReject()
            converted
        }

    fun record(
        context: CommandContext,
        transactionId: UUID,
        debtId: UUID,
        account: LedgerAccount,
        delta: Long,
        counterpartyId: UUID?,
        note: String?,
        tagIds: List<UUID>,
        /** BR-TRX-027: the debt's own amount, when the account is in another currency. */
        original: OriginalAmount? = null,
    ): Map<UUID, Long> {
        val db = context.db
        val recordedAt = context.request.recordedAt
        Debts.checkArrives(account.type, delta).orRejectWithReason()
        val cleanNote = TextLimits.checkOptional(note, TextLimits.NOTE, "BR-XCT-004").orReject()
        ledger.requireTags(db, tagIds)
        ledger.requireNotBeforeLatest(db, listOf(account.id), recordedAt)
        db.sql(
            """
            insert into app.transaction (id, user_id, type, amount_minor, currency, account_id, note, counterparty_id, payment_method,
              original_amount_minor, original_currency, recorded_at, recorded_zone, received_at, local_rate, origin, origin_ref)
            values (?, ?, ?, ?, ?, ?, ?, ?, null, ?, ?, ?, ?, ?, ?, 'debt', ?)
            """,
        ).params(
            transactionId, context.userId, if (delta < 0) "expense" else "income", kotlin.math.abs(delta), account.currency, account.id,
            cleanNote, counterpartyId, original?.amountMinor, original?.currency,
            recordedAt.atOffset(ZoneOffset.UTC), context.request.recordedZone, context.receivedAt.atOffset(ZoneOffset.UTC),
            rates.toLocal(db, context.userId, kotlin.math.abs(delta), account.currency, original, recordedAt.atOffset(ZoneOffset.UTC).toLocalDate()), debtId,
        ).update()
        val balances = ledger.replaceEffects(db, context.userId, transactionId, recordedAt, mapOf(account.id to account), emptyMap(), mapOf(account.id to delta))
        ledger.replaceTags(db, context.userId, transactionId, tagIds.map(UUID::toString))
        return balances
    }

    /** The repayment or increase that [transactionId] recorded, if any, goes and its debt is as it was before. */
    fun revertRecordOf(db: JdbcClient, transactionId: UUID) {
        class Recorded(val id: UUID, val debtId: UUID, val action: DebtAction, val amountMinor: Long)
        val record = db.sql("select id, debt_id, action, amount_minor from app.debt_record where transaction_id = ?").param(transactionId)
            .query { rs, _ -> Recorded(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), DebtAction.fromCode(rs.getString(3)), rs.getLong(4)) }.list().firstOrNull() ?: return
        db.sql("delete from app.debt_record where id = ?").param(record.id).update()
        save(db, record.debtId, Debts.revertRecord(lockDebt(db, record.debtId).state, record.action, record.amountMinor))
    }

    fun save(db: JdbcClient, debtId: UUID, state: DebtState) {
        db.sql("update app.debt set outstanding_minor = ?, status = ? where id = ?").params(state.outstandingMinor, state.status.code, debtId).update()
    }

    fun result(db: JdbcClient, debtId: UUID, balances: Map<UUID, Long>): Map<String, Any?> = mapOf(
        "version" to (db.sql("select version from app.debt where id = ?").param(debtId).query(Long::class.java).list().firstOrNull()),
        "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
    )

    fun today(instant: Instant, zone: String): LocalDate =
        instant.atZone(runCatching { ZoneId.of(zone) }.getOrDefault(ZoneOffset.UTC)).toLocalDate()
}

/** FR-DBT-001, FR-DBT-002: money lent to or borrowed from a person. */
@Component
class CreateDebtHandler(
    private val ledger: TransactionLedger,
    private val movements: DebtMovements,
    private val links: LinkedDebtSupport,
    private val plans: com.yourfinanceapp.backend.installments.application.InstallmentPlans,
) : CommandHandler {
    override val type = "CreateDebt"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CreateDebtPayload::class.java)
        val db = context.db
        val kind = DebtKind.entries.firstOrNull { it.code == payload.kind } ?: throw CommandRejected("BR-DBT-009", "kind")
        val source = DebtSource.entries.firstOrNull { it.code == payload.source } ?: throw CommandRejected("BR-DBT-009", "source")
        // A credit card is borrowed from through its account's transactions (FR-TRX-029); a bank loan is a debt
        // with a saved bank (DEC-172).
        if (source == DebtSource.CREDIT_CARD) throw CommandRejected("BR-DBT-009", "source")
        val counterpartyKind = payload.counterpartyId?.let {
            db.sql("select kind from app.counterparty where id = ?").param(it).query(String::class.java).list().firstOrNull()
        }
        val bankLoan = source == DebtSource.BANK_LOAN
        val counterpartyKnown = counterpartyKind != null && (counterpartyKind == "bank") == bankLoan
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(db, listOf(payload.accountId))
        val account = movements.lockAccount(db, payload.accountId)
        Debts.checkDefinition(
            kind, source, payload.amountMinor, payload.dueDate, movements.today(context.request.recordedAt, context.request.recordedZone),
            hasCounterparty = counterpartyKnown, hasAccount = true, needsDueDate = payload.linked, existed = payload.existed,
        ).orReject()
        if (bankLoan && payload.monthlyRate != null) throw CommandRejected(DebtInterest.RULE, "bank")
        DebtInterest.check(payload.monthlyRate, payload.linked).orReject()
        // Lending from a credit card is a cash advance, recorded as such and then lent from the receiving account.
        if (kind == DebtKind.LENT && account.type == AccountType.CREDIT_CARD) throw CommandRejected("BR-DBT-009", "credit_card")
        val currency = payload.currency?.trim()?.uppercase() ?: account.currency
        // BR-DBT-020: what a debt that existed puts in and takes out is the same amount, whatever it is in the account's currency.
        val accountAmount = if (payload.existed) payload.amountMinor else movements.accountAmount(currency, account, payload.amountMinor, payload.accountAmountMinor)
        val delta = Debts.openingDelta(kind, accountAmount, payload.existed)

        // BR-DBT-015: a bank loan's installments start one month after today; its due date is the last one.
        val today = movements.today(context.request.recordedAt, context.request.recordedZone)
        val rateType = payload.rateType?.let { code -> com.yourfinanceapp.rules.interest.RateType.entries.firstOrNull { it.code == code } ?: throw CommandRejected("BR-DBT-015", "rate_type") }
        val schedule = if (bankLoan) Debts.bankLoanPlan(payload.amountMinor, payload.interestRate, rateType, payload.termMonths, today, payload.insuranceMinor).orReject() else null
        if (!bankLoan) Debts.checkInsurance(false, payload.insuranceMinor).orRejectWithReason()
        if (bankLoan && kind != DebtKind.BORROWED) throw CommandRejected("BR-DBT-009", "money is borrowed from a bank")
        if (bankLoan && currency != account.currency) throw CommandRejected("BR-DBT-003", "a bank loan is in its account's currency")
        val dueDate = schedule?.last()?.dueDate ?: payload.dueDate
        val reminders = payload.reminders?.let { codes ->
            DebtReminders.checkOffered(DebtStatus.ACTIVE, dueDate).orRejectWithReason()
            DebtReminders.check(codes).orReject()
        }

        val balances = if (payload.existed) emptyMap() else movements.record(context, payload.transactionId, payload.id, account, delta, payload.counterpartyId, payload.note, payload.tagIds,
            movements.original(currency, account, payload.amountMinor))
        val opened = Debts.open(payload.amountMinor)
        db.sql(
            """
            insert into app.debt (id, user_id, kind, source, counterparty_id, account_id, currency, principal_minor, outstanding_minor, due_date, status,
              origin_transaction_id, interest_rate, rate_type, term_months, monthly_rate, existed, overdue_notified, created_at, reminders, remind_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::text[], ?)
            """,
        ).params(
            payload.id, context.userId, kind.code, source.code, payload.counterpartyId, account.id, currency, payload.amountMinor, opened.outstandingMinor,
            dueDate, opened.status.code, payload.transactionId.takeIf { !payload.existed }, payload.interestRate.takeIf { bankLoan }, rateType?.code.takeIf { bankLoan }, payload.termMonths.takeIf { bankLoan }, payload.monthlyRate,
            // Whoever records a debt that is overdue already knows it is.
            payload.existed, dueDate?.isBefore(today) ?: false, java.sql.Timestamp.from(context.request.recordedAt),
            reminders?.stored(), payload.remindAt?.takeIf { reminders != null }?.let(::ownTime),
        ).update()
        if (schedule != null) {
            // The plan's id comes from the loan's movement, or from the debt without one, so the device that recorded it names it the same.
            val bank = db.sql("select first_name from app.counterparty where id = ?").param(payload.counterpartyId).query(String::class.java).single()
            val planId = com.yourfinanceapp.backend.installments.application.InstallmentPlans.planId(if (payload.existed) payload.id else payload.transactionId)
            plans.create(
                db, context.userId, planId, account.id, null, bank, payload.amountMinor,
                com.yourfinanceapp.rules.interest.PlanTerms(com.yourfinanceapp.rules.interest.Rates.monthly(payload.interestRate!!, rateType!!)), today, schedule, debtId = payload.id,
            )
        }
        if (payload.linked) links.offer(context, payload, kind, currency)
        return movements.result(db, payload.id, balances)
    }
}

/** FR-DBT-004: a repayment (at most the outstanding amount, BR-DBT-004) or an increase; at 0 the debt closes (FR-DBT-009). */
@Component
class AddDebtRecordHandler(private val ledger: TransactionLedger, private val movements: DebtMovements, private val links: LinkedDebtSupport) : CommandHandler {
    override val type = "AddDebtRecord"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, DebtRecordPayload::class.java)
        val db = context.db
        val debt = movements.lockDebt(db, payload.debtId)
        val action = DebtAction.entries.firstOrNull { it.code == payload.action } ?: throw CommandRejected("BR-DBT-009", "action")
        // BR-DBT-014: in a linked debt only the borrower records repayments; increases are adjustments (DEC-142).
        val link = links.linkOf(db, debt.id)
        if (link != null) links.checkRecord(link, action)
        val next = when (val applied = Debts.applyRecord(debt.state, action, payload.amountMinor)) {
            is RuleResult.Ok -> applied.value
            is RuleResult.Rejected ->
                if (applied.violation.ruleId == "BR-DBT-004") {
                    // The message shows what is still owed.
                    throw CommandRejected("BR-DBT-004", if (debt.status == DebtStatus.CLOSED) "closed" else "above_outstanding",
                        mapOf("outstandingMinor" to debt.outstandingMinor, "currency" to debt.currency))
                } else {
                    throw CommandRejected(applied.violation.ruleId)
                }
        }
        val account = movements.lockAccount(db, payload.accountId)
        // Lending more from a credit card is a cash advance too, as when the debt is created.
        if (debt.kind == DebtKind.LENT && action == DebtAction.INCREASE && account.type == AccountType.CREDIT_CARD) throw CommandRejected("BR-DBT-009", "credit_card")
        val accountAmount = movements.accountAmount(debt.currency, account, payload.amountMinor, payload.accountAmountMinor)
        val movement = if (action == DebtAction.REPAY) DebtMovement.REPAY else DebtMovement.INCREASE
        val delta = Debts.accountDelta(debt.kind, movement, accountAmount)
        val counterparty = db.sql("select counterparty_id from app.debt where id = ?").param(debt.id).query(UUID::class.java).list().firstOrNull()

        val balances = movements.record(context, payload.transactionId, debt.id, account, delta, counterparty, payload.note, payload.tagIds,
            movements.original(debt.currency, account, payload.amountMinor))
        db.sql(
            """
            insert into app.debt_record (id, user_id, debt_id, action, account_id, amount_minor, account_amount_minor, transaction_id, created_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
        ).params(payload.id, context.userId, debt.id, action.code, account.id, payload.amountMinor, accountAmount.takeIf { debt.currency != account.currency }, payload.transactionId, java.sql.Timestamp.from(context.request.recordedAt)).update()
        movements.save(db, debt.id, next)
        if (link != null) links.repaid(db, link, payload.id, payload.amountMinor)
        return movements.result(db, debt.id, balances)
    }
}

/** FR-DBT-007: a later due date, any number of times; the previous one stays in the history (BR-DBT-005). */
@Component
class ExtendDebtDueDateHandler(private val ledger: TransactionLedger, private val movements: DebtMovements) : CommandHandler {
    override val type = "ExtendDebtDueDate"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ExtendDueDatePayload::class.java)
        val db = context.db
        val debt = movements.lockDebt(db, payload.debtId)
        if (debt.status != DebtStatus.ACTIVE) throw CommandRejected("BR-DBT-005", "closed")
        // BR-DBT-013: the date of a linked debt changes only when both agree.
        val linked = db.sql("select exists (select 1 from app.debt_link where ? in (lender_debt_id, borrower_debt_id))").param(debt.id).query(Boolean::class.java).single()
        if (linked) throw CommandRejected(LinkedDebts.CHANGE_RULE, "both_agree")
        val dates = Debts.extendDueDate(DueDates(debt.dueDate), payload.dueDate, movements.today(context.request.recordedAt, context.request.recordedZone)).orReject()
        // The first date of a debt that had none changes nothing before it.
        if (debt.dueDate != null) db.sql("insert into app.debt_due_date_change (user_id, debt_id, previous_due_date, new_due_date) values (?, ?, ?, ?)")
            .params(context.userId, debt.id, debt.dueDate, dates.current).update()
        // FR-DBT-008, FR-DBT-022: new notifications can follow the new date.
        db.sql("update app.debt set due_date = ?, overdue_notified = false, remind_set_at = ? where id = ?")
            .params(dates.current, java.sql.Timestamp.from(context.request.recordedAt), debt.id).update()
        return movements.result(db, debt.id, emptyMap())
    }
}

/**
 * FR-DBT-022, BR-DBT-023: what reminds of a debt before its due date, or of a bank loan before each of its installments. In a linked debt each person sets theirs, so nobody has to
 * agree. What had already passed when they were set does not come.
 */
@Component
class SetDebtRemindersHandler(private val ledger: TransactionLedger, private val movements: DebtMovements) : CommandHandler {
    override val type = "SetDebtReminders"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, SetDebtRemindersPayload::class.java)
        val db = context.db
        val debt = movements.lockDebt(db, payload.debtId)
        DebtReminders.checkOffered(debt.status, debt.dueDate).orRejectWithReason()
        val reminders = DebtReminders.check(payload.reminders).orReject()
        db.sql("update app.debt set reminders = ?::text[], remind_at = ?, remind_set_at = ? where id = ?")
            .params(reminders.stored(), ownTime(payload.remindAt.orEmpty()), java.sql.Timestamp.from(context.request.recordedAt), debt.id).update()
        return movements.result(db, debt.id, emptyMap())
    }
}

/** FR-DBT-018, BR-DBT-019: what is still owed is given up, or owed again; no account moves. */
@Component
class ForgiveDebtHandler(private val ledger: TransactionLedger, private val movements: DebtMovements) : CommandHandler {
    override val type = "ForgiveDebt"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ForgiveDebtPayload::class.java)
        val db = context.db
        val debt = movements.lockDebt(db, payload.debtId)
        data class Facts(val source: String, val linked: Boolean, val part: Boolean, val forgiven: Long)
        val facts = db.sql(
            """
            select source, exists (select 1 from app.debt_link l where d.id in (l.lender_debt_id, l.borrower_debt_id)), shared_minor is not null, forgiven_minor
            from app.debt d where d.id = ?
            """,
        ).param(debt.id).query { rs, _ -> Facts(rs.getString(1), rs.getBoolean(2), rs.getBoolean(3), rs.getLong(4)) }.single()
        val next = if (payload.undo) Debts.unforgive(debt.state, facts.forgiven).orReject()
        else Debts.forgive(debt.state, DebtSource.fromCode(facts.source), facts.linked, facts.part).orReject()
        movements.save(db, debt.id, next)
        db.sql("update app.debt set forgiven_minor = ? where id = ?").params(if (payload.undo) 0 else facts.forgiven + debt.outstandingMinor, debt.id).update()
        return movements.result(db, debt.id, emptyMap())
    }
}

/** FR-DBT-019, BR-DBT-020: a debt that existed has no movement to delete, so it is deleted itself, with its plan; no account moves. */
@Component
class DeleteDebtHandler(private val ledger: TransactionLedger, private val movements: DebtMovements) : CommandHandler {
    override val type = "DeleteDebt"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, DeleteDebtPayload::class.java)
        val db = context.db
        val debt = movements.lockDebt(db, payload.debtId)
        val existed = db.sql("select existed from app.debt where id = ?").param(debt.id).query(Boolean::class.java).single()
        val records = db.sql("select count(*) from app.debt_record where debt_id = ?").param(debt.id).query(Int::class.java).single()
        Debts.checkDelete(existed, records).orReject()
        db.sql("delete from app.debt where id = ?").param(debt.id).update()
        return movements.result(db, debt.id, emptyMap())
    }
}

/**
 * BR-DBT-001, FR-DBT-009: deletes a debt movement while it is the latest of its account. Deleting a
 * record undoes it, reopening a debt it closed; deleting the creation deletes the debt, when it has no
 * records left.
 */
@Component
class DeleteDebtMovementHandler(
    private val ledger: TransactionLedger,
    private val movements: DebtMovements,
    private val plans: com.yourfinanceapp.backend.installments.application.InstallmentPlans,
) : CommandHandler {
    override val type = "DeleteDebtMovement"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val transactionId = ledger.payload(context, DebtMovementPayload::class.java).transactionId
        val db = context.db
        val stored = ledger.lockTransaction(db, transactionId)
        if (stored.origin != "debt") throw CommandRejected("BR-XCT-008", "not_found")
        val debtId = db.sql("select origin_ref from app.transaction where id = ?").param(transactionId).query(UUID::class.java).single()
        val debt = movements.lockDebt(db, debtId)
        // Q-DBT-005: the movements of a linked debt change only through its own steps.
        if (db.sql("select exists (select 1 from app.debt_link where ? in (lender_debt_id, borrower_debt_id))").param(debt.id).query(Boolean::class.java).single()) {
            throw CommandRejected(LinkedDebts.LINK_RULE, "linked")
        }
        val old = ledger.currentDeltas(db, transactionId)
        val accounts = ledger.lockAccounts(db, old.keys)
        ledger.requireLatest(db, transactionId, old.keys)

        val record = db.sql("select id, action, amount_minor from app.debt_record where transaction_id = ?").param(transactionId)
            .query { rs, _ -> Triple(rs.getObject(1, UUID::class.java), DebtAction.fromCode(rs.getString(2)), rs.getLong(3)) }.list().firstOrNull()
        if (record == null) {
            val records = db.sql("select count(*) from app.debt_record where debt_id = ?").param(debt.id).query(Long::class.java).single()
            if (records > 0) throw CommandRejected("BR-DBT-001", "has_records", mapOf("records" to records))
        }
        val balances = ledger.replaceEffects(db, context.userId, transactionId, stored.recordedAt, accounts, old, emptyMap())
        db.sql("update app.transaction set deleted = true, deleted_at = ? where id = ?").params(context.receivedAt.atOffset(ZoneOffset.UTC), transactionId).update()
        if (record != null) {
            db.sql("delete from app.debt_record where id = ?").param(record.first).update()
            movements.save(db, debt.id, Debts.revertRecord(debt.state, record.second, record.third))
            // BR-ACC-029, BR-PLN-013: one that paid installments of a bank loan ahead gives them back, and the one it paid is pending again.
            plans.giveBack(db, context.userId, transactionId)
        } else {
            db.sql("delete from app.debt where id = ?").param(debt.id).update()
        }
        return movements.result(db, debt.id, balances)
    }
}
