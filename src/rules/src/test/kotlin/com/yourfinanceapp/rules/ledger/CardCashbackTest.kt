package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class CardCashbackTest {
    private fun rule(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.ruleId

    @Test
    fun `BR-TRX-034 only a credit card takes cashback, and it is an income`() {
        assertEquals(RuleResult.ok(35_000_00L), CardCashback.check(AccountType.CREDIT_CARD, 35_000_00))
        for (type in AccountType.entries - AccountType.CREDIT_CARD) assertEquals("BR-TRX-034", rule(CardCashback.check(type, 35_000_00)))
        assertEquals("BR-TRX-001", rule(CardCashback.check(AccountType.CREDIT_CARD, 0)))
        // It lowers no expense: it is not what came back of one.
        assertFalse(TransactionOrigin.fromCode("card_cashback").givesBack)
        // A card still takes no other income.
        assertFalse(Transactions.accepts(AccountType.CREDIT_CARD, TransactionType.INCOME))
    }
}
