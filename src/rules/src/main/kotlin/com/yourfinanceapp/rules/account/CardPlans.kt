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
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * A plan of a credit card in course: how it is charged, what is [pending] of it by date, when the rest was [paid], what the
 * card was used for and when, null for another part of its debt, and the installments that each payment ahead or refund
 * [replaced], which return when that movement is deleted. So whatever changes the plan changes them as well.
 */
data class PlanInCourse(
    val terms: PlanTerms,
    val pending: List<Installment>,
    val paid: List<LocalDate> = emptyList(),
    val use: CardUse? = null,
    val replaced: List<List<Installment>> = emptyList(),
    val usedOn: LocalDate? = null,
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

/** What the user says of all the debt of a card (FR-ACC-040): in how many [installments] it is paid, and [ratePercent], of a month and as typed, when it is not the average of what is owed. */
data class TermChange(val installments: Int, val ratePercent: BigDecimal? = null)

/**
 * All the debt of a card in a new term (BR-ACC-043), charged as [terms] say: its [plans], in the order they were given, and
 * [rest], what it owed without installments, null when there was nothing.
 */
data class NewTerm(val terms: PlanTerms, val plans: List<PlanInCourse>, val rest: ChargedPlan?)

/** What changes the installments that a credit card already has (BR-ACC-015, BR-ACC-034, BR-ACC-042, BR-ACC-043). */
object CardPlans {
    const val CHANGE = "BR-ACC-042"
    const val TERM = "BR-ACC-043"

    /** In one it is not a new term: it is paid whole. */
    val TERMS = 2..Transactions.MAX_INSTALLMENTS

    /**
     * What is due on [date] is in a closed statement (BR-ACC-034), or is overdue. Until the next payment, what is due on
     * another day than the card is paid was charged before its days changed.
     */
    internal fun isCharged(date: LocalDate, cycle: CardCycle?, today: LocalDate): Boolean {
        if (date < today || cycle == null) return date < today
        val cut = cycle.lastCut(today)
        return date <= cycle.paymentOf(cut) || date < cycle.dueDate(cut, 2) && date != CardCycle.on(YearMonth.from(date), cycle.paymentDay)
    }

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
        val dates = dates(left.map { it.dueDate }, installments, plan, card.cycle, today)
        fun changed(rows: List<Installment>): List<Installment> {
            val (kept, others) = rows.partition { isCharged(it.dueDate, card.cycle, today) || it.dueDate in plan.paid }
            val owed = others.sumOf { it.principalMinor }
            val slots = dates.mapIndexed { i, date -> Installment(kept.size + i + 1, date, 0, 0) }
            if (asNew) return kept + Amortization.whole(slots, owed, terms)
            return kept + Prepayment.keepOwedInterest(others, Amortization.spread(slots, owed, terms, Amortization.size(owed, slots.size, terms)), before)
        }
        return RuleResult.ok(PlanChange(plan.copy(terms = terms, pending = changed(plan.pending), replaced = plan.replaced.map(::changed)), whole))
    }

    /**
     * BR-ACC-043: all that a card owes, as the user [said]: its [plans] with something pending, and [restMinor] without
     * installments, of which [afterCutMinor] was charged after its last cut.
     */
    fun newTerm(plans: List<PlanInCourse>, restMinor: Long, afterCutMinor: Long, said: TermChange, card: CardTerms, today: LocalDate): RuleResult<NewTerm> {
        val owed = plans.map { plan -> plan.pending.sumOf { it.principalMinor } to plan.terms.monthlyRate } + (restMinor to card.purchases)
        val total = owed.sumOf { it.first }
        if (total == 0L) return RuleResult.rejected(TERM, "nothing")
        if (said.installments !in TERMS) return RuleResult.rejected(TERM, "installments")
        if (said.ratePercent?.let(Rates::isPercent) == false) return RuleResult.rejected(TERM, "rate")
        val rate = said.ratePercent?.let { Rates.monthly(it, RateType.MV) }
            ?: owed.sumOf { (minor, rate) -> minor.toBigDecimal() * rate }.divide(total.toBigDecimal(), Rates.MONTHLY_RATE_SCALE, RoundingMode.HALF_UP)
        // BR-ACC-013: only a purchase can have the first payment without interest, and this is none.
        val terms = if (rate.signum() == 0) PlanTerms(BigDecimal.ZERO) else card.charging.terms(rate, advance = true)
        fun spread(owedMinor: Long, dates: List<LocalDate>) =
            Amortization.spread(dates.mapIndexed { i, date -> Installment(i + 1, date, 0, 0) }, owedMinor, terms, Amortization.size(owedMinor, dates.size, terms))

        val inTerm = plans.map { plan ->
            // Nothing of it is owed, or only interest that was waiting.
            if (plan.pending.sumOf { it.principalMinor } == 0L) return@map plan
            val dates = dates(plan.pending.map { it.dueDate }.filter { it >= today }, said.installments, plan, card.cycle, today)
            fun changed(rows: List<Installment>): List<Installment> {
                val (kept, others) = rows.partition { it.dueDate in plan.paid }
                val now = spread(others.sumOf { it.principalMinor }, dates).ifEmpty { return rows }
                val first = now.first().let { it.copy(interestMinor = it.interestMinor + chargedInterest(others, it.dueDate, plan.terms.monthlyRate)) }
                return (kept + first + now.drop(1)).mapIndexed { i, it -> it.copy(number = i + 1) }
            }
            plan.copy(terms = terms, pending = changed(plan.pending), replaced = plan.replaced.map(::changed))
        }
        // What was charged after the cut is paid with the next statement; a payment covers the oldest first, so it is the last to be owed.
        val since = card.cycle?.takeIf { restMinor <= afterCutMinor }?.lastCut(today)?.plusDays(1)
        val rest = restMinor.takeIf { it > 0 }?.let { ChargedPlan(terms, spread(it, CardInstallments.dates(said.installments, card.cycle, today, since))) }
        return RuleResult.ok(NewTerm(terms, inTerm, rest))
    }

    /**
     * FR-ACC-041: [plan] of a card that charged as [before] says and does as [now] from [today] on. What no closed statement has
     * charged yet moves to the new days (BR-ACC-034) and, when the new rate is for what is [pendingToo], has it (BR-ACC-015).
     */
    fun follow(plan: PlanInCourse, before: CardTerms, now: CardTerms, pendingToo: Boolean, today: LocalDate): PlanInCourse {
        val rate = if (pendingToo) newRate(plan, before, now) else null
        return onDays(if (rate == null) plan else atRate(plan, rate, before.cycle, today), before.cycle, now.cycle, today)
    }

    /** BR-ACC-015: the rate that [plan] would have after the card changed its own: null when it had another one, or none, or it is the same. */
    fun newRate(plan: PlanInCourse, before: CardTerms, now: CardTerms): BigDecimal? {
        val rate = plan.terms.monthlyRate
        if (rate.signum() == 0) return null
        val changed = listOf(before.purchases to now.purchases).filter { plan.use != CardUse.ADVANCE } + listOf(before.advances to now.advances).filter { !plan.isPurchase }
        return changed.firstOrNull { it.first.compareTo(rate) == 0 }?.second?.takeIf { it.compareTo(rate) != 0 }
    }

    /** What no closed statement has charged yet of [plan] with the monthly [rate], in the same number of installments and on the same dates. */
    private fun atRate(plan: PlanInCourse, rate: BigDecimal, cycle: CardCycle?, today: LocalDate): PlanInCourse {
        val terms = plan.terms.copy(monthlyRate = rate)
        return plan.eachList { rows ->
            val (kept, others) = rows.partition { isCharged(it.dueDate, cycle, today) || it.dueDate in plan.paid }
            val owed = others.sumOf { it.principalMinor }
            if (owed == 0L) rows else kept + Prepayment.keepOwedInterest(others, Amortization.spread(others, owed, terms, Amortization.size(owed, others.size, terms)), plan.terms)
        }.let { if (it == plan) plan else it.copy(terms = terms) }
    }

    /**
     * BR-ACC-034: [plan] on the days that its card has [now]. One installment a month, from the month of the first one that
     * moves, never on a day that is past nor in a month that has one that stays. What has nothing charged yet is as if it had
     * been bought with them, and so is every plan of a card that had none [before]: there, one that would be past stays.
     */
    private fun onDays(plan: PlanInCourse, before: CardCycle?, now: CardCycle?, today: LocalDate): PlanInCourse {
        if (now == null || now == before) return plan
        // Without days, what is due on one was charged the month before (BR-ACC-034); a short month hides the day.
        val day = ((plan.pending + plan.replaced.flatten()).map { it.dueDate } + plan.paid).maxOfOrNull { it.dayOfMonth } ?: return plan
        fun asAlways(due: LocalDate) = now.dueDate(CardCycle.on(YearMonth.from(due).minusMonths(1), day), 1)
        return plan.eachList { rows ->
            val (kept, others) = rows.partition { it.dueDate in plan.paid || if (before == null) asAlways(it.dueDate) < today else isCharged(it.dueDate, before, today) }
            val old = others.firstOrNull()?.dueDate ?: return@eachList rows
            val stay = (kept.map { it.dueDate } + plan.paid).toSet()
            val first = when {
                before == null -> asAlways(old)
                stay.isEmpty() && plan.usedOn != null && before.dueDate(plan.usedOn, 1) == old -> now.dueDate(plan.usedOn, 1)
                else -> old
            }
            val taken = stay.map { YearMonth.from(if (before == null) asAlways(it) else it) }.toSet()
            val dates = generateSequence(YearMonth.from(first)) { it.plusMonths(1) }.filter { it !in taken }.map { CardCycle.on(it, now.paymentDay) }.filter { it >= today && it !in stay }
            (kept + others.zip(dates.take(others.size).toList()) { it, date -> it.copy(dueDate = date) }).sortedBy { it.dueDate }.mapIndexed { i, it -> it.copy(number = i + 1) }
        }
    }

    /** It with what is pending, and what each movement replaced, as [change] makes them. */
    private fun PlanInCourse.eachList(change: (List<Installment>) -> List<Installment>): PlanInCourse = copy(pending = change(pending), replaced = replaced.map(change))

    /** The interest of [rows] that was charged before [first] and not paid, and what of the one due that day was waiting for it (BR-ACC-037). */
    private fun chargedInterest(rows: List<Installment>, first: LocalDate, rate: BigDecimal): Long {
        val (late, left) = rows.partition { it.dueDate < first }
        val waiting = left.firstOrNull()?.let { it.interestMinor - Amortization.interest(left.sumOf { row -> row.principalMinor }, rate) } ?: 0
        return late.sumOf { it.interestMinor } + maxOf(0, waiting)
    }

    /**
     * The first [count] of [had] and, after them or from [today] on when there is none, one a month on the payment day of the
     * card or that of the plan, which a short month falls before (BR-PLN-004); never in a month that was already paid.
     */
    private fun dates(had: List<LocalDate>, count: Int, plan: PlanInCourse, cycle: CardCycle?, today: LocalDate): List<LocalDate> =
        dates(had, count, plan.pending.map { it.dueDate }, plan.paid, cycle, today)

    /** The same for a plan with something [pending] and [paidOn] those dates. */
    internal fun dates(had: List<LocalDate>, count: Int, pending: List<LocalDate>, paidOn: List<LocalDate>, cycle: CardCycle?, today: LocalDate): List<LocalDate> {
        val day = cycle?.paymentDay ?: (pending + paidOn).maxOf { it.dayOfMonth }
        val paid = paidOn.map(YearMonth::from).toSet()
        val from = had.lastOrNull()?.let { YearMonth.from(it).plusMonths(1) } ?: YearMonth.from(today)
        val added = generateSequence(from) { it.plusMonths(1) }.filter { it !in paid }.map { CardCycle.on(it, day) }.filter { it >= today }
        return (had.asSequence() + added).take(count).toList()
    }
}
