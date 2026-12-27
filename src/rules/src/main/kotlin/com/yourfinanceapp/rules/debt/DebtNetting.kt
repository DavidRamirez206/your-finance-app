package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import java.time.LocalDate

/** An active debt with a person, as the net counts it; [person] is the counterparty. */
data class OpenDebt(val id: String, val kind: DebtKind, val person: String, val currency: String, val outstandingMinor: Long, /** Null without one: it goes after those that have it. */ val dueDate: LocalDate?)

/** What a person owes the user, [lentMinor], and what the user owes them, [borrowedMinor], in one currency. */
data class PersonNet(val person: String, val currency: String, val lentMinor: Long, val borrowedMinor: Long) {
    /** Positive when the person owes the user the difference. */
    val netMinor: Long get() = lentMinor - borrowedMinor

    /** What both owe each other, which cancels out without anybody paying. */
    val commonMinor: Long get() = minOf(lentMinor, borrowedMinor)
}

/** The repayment of a debt that settles a net. */
data class NetRepayment(val debtId: String, val kind: DebtKind, val amountMinor: Long)

/** What two people owe each other, settled at once (FR-DBT-016, BR-DBT-017). */
object DebtNetting {
    const val RULE = "BR-DBT-017"

    /** One for each person and currency with something on both sides. */
    fun nets(debts: Collection<OpenDebt>): List<PersonNet> = debts.filter { it.outstandingMinor > 0 }.groupBy { it.person to it.currency }
        .map { (key, mine) -> PersonNet(key.first, key.second, mine.total(DebtKind.LENT), mine.total(DebtKind.BORROWED)) }
        .filter { it.commonMinor > 0 }

    /**
     * The repayments that settle the net of [person] in [currency]: everything that is pending when it is [paid], or only
     * what both owe each other. What brings money in goes first, so the account never needs more than the net.
     */
    fun repayments(debts: Collection<OpenDebt>, person: String, currency: String, paid: Boolean): RuleResult<List<NetRepayment>> {
        val mine = debts.filter { it.person == person && it.currency == currency }
        val net = nets(mine).singleOrNull() ?: return RuleResult.rejected(RULE, "one_side")
        return RuleResult.ok(mine.repay(DebtKind.LENT, if (paid) net.lentMinor else net.commonMinor) + mine.repay(DebtKind.BORROWED, if (paid) net.borrowedMinor else net.commonMinor))
    }

    private fun Collection<OpenDebt>.total(kind: DebtKind): Long = filter { it.kind == kind }.fold(0L) { sum, debt -> Math.addExact(sum, debt.outstandingMinor) }

    /** [amountMinor] shared out among the debts of a side, those due first before the others. */
    private fun Collection<OpenDebt>.repay(kind: DebtKind, amountMinor: Long): List<NetRepayment> {
        var left = amountMinor
        return filter { it.kind == kind && it.outstandingMinor > 0 }.sortedWith(compareBy({ it.dueDate ?: LocalDate.MAX }, { it.id })).mapNotNull { debt ->
            minOf(left, debt.outstandingMinor).takeIf { it > 0 }?.let { part -> left -= part; NetRepayment(debt.id, kind, part) }
        }
    }
}
