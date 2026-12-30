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

/**
 * What is in the payment of [month] (BR-ACC-038), 0 for that of the last closed statement: [installments], each with the id
 * of its charge, what was charged [withoutMinor] them and the charges of the fee, [feesMinor]. [inFavorMinor] is what the
 * card has in favor once it covers the payments before it.
 */
internal class Asked(val month: Int, val inFavorMinor: Long, val installments: List<Pair<String, Installment>>, val withoutMinor: Long, val feesMinor: Long) {
    val totalMinor: Long get() = installments.sumOf { it.second.principalMinor + it.second.interestMinor } + withoutMinor + feesMinor

    /** What it asks for. */
    val leftMinor: Long get() = max(0, totalMinor - inFavorMinor)

    /**
     * BR-ACC-044: the installments of it that [paidMinor], less than what it asks for, pays with what the card had in favor:
     * date by date, and those of the last one when it reaches all their interest. What is missing of them needs no plan: it
     * is owed without installments, because the principal of what is paid is no longer pending.
     */
    fun reachedBy(paidMinor: Long): List<Pair<String, Installment>> {
        var money = paidMinor + totalMinor - leftMinor
        return installments.groupBy { it.second.dueDate }.toSortedMap().values.takeWhile { due ->
            val reached = money > 0 && money >= due.sumOf { it.second.interestMinor }
            money -= due.sumOf { it.second.principalMinor + it.second.interestMinor }
            reached
        }.flatten()
    }
}

/** How a payment changes with a movement (FR-ACC-037). */
data class PaymentChange(val date: LocalDate?, val beforeMinor: Long, val afterMinor: Long)

/**
 * What a credit card owes on a day: its [charges] in installments, what else it owes, of which [afterCutMinor] was
 * charged after its last cut (BR-ACC-034), and the charges of its handling fee that were not recorded yet. Its payments
 * and what it costs come from adding it up: a new charge never changes the others.
 */
