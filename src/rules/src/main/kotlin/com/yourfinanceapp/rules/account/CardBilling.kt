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
 * What the bank charged instead of what was calculated (BR-ACC-046): how much more interest, below 0 when it was less, and
 * how much late interest; and, when it charged only the interest of a debt, which one: the id of its charge, or
 * [CardBilling.ALL].
 */
data class Billed(val moreInterestMinor: Long = 0, val interestOnly: String? = null, val lateInterestMinor: Long = 0) {
    internal val totalMinor: Long get() = moreInterestMinor + lateInterestMinor

    operator fun plus(other: Billed): Billed = copy(moreInterestMinor = moreInterestMinor + other.moreInterestMinor, lateInterestMinor = lateInterestMinor + other.lateInterestMinor)

    /** What is left of it without [other]; null when it is nothing. */
    operator fun minus(other: Billed): Billed? =
        copy(moreInterestMinor = moreInterestMinor - other.moreInterestMinor, lateInterestMinor = lateInterestMinor - other.lateInterestMinor).takeUnless { it == Billed() }
}

/**
 * What an amount that the bank asked for says of its interest, taken for the minimum payment or for [everything] that is owed
 * today. [now] is what of it is not what the card asked for before, and [proposed], when it is so close to that, or the late
 * interest is so expected, that it is what the bank charged unless the user says otherwise.
 */
data class BilledAs(val billed: Billed, val now: Billed, val everything: Boolean, val proposed: Boolean)

/** A credit card whose bank asks for another amount (BR-ACC-046). The difference is interest, and only of the payment that is being made. */
object CardBilling {
    const val RULE = "BR-ACC-046"

    /** As the debt of which only the interest was charged, every one with an installment in the payment. */
    const val ALL = "all"

    /** Whether a closed statement of [book] asks for anything: only then can its bank have asked for another amount than the minimum payment. */
    fun asks(book: CardBook): Boolean = book.asSaid.run { asked.firstOrNull { it.leftMinor > 0 }.let { it != null && it.month <= closedMonth } }

    /** The way of charging [amountMinor] that changes the interest the least; null when what it differs in cannot be interest. */
    fun read(book: CardBook, amountMinor: Long): BilledAs? = read(book, amountMinor, everything = true)

    /** The same of an amount that the last closed statement asks for (BR-ACC-047), which is never everything that is owed. */
    fun readStatement(book: CardBook, amountMinor: Long): Billed? = read(book, amountMinor, everything = false)?.billed

    private fun read(book: CardBook, amountMinor: Long, everything: Boolean): BilledAs? {
        val charged = Charged(book)
        val said = book.said ?: Billed()
        /** [amountMinor] is [moreMinor] above what was calculated of a way of charging, and the card asks for [nowMinor]. */
        fun reading(moreMinor: Long, nowMinor: Long, interestOnly: String? = null, everything: Boolean = false): BilledAs {
            // BR-ACC-047: what was said before the payment was overdue is still interest.
            val late = if (charged.lateMinor > 0) max(0, moreMinor - said.moreInterestMinor) else 0
            val billed = Billed(moreMinor - late, interestOnly, late)
            return BilledAs(
                billed, if (interestOnly == said.interestOnly) billed.copy(interestOnly = null) - said ?: Billed() else billed, everything,
                abs(amountMinor - nowMinor) * CLOSE <= nowMinor || amountMinor > nowMinor && charged.lateMinor > 0,
            )
        }
        val readings = buildList {
            if (asks(book)) charged.payment!!.let { payment ->
                val asked = payment.totalMinor - payment.inFavorMinor
                val now = book.payments.first().amountMinor
                add(reading(amountMinor - asked, now))
                val single = charged.single
                for ((id, principal) in single) add(reading(amountMinor - asked + principal, now, id))
                if (single.size > 1 && single.size == charged.debts) add(reading(amountMinor - asked + single.values.sum(), now, ALL))
            }
            if (everything) add(reading(amountMinor - CardPayments.everythingMinor(charged.book), CardPayments.everythingMinor(book), everything = true))
        }
        return readings.filter { charged.canBe(it.billed) }.minByOrNull { abs(it.now.totalMinor) }
    }

    /** [book] as the bank [billed] it. What was calculated of each charge that changes is kept, because it returns if the payment is deleted. */
    fun apply(book: CardBook, billed: Billed): RuleResult<CardBook> {
        val charged = Charged(book)
        if (!charged.canBe(billed)) return RuleResult.rejected(RULE, "not_interest")
        val only = charged.only(billed.interestOnly) ?: return RuleResult.rejected(RULE, "interest_only")
        return RuleResult.ok(charged.billed(billed, only))
    }

