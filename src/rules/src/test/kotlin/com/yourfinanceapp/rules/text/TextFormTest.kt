package com.yourfinanceapp.rules.text

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.PlanNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TextFormTest {
    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-XCT-010-03 emoji sequences, ordinary symbols and both forms of an accent are accepted as names and notes`() {
        for (text in TextCases.acceptedNames) {
            assertIs<RuleResult.Ok<*>>(TextLimits.checkRequired(text, TextLimits.PERSON_NAME, "BR-XCT-004", TextKind.NAME), text)
            assertIs<RuleResult.Ok<*>>(TextLimits.checkOptional(text, TextLimits.NOTE, "BR-XCT-004"), text)
        }
    }

    @Test
    fun `AC-XCT-010-04 an accent typed in two ways is stored the same, in NFC`() {
        val nfc = assertIs<RuleResult.Ok<String>>(TextLimits.checkRequired(TextCases.CAFE_NFC, 30, "BR-XCT-004")).value
        val nfd = assertIs<RuleResult.Ok<String>>(TextLimits.checkRequired(TextCases.CAFE_NFD, 30, "BR-XCT-004")).value
        assertEquals(nfc, nfd)
        assertEquals(4, UserText.length(nfd))
        assertTrue(TextKey.sameName(TextCases.CAFE_NFD, "Cafe"))
    }

    @Test
    fun `AC-XCT-010-05 a line break is allowed in notes and refused in names with its own reason`() {
        assertEquals(TextCases.TWO_LINES, assertIs<RuleResult.Ok<String?>>(TextLimits.checkOptional(TextCases.TWO_LINES, TextLimits.NOTE, "BR-XCT-004")).value)
        assertIs<RuleResult.Ok<*>>(TextLimits.checkRequired("Tab\tseparated", TextLimits.MESSAGE, "BR-CHT-001", TextKind.NOTE))
        assertIs<RuleResult.Ok<*>>(TextLimits.checkOptional("Windows\r\nline", TextLimits.NOTE, "BR-XCT-004"))
        assertEquals("BR-XCT-020" to "line_break", reason(TextLimits.checkRequired(TextCases.TWO_LINES, TextLimits.NAME, "BR-ACC-001")))
        assertEquals("BR-XCT-020" to "line_break", reason(TextLimits.checkOptional("a\tb", TextLimits.NAME, "FR-WAR-005", TextKind.NAME)))
    }

    @Test
    fun `AC-XCT-010-06 code, control and direction characters are refused in every kind of text`() {
        for (text in TextCases.code) {
            assertEquals("BR-XCT-018" to "markup", reason(TextLimits.checkRequired(text, TextLimits.NOTE, "BR-XCT-004", TextKind.NOTE)), text)
            assertEquals("BR-XCT-018" to "markup", reason(TextLimits.checkOptional(text, TextLimits.NOTE, "BR-XCT-004")), text)
            assertFalse(SafeText.isSafe(text), text)
        }
    }

    @Test
    fun `AC-XCT-010-07 invisible characters are refused in names, joiners only inside an emoji`() {
        for (text in TextCases.invisibleInName) {
            assertEquals("BR-XCT-020" to "invisible", reason(TextLimits.checkRequired(text, TextLimits.NAME, "BR-CAT-003")), text)
        }
        // In a note an invisible character is not a way to pass for another name.
        assertIs<RuleResult.Ok<*>>(TextLimits.checkOptional("zero​width", TextLimits.NOTE, "BR-XCT-004"))
        // A keycap mark without its base, and a joiner at the end, are not emoji sequences.
        assertEquals("BR-XCT-020" to "invisible", reason(TextForm.check("x⃣", TextKind.NAME)))
        assertEquals("BR-XCT-020" to "invisible", reason(TextForm.check("${TextCases.FAMILY}‍", TextKind.NAME)))
        assertEquals("BR-XCT-020" to "invisible", reason(TextForm.check("‍", TextKind.NAME)))
        assertEquals("BR-XCT-020" to "invisible", reason(TextForm.check("󠁧󠁿", TextKind.NAME)))
    }

    @Test
    fun `AC-XCT-010-08 a name of only spaces or invisible characters is empty`() {
        for (text in TextCases.blankNames) {
            assertEquals("BR-ACC-001" to "required", reason(TextLimits.checkRequired(text, TextLimits.NAME, "BR-ACC-001")), text)
            assertEquals(null, assertIs<RuleResult.Ok<String?>>(TextLimits.checkOptional(text, TextLimits.NAME, "FR-WAR-005", TextKind.NAME)).value)
        }
    }

    @Test
    fun `AC-XCT-010-09 length is counted in code points - exactly 1000 passes, 1001 does not`() {
        assertEquals(5, UserText.length(TextCases.FAMILY))
        assertEquals(8, TextCases.FAMILY.length)
        val exact = TextCases.ofCodePoints(TextLimits.MESSAGE)
        assertEquals(1000, UserText.length(exact))
        assertTrue(exact.length > 1000)
        assertIs<RuleResult.Ok<*>>(TextLimits.checkRequired(exact, TextLimits.MESSAGE, "BR-CHT-001", TextKind.NOTE))
        assertEquals("BR-CHT-001" to "at most 1000 characters", reason(TextLimits.checkRequired(exact + "x", TextLimits.MESSAGE, "BR-CHT-001", TextKind.NOTE)))
        assertEquals("BR-ACC-001" to "at most 30 characters", reason(TextLimits.checkOptional("x".repeat(31), 30, "BR-ACC-001", TextKind.NAME)))
    }

    @Test
    fun `AC-XCT-010-10 a cut never splits an emoji or an accent`() {
        val text = "Hi " + TextCases.FAMILY // 3 + 5 code points
        assertEquals("Hi", UserText.cut(text, 7))
        assertEquals(text, UserText.cut(text, 8))
        assertEquals("Hi…", UserText.cut(text + " there", 7, ellipsis = "…"))
        assertEquals("", UserText.cut(text, 1, ellipsis = "…"))
        assertEquals("caf", UserText.cut("cafés", 4))
        for (limit in 0..12) assertFalse(UserText.cut(TextCases.SCOTLAND + TextCases.COLOMBIA, limit).contains('�'))
        assertTrue(UserText.cut(TextCases.ofCodePoints(1000), 999).let { it.isEmpty() || !Character.isHighSurrogate(it.last()) })
    }

    @Test
    fun `BR-PLN-014 plan names and search queries are cut by whole emoji`() {
        val name = PlanNames.of("Visa " + TextCases.FAMILY, "Trip with " + TextCases.FAMILY + TextCases.FAMILY)
        assertTrue(UserText.length(name) <= PlanNames.MAX_LENGTH)
        assertFalse(Character.isHighSurrogate(name.last()))
        assertEquals("Visa ${TextCases.FAMILY} · Trip with ${TextCases.FAMILY}", name)
        val fragments = Search.fragments("x".repeat(99) + TextCases.FAMILY)
        assertEquals(listOf("x".repeat(99)), fragments)
    }

    @Test
    fun `AC-XCT-010-11 full-width script addresses are found, ordinary texts never are`() {
        assertFalse(SafeText.isSafe("ｊａｖａｓｃｒｉｐｔ:"))
        assertFalse(SafeText.isSafe("VBScript:x"))
        assertFalse(SafeText.isSafe("<!-- c -->"))
        assertFalse(SafeText.isSafe("<![CDATA[x]]>"))
        assertFalse(SafeText.isSafe("<?xml"))
        assertTrue(SafeText.isSafe("data: 5 GB"))
        assertTrue(SafeText.isSafe("Javascript is fun"))
        assertIs<RuleResult.Ok<*>>(SafeText.check(null))
        // The stored text keeps its full-width letters; only the check folds them.
        assertEquals("ＡＢ", assertIs<RuleResult.Ok<String>>(TextLimits.checkRequired("ＡＢ", 30, "BR-TAG-001")).value)
    }

    @Test
    fun `BR-AUT-007 usernames stay in ASCII so look-alike letters cannot pass for another user`() {
        assertFalse(Usernames.isValid("аna.perez")) // Cyrillic a
        assertEquals("BR-AUT-007" to "3–30 lowercase letters, digits, dots or underscores", reason(Usernames.check("аna", { false })))
        assertTrue(Usernames.isValid("ana.perez_2"))
    }
}
