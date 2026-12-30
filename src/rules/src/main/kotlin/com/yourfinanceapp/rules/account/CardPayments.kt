package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * What the user pays of a credit card (FR-ACC-042). What is beyond what it asks for is paid ahead, as [mode] says, and
 * [first] is the debt that goes down before the others: the id of its charge, [CardPayments.REST], or null for the order of
 * BR-ACC-044. [billed] is what the bank charged, when it is not what was calculated (BR-ACC-046).
 */
data class CardPay(val amountMinor: Long, val mode: PrepayMode = PrepayMode.FEWER, val first: String? = null, val billed: Billed? = null)

/**
 * What a payment does to a purchase or cash advance: the installments it [pays] and those [left]. When these are not the ones
 * that it had, because part of it was paid ahead or the bank charged only its interest, [replaced] is what was pending of it
 * besides those that were asked for; and [calculated], what was calculated of the ones it pays for which the bank charged
 * another amount (BR-ACC-046). Both return if the payment is deleted.
 */
data class PaidCharge(val id: String, val pays: List<Installment>, val left: List<Installment>, val replaced: List<Installment>? = null, val calculated: List<Installment> = emptyList()) {
    val interestMinor: Long get() = pays.sumOf { it.interestMinor }

    /** What the bank charged of interest in the installments it pays, besides what was calculated (BR-ACC-046). */
    internal val moreInterestMinor: Long get() = calculated.map { it.dueDate }.toSet().let { dates -> pays.filter { it.dueDate in dates }.sumOf { it.interestMinor } - calculated.sumOf { it.interestMinor } }

    /** What it lowers of the debt: what it pays of what was asked for, and what was paid ahead. */
    val principalMinor: Long get() {
        val before = replaced ?: return pays.sumOf { it.principalMinor }
        val dates = before.map { it.dueDate }.toSet()
        val had = calculated.associateBy { it.dueDate }
        return before.sumOf { it.principalMinor } - left.sumOf { it.principalMinor } + pays.filter { it.dueDate !in dates }.sumOf { (had[it.dueDate] ?: it).principalMinor }
    }
}

/**
 * A payment of a credit card (BR-ACC-044) and how it is recorded (BR-ACC-045): from the account that pays, a transfer to the
 * card of [transferMinor] and expenses of [interestMinor] and [lateInterestMinor]; on the card, an expense of
 * [cardInterestMinor], the interest that what it had in favor pays. Any of them may be 0. [charges] are those it changes and
 * [after], what the card owes then.
 */
data class CardPaid(
    val charges: List<PaidCharge>,
    val transferMinor: Long,
    val interestMinor: Long,
    val cardInterestMinor: Long,
    /** What of it lowers the debt before its dates, and the interest that this saves. */
    val aheadMinor: Long,
    val savedInterestMinor: Long,
    val after: CardBook,
    /** The debts that what is paid ahead can lower, in the order in which it does: the ids of their charges and [CardPayments.REST]. */
    val order: List<String>,
    /** What is still asked for of a payment that it does not cover whole. */
    val missingMinor: Long,
    /** What it adds to [CardPeriod.enteredMinor], and what was missing of the last installments that it paid ([CardPeriod.unpaid]). Its main movement keeps both. */
    val asideMinor: Long,
    val unpaid: Unpaid? = null,
    val lateInterestMinor: Long = 0,
    /** What it paid of what the user had said of the statement (BR-ACC-047), which its main movement keeps too. */
    val said: Billed = Billed(),
) {
    /** BR-ACC-045: of [outMinor], what leaves an account for all the interest, the part that is late interest: in proportion, and none when there is not 0.01 for each. */
    fun lateOf(outMinor: Long): Long = when {
        lateInterestMinor == 0L -> 0
        interestMinor == 0L -> outMinor
        outMinor < 2 -> 0
        else -> Money.toMinor(Money.fromMinor(outMinor).multiply(lateInterestMinor.toBigDecimal()).divide((interestMinor + lateInterestMinor).toBigDecimal(), MathContext.DECIMAL128)).coerceIn(1, outMinor - 1)
    }
}

