package com.yourfinanceapp.rules.text

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.color.Ink
import com.yourfinanceapp.rules.color.TextOnColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TextAndColorRulesTest {

    @Test
    fun `BR-ACC-001 names compare ignoring case and accents`() {
        assertTrue(TextKey.sameName("Efectivo", "  efectívo "))
        assertEquals("ahorros cafe", TextKey.of("Ahorros Café"))
    }

    @Test
    fun `AC-AUT-007-01 derived username`() {
        assertEquals("ana.perez", Usernames.generate("Ana", "Pérez") { false })
    }

    @Test
    fun `AC-AUT-007-02 unique username`() {
        assertEquals("ana.perez2", Usernames.generate("Ana", "Pérez") { it == "ana.perez" })
    }

    @Test
    fun `AC-AUT-008-01 taken username ignoring case`() {
        val result = Usernames.check("Luis.G") { it == "luis.g" }
        assertEquals("BR-AUT-007", assertIs<RuleResult.Rejected>(result).violation.ruleId)
    }

    @Test
    fun `AC-AUT-008-02 invalid characters`() {
        assertIs<RuleResult.Rejected>(Usernames.check("ana pérez") { false })
    }

    @Test
    fun `BR-XCT-004 text limits trim and bound`() {
        assertEquals("Mercado", assertIs<RuleResult.Ok<String>>(TextLimits.checkRequired("  Mercado ", TextLimits.NAME, "BR-SHP-001")).value)
        assertIs<RuleResult.Rejected>(TextLimits.checkRequired("x".repeat(31), TextLimits.NAME, "BR-SHP-001"))
        assertIs<RuleResult.Rejected>(TextLimits.checkRequired("   ", TextLimits.NAME, "BR-SHP-001"))
    }

    @Test
    fun `AC-ACC-003-03 black text on a light custom color`() {
        assertEquals(Ink.BLACK, TextOnColor.inkFor("#FFD966"))
    }

    @Test
    fun `AC-ACC-003-04 white text on a strong color`() {
        assertEquals(Ink.WHITE, TextOnColor.inkFor("#0065D2"))
    }

    @Test
    fun `AC-ACC-003-05 live preview with the color picker`() {
        assertEquals(Ink.BLACK, TextOnColor.automaticInk("#FFB286"))
        assertEquals(Ink.WHITE, TextOnColor.automaticInk("#00943E"))
    }

    @Test
    fun `AC-ACC-003-06 palette color with its chosen text color`() {
        assertEquals(Ink.BLACK, TextOnColor.automaticInk("#E7C100"))
        assertEquals(Ink.WHITE, TextOnColor.inkFor("#e7c100"))
    }

    @Test
    fun `AC-TAG-001-05 text follows the color`() {
        assertEquals(Ink.BLACK, TextOnColor.inkFor("#F7DD7D"))
        assertEquals(Ink.WHITE, TextOnColor.inkFor("#4449C6"))
    }

    @Test
    fun `BR-XCT-016 automatic rule keeps contrast for custom colors`() {
        val samples = listOf("#FFFFFF", "#000000", "#777777", "#ABCDEF", "#00FF00", "#FF0000", "#123456", "#FEDCBA")
        samples.forEach { hex ->
            val ink = TextOnColor.automaticInk(hex)
            val minimum = if (ink == Ink.BLACK) 7.0 else 3.0
            assertTrue(TextOnColor.contrastRatio(hex, ink.hex) >= minimum, "contrast for $hex")
        }
    }
}
