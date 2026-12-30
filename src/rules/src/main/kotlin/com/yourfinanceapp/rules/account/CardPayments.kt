package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * What the user pays of a credit card (FR-ACC-042). What is beyond what it asks for is paid ahead, as [mode] says, and
 * [first] is the debt that goes down before the others: the id of its charge, [CardPayments.REST], or null for the order of
 * BR-ACC-044.
 */
data class CardPay(val amountMinor: Long, val mode: PrepayMode = PrepayMode.FEWER, val first: String? = null)

/**
 * What a payment does to a purchase or cash advance: the installments it [pays] and those [left]. When part of it was paid
 * ahead, [replaced] is what was pending of it besides those that were asked for, which returns if the payment is deleted.
 */
data class PaidCharge(val id: String, val pays: List<Installment>, val left: List<Installment>, val replaced: List<Installment>? = null) {
    val interestMinor: Long get() = pays.sumOf { it.interestMinor }

    /** What it lowers of the debt: what it pays of what was asked for, and what was paid ahead. */
    val principalMinor: Long get() {
        val before = replaced ?: return pays.sumOf { it.principalMinor }
        val dates = before.map { it.dueDate }.toSet()
        return before.sumOf { it.principalMinor } - left.sumOf { it.principalMinor } + pays.filter { it.dueDate !in dates }.sumOf { it.principalMinor }
    }
}

/**
 * A payment of a credit card (BR-ACC-044) and how it is recorded (BR-ACC-045): from the account that pays, a transfer to the
 * card of [transferMinor] and an expense of [interestMinor]; on the card, an expense of [cardInterestMinor], the interest that
 * what it had in favor pays. Any of them may be 0. [charges] are those it changes and [after], what the card owes then.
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
    /** What it adds to [CardBook.paidSinceCutMinor], which its main movement keeps. */
    val asideMinor: Long,
)

/** The ids of what a payment records, derived from its own: the device and the server have the same ones, and each says what it is. */
object CardPaymentIds {
    fun transfer(paymentId: String): String = derive("transfer", paymentId)
    fun interest(paymentId: String): String = derive("interest", paymentId)
    fun cardInterest(paymentId: String): String = derive("card-interest", paymentId)

    /** All that it can have recorded. */
    fun of(paymentId: String): List<String> = listOf(transfer(paymentId), interest(paymentId), cardInterest(paymentId))

    private fun derive(part: String, paymentId: String) = UUID.nameUUIDFromBytes("card-payment:$part:$paymentId".toByteArray(Charsets.UTF_8)).toString()
}

/** Paying a credit card whole (FR-ACC-042). */
object CardPayments {
    const val RULE = "BR-ACC-044"
    const val RECORDING = "BR-ACC-045"

    /** As the debt that goes down first, what is owed without installments. */
    const val REST = "rest"

    /** BR-ACC-044: all that is owed today: what was charged with its interest, and the rest without the interest to come. */
    fun everythingMinor(book: CardBook): Long = Covered(book, closed(book)).let { max(0, it.askedMinor + it.restMinor) }

    /** What [said] does to [book]; what the closed statements charged goes first, in the order of its dates. */
    fun pay(book: CardBook, said: CardPay): RuleResult<CardPaid> {
        Money.checkAmount(said.amountMinor).let { if (it is RuleResult.Rejected) return it }
        val asked = book.asked
        val first = asked.firstOrNull { it.leftMinor > 0 } ?: return RuleResult.rejected(RULE, "nothing")
        if (said.first != null && said.first != REST && book.charges.none { it.id == said.first }) return RuleResult.rejected(RULE, "debt")
        val closed = closed(book)
        var left = said.amountMinor
        var through = closed
        var inPart: Asked? = null
        if (first.month <= closed) {
            through = first.month - 1
            for (payment in asked.filter { it.month in first.month..closed }) {
                if (left < payment.leftMinor) { inPart = payment.takeIf { left > 0 }; break }
                left -= payment.leftMinor
                through = payment.month
            }
        } else if (left == first.leftMinor) {
            // Nothing was charged yet: this is the next payment, in advance.
            through = first.month
            left = 0
        }

        val covered = Covered(book, through, inPart?.reachedBy(left).orEmpty())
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
        val fromAccount = min(interest, said.amountMinor)
        val charges = covered.debts.filter { it.pays.isNotEmpty() || it.replaced != null }.map { PaidCharge(it.charge.id, it.pays, it.left, it.replaced) }
        val aside = said.amountMinor - interest - charges.sumOf { it.principalMinor }
        val after = book.copy(
            balanceMinor = book.balanceMinor + said.amountMinor - interest, charges = covered.debts.filter { it.left.isNotEmpty() }.map { it.after },
            paidSinceCutMinor = book.paidSinceCutMinor + aside,
        )
        return RuleResult.ok(
            CardPaid(
                charges, said.amountMinor - fromAccount, fromAccount, interest - fromAccount, max(0, aheadOf - left), covered.debts.sumOf { it.savedMinor },
                after, order.map { it?.charge?.id ?: REST }, missing, aside,
            ),
        )
    }

