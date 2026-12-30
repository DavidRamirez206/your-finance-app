package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.ledger.AccountType
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** DEC-173: a credit card keeps the rate of its cash advances. */
class CashAdvanceRateTest {
    private fun card(advance: String?) = AccountDefinition(
        name = "Visa", description = "", type = AccountType.CREDIT_CARD, color = "#2E7D32", creditLimitMinor = 100_000_00,
        interestRate = BigDecimal("24"), rateType = RateType.NAMV, cashAdvanceRate = advance?.let(::BigDecimal),
    )

    @Test
    fun `DEC-173 the cash advance rate is from 1 to 100 with four decimals`() {
        assertEquals(BigDecimal("36.5"), assertIs<RuleResult.Ok<AccountDefinition>>(Accounts.check(card("36.5"))).value.cashAdvanceRate)
        assertEquals("BR-ACC-010", assertIs<RuleResult.Rejected>(Accounts.check(card("0.5"))).violation.ruleId)
        assertEquals("BR-ACC-010", assertIs<RuleResult.Rejected>(Accounts.check(card("100.01"))).violation.ruleId)
        assertEquals("BR-ACC-010", assertIs<RuleResult.Rejected>(Accounts.check(card("12.34567"))).violation.ruleId)
        // Another type keeps no cash advance rate.
        assertNull(assertIs<RuleResult.Ok<AccountDefinition>>(Accounts.check(card("30").copy(type = AccountType.CASH, creditLimitMinor = null, interestRate = null, rateType = null))).value.cashAdvanceRate)
    }

    @Test
    fun `DEC-173 a cash advance uses the card's cash advance rate, a purchase its purchase rate`() {
        assertEquals(BigDecimal("36"), Accounts.cardRate(BigDecimal("24"), BigDecimal("36"), cashAdvance = true))
        assertEquals(BigDecimal("24"), Accounts.cardRate(BigDecimal("24"), BigDecimal("36"), cashAdvance = false))
        assertEquals(BigDecimal("24"), Accounts.cardRate(BigDecimal("24"), null, cashAdvance = true))
    }
}
