package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.ledger.Refunds
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

/** What was missing of the installments due [on] a day when a payment of the whole card paid them (BR-ACC-044): it is owed without installments, with that date. */
data class Unpaid(val on: LocalDate, val amountMinor: Long)

/**
 * What happened to a credit card between two of its cuts, besides its installments (BR-ACC-038): what was charged without
 * them, less what came back of it before the second cut; what entered it, but for the principal of the installments that it
 * paid or lowered, and below 0 when these used what the card had in favor; what was put in installments without being one
 * purchase (BR-ACC-041); and what was missing of the installments that its payments paid (BR-ACC-044).
 */
data class CardPeriod(val chargedMinor: Long = 0, val enteredMinor: Long = 0, val deferredMinor: Long = 0, val unpaid: List<Unpaid> = emptyList()) {
    /** What it added to what the card owes without installments. */
    internal val owedMinor: Long get() = chargedMinor - enteredMinor - deferredMinor + unpaid.sumOf { it.amountMinor }
}

/**
 * Something of [amountMinor], in the currency of a credit card, that [entered] it or was charged to it on the day [on],
 * without being a payment of its installments. A refund or cashback is [of] an expense, and [kept] what it lowered.
 */
data class CardMovement(val id: String, val on: LocalDate, val amountMinor: Long, val entered: Boolean, val of: String? = null, val kept: String? = null)

/** [principalMinor] of what a credit card owes that was put in installments on the day [on]: of the purchase or cash advance [of] or, when it is null, any other part of it. */
data class PlanStart(val on: LocalDate, val principalMinor: Long, val of: String? = null)

/** What a credit card asks for depends on what happened in its last closed statement and after it: both sides keep it apart, and it is added up here (BR-ACC-038). */
object CardPeriods {
    /** The first day of which something matters; null for a card without its days. */
    fun since(cycle: CardCycle?, today: LocalDate): LocalDate? = cycle?.run { lastCut(lastCut(today)).plusDays(1) }

    /**
     * What happened to the card [cardId] in its last closed statement and, second, since its last cut. [payments] is what each
     * payment of the whole card kept of it, with its day; [movements], everything else that was not a payment of installments.
     */
    fun of(cardId: String, cycle: CardCycle?, today: LocalDate, movements: List<CardMovement>, payments: List<Pair<LocalDate, String>>, plans: List<PlanStart>): Pair<CardPeriod, CardPeriod> {
        val cut = cycle?.lastCut(today) ?: return CardPeriod() to CardPeriod()
        val before = cycle.lastCut(cut)
        val planned = plans.filter { it.of != null }.associate { it.of to it.principalMinor }
        fun period(holds: (LocalDate) -> Boolean): CardPeriod {
            val (entered, charged) = movements.filter { holds(it.on) }.partition { it.entered }
            // Of something put in installments, only what did not enter them.
            val left = charged.associate { it.id to max(0, it.amountMinor - (planned[it.id] ?: 0)) }.toMutableMap()
            val money = entered.sumOf { movement ->
                val amount = if (movement.of == null) movement.amountMinor else Refunds.besideInstallments(movement.amountMinor, movement.kept)
                // What comes back of something before its statement closes lowers it; later, it is money like any other.
                val back = min(amount, left[movement.of] ?: 0)
                if (back > 0) left[movement.of!!] = left.getValue(movement.of) - back
                amount - back
            }
            val paid = payments.filter { holds(it.first) }.map { it.second }
            return CardPeriod(
                left.values.sum(), money + paid.sumOf { PrepaidPlan.asideIn(it, cardId) }, plans.filter { it.of == null && holds(it.on) }.sumOf { it.principalMinor },
                paid.flatMap { PrepaidPlan.unpaidIn(it, cardId) }.map { (on, amountMinor) -> Unpaid(on, amountMinor) },
            )
        }
        return period { it > before && it <= cut } to period { it > cut }
    }
}
