package com.yourfinanceapp.rules.money

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AmountExpressionOverflowTest {
    @Test
    fun `BR-XCT-001 a result beyond any amount is refused, never an overflow`() {
        val tooBig = assertIs<RuleResult.Rejected>(AmountExpression.evaluate("9".repeat(40), NumberFormat.DOT_COMMA))
        assertEquals("result above the maximum", tooBig.violation.detail)
        assertIs<RuleResult.Rejected>(AmountExpression.evaluate("99999999999×99999999999", NumberFormat.DOT_COMMA))
        assertIs<RuleResult.Ok<Long>>(AmountExpression.evaluate("999999999,99", NumberFormat.DOT_COMMA))
    }
}
