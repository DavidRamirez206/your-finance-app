package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.card.FeeCharge
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min

/**
 * What a debt costs (BR-ACC-039): the interest expected when the minimum is always paid, what of it was paid and what
 * paying ahead saved, and [totalMinor], what is left to pay.
 */
data class CardCost(val owedMinor: Long, val expectedInterestMinor: Long, val paidInterestMinor: Long, val savedInterestMinor: Long, val totalMinor: Long)

/** A purchase or a cash advance of a credit card that still has something [pending]; its installments go by date. */
data class CardCharge(
    val id: String,
    /** How many it was recorded in: nothing is expected of one in a single installment. */
    val installments: Int,
    val pending: List<Installment>,
    val paid: List<Installment> = emptyList(),
    /** Its payments ahead and refunds, the oldest first. */
    val lowered: List<LoweredPlan> = emptyList(),
    /** How it is charged, which paying it ahead needs; null while the device does not know it. */
    val terms: PlanTerms? = null,
    /** BR-ACC-046: what was calculated of [pending], when the bank charged something else in the payment that is being made. */
    val calculated: List<Installment>? = null,
) {
    val owedMinor: Long get() = pending.sumOf { it.principalMinor }
    val leftInterestMinor: Long get() = pending.sumOf { it.interestMinor }

    val cost: CardCost get() {
        val left = leftInterestMinor
        if (installments < 2) return CardCost(owedMinor, 0, 0, 0, owedMinor + left)
        val given = paid.sumOf { it.interestMinor }
        val saved = LoweredPlan.savedInterest(lowered, paid, pending)
        return CardCost(owedMinor, given + left + saved, given, saved, owedMinor + left)
    }
}

/** Something that lowered a plan: the pending installments it [replaced], and whether it paid them [ahead] or was a refund. */
data class LoweredPlan(val replaced: List<Installment>, val ahead: Boolean) {
    companion object {
        /**
         * BR-ACC-039: what the payments ahead among [lowered], the oldest first, saved in a plan that now has [paid] and
         * [pending] installments. What took the place of each one is what the next one replaced, or what is pending now,
         * with those that were paid in between.
         */
        fun savedInterest(lowered: List<LoweredPlan>, paid: List<Installment>, pending: List<Installment>): Long = lowered.withIndex().sumOf { (i, step) ->
            if (!step.ahead) return@sumOf 0L
            val left = lowered.getOrNull(i + 1)?.replaced ?: pending
            val dates = step.replaced.map { it.dueDate }.toSet() - left.map { it.dueDate }.toSet()
            max(0, step.replaced.sumOf { it.interestMinor } - left.sumOf { it.interestMinor } - paid.filter { it.dueDate in dates }.sumOf { it.interestMinor })
        }
    }
}

/**
 * A payment of a credit card (BR-ACC-038): all it asks for until [date], which is null when nothing in it has one.
 * [feesMinor] of it are charges of its handling fee that were not recorded yet, and [lateMinor], what was due before today.
 */
data class CardPayment(val date: LocalDate?, val amountMinor: Long, val feesMinor: Long = 0, val lateMinor: Long = 0)

/** A purchase or cash advance of a credit card without installments: the day it was made and what of it did not come back. */
data class Bought(val on: LocalDate, val amountMinor: Long)

/**
 * Something that a credit card asks for in the payment of [month], due on [date], which is null when nobody knows: an
 * [installment], with the id of its charge, a charge of its [fee] or what has neither.
 */
internal class Due(val month: Int, val date: LocalDate?, val amountMinor: Long, val fee: Boolean = false, val installment: Pair<String, Installment>? = null) {
    fun isLate(today: LocalDate): Boolean = date != null && date < today
}

/** What is in the payment of [month] (BR-ACC-038), 0 for that of the last closed statement. [inFavorMinor] is what the card has in favor once it covers the payments before it. */
internal class Asked(val month: Int, val inFavorMinor: Long, val dues: List<Due> = emptyList()) {
    /** Its installments, each with the id of its charge. */
    val installments: List<Pair<String, Installment>> = dues.mapNotNull { it.installment }
    /** What was charged without them, but for the handling fee. */
    val withoutMinor: Long get() = dues.filter { !it.fee && it.installment == null }.sumOf { it.amountMinor }
    val totalMinor: Long = dues.sumOf { it.amountMinor }

    /** What it asks for. */
    val leftMinor: Long get() = max(0, totalMinor - inFavorMinor)

