package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import com.yourfinanceapp.rules.ledger.Transactions
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

/** What the installments of a credit card are calculated with: how it charges, its monthly rates (BR-ACC-012) and its days. */
data class CardTerms(val charging: CardCharging, val purchases: BigDecimal, val advances: BigDecimal = purchases, val cycle: CardCycle? = null) {
    /** The most that it charges in a month (BR-ACC-046). */
    val highestRate: BigDecimal get() = maxOf(purchases, advances)
}

/** What is put in installments of what a credit card owes without them (FR-ACC-038): part of its debt, or a purchase recorded in one. */
data class CardPart(
    val amountMinor: Long,
    /** What was paid the last time, which says how many installments are left (BR-ACC-040); it or [installments], never both. */
    val paidMinor: Long? = null,
    val installments: Int? = null,
    val advance: Boolean = false,
    /** Of a month, in percent, as typed; null for that of the card. */
    val ratePercent: BigDecimal? = null,
    /** The next payment was already made, so the first installment is that of the month after it. */
    val monthPaid: Boolean = false,
    /** When the purchase was made; null for any other part of the debt. */
    val purchasedOn: LocalDate? = null,
)

/** The installments of what a credit card owes without them (FR-ACC-038, BR-ACC-040, BR-ACC-041). */
object CardInstallments {
    const val DEDUCED = "BR-ACC-040"
    const val RULE = "BR-ACC-041"

    /** BR-ACC-041: [part] in installments, of the [owedMinor] that can be put in them [today]. */
    fun put(part: CardPart, owedMinor: Long, card: CardTerms, today: LocalDate): RuleResult<ChargedPlan> {
        Money.checkAmount(part.amountMinor).let { if (it is RuleResult.Rejected) return it }
        if (part.amountMinor > owedMinor) return RuleResult.rejected(RULE, "above_owed")
        if (part.ratePercent?.let(Rates::isPercent) == false) return RuleResult.rejected(RULE, "rate")
        val rate = part.ratePercent?.let { Rates.monthly(it, RateType.MV) } ?: if (part.advance) card.advances else card.purchases
        // BR-ACC-013: only a purchase can have the first payment without interest.
        val terms = if (rate.signum() == 0) PlanTerms(BigDecimal.ZERO) else card.charging.terms(rate, advance = part.purchasedOn == null)
        val paid = part.paidMinor
        val count = when {
            (paid == null) == (part.installments == null) -> return RuleResult.rejected(RULE, "installments")
            paid == null -> part.installments!!
            else -> when (val deduced = deduce(part.amountMinor, paid, terms)) {
                is RuleResult.Rejected -> return deduced
                is RuleResult.Ok -> deduced.value
            }
        }
        // In one, only what has interest is an installment (BR-TRX-032): the rest is paid whole.
        if (count == 1 && (paid != null || rate.signum() == 0)) return RuleResult.rejected(DEDUCED, "one_payment")
        if (count !in 1..Transactions.MAX_INSTALLMENTS) return RuleResult.rejected(RULE, "installments")
        val slots = dates(count, card.cycle, today, part.purchasedOn, part.monthPaid).mapIndexed { i, date -> Installment(i + 1, date, 0, 0) }
        val plan = Amortization.spread(slots, part.amountMinor, terms, if (paid == null) Amortization.size(part.amountMinor, count, terms) else size(part.amountMinor, paid, terms))
        return RuleResult.ok(ChargedPlan(terms, if (terms.firstInterestFree) Amortization.firstWithoutInterest(plan) else plan))
    }

    /**
     * BR-ACC-040: how many months a debt of [owedMinor] takes when each one pays what the last one did, [paidMinor]. Less
     * than a tenth of it left goes with the last one.
     */
    fun deduce(owedMinor: Long, paidMinor: Long, terms: PlanTerms): RuleResult<Int> {
        val size = size(owedMinor, paidMinor, terms)
        var owed = owedMinor
        for (count in 1..Transactions.MAX_INSTALLMENTS) {
            val repaid = if (terms.method == PlanMethod.CONSTANT_PRINCIPAL) size else size - Amortization.interest(owed, terms.monthlyRate)
            if (repaid <= 0) return RuleResult.rejected(DEDUCED, "only_interest")
            owed -= repaid
            if (owed <= 0 || (owed + Amortization.interest(owed, terms.monthlyRate)) * 10 < paidMinor) return RuleResult.ok(count)
        }
        return RuleResult.rejected(DEDUCED, "too_many")
    }

    /** What each installment is when the last one was [paidMinor], as [Amortization.size] says it: that same one or, when they go down, what it repaid. */
    private fun size(owedMinor: Long, paidMinor: Long, terms: PlanTerms): Long = when (terms.method) {
        PlanMethod.FIXED_INSTALLMENT -> paidMinor
        PlanMethod.CONSTANT_PRINCIPAL -> Money.toMinor(
            Money.fromMinor(paidMinor).subtract(Money.fromMinor(owedMinor).multiply(terms.monthlyRate)).divide(BigDecimal.ONE.add(terms.monthlyRate), MathContext.DECIMAL128),
        )
    }

    /**
     * BR-ACC-041: once a month from the first payment day that is not past, that of the statement of what was charged on
     * [since] at the earliest, or from the one after it, [monthPaid]; without the days of the card, from a month after [today].
     */
    internal fun dates(count: Int, cycle: CardCycle?, today: LocalDate, since: LocalDate? = null, monthPaid: Boolean = false): List<LocalDate> {
        if (cycle == null) return (1L..count).map(today::plusMonths)
        val cut = cycle.lastCut(today)
        val earliest = maxOf(today, since?.let { cycle.dueDate(it, 1) } ?: today)
        val first = generateSequence(1) { it + 1 }.first { cycle.dueDate(cut, it) >= earliest } + if (monthPaid) 1 else 0
        return (0 until count).map { cycle.dueDate(cut, first + it) }
    }
}
