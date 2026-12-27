package com.yourfinanceapp.rules.money

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MoneyRulesTest {
    private fun rejectedRule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private fun okValue(result: RuleResult<Long>): Long = assertIs<RuleResult.Ok<Long>>(result).value
    private fun eval(text: String, format: NumberFormat = NumberFormat.COMMA_DOT) = AmountExpression.evaluate(text, format)

    @Test
    fun `AC-TRX-001-04 amount bounds`() {
        assertEquals("BR-TRX-001", rejectedRule(Money.checkAmount(0)))
        assertEquals("BR-TRX-001", rejectedRule(Money.checkAmount(100_000_000_000)))
        assertEquals(1L, okValue(Money.checkAmount(1)))
        assertEquals(99_999_999_999L, okValue(Money.checkAmount(99_999_999_999)))
    }

    @Test
    fun `AC-TRX-004-01 expression evaluated`() {
        assertEquals(6_000_000L, okValue(eval("(12,500 + 7,500) × 3")))
    }

    @Test
    fun `AC-TRX-004-02 result above the maximum`() {
        assertEquals("BR-XCT-001", rejectedRule(eval("999,999,999 + 1")))
    }

    @Test
    fun `AC-XCT-001-01 precedence`() {
        assertEquals(700_000L, okValue(eval("1,000 + 2,000 × 3")))
    }

    @Test
    fun `AC-XCT-001-02 division by zero`() {
        assertEquals("BR-XCT-001", rejectedRule(eval("10 ÷ 0")))
    }

    @Test
    fun `AC-XCT-001-03 negative result`() {
        assertEquals("BR-XCT-001", rejectedRule(eval("100 − 250")))
    }

    @Test
    fun `AC-XCT-001-05 rounding half away from zero`() {
        assertEquals(125L, okValue(eval("10 ÷ 8")))
        assertEquals(13L, okValue(eval("1 ÷ 8")))
    }

    @Test
    fun `BR-XCT-022 an amount has ever shorter forms, in millions only from a million on`() {
        assertEquals(listOf("12,345,678.90", "12,345,679", "12.3 M"), NumberFormat.COMMA_DOT.shorter(1_234_567_890, "USD"))
        assertEquals(listOf("9.999.999.999,99", "10.000.000.000", "10.000,0 M"), NumberFormat.DOT_COMMA.shorter(999_999_999_999, "USD"))
        assertEquals(listOf("999.999,99", "1.000.000"), NumberFormat.DOT_COMMA.shorter(99_999_999, "USD"))
        assertEquals(listOf("-1.500.000,50", "-1.500.001", "-1,5 M"), NumberFormat.DOT_COMMA.shorter(-150_000_050, "USD"))
        assertEquals(listOf("0.00", "0"), NumberFormat.COMMA_DOT.shorter(0, "USD"))
    }

    @Test
    fun `AC-XCT-001-06 unbalanced parentheses`() {
        assertEquals("BR-XCT-001", rejectedRule(eval("(2 + 3")))
        assertEquals("BR-XCT-001", rejectedRule(eval("2 +")))
        assertEquals("BR-XCT-001", rejectedRule(eval("abc")))
    }

    @Test
    fun `BR-XCT-002 expressions use the user's separators`() {
        assertEquals(123_456L, okValue(eval("1.000,00 + 234,56", NumberFormat.DOT_COMMA)))
        assertEquals("1.234,56", NumberFormat.DOT_COMMA.format(123_456))
        assertEquals("1,234.56", NumberFormat.COMMA_DOT.format(123_456))
        assertEquals("-999,999,999.99", NumberFormat.COMMA_DOT.format(-99_999_999_999))
        assertEquals("0.05", NumberFormat.COMMA_DOT.format(5))
    }

    @Test
    fun `BR-CUR-001 more than two typed decimals is rejected`() {
        assertEquals("BR-XCT-001", rejectedRule(eval("1.234")))
    }

    @Test
    fun `AC-CUR-005-01 the converted amount rounds to cents`() {
        val proposed = Money.toMinor(java.math.BigDecimal("10.00").multiply(java.math.BigDecimal("3987.456")))
        assertEquals(3_987_456L, proposed)
    }

    @Test
    fun `DEC-058 default number format follows the country`() {
        assertEquals(NumberFormat.DOT_COMMA, NumberFormat.defaultFor("CO"))
        assertEquals(NumberFormat.COMMA_DOT, NumberFormat.defaultFor("US"))
        assertTrue(NumberFormat.fromCode("dot_comma") == NumberFormat.DOT_COMMA)
    }

    @Test
    fun `BR-SET-003 changing the number format changes no stored amount`() {
        // The same amount typed before and after switching separators is the same whole number of cents.
        val before = eval("1,500,000.50", NumberFormat.COMMA_DOT).let(::okValue)
        val after = eval("1.500.000,50", NumberFormat.DOT_COMMA).let(::okValue)
        assertEquals(150_000_050L, before)
        assertEquals(before, after)
        // Only the text shown changes.
        assertEquals("1,500,000.50", NumberFormat.COMMA_DOT.format(before))
        assertEquals("1.500.000,50", NumberFormat.DOT_COMMA.format(before))
    }

    @Test
    fun `BR-XCT-023 the cents nobody uses are left out while they are zero`() {
        assertEquals("4.100", NumberFormat.DOT_COMMA.rate(java.math.BigDecimal("4100.00"), "COP"))
        assertEquals("4.100,25", NumberFormat.DOT_COMMA.rate(java.math.BigDecimal("4100.25"), "cop"))
        assertEquals("1.10", NumberFormat.COMMA_DOT.rate(java.math.BigDecimal("1.10"), "USD"))
        assertEquals("1.500.000 COP", NumberFormat.DOT_COMMA.money(150_000_000, "COP"))
        assertEquals("-1.500 COP", NumberFormat.DOT_COMMA.money(-150_000, "COP"))
        assertEquals("0 COP", NumberFormat.COMMA_DOT.money(0, "COP"))
        // Interest leaves cents, and they are never hidden.
        assertEquals("1.234,56 COP", NumberFormat.DOT_COMMA.money(123_456, "COP"))
        assertEquals("1,500.00 USD", NumberFormat.COMMA_DOT.money(150_000, "USD"))
        assertEquals(listOf("12.000.000", "12,0 M"), NumberFormat.DOT_COMMA.shorter(1_200_000_000, "COP"))
    }
}