/** The ids of what a payment records, derived from its own: the device and the server have the same ones, and each says what it is. */
object CardPaymentIds {
    fun transfer(paymentId: String): String = derive("transfer", paymentId)
    fun interest(paymentId: String): String = derive("interest", paymentId)
    fun cardInterest(paymentId: String): String = derive("card-interest", paymentId)
    fun lateInterest(paymentId: String): String = derive("late-interest", paymentId)

    /** All that it can have recorded. */
    fun of(paymentId: String): List<String> = listOf(transfer(paymentId), interest(paymentId), lateInterest(paymentId), cardInterest(paymentId))

    private fun derive(part: String, paymentId: String) = UUID.nameUUIDFromBytes("card-payment:$part:$paymentId".toByteArray(Charsets.UTF_8)).toString()
}

/**
 * BR-ACC-044: the order in which what a card owes goes down before its dates: the highest rate first and, among equal ones,
 * what ends [last]. What has no installments, whose [id] is null, goes before what is free of interest.
 */
internal class Lowering(private val id: String?, private val rate: BigDecimal, private val last: LocalDate?) : Comparable<Lowering> {
    override fun compareTo(other: Lowering): Int = ORDER.compare(this, other)

    companion object {
        private val ORDER = compareBy<Lowering> { if (it.id == null) 1 else if (it.rate.signum() > 0) 0 else 2 }.thenByDescending { it.rate }.thenByDescending { it.last }.thenBy { it.id }

        fun of(charge: CardCharge?): Lowering = Lowering(charge?.id, charge?.terms?.monthlyRate ?: BigDecimal.ZERO, charge?.pending?.last()?.dueDate)
    }
}

/** Paying a credit card whole (FR-ACC-042). */
object CardPayments {
    const val RULE = "BR-ACC-044"
    const val RECORDING = "BR-ACC-045"

    /** As the debt that goes down first, what is owed without installments. */
    const val REST = "rest"

    /** BR-ACC-044: all that is owed today: what was charged with its interest, and the rest without the interest to come. */
    fun everythingMinor(book: CardBook): Long {
        val owes = book.asSaid
        return owes.copy(lateInterestMinor = 0, otherInterestMinor = 0).let { Covered(it, it.closedMonth) }.let { max(0, it.askedMinor + it.restMinor) } + owes.lateInterestMinor + owes.otherInterestMinor
    }

    /** What [said] does to [book]; what the closed statements charged goes first, in the order of its dates. */
    fun pay(book: CardBook, said: CardPay): RuleResult<CardPaid> {
        Money.checkAmount(said.amountMinor).let { if (it is RuleResult.Rejected) return it }
        val billed = if (said.billed == null) book.asSaid else CardBilling.apply(book, said.billed).let { if (it is RuleResult.Rejected) return it else (it as RuleResult.Ok).value }
        // Interest that is of no installment goes before anything else.
        val late = min(billed.lateInterestMinor, said.amountMinor)
        val other = min(billed.otherInterestMinor, said.amountMinor - late)
        val paid = pay(billed.copy(lateInterestMinor = 0, otherInterestMinor = 0, said = null), said, said.amountMinor - late - other).let { if (it is RuleResult.Rejected) return it else (it as RuleResult.Ok).value }
        val outcome = paid.copy(interestMinor = paid.interestMinor + other, lateInterestMinor = late)
        val statement = book.said ?: return RuleResult.ok(outcome)
        // BR-ACC-047: what the bank charged takes the place of what was said before; otherwise, what is not paid of it is still asked for.
        val used = if (said.billed != null) statement.copy(interestOnly = null) else Billed(paid.charges.sumOf { it.moreInterestMinor } + other, lateInterestMinor = late)
        val waits = if (said.billed != null) 0 else billed.lateInterestMinor - late + billed.otherInterestMinor - other
        return RuleResult.ok(outcome.copy(said = used, missingMinor = paid.missingMinor + waits, after = paid.after.copy(said = statement - used)))
    }

