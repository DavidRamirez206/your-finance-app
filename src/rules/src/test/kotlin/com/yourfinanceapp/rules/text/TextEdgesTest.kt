package com.yourfinanceapp.rules.text

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The edges of the text rules: every range of the lists they are made of, one value inside and one outside. */
class TextEdgesTest {
    private fun cp(vararg points: Int) = String(points, 0, points.size)

    private fun name(text: String) = TextForm.check(text, TextKind.NAME)

    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `BR-XCT-020 every control and direction character is refused, and the ones next to them are not`() {
        val refused = listOf(0x00, 0x01, 0x08, 0x0B, 0x1F, 0x7F, 0x80, 0x9F, 0x202A, 0x202E, 0x2066, 0x2069)
        for (c in refused) assertEquals("BR-XCT-018" to "markup", reason(TextForm.check("a" + cp(c) + "b", TextKind.NOTE)), "U+%04X".format(c))
        val allowed = listOf(0x20, 0x7E, 0xA0, 0xA1, 0x2029 + 0x100, 0x202F, 0x2065, 0x206A, 0x00E9)
        for (c in allowed) assertIs<RuleResult.Ok<*>>(TextForm.check("a" + cp(c) + "b", TextKind.NOTE), "U+%04X".format(c))
        // In a note: line break, tab and the carriage return Windows adds.
        for (c in listOf('\n', '\t', '\r')) assertIs<RuleResult.Ok<*>>(TextForm.check("a${c}b", TextKind.NOTE))
        for (c in listOf('\n', '\t', '\r')) assertEquals("BR-XCT-020" to "line_break", reason(name("a${c}b")))
    }

    @Test
    fun `BR-XCT-020 emoji of every block are emoji for joiners and presentation selectors`() {
        val pictographs = listOf(
            0x1F000, 0x1F468, 0x1FAFF, 0x2600, 0x27BF, 0x2300, 0x23FF, 0x2B00, 0x2BFF, 0x2190, 0x21FF, 0x25A0, 0x25FF,
            0x2900, 0x297F, 0x3030, 0x303D, 0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139, 0x24C2, 0x3297, 0x3299,
        )
        for (c in pictographs) {
            assertTrue(Emoji.isPictographic(c), "U+%04X".format(c))
            assertIs<RuleResult.Ok<*>>(name(cp(c, 0xFE0F)), "U+%04X with selector".format(c))
            assertIs<RuleResult.Ok<*>>(name(cp(c, 0x200D, 0x1F468)), "U+%04X joined".format(c))
        }
        val letters = listOf(0x41, 0x00A8, 0x00AF, 0x218F, 0x2200, 0x22FF, 0x2400, 0x259F, 0x2580, 0x27C0, 0x28FF, 0x2980, 0x2AFF, 0x2C00, 0x302F, 0x303E, 0x1EFFF, 0x1FB00, 0x203B, 0x2048, 0x2121, 0x2138, 0x24C1, 0x3296, 0x3298, 0x329A)
        for (c in letters) {
            assertFalse(Emoji.isPictographic(c), "U+%04X".format(c))
            assertEquals("BR-XCT-020" to "invisible", reason(name(cp(c, 0x200D, 0x1F468))), "U+%04X joined".format(c))
        }
    }

    @Test
    fun `BR-XCT-020 keycaps, skin tones and flags are whole sequences or nothing`() {
        for (base in "0159#*") {
            assertTrue(Emoji.isKeycapBase(base.code))
            assertIs<RuleResult.Ok<*>>(name("$base️⃣"))
            assertIs<RuleResult.Ok<*>>(name("$base⃣"))
        }
        for (other in "/:a+") {
            assertFalse(Emoji.isKeycapBase(other.code))
            assertEquals("BR-XCT-020" to "invisible", reason(name("$other⃣")))
            assertEquals("BR-XCT-020" to "invisible", reason(name("$other️")))
        }
        assertEquals("BR-XCT-020" to "invisible", reason(name("⃣")))
        assertEquals("BR-XCT-020" to "invisible", reason(name("️")))
        // A skin tone or a selector between the emoji and its joiner is part of the sequence.
        for (tone in listOf(0x1F3FB, 0x1F3FF)) {
            assertTrue(Emoji.isExtender(tone))
            assertIs<RuleResult.Ok<*>>(name(cp(0x1F469, tone, 0x200D, 0x1F4BB)))
        }
        assertFalse(Emoji.isExtender(0x1F3FA))
        assertFalse(Emoji.isExtender(0x1F400))
        // A joiner needs an emoji on both sides.
        assertEquals("BR-XCT-020" to "invisible", reason(name(cp(0x1F469, 0x200D) + "a")))
        assertEquals("BR-XCT-020" to "invisible", reason(name(cp(0xFE0F, 0x200D, 0x1F469))))
        // Tag characters: only between a black flag and the cancel tag.
        val tags = cp(0xE0067, 0xE0062)
        assertIs<RuleResult.Ok<*>>(name(cp(0x1F3F4) + tags + cp(0xE007F)))
        assertEquals("BR-XCT-020" to "invisible", reason(name(cp(0x1F3F4) + tags)))
        assertEquals("BR-XCT-020" to "invisible", reason(name(cp(0x1F3F3) + tags + cp(0xE007F))))
        assertEquals("BR-XCT-020" to "invisible", reason(name(tags + cp(0xE007F))))
    }