    /** BR-ACC-047: what still counts of what the user [said] of the last closed statement of [book]: nothing of an installment that is no longer there. Null when nothing does. */
    internal fun left(book: CardBook, said: Billed): Billed? {
        val charged = Charged(book)
        return Billed(max(said.moreInterestMinor, -charged.interestMinor), said.interestOnly.takeIf { charged.only(it) != null }, said.lateInterestMinor).takeUnless { it == Billed() }
    }

    /** [book] with what was [left], which was checked when the user said it. */
    internal fun withLeft(book: CardBook, left: Billed): CardBook = Charged(book).run { billed(left, only(left.interestOnly).orEmpty()) }

    /** [rows] of [charge] when only the interest of the first one was charged: all its principal is still owed, in the installments it had, each one a month later. */
    private fun monthLater(charge: CardCharge, rows: List<Installment>, book: CardBook): List<Installment> {
        val dates = rows.map { it.dueDate }.let { CardPlans.dates(it, it.size + 1, it, charge.paid.map { row -> row.dueDate }, book.cycle, book.nextPaymentFrom) }
        val had = listOf(rows.first().copy(interestMinor = charge.pending.first().interestMinor)) + rows.drop(1)
        return listOf(rows.first().copy(principalMinor = 0)) + had.mapIndexed { i, it -> it.copy(number = it.number + 1, dueDate = dates[i + 1]) }
    }

    /** What was calculated of the card [of] now, before the bank charged anything else, and what of it the closed statements asked for. */
    private class Charged(private val of: CardBook) {
        val book = of.asCalculated
        /** Null when no closed statement asks for anything. With what the user said of it, it can still do when what was calculated is already covered. */
        val payment: Asked? = book.asked.firstOrNull { it.leftMinor > 0 || of.said != null && (it.installments.isNotEmpty() || it.month == book.closedMonth) }?.takeIf { it.month <= book.closedMonth }
        val lateMinor: Long by lazy(LazyThreadSafetyMode.NONE) { if (asks(of)) of.payments.first().lateMinor else 0 }
        private val rows: List<Pair<String, Installment>> = payment?.installments.orEmpty()
        val interestMinor: Long = rows.sumOf { it.second.interestMinor }
        val debts: Int = rows.map { it.first }.toSet().size

        /** The debts of which it can have charged only the interest, with the principal that it did not charge then: those with one installment in the payment. */
        val single: Map<String, Long> = rows.groupBy({ it.first }, { it.second }).filterValues { it.size == 1 && it.single().principalMinor > 0 && it.single().interestMinor > 0 }.mapValues { it.value.single().principalMinor }

        /** With it, at most the interest of two months of everything that is owed at the highest rate, or all that is overdue; at least, none. */
        fun canBe(billed: Billed): Boolean {
            val rate = (book.charges.mapNotNull { it.terms?.monthlyRate } + book.monthlyRate).max()
            val owed = book.charges.sumOf { it.owedMinor } + book.withoutInstallmentsMinor
            val most = Money.toMinor(Money.fromMinor(owed).multiply(rate).multiply(TWO_MONTHS)) - interestMinor
            val late = billed.lateInterestMinor == 0L || billed.lateInterestMinor > 0 && lateMinor > 0
            return late && billed.moreInterestMinor >= -interestMinor && billed.totalMinor <= max(most, lateMinor)
        }

        /** The debts of which only the interest was charged when it is that of [id]; null when it cannot be. */
        fun only(id: String?): Set<String>? = when (id) {
            null -> emptySet()
            ALL -> single.keys.takeIf { it.isNotEmpty() && it.size == debts }
            else -> setOf(id).takeIf { single.containsKey(id) }
        }

        /** [book] as the bank [billed] it, with only the interest of the debts in [only]. */
        fun billed(billed: Billed, only: Set<String>): CardBook {
            val now = withInterest(billed.moreInterestMinor).groupBy({ it.first }, { it.second })
            val charges = book.charges.map { charge ->
                val changed = now[charge.id].orEmpty().associateBy { it.dueDate }
                val pending = charge.pending.map { changed[it.dueDate] ?: it }.let { if (charge.id in only) monthLater(charge, it, book) else it }
                if (pending == charge.pending) charge else charge.copy(pending = pending, calculated = charge.pending)
            }
            return book.copy(charges = charges, lateInterestMinor = billed.lateInterestMinor, otherInterestMinor = if (rows.isEmpty()) billed.moreInterestMinor else 0)
        }

        /** Its installments with [moreMinor] of interest, shared in proportion to what each one had or, when none had any, to their principal. */
        private fun withInterest(moreMinor: Long): List<Pair<String, Installment>> {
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
