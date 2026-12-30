package com.yourfinanceapp.backend.planned.application

import com.yourfinanceapp.backend.accounts.application.EnabledAccounts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.debts.application.DebtMovements
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.backend.transactions.application.TransactionPayload
import com.yourfinanceapp.rules.debt.DebtAction
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.rules.interest.InstallmentPayment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import java.util.UUID
import org.springframework.stereotype.Component

/**
 * The plan to pay ahead, by its planned payment: how much of its debt, from which account, whether the
 * plan gets shorter or its installments lower, the id of the transaction and, when the paying account
 * has another currency, what leaves it.
 */
data class PrepayOccurrencesPayload(
    val plannedPaymentId: UUID,
    val transactionId: UUID,
    val payingAccountId: UUID,
    val amountMinor: Long,
    val mode: String,
    val paidMinor: Long? = null,
)

/**
 * FR-ACC-024, BR-ACC-029: installments paid ahead. The amount goes whole to the debt, as a transfer to its
 * account or a repayment of the bank loan, and the pending installments are calculated again. All or nothing.
 */
@Component
class PrepayOccurrencesHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val joint: JointAccountWrites,
    private val debts: DebtMovements,
    private val plans: InstallmentPlans,
) : CommandHandler {
    override val type = "PrepayOccurrences"

    private class Plan(val id: UUID, val accountId: UUID, val debtId: UUID?, val terms: PlanTerms)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, PrepayOccurrencesPayload::class.java)
        val db = context.db
        val payment = store.lockOwn(db, payload.plannedPaymentId, context.userId)
        val planId = payment.installmentPlanId ?: throw CommandRejected(Prepayment.RULE, "nothing_pending")
        val mode = PrepayMode.fromCode(payload.mode) ?: throw CommandRejected(Prepayment.RULE, "mode")
        val plan = db.sql("select id, account_id, debt_id, monthly_rate, method, first_interest_free from app.installment_plan where id = ? for update").param(planId).query { rs, _ ->
            Plan(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getObject(3, UUID::class.java), PlanTerms(rs.getBigDecimal(4), PlanMethod.fromCode(rs.getString(5))!!, rs.getBoolean(6)))
        }.single()
        val pending = plans.pending(db, payment.id)
        val today = debts.today(context.request.recordedAt, context.request.recordedZone)
        Prepayment.check(pending, payload.amountMinor, today).orReject()
        EnabledAccounts.require(db, listOf(payload.payingAccountId))

        val balances = if (plan.debtId == null) transfer(context, payload, plan.accountId) else repay(context, payload, plan.debtId)
        val replaced = PrepaidPlan(payment.id.toString(), payment.amountMinor, pending)
        db.sql("update app.transaction set prepaid_plan = ? where id = ?").params(replaced.encode(), payload.transactionId).update()
        val left = Prepayment.apply(pending, payload.amountMinor, mode, plan.terms).installments
        plans.replacePending(db, context.userId, plan.id, left.firstOrNull()?.amountMinor ?: payment.amountMinor, left)
        if (context.online) joint.recorded(db, context.userId, payload.transactionId)
        return mapOf(
            "transactionId" to payload.transactionId,
            "occurrences" to left.size,
            "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
        )
    }

    /** The debt of a card, loan or mortgage account: a transfer to it, with the rules of any other (BR-PLN-007). */
    private fun transfer(context: CommandContext, payload: PrepayOccurrencesPayload, debtAccountId: UUID): Map<UUID, Long> {
        val db = context.db
        val accounts = ledger.lockAccounts(db, listOf(payload.payingAccountId, debtAccountId), context.online)
        joint.requireAccount(context, accounts.keys)
        val sameCurrency = accounts.getValue(payload.payingAccountId).currency == accounts.getValue(debtAccountId).currency
        val paid = InstallmentPayment.amounts(sameCurrency, payload.amountMinor, 0, payload.paidMinor, null).orReject()
        val transfer = ledger.prepare(
            db,
            TransactionPayload(
                id = payload.transactionId, type = TransactionType.TRANSFER.code, amountMinor = paid.principalMinor,
                sourceAccountId = payload.payingAccountId, destinationAccountId = debtAccountId,
                destinationAmountMinor = payload.amountMinor.takeIf { !sameCurrency }, paymentMethod = PaymentMethod.BANK_TRANSFER.code,
            ),
            accounts,
        )
        val recordedAt = context.request.recordedAt
        ledger.requireNotBeforeLatest(db, transfer.deltas.keys, recordedAt)
        ledger.insert(db, context.userId, transfer, recordedAt, context.request.recordedZone, context.receivedAt, TransactionOrigin.INSTALLMENT, null)
        return ledger.replaceEffects(db, context.userId, payload.transactionId, recordedAt, accounts, emptyMap(), transfer.deltas)
    }

    /** DEC-172: a bank loan has no account of its own; it is repaid as a debt, in its currency. */
    private fun repay(context: CommandContext, payload: PrepayOccurrencesPayload, debtId: UUID): Map<UUID, Long> {
        val db = context.db
        val debt = debts.lockDebt(db, debtId)
        val next = Debts.applyRecord(debt.state, DebtAction.REPAY, payload.amountMinor).orReject()
        val paying = debts.lockAccount(db, payload.payingAccountId)
        if (paying.currency != debt.currency) throw CommandRejected("BR-DBT-003", "currency")
        val counterparty = db.sql("select counterparty_id from app.debt where id = ?").param(debtId).query(UUID::class.java).list().firstOrNull()
        val balances = debts.record(context, payload.transactionId, debtId, paying, -payload.amountMinor, counterparty, null, emptyList())
        db.sql("insert into app.debt_record (id, user_id, debt_id, action, account_id, amount_minor, account_amount_minor, transaction_id, created_at) values (?, ?, ?, 'repay', ?, ?, null, ?, ?)")
            .params(payload.transactionId, context.userId, debtId, paying.id, payload.amountMinor, payload.transactionId, java.sql.Timestamp.from(context.request.recordedAt)).update()
        debts.save(db, debtId, next)
        return balances
    }
}
