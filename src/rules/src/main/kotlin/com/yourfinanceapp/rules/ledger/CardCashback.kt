package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.money.Money

/**
 * The cashback a bank credits to a card for the purchases of the month (FR-TRX-034, BR-TRX-034). No purchase is its own,
 * so it is an income, the only one a credit card takes, and the card owes that much less.
 */
object CardCashback {
    const val RULE = "BR-TRX-034"

    /** Default category it is recorded in. */
    const val CATEGORY = "income_refunds"

    fun check(accountType: AccountType, amountMinor: Long): RuleResult<Long> =
        if (accountType != AccountType.CREDIT_CARD) RuleResult.rejected(RULE, "card_only") else Money.checkAmount(amountMinor)
}
