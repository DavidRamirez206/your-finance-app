package com.yourfinanceapp.backend.transactions.application

import com.yourfinanceapp.backend.accounts.application.EnabledAccounts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.groups.application.SharedParts
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.ledger.RefundableExpense
import com.yourfinanceapp.rules.ledger.Refunds
import com.yourfinanceapp.rules.ledger.TransactionDraft
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import java.util.UUID
import org.springframework.stereotype.Component

/** The id of the new transaction, the expense, how much of it comes back and whether it is cashback of the card. */
data class RefundExpensePayload(val id: UUID, val expenseId: UUID, val amountMinor: Long, val cashback: Boolean = false)

/**
 * FR-TRX-031, BR-TRX-031: money of an expense that returns to its account, now, as the newest transaction there. The
 * expense keeps how much came back, and the pending installments of a card purchase are lowered. All or nothing.
 */
@Component
class RefundExpenseHandler(
    private val ledger: TransactionLedger,
    private val joint: JointAccountWrites,
    private val plans: InstallmentPlans,
    private val parts: SharedParts,
) : CommandHandler {
    override val type = "RefundExpense"

    private class Expense(val terms: RefundableExpense, val accountId: UUID?, val categoryId: UUID?, val note: String?)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, RefundExpensePayload::class.java)
        val db = context.db
        ledger.lockTransaction(db, payload.expenseId)
        val shared = parts.of(db, payload.expenseId) > 0
        val expense = db.sql(
            "select type, origin, amount_minor, refunded_minor, account_id, category_id, note from app.transaction where id = ?",
        ).param(payload.expenseId).query { rs, _ ->
            val category = rs.getObject(6, UUID::class.java)
            Expense(
                RefundableExpense(TransactionType.fromCode(rs.getString(1)), TransactionOrigin.fromCode(rs.getString(2)), category != null, rs.getLong(3), rs.getLong(4), shared),
                rs.getObject(5, UUID::class.java), category, rs.getString(7),
            )
        }.single()
        Refunds.check(expense.terms, payload.amountMinor).orRejectWithReason()
        val accountId = expense.accountId!!
        val accounts = ledger.lockAccounts(db, listOf(accountId), context.online)
        joint.requireAccount(context, accounts.keys)
        EnabledAccounts.require(db, listOf(accountId))
        val account = accounts.getValue(accountId)
        val method = Refunds.method(account.type)
        val refund = PreparedTransaction(
            TransactionPayload(payload.id, TransactionType.INCOME.code, payload.amountMinor, accountId, categoryId = expense.categoryId, note = expense.note, paymentMethod = method.code),
            TransactionDraft(TransactionType.INCOME, payload.amountMinor, account.type, note = expense.note, paymentMethod = method, currency = account.currency),
            accounts, mapOf(accountId to payload.amountMinor), null,
        )
        val recordedAt = context.request.recordedAt
        // It is the newest of its account in the order of recording, so the expense stops being the latest (BR-TRX-009).
        ledger.requireNotBeforeLatest(db, refund.deltas.keys, recordedAt)
        ledger.insert(
            db, context.userId, refund, recordedAt, context.request.recordedZone, context.receivedAt,
            if (payload.cashback) TransactionOrigin.CASHBACK else TransactionOrigin.REFUND, payload.expenseId,
        )
        val balances = ledger.replaceEffects(db, context.userId, payload.id, recordedAt, accounts, emptyMap(), refund.deltas)
        db.sql("update app.transaction set refunded_minor = refunded_minor + ? where id = ?").params(payload.amountMinor, payload.expenseId).update()
        lowerInstallments(context, payload)
        if (context.online) joint.recorded(db, context.userId, payload.id)
        return mapOf(
            "version" to db.sql("select version from app.transaction where id = ?").param(payload.id).query(Long::class.java).single(),
            "balances" to balances.map { (id, balance) -> mapOf("accountId" to id, "balanceMinor" to balance) },
        )
    }

    /** What was pending is kept with the refund, so deleting it leaves the plan as it was. */
    private fun lowerInstallments(context: CommandContext, payload: RefundExpensePayload) {
        val db = context.db
        class Plan(val id: UUID, val paymentId: UUID, val terms: PlanTerms, val amountMinor: Long)
        val plan = db.sql(
            """
            select p.id, pp.id, p.monthly_rate, p.method, p.first_interest_free, pp.amount_minor from app.installment_plan p
            join app.planned_payment pp on pp.installment_plan_id = p.id where p.origin_transaction_id = ? for update of p
            """,
        ).param(payload.expenseId).query { rs, _ ->
            Plan(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), PlanTerms(rs.getBigDecimal(3), PlanMethod.fromCode(rs.getString(4))!!, rs.getBoolean(5)), rs.getLong(6))
        }.list().firstOrNull() ?: return
        val pending = plans.pending(db, plan.paymentId)
        if (pending.isEmpty()) return
        db.sql("update app.transaction set prepaid_plan = ? where id = ?").params(PrepaidPlan(plan.paymentId.toString(), plan.amountMinor, pending).encode(), payload.id).update()
        val left = Refunds.pendingAfter(pending, payload.amountMinor, plan.terms)
        plans.replacePending(db, context.userId, plan.id, left.firstOrNull()?.amountMinor ?: plan.amountMinor, left)
    }
}