data class CardBook(
    val balanceMinor: Long,
    val charges: List<CardCharge> = emptyList(),
    val afterCutMinor: Long = 0,
    val fees: List<FeeCharge> = emptyList(),
    val cycle: CardCycle? = null,
    val today: LocalDate,
    /**
     * BR-ACC-044: what the payments of the whole card since its last cut put in it, besides the principal of the installments
     * that they covered or lowered. Below 0, it is what was missing of those installments.
     */
    val paidSinceCutMinor: Long = 0,
    /** The highest monthly rate of the card, which limits what its bank can have charged as interest (BR-ACC-046). */
    val monthlyRate: BigDecimal = BigDecimal.ZERO,
    /** BR-ACC-046: late interest that the bank charged in the payment that is being made, and other interest that is of no installment. */
    val lateInterestMinor: Long = 0,
    val otherInterestMinor: Long = 0,
    /** BR-ACC-047: what the user said that its last closed statement has besides what was calculated, and is still to be paid. */
    val said: Billed? = null,
) {
    /** BR-ACC-047: what of [said] still changes what it asks for; null when nothing does. */
    val saidLeft: Billed? by lazy(LazyThreadSafetyMode.NONE) { said?.let { CardBilling.left(this, it) } }

    /** BR-ACC-047: it as the user said that its last closed statement asks for it; itself when nothing they said is left to pay. */
    val asSaid: CardBook by lazy(LazyThreadSafetyMode.NONE) { saidLeft?.let { CardBilling.withLeft(this, it) } ?: this }

    private val inInstallmentsMinor = charges.sumOf { it.owedMinor }

    private val sinceCutMinor = if (cycle == null) 0 else paidSinceCutMinor
    /** What it owed without installments before those payments; below 0, it was in favor of the user. */
    private val beforeThemMinor = -balanceMinor - inInstallmentsMinor + sinceCutMinor
    /** Of that, what was charged after the last cut: a payment covers the oldest first, so it is the last to be paid. */
    private val laterMinor = if (cycle == null) 0 else afterCutMinor.coerceIn(0, max(0, beforeThemMinor))
    /** What is asked for without installments, in the payment of the closed statement and in the next one. */
    internal val withoutMinor: Long get() = billedMinor + laterMinor
    private val billedMinor = max(0, beforeThemMinor) - laterMinor + max(0, -sinceCutMinor)
    /** What covers its first payments: what was in favor of the user, and those payments. */
    internal val creditMinor = max(0, -beforeThemMinor) + max(0, sinceCutMinor)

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

    private val owesNothing: Boolean get() = balanceMinor >= 0 && charges.isEmpty() && fees.none { it.dueDate <= today } && lateInterestMinor + otherInterestMinor == 0L

    /** What each payment has in it, the oldest first. */
    internal val asked: List<Asked> get() = if (owesNothing) emptyList() else months.asked

    /**
     * BR-ACC-046: about how much late interest its bank can charge: the principal of each overdue installment at its monthly
     * rate for the days since its date, in months of 30 days.
     */
    val lateInterestEstimateMinor: Long get() = charges.sumOf { charge ->
        charge.pending.filter { it.dueDate < today }.sumOf { row ->
            val days = ChronoUnit.DAYS.between(row.dueDate, today).toBigDecimal()
            Money.toMinor(Money.fromMinor(row.principalMinor).multiply(charge.terms?.monthlyRate ?: monthlyRate).multiply(days).divide(BigDecimal(30), MathContext.DECIMAL128))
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

    /** BR-ACC-041: it with part of what it owes without installments put in them, as [charge]; [boughtAfterCutMinor], when that part is a purchase made after the last cut. */
    fun deferred(charge: CardCharge, boughtAfterCutMinor: Long = 0): CardBook = copy(charges = charges + charge, afterCutMinor = max(0, afterCutMinor - boughtAfterCutMinor))

    /** BR-ACC-042: it with the plan of [charge] changed. */
    fun changed(charge: CardCharge): CardBook = copy(charges = charges.map { if (it.id == charge.id) charge else it })

    /** BR-ACC-041: it with what [charge] holds owed without installments again; [afterCut], when it was bought after the last cut. */
    fun takenBack(charge: CardCharge, afterCut: Boolean): CardBook =
        copy(charges = charges.filter { it.id != charge.id }, afterCutMinor = afterCutMinor + if (afterCut) charge.owedMinor else 0)

    /** It with [amountMinor] more charged on [day] without installments. */
    fun charged(amountMinor: Long, day: LocalDate): CardBook =
        copy(balanceMinor = balanceMinor - amountMinor, afterCutMinor = afterCutMinor + if (cycle != null && day > cycle.lastCut(today)) amountMinor else 0)

    /** FR-ACC-037: the first payment that [after] has and the one of the month after it, against what they are now. */
    fun changes(after: CardBook): List<PaymentChange> = asSaid.ownChanges(after.asSaid)

    private fun ownChanges(after: CardBook): List<PaymentChange> {
        val first = after.months.payments.indexOfFirst { it.amountMinor > 0 }.takeIf { it >= 0 }?.plus(after.months.from) ?: return emptyList()
        return listOf(first, first + 1).map { month ->
            val then = after.months[month]
            PaymentChange(then?.date ?: after.dates.date(month), months[month]?.amountMinor ?: 0, then?.amountMinor ?: 0)
        }
    }

    private val dates: Dates get() = cycle?.let { ByCycle(it, today) } ?: ByMonth(charges.mapNotNull { it.pending.firstOrNull()?.dueDate }.minOrNull(), today)

    private fun calendar(): Months {
        val dates = dates
        val found = mutableListOf<Due>()
        for (charge in charges) charge.pending.mapTo(found) { Due(dates.monthOf(it.dueDate), it.dueDate, it.principalMinor + it.interestMinor, installment = charge.id to it) }
        // A charge of the fee is paid with its statement, so it is not late from the day it was charged.
        for (fee in fees) { val paidOn = cycle?.run { paymentOf(cutOf(fee.dueDate)) }; found += Due(dates.monthOf(paidOn ?: fee.dueDate), paidOn, fee.amountMinor, fee = true) }
        if (billedMinor > 0) found += Due(0, dates.date(0), billedMinor)
        if (laterMinor > 0) found += Due(1, dates.date(1), laterMinor)
        if (lateInterestMinor + otherInterestMinor > 0) found += Due(null, null, lateInterestMinor + otherInterestMinor)
        var credit = creditMinor
        // What is overdue is part of the first one.
        val from = min(0, found.mapNotNull { it.month }.minOrNull() ?: 0)
        val byMonth = found.groupBy { it.month ?: from }
        val asked = mutableListOf<Asked>()
        return Months(from, (from..(byMonth.keys.maxOrNull() ?: return Months(0, emptyList(), asked))).map { month ->
            val due = byMonth[month].orEmpty()
            val amount = due.sumOf { it.amountMinor }
            val covered = min(credit, amount)
            val left = amount - covered
            val fees = due.filter { it.fee }.sumOf { it.amountMinor }
            asked += Asked(month, credit, due.mapNotNull { it.installment }, due.filter { !it.fee && it.installment == null }.sumOf { it.amountMinor }, fees)
            credit -= covered
            CardPayment(dates.payBy(month, due.mapNotNull { it.date }), left, min(left, fees), min(left, due.filter { it.date != null && it.date < today }.sumOf { it.amountMinor }))
        }, asked)
    }

    /**
     * One payment a month, with nothing in some, starting [from] a month: 0 is that of the statement that is being paid. One
     * before it has what was charged when the card had other days. [asked] is what each of them has in it.
     */
    private class Months(val from: Int, val payments: List<CardPayment>, val asked: List<Asked>) {
        operator fun get(month: Int): CardPayment? = payments.getOrNull(month - from)
    }

    /** What is asked for in [month]; null when it is overdue. It is a charge of the [fee], an [installment] with the id of its charge, or what has none. */
    private class Due(val month: Int?, val date: LocalDate?, val amountMinor: Long, val fee: Boolean = false, val installment: Pair<String, Installment>? = null)

    /** Which payment something due on a day belongs to. */
    private interface Dates {
        /** When payment [month] is made; null when it depends on what is in it. */
        fun date(month: Int): LocalDate?
        /** Until when payment [month] is made, with what is [due] in it. */
        fun payBy(month: Int, due: List<LocalDate>): LocalDate?
        fun monthOf(due: LocalDate): Int?
        /** From when it belongs to the payment of month 1 or a later one. */
        val next: LocalDate
    }

    /** The payment days of the card, from that of its last closed statement (BR-ACC-034). */
    private class ByCycle(private val cycle: CardCycle, private val today: LocalDate) : Dates {
        private val cut = cycle.lastCut(today)
        private val first = YearMonth.from(date(0))
        override val next: LocalDate = first.plusMonths(1).atDay(1)
        override fun date(month: Int): LocalDate = cycle.dueDate(cut, month + 1)
        // Something charged before the days changed can be due on another day of its month (BR-ACC-034).
        override fun payBy(month: Int, due: List<LocalDate>): LocalDate = due.filter { it >= today }.minOrNull() ?: date(month)
        override fun monthOf(due: LocalDate): Int? = if (due < today) null else ChronoUnit.MONTHS.between(first, YearMonth.from(due)).toInt()
    }

    /** Without its days: months counted from [first], the first installment pending, or from today. All that is late is in the first one. */
    private class ByMonth(first: LocalDate?, today: LocalDate) : Dates {
        private val end = maxOf((first ?: today).plusMonths(1).minusDays(1), today)
        override val next: LocalDate = end.plusDays(1)
        override fun date(month: Int): LocalDate? = null
        override fun payBy(month: Int, due: List<LocalDate>): LocalDate? = due.minOrNull()
        override fun monthOf(due: LocalDate): Int {
            if (due <= end) return 0
            val month = ChronoUnit.MONTHS.between(end, due).toInt()
            return if (due <= end.plusMonths(month.toLong())) month else month + 1
        }
    }
}