    /** [amountMinor] of what is [said], which goes to what [book] owes. */
    private fun pay(book: CardBook, said: CardPay, amountMinor: Long): RuleResult<CardPaid> {
        val asked = book.asked
        // Nothing else can be left when what was paid is interest of the statement.
        val first = asked.firstOrNull { it.leftMinor > 0 } ?: Asked(book.closedMonth + 1, 0).takeIf { amountMinor < said.amountMinor } ?: return RuleResult.rejected(RULE, "nothing")
        if (said.first != null && said.first != REST && book.charges.none { it.id == said.first }) return RuleResult.rejected(RULE, "debt")
        val closed = book.closedMonth
        var left = amountMinor
        var through = closed
        var inPart: Asked? = null
        if (first.month <= closed) {
            through = first.month - 1
            for (payment in asked.filter { it.month in first.month..closed }) {
                if (left < payment.leftMinor) { inPart = payment.takeIf { left > 0 || it === first }; break }
                left -= payment.leftMinor
                through = payment.month
            }
        } else if (left == first.leftMinor) {
            // Nothing was charged yet: this is the next payment, in advance.
            through = first.month
            left = 0
        }

        val reached = inPart?.takeIf { left > 0 }?.reachedBy(left)
        val covered = Covered(book, through, reached?.installments.orEmpty())
        val missing = if (inPart == null) 0 else inPart.leftMinor - left
        if (inPart != null) left = 0
        val aheadOf = left
        val order = if (left > 0) covered.order(said.first) else emptyList()
        if (left > 0) {
            // To pay everything, what is in favor is used too.
            if (left >= covered.restMinor) left += covered.inFavorMinor
            for (debt in order) {
                if (left == 0L) break
                if (debt == null) { val part = min(left, covered.withoutMinor); covered.withoutMinor -= part; left -= part; continue }
                val part = min(left, debt.owedMinor)
                val terms = debt.charge.terms ?: return RuleResult.rejected(RULE, "terms")
                left -= part
                debt.lower(if (part == debt.owedMinor) debt.waiting else Prepayment.apply(debt.left, part, said.mode, terms).installments)
            }
            // Only interest that was waiting can be left.
            for (debt in covered.debts) if (debt.left.isNotEmpty() && debt.owedMinor == 0L && debt.left.sumOf { it.interestMinor } <= left) { left -= debt.left.sumOf { it.interestMinor }; debt.payRest() }
        }
        val interest = covered.debts.sumOf { debt -> debt.pays.sumOf { it.interestMinor } }
        val fromAccount = min(interest, amountMinor)
        // Always in the same order, whichever way the debts were read, so that the device and the server keep the same.
        val charges = covered.debts.filter { it.pays.isNotEmpty() || it.replaced != null }.sortedBy { it.charge.id }.map { PaidCharge(it.charge.id, it.pays, it.left, it.replaced, it.calculatedOfPaid) }
        val unpaid = reached?.unpaid
        val aside = amountMinor - interest - charges.sumOf { it.principalMinor } + (unpaid?.amountMinor ?: 0)
        val after = book.copy(
            balanceMinor = book.balanceMinor + amountMinor - interest, charges = covered.debts.filter { it.left.isNotEmpty() }.map { it.after },
            afterCut = book.afterCut.run { copy(enteredMinor = enteredMinor + aside, unpaid = this.unpaid + listOfNotNull(unpaid)) },
        )
        return RuleResult.ok(
            CardPaid(
                charges, amountMinor - fromAccount, fromAccount, interest - fromAccount, max(0, aheadOf - left), covered.debts.sumOf { it.savedMinor },
                after, order.map { it?.charge?.id ?: REST }, missing, aside, unpaid,
            ),
        )
    }

