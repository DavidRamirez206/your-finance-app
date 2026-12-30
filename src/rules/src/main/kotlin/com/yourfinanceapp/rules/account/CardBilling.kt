package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max

/**
 * What the bank charged instead of what was calculated (BR-ACC-046): how much more interest, below 0 when it was less, and,
 * when it charged only the interest of a debt, which one: the id of its charge, or [CardBilling.ALL].
 */
data class Billed(val moreInterestMinor: Long, val interestOnly: String? = null)

/**
 * What an amount that the bank asked for says of its interest, taken for the minimum payment or for [everything] that is owed
 * today; [proposed], when it is so close to it, or the late interest is so expected, that it is that unless the user says otherwise.
 */
data class BilledAs(val billed: Billed, val everything: Boolean, val proposed: Boolean)

/** A credit card whose bank asks for another amount (BR-ACC-046). The difference is interest, and only of the payment that is being made. */
object CardBilling {
    const val RULE = "BR-ACC-046"

    /** As the debt of which only the interest was charged, every one with an installment in the payment. */
    const val ALL = "all"

    /** Whether a closed statement of [book] asks for anything: only then can its bank have asked for another amount than the minimum payment. */
    fun asks(book: CardBook): Boolean = Charged(book).payment != null

    /** The way of charging [amountMinor] that changes the interest the least; null when what it differs in cannot be interest. */
    fun read(book: CardBook, amountMinor: Long): BilledAs? {
        val charged = Charged(book)
        fun reading(more: Long, calculatedMinor: Long, interestOnly: String? = null, everything: Boolean = false): BilledAs {
            val difference = amountMinor - calculatedMinor
            return BilledAs(Billed(more, interestOnly), everything, abs(difference) * CLOSE <= calculatedMinor || difference > 0 && charged.lateMinor > 0)
        }
        val readings = buildList {
            charged.payment?.leftMinor?.let { asked ->
                add(reading(amountMinor - asked, asked))
                val single = charged.single
                for ((id, principal) in single) add(reading(amountMinor - asked + principal, asked, id))
                if (single.size > 1 && single.size == charged.debts) add(reading(amountMinor - asked + single.values.sum(), asked, ALL))
            }
            CardPayments.everythingMinor(charged.book).let { add(reading(amountMinor - it, it, everything = true)) }
        }
        return readings.filter { charged.canBe(it.billed.moreInterestMinor) }.minByOrNull { abs(it.billed.moreInterestMinor) }
    }

    /** [book] as the bank [billed] it. What was calculated of each charge that changes is kept, because it returns if the payment is deleted. */
    fun apply(book: CardBook, billed: Billed): RuleResult<CardBook> {
        val charged = Charged(book)
        val more = billed.moreInterestMinor
        if (!charged.canBe(more)) return RuleResult.rejected(RULE, "not_interest")
        val single = charged.single.keys
        val only = when (billed.interestOnly) {
            null -> emptySet()
            ALL -> single.takeIf { it.isNotEmpty() && it.size == charged.debts }
            else -> setOf(billed.interestOnly).takeIf { single.containsAll(it) }
        } ?: return RuleResult.rejected(RULE, "interest_only")
        val late = more > 0 && charged.lateMinor > 0
        val rows = if (late) charged.rows else charged.withInterest(more)
        val now = rows.groupBy({ it.first }, { it.second })
        val charges = charged.book.charges.map { charge ->
            val changed = now[charge.id].orEmpty().associateBy { it.dueDate }
            val pending = charge.pending.map { changed[it.dueDate] ?: it }.let { if (charge.id in only) monthLater(charge, it, book) else it }
            if (pending == charge.pending) charge else charge.copy(pending = pending, calculated = charge.pending)
        }
        return RuleResult.ok(charged.book.copy(charges = charges, lateInterestMinor = if (late) more else 0, otherInterestMinor = if (late || rows.isNotEmpty()) 0 else more))
    }

    /** [rows] of [charge] when only the interest of the first one was charged: all its principal is still owed, in the installments it had, each one a month later. */
    private fun monthLater(charge: CardCharge, rows: List<Installment>, book: CardBook): List<Installment> {
        val dates = rows.map { it.dueDate }.let { CardPlans.dates(it, it.size + 1, it, charge.paid.map { row -> row.dueDate }, book.cycle, book.nextPaymentFrom) }
        val had = listOf(rows.first().copy(interestMinor = charge.pending.first().interestMinor)) + rows.drop(1)
        return listOf(rows.first().copy(principalMinor = 0)) + had.mapIndexed { i, it -> it.copy(number = it.number + 1, dueDate = dates[i + 1]) }
    }

    /** What was calculated of a [book], before the bank charged anything else, and what of it the closed statements asked for. */
    private class Charged(book: CardBook) {
        val book = book.asCalculated
        /** Null when no closed statement asks for anything. */
        val payment: Asked? = this.book.asked.firstOrNull { it.leftMinor > 0 }?.takeIf { it.month <= this.book.closedMonth }
        val lateMinor: Long = if (payment == null) 0 else this.book.payments.first().lateMinor
        val rows: List<Pair<String, Installment>> = payment?.installments.orEmpty()
        private val interestMinor = rows.sumOf { it.second.interestMinor }
        val debts: Int = rows.map { it.first }.toSet().size

        /** The debts of which it can have charged only the interest, with the principal that it did not charge then: those with one installment in the payment. */
        val single: Map<String, Long> = rows.groupBy({ it.first }, { it.second }).filterValues { it.size == 1 && it.single().principalMinor > 0 && it.single().interestMinor > 0 }.mapValues { it.value.single().principalMinor }

        /** With it, at most the interest of two months of everything that is owed at the highest rate, or all that is overdue; at least, none. */
        fun canBe(moreMinor: Long): Boolean {
            val rate = (book.charges.mapNotNull { it.terms?.monthlyRate } + book.monthlyRate).max()
            val owed = book.charges.sumOf { it.owedMinor } + book.withoutInstallmentsMinor
            val most = Money.toMinor(Money.fromMinor(owed).multiply(rate).multiply(TWO_MONTHS)) - interestMinor
            return moreMinor in -interestMinor..max(most, lateMinor)
        }

        /** Its installments with [moreMinor] of interest, shared in proportion to what each one had or, when none had any, to their principal. */
        fun withInterest(moreMinor: Long): List<Pair<String, Installment>> {
            val inOrder = rows.sortedWith(compareBy({ it.second.dueDate }, { it.first }))
            val weights = inOrder.map { if (interestMinor > 0) it.second.interestMinor else it.second.principalMinor }
            val total = weights.sum()
            var weight = 0L
            var shared = 0L
            return inOrder.zip(weights) { (id, row), own ->
                weight += own
                val until = Money.toMinor(Money.fromMinor(moreMinor).multiply(weight.toBigDecimal()).divide(total.toBigDecimal(), MathContext.DECIMAL128))
                id to row.copy(interestMinor = row.interestMinor + until - shared).also { shared = until }
            }
        }
    }

    private val TWO_MONTHS = BigDecimal(2)
    /** 0.5 %: one part in this many. */
    private const val CLOSE = 200
}
