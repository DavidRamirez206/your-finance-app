package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.ledger.Refunds
import kotlin.math.max
import kotlin.math.min

/** What money that came back did to the debt [id] of a card: the installments that were pending [before] it and those [left], on the same dates. */
data class LoweredCharge(val id: String, val before: List<Installment>, val left: List<Installment>)

/**
 * [amountMinor] that comes back of an expense of a credit card (BR-TRX-031): the [charges] it lowers, what of it lowers no
 * installment, [asideMinor], and what the card owes [after] it.
 */
data class CardRefund(val amountMinor: Long, val charges: List<LoweredCharge>, val asideMinor: Long, val after: CardBook) {
    /**
     * What its movement on the card [cardId] keeps, so that deleting it leaves every debt as it was, with the amount that the
     * planned payment of each one had [shown] until now. Null when it lowers none.
     */
    fun kept(cardId: String, shown: Map<String, Long>): String? {
        val lowered = charges.map { PrepaidPlan(it.id, shown.getValue(it.id), it.before) }
        val text = PrepaidPlan.encode(lowered) ?: return null
        // What lowers no installment is only written when the debts do not tell it: part of it went to what has none before the last of them.
        return if (Refunds.besideInstallments(amountMinor, text) == asideMinor) text else PrepaidPlan.encode(lowered + PrepaidPlan(cardId, asideMinor, emptyList()))
    }
}

/** Money that comes back to a credit card of one of its expenses (BR-TRX-031). */
object CardRefunds {
    /**
     * What was charged without installments of an expense of [amountMinor], with [plannedMinor] of it in them, and did not come
     * back yet: [earlier] has its other refunds, the amount of each one and what its movement keeps.
     */
    fun leftWithout(amountMinor: Long, plannedMinor: Long, earlier: List<Pair<Long, String?>>): Long =
        max(0, amountMinor - plannedMinor - earlier.sumOf { (amount, kept) -> Refunds.besideInstallments(amount, kept) })

    /**
     * [amountMinor] of an expense comes back to the card that owes [book]. [id] is the charge of its installments, null when it
     * has none, and [bought], what of it was charged without them and did not come back yet. What is owed of that expense goes
     * down first, and then the other debts, in the order in which a payment ahead lowers them (BR-ACC-044).
     */
    fun of(book: CardBook, amountMinor: Long, id: String?, bought: Bought): RuleResult<CardRefund> {
        var left = amountMinor
        var without = book.withoutInstallmentsMinor
        val lowered = mutableMapOf<String, LoweredCharge>()
        fun cover(atMostMinor: Long) { val part = minOf(left, without, atMostMinor); without -= part; left -= part }
        /** False when the device does not know yet how it is charged. */
        fun lower(charge: CardCharge): Boolean {
            val part = min(left, charge.owedMinor)
            if (part == 0L) return true
            lowered[charge.id] = LoweredCharge(charge.id, charge.pending, Refunds.pendingAfter(charge.pending, part, charge.terms ?: return false))
            left -= part
            return true
        }
        val (own, others) = book.charges.partition { it.id == id }
        val known = own.all(::lower) && run {
            cover(bought.amountMinor)
            (others + null).sortedBy(Lowering::of).all { charge -> if (charge == null) { cover(without); true } else lower(charge) }
        }
        if (!known) return RuleResult.rejected(Prepayment.RULE, "not_downloaded")

        val aside = left + book.withoutInstallmentsMinor - without
        val charges = book.charges.map { charge ->
            val change = lowered[charge.id] ?: return@map charge
            charge.copy(pending = change.left, lowered = charge.lowered + LoweredPlan(change.before, ahead = false))
        }
        return RuleResult.ok(
            CardRefund(amountMinor, lowered.values.toList(), aside, book.copy(balanceMinor = book.balanceMinor + amountMinor, charges = charges.filter { it.pending.isNotEmpty() }).cameBack(aside, bought)),
        )
    }
}