    /** The installments that an amount pays, and what is missing of the last ones. */
    class Reached(val installments: List<Pair<String, Installment>>, val unpaid: Unpaid?)

    /**
     * BR-ACC-044: what [paidMinor], less than what it asks for, pays of it with what the card had in favor: date by date, the
     * installments before the rest, and those of the last date when it reaches all their interest. What is missing of them
     * needs no plan: it is owed without installments, because the principal of what is paid is no longer pending.
     */
    fun reachedBy(paidMinor: Long): Reached {
        var money = paidMinor + totalMinor - leftMinor
        val paid = mutableListOf<Pair<String, Installment>>()
        for ((date, due) in dues.groupBy { it.date }.toSortedMap(nullsLast())) {
            val rows = due.mapNotNull { it.installment }
            if (money <= 0 || money < rows.sumOf { it.second.interestMinor }) break
            paid += rows
            money -= rows.sumOf { it.second.principalMinor + it.second.interestMinor }
            if (money < 0) return Reached(paid, Unpaid(date!!, -money))
            money -= due.filter { it.installment == null }.sumOf { it.amountMinor }
        }
        return Reached(paid, null)
    }
}

/** How a payment changes with a movement (FR-ACC-037). */
data class PaymentChange(val date: LocalDate?, val beforeMinor: Long, val afterMinor: Long)

/**
 * What a credit card owes on a day: its [charges] in installments, what else it owes and the charges of its handling fee
 * that were not recorded yet. Its payments and what it costs come from adding it up: a new charge never changes the
 * others. What it owes without installments is paid with the statement it was charged in (BR-ACC-034): what happened in its
 * last closed [statement] and [afterCut] tells how much of it is in each one. Without the days of the card, neither matters.
 */
