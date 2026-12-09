package com.yourfinanceapp.rules.text

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.social.Reports
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SafeTextTest {
    private fun rule(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `BR-XCT-018 code in a text is refused`() {
        val attacks = listOf(
            "<script>alert(1)</script>",
            "Groceries <img src=x onerror=alert(1)>",
            "</textarea><svg onload=alert(1)>",
            "<!-- hidden -->",
            "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>",
            "javascript:alert(1)",
            "JaVa Script : alert(1)",
            "vbscript:msgbox",
            "data:text/html;base64,PHNjcmlwdD4=",
            "&#60;script&#62;",
            "&#x3c;script",
            "Rent\u0000",
            "Pay‮yap",
        )
        for (attack in attacks) {
            assertEquals("BR-XCT-018" to "markup", rule(SafeText.check(attack)), attack)
            assertEquals("BR-XCT-018" to "markup", rule(TextLimits.checkRequired(attack, 500, "BR-XCT-004")), attack)
            assertEquals("BR-XCT-018" to "markup", rule(TextLimits.checkOptional(attack, 500, "BR-XCT-004")), attack)
        }
        assertEquals("BR-XCT-018" to "markup", rule(Reports.check("spam", "<script>x</script>")))
    }

    @Test
    fun `BR-XCT-018 ordinary texts pass`() {
        val ordinary = listOf(
            "Rent & bills", "a < b", "3 <= 4", "Lunch: tacos", "Café ☕ con Ana", "Line one\nline two\tend",
            "50% off", "email me at ana@example.com", "AT&T", "x<5 and y>2",
        )
        for (text in ordinary) {
            assertTrue(SafeText.isSafe(text), text)
            assertIs<RuleResult.Ok<*>>(TextLimits.checkRequired(text, 500, "BR-XCT-004", TextKind.NOTE))
        }
    }
}
