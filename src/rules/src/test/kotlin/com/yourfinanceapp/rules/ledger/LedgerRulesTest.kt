package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LedgerRulesTest {
    private val wallet = AccountLimits(AccountType.CASH)
    private val visa = AccountLimits(AccountType.CREDIT_CARD, creditLimitMinor = 200_000_000)
    private val loan = AccountLimits(AccountType.LOAN)

    private fun ok(result: RuleResult<Long>) = assertIs<RuleResult.Ok<Long>>(result).value
    private fun rule(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.ruleId

    @Test
    fun `AC-TRX-002-02 exactly the whole balance`() {
        assertEquals(0L, ok(BalanceChange.apply(wallet, 5_500_000, -5_500_000)))
    }

    @Test
    fun `AC-TRX-002-03 one cent too much`() {
        assertEquals("BR-ACC-004", rule(BalanceChange.apply(wallet, 5_500_000, -5_500_001)))
        assertEquals(5_500_000L, wallet.availableMinor(5_500_000))
    }

    @Test
    fun `AC-TRX-002-05 credit card within its limit`() {
        assertEquals(-200_000_000L, ok(BalanceChange.apply(visa, -190_000_000, -10_000_000)))
        assertEquals("BR-ACC-004", rule(BalanceChange.apply(visa, -200_000_000, -1)))
    }

    @Test
    fun `AC-TRX-002-06 loan without lower bound`() {
        assertEquals(-1_050_000_000L, ok(BalanceChange.apply(loan, -1_000_000_000, -50_000_000)))
    }

    @Test
    fun `AC-TRX-029-02 cash advance above available credit`() {
        assertEquals("BR-ACC-004", rule(BalanceChange.apply(visa, -180_000_000, -20_000_001)))
    }

    @Test
    fun `AC-TRX-025-03 edit that would go negative`() {
        assertEquals("BR-ACC-004", rule(BalanceChange.replace(wallet, 1_000_000, -1_000_000, -2_500_000)))
    }

    @Test
    fun `AC-TRX-025-02 older transaction cannot be fully edited`() {
        val entries = listOf(LedgerEntry("wallet", 1, "A"), LedgerEntry("wallet", 2, "B"))
        assertFalse(LatestTransaction.canFullyEdit("A", mapOf("wallet" to entries)))
        assertTrue(LatestTransaction.canFullyEdit("B", mapOf("wallet" to entries)))
        assertEquals("BR-TRX-010", assertIs<RuleResult.Rejected>(LatestTransaction.checkFullEdit("A", mapOf("wallet" to entries))).violation.ruleId)
    }

    @Test
    fun `AC-TRX-025-06 transfer latest in one account only`() {
        val checking = listOf(LedgerEntry("checking", 1, "T"), LedgerEntry("checking", 2, "E"))
        val savings = listOf(LedgerEntry("savings", 1, "T"))
        assertFalse(LatestTransaction.canFullyEdit("T", mapOf("checking" to checking, "savings" to savings)))
    }

    @Test
    fun `AC-TRX-027-04 transfer deletion checks both accounts`() {
        val checking = listOf(LedgerEntry("checking", 1, "T"))
        val savings = listOf(LedgerEntry("savings", 1, "T"))
        assertTrue(LatestTransaction.canFullyEdit("T", mapOf("checking" to checking, "savings" to savings)))
    }

    @Test
    fun `BR-TRX-010 after a deletion the previous transaction becomes the latest`() {
        val entries = listOf(LedgerEntry("wallet", 1, "A"), LedgerEntry("wallet", 2, "B", deleted = true))
        assertTrue(LatestTransaction.canFullyEdit("A", mapOf("wallet" to entries)))
    }

    @Test
    fun `BR-TRX-003 account types accept their transactions`() {
        assertFalse(AccountType.CREDIT_CARD.acceptsIncome)
        assertTrue(AccountType.INSURANCE.acceptsIncome && AccountType.INSURANCE.acceptsExpense)
        assertEquals(AccountType.MORTGAGE, AccountType.fromCode("mortgage"))
    }
}