data class CardBook(
    val balanceMinor: Long,
    val charges: List<CardCharge> = emptyList(),
    val afterCut: CardPeriod = CardPeriod(),
    val fees: List<FeeCharge> = emptyList(),
    val cycle: CardCycle? = null,
    val today: LocalDate,
    val statement: CardPeriod = CardPeriod(),
    /** The highest monthly rate of the card, which limits what its bank can have charged as interest (BR-ACC-046). */
    val monthlyRate: BigDecimal = BigDecimal.ZERO,
    /** BR-ACC-046: late interest that the bank charged in the payment that is being made, and other interest that is of no installment. */
    val lateInterestMinor: Long = 0,
    val otherInterestMinor: Long = 0,
    /** BR-ACC-047: what the user said that its last closed statement has besides what was calculated, and is still to be paid. */
    val said: Billed? = null,
    /** BR-ACC-034: since when it has its days; null when nobody knows, as if it had always had them. */
    val cycleSince: LocalDate? = null,
) {
    /** BR-ACC-047: what of [said] still changes what it asks for; null when nothing does. */
    val saidLeft: Billed? by lazy(LazyThreadSafetyMode.NONE) { said?.let { CardBilling.left(this, it) } }

    /** BR-ACC-047: it as the user said that its last closed statement asks for it; itself when nothing they said is left to pay. */
    val asSaid: CardBook by lazy(LazyThreadSafetyMode.NONE) { saidLeft?.let { CardBilling.withLeft(this, it) } ?: this }

    private val inInstallmentsMinor = charges.sumOf { it.owedMinor }

    private val dates: Dates = cycle?.let { ByCycle(it, today, cycleSince) } ?: ByMonth(charges.mapNotNull { it.pending.firstOrNull()?.dueDate }.minOrNull(), today)

    /** What it asks for without installments. */
    private val without: List<Due> = withoutInstallments()

    /** BR-ACC-038: what covers its first payments: what it asks for without installments is more than what it owes without them. */
    internal val creditMinor: Long = without.sumOf { it.amountMinor } + balanceMinor + inInstallmentsMinor

    private fun withoutInstallments(): List<Due> {
        val owed = -balanceMinor - inInstallmentsMinor
        fun due(day: LocalDate?, amountMinor: Long) = Due(day?.let(dates::monthOf) ?: 0, day, amountMinor)
        val cut = cycle?.lastCut(today) ?: return listOf(due(null, owed)).filter { it.amountMinor > 0 }
        val (before, last, next) = listOf(cycle.lastCut(cut), cut, cut.plusDays(1)).map(dates::paidUntil)
        // What it already owed when the statement before its last one closed; below 0, it was in favor of the user.
        var had = owed - statement.owedMinor - afterCut.owedMinor
        var dues = listOf(due(before, max(0, had)))
        for ((paying, until, period) in listOf(Triple(before, last, statement), Triple(last, next, afterCut))) {
            // What was in favor of the user and paid installments in those days covers nothing else any more.
            val uncovered = max(0, had - period.enteredMinor - dues.sumOf { it.amountMinor })
            // What was put in installments is taken from the oldest that was charged, and last from what was missing of an installment.
            var left = period.deferredMinor
            dues = ((dues + due(paying, uncovered)).sortedBy { it.date } + due(until, period.chargedMinor) + period.unpaid.map { due(it.on, it.amountMinor) }).map {
                val part = min(left, it.amountMinor)
                left -= part
                due(it.date, it.amountMinor - part)
            }
            had += period.owedMinor
        }
        return dues.filter { it.amountMinor > 0 }
    }

    /** BR-ACC-028: what it owes without installments. */
    val withoutInstallmentsMinor: Long = max(0, -balanceMinor - inInstallmentsMinor)

    /** BR-ACC-038: what was paid to it beyond that, which covers its first payments. */
    val inFavorMinor: Long = max(0, inInstallmentsMinor + balanceMinor)

    val cost: CardCost get() = asSaid.ownCost

    private val ownCost: CardCost get() {
        val parts = charges.map { it.cost }
        return CardCost(
            max(0, -balanceMinor), parts.sumOf { it.expectedInterestMinor }, parts.sumOf { it.paidInterestMinor }, parts.sumOf { it.savedInterestMinor },
            max(0, charges.sumOf { it.leftInterestMinor } + lateInterestMinor + otherInterestMinor - balanceMinor),
        )
    }

    private val months: Months by lazy(LazyThreadSafetyMode.NONE) { calendar() }

    /**
     * BR-ACC-038: the minimum payment, the next one and those after it; none when there is nothing to pay. A charge of the
     * fee that is still to come adds to its payment, but a card that owes nothing yet has none.
     */
    val payments: List<CardPayment> get() = asSaid.ownPayments

    private val ownPayments: List<CardPayment> get() = if (owesNothing) emptyList() else months.payments.dropWhile { it.amountMinor == 0L }

    /** BR-STA-018: what its payments ask for until [day]. One without a date, which only a card without its days has, counts too. */
    fun asksUntil(day: LocalDate): Long = payments.filter { it.date == null || it.date <= day }.sumOf { it.amountMinor }

    private val owesNothing: Boolean get() = balanceMinor >= 0 && charges.isEmpty() && fees.none { it.dueDate <= today } && lateInterestMinor + otherInterestMinor == 0L

    /** What each payment has in it, the oldest first. */
    internal val asked: List<Asked> get() = if (owesNothing) emptyList() else months.asked

    /**
     * BR-ACC-046: about how much late interest its bank can charge: what is overdue of the principal at its monthly rate, or at
     * the highest one of the card without installments, for the days since its date, in months of 30 days.
     */
    val lateInterestEstimateMinor: Long get() {
        var money = creditMinor
        val rates = charges.associate { it.id to it.terms?.monthlyRate }
        return asked.firstOrNull()?.dues.orEmpty().filter { !it.fee && it.isLate(today) }.sortedWith(compareBy({ it.date }, { it.installment == null })).sumOf { due ->
            val left = max(0, due.amountMinor - money)
            money = max(0, money - due.amountMinor)
            // Of an installment, its interest is covered first.
            val principal = min(left, due.installment?.second?.principalMinor ?: due.amountMinor)
            val rate = due.installment?.let { rates[it.first] } ?: monthlyRate
            Money.toMinor(Money.fromMinor(principal).multiply(rate).multiply(ChronoUnit.DAYS.between(due.date, today).toBigDecimal()).divide(BigDecimal(30), MathContext.DECIMAL128))
        }
    }

    /** The last payment that a closed statement charged; without the days of the card nobody knows, so it is the first one. */
    internal val closedMonth: Int get() = if (cycle == null) asked.firstOrNull { it.leftMinor > 0 }?.month ?: 0 else 0

    /** The first day whatever is due on is in a later payment than that of the last closed statement. */
    internal val nextPaymentFrom: LocalDate get() = dates.next

    /** It without what the bank charged instead of what was calculated (BR-ACC-046), nor what the user said of it. */
    val asCalculated: CardBook get() = copy(charges = charges.map { it.copy(pending = it.calculated ?: it.pending, calculated = null) }, lateInterestMinor = 0, otherInterestMinor = 0, said = null)

    /** It with a new purchase or cash advance in installments. */
    operator fun plus(charge: CardCharge): CardBook = copy(balanceMinor = balanceMinor - charge.owedMinor, charges = charges + charge)

    /** BR-ACC-041: it with part of what it owes without installments put in them, as [charge]: the purchase that was [bought] or, when it is null, any other part of it. */
    fun deferred(charge: CardCharge, bought: Bought? = null): CardBook = copy(charges = charges + charge).let {
        if (bought == null) it.on(today) { copy(deferredMinor = deferredMinor + charge.owedMinor) } else it.recorded(-bought.amountMinor, bought.on)
    }

    /** BR-ACC-037: it with what is pending, and what lowered it, as [plans] have it by the id of each charge. */
    internal fun inPlans(plans: Map<String, PlanInCourse>): CardBook = copy(charges = charges.map { charge ->
        val plan = plans[charge.id] ?: return@map charge
        charge.copy(pending = plan.pending, terms = plan.terms, lowered = charge.lowered.zip(plan.replaced) { step, rows -> step.copy(replaced = rows) })
    })

    /** BR-ACC-042: it with the plan of [charge] changed. */
    fun changed(charge: CardCharge): CardBook = copy(charges = charges.map { if (it.id == charge.id) charge else it })

    /** BR-ACC-041: it with what [charge] holds owed without installments again: the purchase that was [bought] or, when it is null, another part of it that was [putOn] a day in them. */
    fun takenBack(charge: CardCharge, bought: Bought? = null, putOn: LocalDate? = null): CardBook = copy(charges = charges.filter { it.id != charge.id }).let {
        if (bought != null) it.recorded(bought.amountMinor, bought.on) else it.on(putOn) { copy(deferredMinor = max(0, deferredMinor - charge.owedMinor)) }
    }

    /** BR-TRX-031: it with [amountMinor] in it that came back of what was [bought] and lowered no installment. */
    internal fun cameBack(amountMinor: Long, bought: Bought): CardBook {
        // Before its statement closes, it is as if that much of it had never been bought.
        val back = if (cycle != null && bought.on > cycle.lastCut(today)) min(amountMinor, bought.amountMinor) else 0
        return copy(afterCut = afterCut.run { copy(chargedMinor = max(0, chargedMinor - back), enteredMinor = enteredMinor + amountMinor - back) })
    }

    /** BR-ACC-038: it with [amountMinor] that enters it today and is of nothing in it, as its cashback (BR-TRX-034). */
    fun received(amountMinor: Long): CardBook = copy(balanceMinor = balanceMinor + amountMinor).cameBack(amountMinor, Bought(today, 0))

    /** It with [amountMinor] more charged on [day] without installments. */
    fun charged(amountMinor: Long, day: LocalDate): CardBook = copy(balanceMinor = balanceMinor - amountMinor).recorded(amountMinor, day)

    /** It with [amountMinor] more, or less below 0, in what was charged without installments on [day]. */
    private fun recorded(amountMinor: Long, day: LocalDate): CardBook = on(day) { copy(chargedMinor = max(0, chargedMinor + amountMinor)) }

    /** It with a [change] of what happened on [day], when that is still told apart. */
    private fun on(day: LocalDate?, change: CardPeriod.() -> CardPeriod): CardBook {
        val cut = cycle?.lastCut(today) ?: return this
        return if (day == null || day <= cycle.lastCut(cut)) this else if (day > cut) copy(afterCut = afterCut.change()) else copy(statement = statement.change())
    }

    /** FR-ACC-037: the first payment that [after] has and the one of the month after it, against what they are now. */
    fun changes(after: CardBook): List<PaymentChange> = asSaid.ownChanges(after.asSaid)

    private fun ownChanges(after: CardBook): List<PaymentChange> {
        val first = after.months.payments.indexOfFirst { it.amountMinor > 0 }.takeIf { it >= 0 }?.plus(after.months.from) ?: return emptyList()
        return listOf(first, first + 1).map { month ->
            val then = after.months[month]
            PaymentChange(then?.date ?: after.dates.date(month), months[month]?.amountMinor ?: 0, then?.amountMinor ?: 0)
        }
    }

    private fun calendar(): Months {
        val found = without.toMutableList()
        for (charge in charges) charge.pending.mapTo(found) { Due(dates.monthOf(it.dueDate), it.dueDate, it.principalMinor + it.interestMinor, installment = charge.id to it) }
        // A charge of the fee is paid with its statement, so it is not late from the day it was charged.
        for (fee in fees) { val paidUntil = dates.paidUntil(fee.dueDate); found += Due(dates.monthOf(paidUntil ?: fee.dueDate), paidUntil, fee.amountMinor, fee = true) }
        // What is overdue is part of the first one, and so is interest of the statement that is of no installment.
        val from = min(0, found.filterNot { it.isLate(today) }.minOfOrNull { it.month } ?: 0)
        if (lateInterestMinor + otherInterestMinor > 0) found += Due(from, null, lateInterestMinor + otherInterestMinor)
        val byMonth = found.groupBy { if (it.isLate(today)) from else it.month }
        var credit = creditMinor
        val asked = mutableListOf<Asked>()
        return Months(from, (from..(byMonth.keys.maxOrNull() ?: return Months(0, emptyList(), asked))).map { month ->
            val due = byMonth[month].orEmpty()
            val amount = due.sumOf { it.amountMinor }
            // Money covers the oldest first, so what is overdue goes before the rest.
            val covered = min(credit, amount)
            asked += Asked(month, credit, due)
            credit -= covered
            CardPayment(
                dates.payBy(month, due.mapNotNull { it.date }), amount - covered, min(amount - covered, due.filter { it.fee }.sumOf { it.amountMinor }),
                max(0, due.filter { it.isLate(today) }.sumOf { it.amountMinor } - covered),
            )
        }, asked)
    }

    /**
     * One payment a month, with nothing in some, starting [from] a month: 0 is that of the statement that is being paid. One
     * before it has what was charged when the card had other days. [asked] is what each of them has in it.
     */
    private class Months(val from: Int, val payments: List<CardPayment>, val asked: List<Asked>) {
        operator fun get(month: Int): CardPayment? = payments.getOrNull(month - from)
    }

    /** Which payment something due on a day belongs to. */
    private interface Dates {
        /** When payment [month] is made; null when it depends on what is in it. */
        fun date(month: Int): LocalDate?
        /** Until when payment [month] is made, with what is [due] in it. */
        fun payBy(month: Int, due: List<LocalDate>): LocalDate?
        fun monthOf(due: LocalDate): Int
        /** Until when what is charged [on] a day without installments is paid; null when nobody knows. */
        fun paidUntil(on: LocalDate): LocalDate?
        /** From when it belongs to the payment of month 1 or a later one. */
        val next: LocalDate
    }

    /** The payment days of the card, from that of its last closed statement (BR-ACC-034), which it has [since] a day. */
    private class ByCycle(private val cycle: CardCycle, private val today: LocalDate, private val since: LocalDate?) : Dates {
        private val cut = cycle.lastCut(today)
        private val first = YearMonth.from(date(0))
        override val next: LocalDate = first.plusMonths(1).atDay(1)
        override fun date(month: Int): LocalDate = cycle.dueDate(cut, month + 1)
        // Something charged before the days changed can be due on another day of its month (BR-ACC-034).
        override fun payBy(month: Int, due: List<LocalDate>): LocalDate = due.filter { it >= today }.minOrNull() ?: date(month)
        override fun monthOf(due: LocalDate): Int = ChronoUnit.MONTHS.between(first, YearMonth.from(due)).toInt()
        override fun paidUntil(on: LocalDate): LocalDate = cycle.paymentOf(cycle.cutOf(on)).let { if (since != null && it < since) cycle.paymentFrom(since) else it }
    }

    /** Without its days: months counted from [first], the first installment pending, or from today. All that is late is in the first one. */
    private class ByMonth(first: LocalDate?, today: LocalDate) : Dates {
        private val end = maxOf((first ?: today).plusMonths(1).minusDays(1), today)
        override val next: LocalDate = end.plusDays(1)
        override fun date(month: Int): LocalDate? = null
        override fun payBy(month: Int, due: List<LocalDate>): LocalDate? = due.minOrNull()
        override fun paidUntil(on: LocalDate): LocalDate? = null
        override fun monthOf(due: LocalDate): Int {
            if (due <= end) return 0
            val month = ChronoUnit.MONTHS.between(end, due).toInt()
            return if (due <= end.plusMonths(month.toLong())) month else month + 1
        }
    }
}