    /** The last payment that a closed statement charged; without the days of the card nobody knows, so it is the first one. */
    private fun closed(book: CardBook): Int = if (book.cycle == null) book.asked.firstOrNull { it.leftMinor > 0 }?.month ?: 0 else 0

    /** [book] with the payments up to that of month [through] covered, first by what it had in favor, and the installments [reached] of the one after it. */
    private class Covered(book: CardBook, through: Int, reached: List<Pair<String, Installment>> = emptyList()) {
        private val asked = book.asked.filter { it.month <= through }
        private val totalMinor = asked.sumOf { it.totalMinor }
        val debts = book.charges.map { charge -> Debt(charge, (asked.flatMap { it.installments } + reached).filter { it.first == charge.id }.map { it.second }) }

        val askedMinor = max(0, totalMinor - book.creditMinor)
        private val overMinor = max(0, book.creditMinor - totalMinor)
        private val uncoveredMinor = book.withoutMinor - asked.sumOf { it.withoutMinor }

        /** What is still owed without installments, and what is in favor of the user when there is none. */
        var withoutMinor = max(0, uncoveredMinor - overMinor)
        val inFavorMinor = max(0, overMinor - uncoveredMinor)

        /** Everything else that is owed today: without the interest to come, but for what was waiting. */
        val restMinor = withoutMinor + debts.sumOf { debt -> debt.owedMinor + debt.waiting.sumOf { it.interestMinor } } - inFavorMinor

        /** BR-ACC-044: the debt to lower first, and then those after it; null is what has no installments. */
        fun order(first: String?): List<Debt?> = (debts.filter { it.owedMinor > 0 } + if (withoutMinor > 0) listOf(null) else emptyList()).sortedWith(
            compareBy<Debt?>({ (it?.charge?.id ?: REST) != first }, { if (it == null) 1 else if (it.rate.signum() > 0) 0 else 2 })
                .thenByDescending { it?.rate ?: BigDecimal.ZERO }.thenByDescending { it?.left?.last()?.dueDate }.thenBy { it?.charge?.id },
        )
    }

    /** A [charge] while it is being paid: what is asked for of it goes first. */
    private class Debt(val charge: CardCharge, asked: List<Installment>) {
        var pays: List<Installment> = asked
            private set
        var left: List<Installment> = asked.map { it.dueDate }.toSet().let { dates -> charge.pending.filter { it.dueDate !in dates } }
            private set
        var replaced: List<Installment>? = null
            private set

        val rate: BigDecimal get() = charge.terms?.monthlyRate ?: BigDecimal.ZERO
        val owedMinor: Long get() = left.sumOf { it.principalMinor }

        /** BR-ACC-013: what is still owed once all the principal is paid, unless the first installment, without interest, is paid with it. */
        val waiting: List<Installment> get() {
            val terms = charge.terms ?: return emptyList()
            return if (left.isEmpty() || charge.pending.first().interestMinor == 0L) emptyList() else Prepayment.keepOwedInterest(left, emptyList(), terms)
        }

        val savedMinor: Long get() = replaced?.let { before ->
            val dates = before.map { it.dueDate }.toSet()
            before.sumOf { it.interestMinor } - left.sumOf { it.interestMinor } - pays.filter { it.dueDate in dates }.sumOf { it.interestMinor }
        } ?: 0

        val after: CardCharge get() = charge.copy(
            pending = left, paid = (charge.paid + pays).sortedBy { it.dueDate }, lowered = charge.lowered + listOfNotNull(replaced?.let { LoweredPlan(it, ahead = true) }),
        )

        fun lower(now: List<Installment>) { replaced = left; left = now }
        fun payRest() { pays = pays + left; left = emptyList() }
    }
}
