package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.money.Money
import kotlin.math.max

/** An expense some of whose money comes back: [refundedMinor] already did. */
data class RefundableExpense(
    val type: TransactionType,
    val origin: TransactionOrigin,
    val hasCategory: Boolean,
    val amountMinor: Long,
    val refundedMinor: Long = 0,
    /** Divided with other people, or being divided. */
    val shared: Boolean = false,
) {
    val leftMinor: Long get() = amountMinor - refundedMinor
}

/**
 * Refunds and cashback (FR-TRX-031, BR-TRX-031): the money returns to the account it left, as the newest transaction of
 * that account, and the expense counts for that much less on the day it happened. It is never an income.
 */
object Refunds {
    const val RULE = "BR-TRX-031"

    /** Whether something of [expense] can still come back. */
    fun checkExpense(expense: RefundableExpense): RuleResult<Unit> = when {
        expense.type != TransactionType.EXPENSE || !expense.hasCategory -> RuleResult.rejected(RULE, "not_expense")
        expense.origin != TransactionOrigin.MANUAL && expense.origin != TransactionOrigin.PLANNED_PAYMENT -> RuleResult.rejected(RULE, "not_expense")
        expense.shared -> RuleResult.rejected(RULE, "shared")
        expense.leftMinor <= 0 -> RuleResult.rejected(RULE, "all_back")
        else -> RuleResult.ok(Unit)
    }

    /** The amount that comes back, up to what has not yet. */
    fun check(expense: RefundableExpense, amountMinor: Long): RuleResult<Long> {
        checkExpense(expense).let { if (it is RuleResult.Rejected) return it }
        Money.checkAmount(amountMinor).let { if (it is RuleResult.Rejected) return it }
        return if (amountMinor > expense.leftMinor) RuleResult.rejected(RULE, "above") else RuleResult.ok(amountMinor)
    }

    /** An expense that got money back is not divided with others: what is left of it is not what was paid. */
    fun checkDivide(refundedMinor: Long): RuleResult<Unit> = if (refundedMinor == 0L) RuleResult.ok(Unit) else RuleResult.rejected(RULE, "divide")

    /** How the money returns: in cash to a cash account, by bank transfer to any other. */
    fun method(accountType: AccountType): PaymentMethod = if (accountType == AccountType.CASH) PaymentMethod.CASH else PaymentMethod.BANK_TRANSFER

    /** The [pending] installments of a debt of a card after [amountMinor] that came back lowered it: on the same dates, each one lower. */
    fun pendingAfter(pending: List<Installment>, amountMinor: Long, terms: PlanTerms): List<Installment> =
        if (pending.isEmpty()) pending
        else Prepayment.apply(pending, minOf(amountMinor, pending.sumOf { it.principalMinor }), PrepayMode.LOWER, terms).installments

    /** Of [amountMinor] that came back to a card, what lowered no installment (BR-ACC-038): what its movement [kept] says, or what is more than all that was left of those it lowered. */
    fun besideInstallments(amountMinor: Long, kept: String?): Long {
        val (lowered, aside) = PrepaidPlan.decode(kept).partition { it.installments.isNotEmpty() }
        return if (aside.isNotEmpty()) aside.sumOf { it.amountMinor } else max(0, amountMinor - lowered.sumOf { plan -> plan.installments.sumOf { it.principalMinor } })
    }
}