    /** [book] with the payments up to that of month [through] covered, first by what it had in favor, and the installments [reached] of the one after it. */
    private class Covered(book: CardBook, through: Int, reached: List<Pair<String, Installment>> = emptyList()) {
        private val asked = book.asked.filter { it.month <= through }
        private val later = book.asked.filter { it.month > through }
        private val totalMinor = asked.sumOf { it.totalMinor }
        val debts = book.charges.map { charge -> Debt(charge, (asked.flatMap { it.installments } + reached).filter { it.first == charge.id }.map { it.second }) }

        val askedMinor = max(0, totalMinor - book.creditMinor)
        private val overMinor = max(0, book.creditMinor - totalMinor)
        private val uncoveredMinor = later.sumOf { it.withoutMinor }

        /** What is still owed without installments, and what is in favor of the user when there is none. */
        var withoutMinor = max(0, uncoveredMinor - overMinor)
        val inFavorMinor = max(0, overMinor - uncoveredMinor)

        /** Everything else that is owed today: without the interest to come, but for what was waiting. */
        val restMinor = withoutMinor + debts.sumOf { debt -> debt.owedMinor + debt.waiting.sumOf { it.interestMinor } } - inFavorMinor

        /** BR-ACC-044: the debt to lower first, and then those after it; null is what has no installments. */
        fun order(first: String?): List<Debt?> = (debts.filter { it.owedMinor > 0 } + if (withoutMinor > 0) listOf(null) else emptyList()).sortedWith(
            compareBy<Debt?> { (it?.charge?.id ?: REST) != first }.thenBy { Lowering(it?.charge?.id, it?.rate ?: BigDecimal.ZERO, it?.left?.last()?.dueDate) },
        )
    }

    /** A [charge] while it is being paid: what is asked for of it goes first. */
    private class Debt(val charge: CardCharge, asked: List<Installment>) {
        private val dates = asked.map { it.dueDate }.toSet()
        /** BR-ACC-046: what was calculated of it, when what the bank charged instead is paid now; until then, it is what is owed. */
        private val calculated = charge.calculated?.takeIf { asked.isNotEmpty() }
        /** What was left when part of it was paid ahead. */
        private var lowered: List<Installment>? = null
        var pays: List<Installment> = asked
            private set
        /** Those that it does not pay are as they were calculated, unless all of them moved because the one it pays had only interest. */
        var left: List<Installment> = (charge.calculated?.takeIf { asked.isEmpty() || it.size == charge.pending.size } ?: charge.pending).filter { it.dueDate !in dates }
            private set

        /** What was pending besides those that were asked for, when it is no longer what is left; and what was calculated of those it pays, when it is not that. */
        val replaced: List<Installment>? get() = calculated?.filter { it.dueDate !in dates }?.takeIf { it != left } ?: lowered
        val calculatedOfPaid: List<Installment> get() = calculated?.filter { it.dueDate in dates && it !in pays }.orEmpty()

        val rate: BigDecimal get() = charge.terms?.monthlyRate ?: BigDecimal.ZERO
        val owedMinor: Long get() = left.sumOf { it.principalMinor }

        /** BR-ACC-013: what is still owed once all the principal is paid, unless the first installment, without interest, is paid with it. */
        val waiting: List<Installment> get() {
            val terms = charge.terms ?: return emptyList()
            return if (left.isEmpty() || (charge.calculated ?: charge.pending).first().interestMinor == 0L) emptyList() else Prepayment.keepOwedInterest(left, emptyList(), terms)
        }

        val savedMinor: Long get() = lowered?.let { before ->
            val dates = before.map { it.dueDate }.toSet()
            before.sumOf { it.interestMinor } - left.sumOf { it.interestMinor } - pays.filter { it.dueDate in dates }.sumOf { it.interestMinor }
        } ?: 0

        val after: CardCharge get() = charge.copy(
            pending = left, paid = (charge.paid + pays).sortedBy { it.dueDate }, lowered = charge.lowered + listOfNotNull(replaced?.let { LoweredPlan(it, ahead = true) }), calculated = null,
        )

        fun lower(now: List<Installment>) { lowered = left; left = now }
        fun payRest() { pays = pays + left; left = emptyList() }
    }
}