    @Test
    fun `BR-XCT-019 blank, cut and the rules a text answers with itself`() {
        assertTrue(UserText.isBlank(""))
        assertTrue(UserText.isBlank(" \t\n"))
        assertTrue(UserText.isBlank("  ​﻿­⁠"))
        assertFalse(UserText.isBlank(" a "))
        assertFalse(UserText.isBlank("‍"))
        assertTrue(TextLimits.isTextRule("BR-XCT-018"))
        assertTrue(TextLimits.isTextRule("BR-XCT-020"))
        assertFalse(TextLimits.isTextRule("BR-XCT-004"))
        // Nothing fits: not even the ellipsis.
        assertEquals("", UserText.cut("abcdef", 0))
        assertEquals("", UserText.cut("abcdef", 1, ellipsis = "..."))
        assertEquals("ab…", UserText.cut("abcdef", 3, ellipsis = "…"))
        assertEquals("abc", UserText.cut("abc", 3, ellipsis = "…"))
        assertEquals("", UserText.cut("", 5))
    }

    @Test
    fun `BR-XCT-018 the check outside a field, and controls hidden inside a script address`() {
        assertEquals("BR-XCT-018" to "markup", reason(SafeText.check("<a href=x>")))
        assertIs<RuleResult.Ok<*>>(SafeText.check("plain"))
        assertFalse(SafeText.isSafe("java\u0001script:x"))
        assertFalse(SafeText.isSafe("java script : x"))
        assertFalse(SafeText.isSafe("&#x3C;"))
        assertFalse(SafeText.isSafe("&#60"))
        assertTrue(SafeText.isSafe("R&D #1; 5 < 6"))
    }

    @Test
    fun `BR-XCT-012 search with no query, empty fields and a query cut at 100 characters`() {
        assertTrue(Search.matches("", listOf("anything")))
        assertTrue(Search.matches("   ", listOf(null)))
        assertFalse(Search.matches("caf", listOf(null, "tea")))
        assertTrue(Search.matches("CAF te", listOf(null, "Café", "Té")))
        data class Item(val name: String?, val note: String?)
        val items = listOf(Item("Café", null), Item(null, "tea"), Item(null, null))
        assertEquals(items, Search.filter(items, " ") { listOf(it.name, it.note) })
        assertEquals(listOf(items[0]), Search.filter(items, "cafe") { listOf(it.name, it.note) })
        assertEquals(emptyList(), Search.filter(items, "cafe tea") { listOf(it.name, it.note) })
    }

    @Test
    fun `AC-AUT-007-02 a generated username - short names, names without letters and many taken`() {
        assertEquals("ana", Usernames.generate("Ana", "", { false }))
        assertEquals("liuser", Usernames.generate("Li", "", { false }))
        assertEquals("user", Usernames.generate("李", "王", { false }))
        val taken = setOf("ana.perez", "ana.perez2", "ana.perez3")
        assertEquals("ana.perez4", Usernames.generate("Ana", "Pérez", { it in taken }))
        val long = Usernames.generate("Maximiliano Alejandro", "Fernandez de la Torre", { it.length == 28 })
        assertEquals(29, long.length)
        assertTrue(long.endsWith("2") && Usernames.isValid(long))
        assertEquals("BR-AUT-007" to "username already taken", reason(Usernames.check(" Ana.Perez ", { true })))
        assertEquals("ana.perez", assertIs<RuleResult.Ok<String>>(Usernames.check(" Ana.Perez ", { false })).value)
    }
}
