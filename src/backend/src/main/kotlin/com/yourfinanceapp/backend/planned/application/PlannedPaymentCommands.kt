package com.yourfinanceapp.backend.planned.application

import com.yourfinanceapp.backend.cards.application.CardFees
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.transactions.application.TransactionIdPayload
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.planned.PlannedPayments
import java.util.UUID
import org.springframework.stereotype.Component

private fun version(context: CommandContext, id: UUID): Long =
    context.db.sql("select version from app.planned_payment where id = ?").param(id).query(Long::class.java).single()

/** FR-PLN-001: a one-time or recurring planned payment and its first occurrences (ADR-0024). */
@Component
class CreatePlannedPaymentHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val shared: SharedPlanSupport,
    private val cards: CardFees,
) : CommandHandler {
    override val type = "CreatePlannedPayment"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val raw = ledger.payload(context, PlannedPaymentPayload::class.java)
        val payload = if (raw.split == null) raw else shared.checkPlan(context, raw, null)
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(context.db, listOf(payload.accountId, payload.destinationAccountId))
        val today = store.today(context)
        val checked = store.check(context.db, payload, today, paymentDateChanged = true)
        if (payload.cardId != null) cards.checkFee(context.db, payload, payload.cardId, new = true)
        store.write(context.db, context.userId, payload, checked, insert = true, recordedAt = context.request.recordedAt)
        val created = store.extend(context.db, context.userId, store.lock(context.db, payload.id), today)
        if (payload.split != null) shared.changed(context, payload.id, payload.name.trim(), payload.accountId)
        return mapOf("version" to version(context, payload.id), "occurrences" to created, "warnMissingDays" to checked.warnMissingDays)
    }
}

/**
 * FR-PLN-003: changes apply to pending and future occurrences only (BR-PLN-009). A changed schedule
 * replaces the pending occurrences from today on; confirmed and skipped ones stay. On the planned
 * payment of an installment plan, amount, account, currency and schedule are fixed (BR-PLN-011) and a
 * name the user writes stops being automatic (BR-PLN-014).
 */
@Component
class UpdatePlannedPaymentHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val shared: SharedPlanSupport,
    private val cards: CardFees,
) : CommandHandler {
    override val type = "UpdatePlannedPayment"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val raw = ledger.payload(context, PlannedPaymentPayload::class.java)
        val db = context.db
        val today = store.today(context)
        val stored = store.lockOwn(db, raw.id, context.userId)
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(db, listOf(raw.accountId, raw.destinationAccountId))
        // BR-PLN-017: a shared fixed expense stays one, on its account; a planned payment does not become one.
        val payload = if (stored.split == null && raw.split == null) raw else shared.checkPlan(context, raw, stored)
        val scheduleChanged = payload.paymentDate != stored.paymentDate ||
            payload.recurrence?.spec()?.let { PlannedPayments.complete(it, payload.paymentDate) } != stored.recurrence
        if (stored.installmentPlanId != null) {
            val locked = scheduleChanged || payload.type != stored.type || payload.amountMinor != stored.amountMinor ||
                payload.accountId != stored.accountId || payload.currency != stored.currency
            if (locked) throw CommandRejected("BR-PLN-011")
            store.updateInstallmentPayment(db, context.userId, payload, stored, context.request.recordedAt)
            return mapOf("version" to version(context, payload.id), "occurrences" to 0, "warnMissingDays" to false)
        }
        // BR-ACC-030: the fee of a card stays one, charged where the card says.
        if (stored.cardId != null) cards.checkFee(db, payload, stored.cardId, new = false)
        val checked = store.check(db, payload, today, paymentDateChanged = payload.paymentDate != stored.paymentDate)
        store.write(db, context.userId, payload, checked, insert = false, recordedAt = context.request.recordedAt)
        val created = if (scheduleChanged) store.extend(db, context.userId, store.lock(db, payload.id), today, regenerate = true) else 0
        if (stored.split != null) shared.changed(context, payload.id, payload.name.trim(), payload.accountId)
        return mapOf("version" to version(context, payload.id), "occurrences" to created, "warnMissingDays" to checked.warnMissingDays)
    }
}

/**
 * FR-PLN-004: removes the planned payment and its occurrences; transactions of confirmed occurrences
 * stay, with origin "planned payment" (BR-PLN-008). An installment plan's lives with its plan (BR-PLN-011).
 */
@Component
class DeletePlannedPaymentHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val shared: SharedPlanSupport,
) : CommandHandler {
    override val type = "DeletePlannedPayment"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = ledger.payload(context, TransactionIdPayload::class.java).id
        val stored = store.lockOwn(context.db, id, context.userId)
        if (stored.installmentPlanId != null) throw CommandRejected("BR-PLN-011")
        // BR-PLN-017: a shared fixed expense is deleted online, and its members are told.
        if (stored.split != null) {
            ledger.lockAccounts(context.db, listOf(stored.accountId), context.online)
            shared.changed(context, id, stored.name, stored.accountId)
        }
        context.db.sql("delete from app.planned_payment where id = ?").param(id).update()
        return mapOf("deleted" to id)
    }
}

data class OccurrenceIdPayload(val occurrenceId: UUID)

/**
 * FR-PLN-008: a pending occurrence becomes skipped and creates no transaction; it counts toward the end
 * (BR-PLN-012). The horizon is completed (ADR-0024); an installment plan ends when nothing is pending.
 */
@Component
class SkipOccurrenceHandler(private val ledger: TransactionLedger, private val store: PlannedPaymentStore) : CommandHandler {
    override val type = "SkipOccurrence"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val occurrenceId = ledger.payload(context, OccurrenceIdPayload::class.java).occurrenceId
        val db = context.db
        val paymentId = db.sql("select planned_payment_id from app.occurrence where id = ?").param(occurrenceId).query(UUID::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        val payment = store.lockOwn(db, paymentId, context.userId)
        // BR-PLN-012: a date of a shared fixed expense is skipped online, as another member may be paying it.
        if (payment.split != null) ledger.lockAccounts(db, listOf(payment.accountId), context.online)
        val state = db.sql("select state from app.occurrence where id = ? for update").param(occurrenceId).query(String::class.java).single()
        if (state != "pending") throw CommandRejected("FR-PLN-008", "not_pending")
        db.sql("update app.occurrence set state = 'skipped' where id = ?").param(occurrenceId).update()
        payment.installmentPlanId?.let { planId ->
            db.sql(
                """
                update app.installment_plan set status = 'completed' where id = ? and not exists (
                  select 1 from app.occurrence o where o.planned_payment_id = ? and o.state = 'pending')
                """,
            ).params(planId, paymentId).update()
        }
        return mapOf("occurrences" to store.extend(db, context.userId, payment, store.today(context)))
    }
}
