package com.yourfinanceapp.rules.tag

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.TextKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class TagsTest {
    private fun rejected(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-TAG-001-01 create`() {
        assertEquals(TagFields("Trip", "#1565C0"), (Tags.check(" Trip ", "#1565c0", emptySet()) as RuleResult.Ok).value)
    }

    @Test
    fun `AC-TAG-001-02 duplicate`() {
        assertEquals("BR-TAG-001" to "duplicate", rejected(Tags.check("trip", "#1565C0", setOf(TextKey.of("Trip")))))
        assertEquals("BR-TAG-001" to "duplicate", rejected(Tags.check("FAMÍLIA", "#1565C0", setOf(TextKey.of("familia")))))
    }

    @Test
    fun `AC-TAG-001-03 color required`() {
        assertEquals("BR-TAG-001" to "color", rejected(Tags.check("Work", null, emptySet())))
        assertEquals("BR-TAG-001" to "color", rejected(Tags.check("Work", "blue", emptySet())))
    }

    @Test
    fun `BR-TAG-001 name of 1 to 30 characters`() {
        assertEquals("BR-TAG-001" to "required", rejected(Tags.check("  ", "#1565C0", emptySet())))
        assertIs<RuleResult.Ok<*>>(Tags.check("x".repeat(30), "#1565C0", emptySet()))
        assertEquals("BR-TAG-001", rejected(Tags.check("x".repeat(31), "#1565C0", emptySet())).first)
    }

    @Test
    fun `AC-TAG-004-01 delete unused`() {
        assertIs<RuleResult.Ok<*>>(Tags.checkDelete(TagReferences(0, 0, emptyList())))
    }

    @Test
    fun `AC-TAG-004-02 in use by a budget`() {
        assertEquals("BR-TAG-002" to "in_use", rejected(Tags.checkDelete(TagReferences(0, 0, listOf("Holidays")))))
        assertEquals("BR-TAG-002" to "in_use", rejected(Tags.checkDelete(TagReferences(1, 0, emptyList()))))
    }

    @Test
    fun `AC-TAG-004-04 only deleted transactions`() {
        // Deleted transactions are not counted by the caller: nothing references the tag.
        assertIs<RuleResult.Ok<*>>(Tags.checkDelete(TagReferences(transactions = 0, plannedPayments = 0, budgetNames = emptyList())))
    }

    @Test
    fun `AC-TAG-002-02 alphabetical`() {
        assertEquals(listOf("Family", "Trip", "Work"), Tags.sorted(listOf("Work", "Family", "Trip")) { it })
        assertEquals(listOf("árbol", "Bus"), Tags.sorted(listOf("Bus", "árbol")) { it })
    }
}
