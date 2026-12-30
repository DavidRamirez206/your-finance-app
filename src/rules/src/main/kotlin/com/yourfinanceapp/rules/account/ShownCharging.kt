package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import kotlin.math.abs

/** What the amount that a bank asks for can show of how it charges (BR-ACC-048). */
enum class ChargingWay(private val said: (CardCharging) -> CardCharging) {
    /** Its installments are the same every month. */
    SAME({ it.copy(method = PlanMethod.FIXED_INSTALLMENT) }),
    /** They go down. */
    DOWN({ it.copy(method = PlanMethod.CONSTANT_PRINCIPAL) }),
    /** The first payment of a purchase has no interest. */
    FIRST_FREE({ it.copy(firstInterestFree = true) }),
    /** It has it. */
    FIRST_CHARGED({ it.copy(firstInterestFree = false) });

    internal fun of(charging: CardCharging): CardCharging = said(charging)

    /** Nothing else changes from [before] to [now]: two things at once can also be a purchase without interest. */
    internal fun isAll(before: PlanTerms, now: PlanTerms): Boolean =
        if (this == SAME || this == DOWN) before.firstInterestFree == now.firstInterestFree else before.method == now.method
}

/**
 * That the bank of a credit card charges in another [way], as the amount that it asks for shows (FR-ACC-044, BR-ACC-048):
 * [charging] is how the card says it, and [book] is what the card owes once what is pending is charged so.
 */
data class ShownCharging(val way: ChargingWay, val charging: CardCharging, val book: CardBook) {
    /** The minimum payment of the card then. */
    val askedMinor: Long get() = book.payments.first().amountMinor

    /** What [amountMinor] still differs in from it, which is interest of that payment (BR-ACC-046); null when it is nothing, or cannot be interest. */
    fun billed(amountMinor: Long): Billed? = CardBilling.readStatement(book, amountMinor)?.takeUnless { it == Billed() }

    companion object {
        /**
         * What [amountMinor] shows of the bank of a card that owes [book] and charges as [charging] says, with its [plans] by the
         * id of their charge; null when it shows nothing else than what the card says.
         */
        fun of(amountMinor: Long, book: CardBook, charging: CardCharging, plans: Map<String, PlanInCourse>): ShownCharging? {
            val calculated = book.asCalculated
            if (!CardBilling.asks(calculated)) return null
            val asked = calculated.payments.first().amountMinor
            return ChargingWay.entries.mapNotNull { way ->
                val now = way.of(charging)
                val charged = plans.mapValues { it.value.charged(now) }
                ShownCharging(way, now, calculated.inPlans(charged)).takeIf { plans.all { (id, plan) -> way.isAll(plan.terms, charged.getValue(id).terms) } }
            }.filter { CardBilling.asks(it.book) && it.askedMinor != asked && abs(amountMinor - it.askedMinor) * CLOSER <= abs(amountMinor - asked) }
                .minByOrNull { abs(amountMinor - it.askedMinor) }
        }

        /** How many times closer to what the bank would ask for in that way than to what was calculated. */
        private const val CLOSER = 20
    }
}
