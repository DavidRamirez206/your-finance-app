package com.yourfinanceapp.backend.transactions.application

import com.yourfinanceapp.backend.accounts.application.CardDebts
import com.yourfinanceapp.backend.accounts.application.EnabledAccounts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.groups.application.SharedParts
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.rules.account.Bought
import com.yourfinanceapp.rules.account.CardRefund
import com.yourfinanceapp.rules.account.CardRefunds
import com.yourfinanceapp.rules.ledger.AccountType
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
 * expense keeps how much came back, and the debts of a credit card go down. All or nothing.
 */
@Component
class RefundExpenseHandler(
    private val ledger: TransactionLedger,
    private val joint: JointAccountWrites,
    private val plans: InstallmentPlans,
    private val cards: CardDebts,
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
        val lowered = if (account.type == AccountType.CREDIT_CARD) ofCard(context, accountId, expense.terms.amountMinor, payload) else null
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
        lowered?.let { lower(context, payload.id, it) }
        if (context.online) joint.recorded(db, context.userId, payload.id)
        return mapOf(
            "version" to db.sql("select version from app.transaction where id = ?").param(payload.id).query(Long::class.java).single(),
            "balances" to balances.map { (id, balance) -> mapOf("accountId" to id, "balanceMinor" to balance) },
        )
    }

    /** What a [refund] does to the card [cardId]: the plan of each charge it lowers, and the amount that its planned payment had [shown]. */
    private class Lowered(val cardId: UUID, val refund: CardRefund, val plans: Map<String, UUID>, val shown: Map<String, Long>)

    /** BR-TRX-031: what the card [accountId] owes before [payload], of an expense of [amountMinor], tells which of its debts go down. */
    private fun ofCard(context: CommandContext, accountId: UUID, amountMinor: Long, payload: RefundExpensePayload): Lowered {
        val db = context.db
        val card = cards.lock(db, accountId, Refunds.RULE)
        val stored = plans.inCourse(db, card.id)
        val planned = db.sql("select principal_minor from app.installment_plan where origin_transaction_id = ? and status <> 'cancelled'").param(payload.expenseId).query(Long::class.java).list().sum()
        val earlier = db.sql("select amount_minor, prepaid_plan from app.transaction where origin_ref = ? and origin in ('refund', 'cashback') and not deleted").param(payload.expenseId)
            .query { rs, _ -> rs.getLong(1) to rs.getString(2) }.list()
        val own = stored.firstOrNull { it.transactionId == payload.expenseId }?.let { InstallmentPlans.plannedPaymentId(it.id).toString() }
        // The day of the expense only tells what the card asks for after it, which is not used here.
        val bought = Bought(cards.today(context), CardRefunds.leftWithout(amountMinor, planned, earlier))
        val refund = CardRefunds.of(cards.book(db, card, stored, context), payload.amountMinor, own, bought).orRejectWithReason()
        val ids = stored.associate { InstallmentPlans.plannedPaymentId(it.id).toString() to it.id }
        return Lowered(card.id, refund, ids, refund.charges.associate { it.id to plans.shown(db, ids.getValue(it.id)) })
    }

    /** What was pending is kept with the refund [id], so deleting it leaves every debt as it was. */
    private fun lower(context: CommandContext, id: UUID, lowered: Lowered) {
        context.db.sql("update app.transaction set prepaid_plan = ? where id = ?").params(lowered.refund.kept(lowered.cardId.toString(), lowered.shown), id).update()
        for (charge in lowered.refund.charges) {
            plans.replacePending(context.db, context.userId, lowered.plans.getValue(charge.id), charge.left.firstOrNull()?.amountMinor ?: lowered.shown.getValue(charge.id), charge.left)
        }
    }
}
