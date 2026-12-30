package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import com.yourfinanceapp.rules.ledger.Transactions
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/**
 * A plan of a credit card in course: how it is charged, what is [pending] of it by date, when the rest was [paid], what the
 * card was used for, null for another part of its debt, and the installments that each payment ahead or refund [replaced],
 * which return when that movement is deleted. So whatever changes the plan changes them as well.
 */
data class PlanInCourse(
    val terms: PlanTerms,
    val pending: List<Installment>,
    val paid: List<LocalDate> = emptyList(),
    val use: CardUse? = null,
    val replaced: List<List<Installment>> = emptyList(),
) {
    internal val isPurchase: Boolean get() = use != null && use != CardUse.ADVANCE

    /** BR-ACC-037: it charged as [charging] says, or the same one when it already is, or has no interest. */
    fun charged(charging: CardCharging): PlanInCourse {
        if (terms.monthlyRate.signum() == 0) return this
        val untouched = isPurchase && paid.isEmpty()
        val now = charging.again(pending, terms, untouched)
        return if (now.terms == terms) this else copy(terms = now.terms, pending = now.installments, replaced = replaced.map { charging.again(it, terms, untouched).installments })
    }

    /** BR-ACC-042: what of [pending] a closed statement of the card already charged, or is overdue, which stays; and the rest, which can change. */
    fun split(cycle: CardCycle?, today: LocalDate): Pair<List<Installment>, List<Installment>> = pending.partition { CardPlans.isCharged(it.dueDate, cycle, today) }
}

/**
 * What the user says of the installments of a plan (FR-ACC-039): how many are left, and whether they have [interest], with
 * the rate the plan has, that of the card for its use when it has none, or [ratePercent], of a month and as typed.
 */
data class InstallmentsChange(val installments: Int, val interest: Boolean, val ratePercent: BigDecimal? = null)

/**
 * A [plan] after a change of its installments (FR-ACC-039). It is [whole] when none of them had been charged or paid, so its
 * purchase says the new number.
 */
data class PlanChange(val plan: PlanInCourse, val whole: Boolean) {
    /** BR-ACC-041: a single installment without interest is none, and what it holds is owed without installments again. */
    val none: Boolean get() = whole && plan.pending.size == 1 && plan.terms.monthlyRate.signum() == 0
}

/** What changes the installments that a credit card already has (BR-ACC-042). */
object CardPlans {
    const val CHANGE = "BR-ACC-042"

    /** What is due on [date] is in a closed statement (BR-ACC-034), or is overdue. */
    internal fun isCharged(date: LocalDate, cycle: CardCycle?, today: LocalDate): Boolean = date < today || cycle != null && date <= cycle.paymentOf(cycle.lastCut(today))

    /** BR-ACC-042: what no closed statement has charged yet of [plan], as the user [said]. */
    fun change(plan: PlanInCourse, said: InstallmentsChange, card: CardTerms, today: LocalDate): RuleResult<PlanChange> {
        val installments = said.installments
        val (stays, left) = plan.split(card.cycle, today)
        if (left.sumOf { it.principalMinor } == 0L) return RuleResult.rejected(CHANGE, "nothing_left")
        if (installments !in 1..Transactions.MAX_INSTALLMENTS) return RuleResult.rejected(CHANGE, "installments")
        if (said.interest && said.ratePercent?.let(Rates::isPercent) == false) return RuleResult.rejected(CHANGE, "rate")
        val before = plan.terms
        val rate = when {
            !said.interest -> BigDecimal.ZERO
            said.ratePercent != null -> Rates.monthly(said.ratePercent, RateType.MV)
            before.monthlyRate.signum() > 0 -> before.monthlyRate
            else -> if (plan.use == CardUse.ADVANCE) card.advances else card.purchases
        }
        val whole = stays.isEmpty() && plan.paid.isEmpty()
        if (installments == left.size && rate.compareTo(before.monthlyRate) == 0) return RuleResult.ok(PlanChange(plan, whole))

        val interestFromNow = before.monthlyRate.signum() == 0 && rate.signum() > 0
        // Nothing of this purchase had interest nor was charged, so it is charged as a new one.
        val asNew = interestFromNow && whole && plan.isPurchase
        val terms = when {
            asNew -> card.charging.terms(rate, advance = false)
            interestFromNow -> card.charging.terms(rate, advance = true).copy(firstInterestFree = before.firstInterestFree)
            else -> before.copy(monthlyRate = rate)
        }
        val dates = dates(left.map { it.dueDate }, installments, plan, card.cycle)
        fun changed(rows: List<Installment>): List<Installment> {
            val (kept, others) = rows.partition { isCharged(it.dueDate, card.cycle, today) || it.dueDate in plan.paid }
            val owed = others.sumOf { it.principalMinor }
            val slots = dates.mapIndexed { i, date -> Installment(kept.size + i + 1, date, 0, 0) }
            if (asNew) return kept + Amortization.whole(slots, owed, terms)
            return kept + Prepayment.keepOwedInterest(others, Amortization.spread(slots, owed, terms, Amortization.size(owed, slots.size, terms)), before)
        }
        return RuleResult.ok(PlanChange(plan.copy(terms = terms, pending = changed(plan.pending), replaced = plan.replaced.map(::changed)), whole))
    }

    /** The first [count] of [had] and, after them, one a month on the payment day or that of the plan, never in a month that was already paid. */
    private fun dates(had: List<LocalDate>, count: Int, plan: PlanInCourse, cycle: CardCycle?): List<LocalDate> {
        val day = cycle?.paymentDay ?: (plan.pending.map { it.dueDate } + plan.paid).maxOf { it.dayOfMonth }
        val paid = plan.paid.map(YearMonth::from).toSet()
        val added = generateSequence(YearMonth.from(had.last()).plusMonths(1)) { it.plusMonths(1) }.filter { it !in paid }.map { CardCycle.on(it, day) }
        return (had.asSequence() + added).take(count).toList()
    }
}
