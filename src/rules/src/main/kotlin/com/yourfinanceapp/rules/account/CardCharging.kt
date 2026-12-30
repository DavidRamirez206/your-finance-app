package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.Transactions
import java.math.BigDecimal

/** What a credit card is used for; many banks set the installments of the first two (BR-ACC-037). */
enum class CardUse {
    ADVANCE, ABROAD, PURCHASE;

    companion object {
        /** [abroad]: the amount was typed in another currency than the card's (BR-TRX-027). */
        fun of(advance: Boolean, abroad: Boolean): CardUse = if (advance) ADVANCE else if (abroad) ABROAD else PURCHASE
    }
}

/** A plan of a card with something pending: how it is charged and how many installments are left. */
data class CardPlan(val terms: PlanTerms, val pending: Int)

/** The pending installments of a plan of a credit card and how they are charged. */
data class ChargedPlan(val terms: PlanTerms, val installments: List<Installment>)

/**
 * How a credit card charges what is paid in installments (FR-ACC-033, BR-ACC-037). Nothing is required: without anything
 * said, it is what most cards do. The installments it remembers are what each movement proposes.
 */
data class CardCharging(
    /** Null while the user has not said it: equal installments for what is new, and the question of FR-ACC-034 for what goes down. */
    val method: PlanMethod? = null,
    val firstInterestFree: Boolean = false,
    val advanceInstallments: Int? = null,
    val abroadInstallments: Int? = null,
    val purchaseInstallments: Int? = null,
    val interestInOne: Boolean = false,
) {
    /** The installments proposed for a movement. */
    fun installments(use: CardUse): Int = when (use) {
        CardUse.ADVANCE -> advanceInstallments
        CardUse.ABROAD -> abroadInstallments
        CardUse.PURCHASE -> purchaseInstallments
    } ?: 1

    /** Those of a movement, kept for the next ones of the same [use]. */
    fun remember(use: CardUse, installments: Int): CardCharging = when (use) {
        CardUse.ADVANCE -> copy(advanceInstallments = installments)
        CardUse.ABROAD -> copy(abroadInstallments = installments)
        CardUse.PURCHASE -> copy(purchaseInstallments = installments)
    }

    /** Only a credit card says how it charges, with the installments any movement can have (BR-TRX-022). */
    fun check(type: AccountType): RuleResult<CardCharging> = when {
        type != AccountType.CREDIT_CARD -> RuleResult.rejected(RULE, "credit_card_only")
        listOfNotNull(advanceInstallments, abroadInstallments, purchaseInstallments).any { it !in 1..Transactions.MAX_INSTALLMENTS } -> RuleResult.rejected(RULE, "installments")
        else -> RuleResult.ok(this)
    }

    /** BR-ACC-013: how a new purchase or cash advance is charged; an [advance] always has interest from the first payment. */
    fun terms(monthlyRate: BigDecimal, advance: Boolean): PlanTerms = PlanTerms(monthlyRate, method ?: PlanMethod.FIXED_INSTALLMENT, firstInterestFree && !advance)

    /**
     * What is [pending] of a plan with interest, charged as the card does now: the same principal, rate, number and dates.
     * One already charged in that way stays as it is, also when a payment ahead left its last installment lower. The first
     * payment has no interest only in a purchase none of whose installments was paid ([untouchedPurchase]); in any other,
     * interest that was waiting is still owed.
     */
    fun again(pending: List<Installment>, terms: PlanTerms, untouchedPurchase: Boolean): ChargedPlan {
        val now = PlanTerms(terms.monthlyRate, method ?: PlanMethod.FIXED_INSTALLMENT, if (untouchedPurchase) firstInterestFree else terms.firstInterestFree)
        if (pending.isEmpty() || now == terms) return ChargedPlan(now, pending)
        val owed = pending.sumOf { it.principalMinor }
        if (untouchedPurchase) return ChargedPlan(now, Amortization.whole(pending, owed, now))
        return ChargedPlan(now, Prepayment.keepOwedInterest(pending, Amortization.spread(pending, owed, now, Amortization.size(owed, pending.size, now)), now))
    }

    /** FR-ACC-034: whether to ask if the bank charges the same every month: nobody said it, and something pending goes down. */
    fun asks(plans: List<CardPlan>): Boolean =
        method == null && plans.any { it.pending >= 2 && it.terms.method == PlanMethod.CONSTANT_PRINCIPAL && it.terms.monthlyRate.signum() > 0 }

    companion object {
        const val RULE = "BR-ACC-037"
    }
}
