package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionType

/** The transaction that takes an account to what it really holds. */
data class BalanceAdjustment(val type: TransactionType, val amountMinor: Long)

/** FR-ACC-029, BR-ACC-033 (DEC-259): the balance is never overwritten; the difference is an income or an expense like any other. */
object BalanceAdjustments {
    const val RULE = "BR-ACC-033"

    /** [realMinor] is what the account holds, or what is owed in one of debt. */
    fun of(type: AccountType, balanceMinor: Long, realMinor: Long): RuleResult<BalanceAdjustment> {
        val difference = (if (type.isDebt) -realMinor else realMinor) - balanceMinor
        return when {
            difference == 0L -> RuleResult.rejected(RULE, "same_balance")
            // BR-TRX-003: a credit card takes no income; it owes less when it is paid or something is returned.
            difference > 0 && type == AccountType.CREDIT_CARD -> RuleResult.rejected(RULE, "card_owes_less")
            // DEC-281: a loan owes less when an installment or part of it is paid; as an income it would count as money earned.
            difference > 0 && type.isDebt -> RuleResult.rejected(RULE, "loan_owes_less")
            difference > 0 -> RuleResult.ok(BalanceAdjustment(TransactionType.INCOME, difference))
            else -> RuleResult.ok(BalanceAdjustment(TransactionType.EXPENSE, -difference))
        }
    }
}
