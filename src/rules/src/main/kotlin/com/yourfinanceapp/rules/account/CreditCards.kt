package com.yourfinanceapp.rules.account

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

/**
 * What a credit card owes (BR-ACC-028): [inInstallmentsMinor] is paid by the installments still pending, and
 * [toPayMinor], the rest, by a transfer to the card.
 */
data class CardDebt(val owedMinor: Long, val inInstallmentsMinor: Long) {
    val toPayMinor: Long get() = owedMinor - inInstallmentsMinor
}

/** An account with money of its own, as the one proposed to pay a debt is chosen from. */
data class PayingAccount(val id: String, val currency: String, val balanceMinor: Long)

/** FR-ACC-023: paying a card moves money to what is owed; its purchases already counted as expenses (BR-STA-002). */
object CreditCards {
    /** BR-ACC-028: [pendingPrincipalMinor] is the principal of the card's pending installments; a card in favor owes nothing. */
    fun debt(balanceMinor: Long, pendingPrincipalMinor: Long): CardDebt {
        val owed = max(0, -balanceMinor)
        return CardDebt(owed, min(owed, pendingPrincipalMinor))
    }

    /**
     * BR-ACC-034: of what is paid by a transfer, [toPayMinor], the last statement holds what was not spent after its
     * cut, [spentAfterCutMinor]; a payment always covers the oldest first.
     */
    fun statement(toPayMinor: Long, spentAfterCutMinor: Long, cycle: CardCycle, today: LocalDate): CardStatement {
        val cut = cycle.lastCut(today)
        return CardStatement((toPayMinor - spentAfterCutMinor).coerceIn(0, toPayMinor), cycle.paymentOf(cut), cycle.cutOf(cut.plusDays(1)))
    }

    /**
     * BR-ACC-028: the account proposed to pay [amountMinor] of a debt in [currency]: the one that paid it last,
     * [lastId]; when its balance is not enough, the first one in that currency that has enough. Null when the
     * user has none in that currency and none paid it before.
     */
    fun payer(accounts: List<PayingAccount>, currency: String, amountMinor: Long, lastId: String?): String? {
        val last = accounts.firstOrNull { it.id == lastId }
        if (last != null && last.currency != currency) return last.id
        val able = (listOfNotNull(last) + accounts.filter { it.id != lastId }).filter { it.currency == currency }
        return (able.firstOrNull { it.balanceMinor >= amountMinor } ?: able.firstOrNull())?.id
    }
}
