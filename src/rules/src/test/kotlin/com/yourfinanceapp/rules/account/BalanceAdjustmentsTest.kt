package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class BalanceAdjustmentsTest {
    private fun of(type: AccountType, balance: Long, real: Long) = assertIs<RuleResult.Ok<BalanceAdjustment>>(BalanceAdjustments.of(type, balance, real)).value
    private fun refused(type: AccountType, balance: Long, real: Long) = assertIs<RuleResult.Rejected>(BalanceAdjustments.of(type, balance, real)).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-ACC-029-01 the difference with what the account really holds is an expense or an income`() {
        assertEquals(BalanceAdjustment(TransactionType.EXPENSE, 1_200_000), of(AccountType.SAVINGS, 50_000_000, 48_800_000))
        assertEquals(BalanceAdjustment(TransactionType.INCOME, 300_000), of(AccountType.CASH, 0, 300_000))
    }

    @Test
    fun `AC-ACC-029-02 in an account of debt what is written is what is owed`() {
        assertEquals(BalanceAdjustment(TransactionType.EXPENSE, 50_000), of(AccountType.CREDIT_CARD, -1_000_000, 1_050_000))
        assertEquals(BalanceAdjustment(TransactionType.EXPENSE, 50_000), of(AccountType.LOAN, -1_000_000, 1_050_000))
    }

    @Test
    fun `AC-ACC-029-03 nothing to adjust, and a card that owes less is paid`() {
        assertEquals("BR-ACC-033" to "same_balance", refused(AccountType.CHECKING, 700, 700))
        assertEquals("BR-ACC-033" to "card_owes_less", refused(AccountType.CREDIT_CARD, -1_000_000, 900_000))
        // DEC-281: a loan that owes less was paid; it is not money earned.
        for (loan in listOf(AccountType.LOAN, AccountType.MORTGAGE)) assertEquals("BR-ACC-033" to "loan_owes_less", refused(loan, -1_000_000, 950_000))
    }
}
