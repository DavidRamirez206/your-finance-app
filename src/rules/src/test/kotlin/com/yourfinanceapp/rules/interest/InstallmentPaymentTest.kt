package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.currency.Conversion
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class InstallmentPaymentTest {
    private fun rule(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private fun paid(result: RuleResult<PaidAmounts>) = assertIs<RuleResult.Ok<PaidAmounts>>(result).value

    @Test
    fun `AC-PLN-005-10 installment paid from an account in another currency`() {
        // At 4,000 COP per USD: 400,000.00 COP -> 100.00 USD and 24,000.00 COP -> 6.00 USD.
        val rate = BigDecimal("0.00025")
        val proposal = PaidAmounts(Conversion.convert(40_000_000, rate), Conversion.convert(2_400_000, rate))
        assertEquals(PaidAmounts(10_000, 600), proposal)
        assertEquals(proposal, paid(InstallmentPayment.amounts(false, 40_000_000, 2_400_000, 10_000, 600)))
        // Another rate of the day gives other amounts.
        assertEquals(PaidAmounts(10_150, 610), paid(InstallmentPayment.amounts(false, 40_000_000, 2_400_000, 10_150, 610)))
        assertEquals("BR-PLN-010", rule(InstallmentPayment.amounts(false, 40_000_000, 2_400_000, null, null)))
        assertEquals("BR-PLN-010", rule(InstallmentPayment.amounts(false, 40_000_000, 2_400_000, 10_000, null)))
        assertEquals("BR-PLN-010", rule(InstallmentPayment.amounts(false, 40_000_000, 2_400_000, 0, 600)))
        // Without interest only the principal is converted.
        assertEquals(PaidAmounts(10_000, 0), paid(InstallmentPayment.amounts(false, 40_000_000, 0, 10_000, null)))
        assertEquals("BR-PLN-010", rule(InstallmentPayment.amounts(false, 40_000_000, 0, 10_000, 5)))
        // And with only interest that was waiting, that is converted (BR-ACC-029).
        assertEquals(PaidAmounts(0, 600), paid(InstallmentPayment.amounts(false, 0, 2_400_000, null, 600)))
        assertEquals(PaidAmounts(0, 2_400_000), paid(InstallmentPayment.amounts(true, 0, 2_400_000, null, null)))
        assertEquals("BR-PLN-010", rule(InstallmentPayment.amounts(false, 0, 2_400_000, 1, 600)))
    }

    @Test
    fun `BR-PLN-011 in the currency of the debt the amounts are those of the installment`() {
        assertEquals(PaidAmounts(40_000_000, 2_400_000), paid(InstallmentPayment.amounts(true, 40_000_000, 2_400_000, null, null)))
        assertEquals(PaidAmounts(40_000_000, 2_400_000), paid(InstallmentPayment.amounts(true, 40_000_000, 2_400_000, 40_000_000, 2_400_000)))
        assertEquals("BR-PLN-011", rule(InstallmentPayment.amounts(true, 40_000_000, 2_400_000, 39_000_000, null)))
    }
}
