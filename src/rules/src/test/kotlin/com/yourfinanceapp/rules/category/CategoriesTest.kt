package com.yourfinanceapp.rules.category

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.TextKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CategoriesTest {
    private fun rule(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private val siblings = setOf(TextKey.of("Public transport"))

    @Test
    fun `AC-CAT-004-01 rename an own category`() {
        val change = assertIs<RuleResult.Ok<CategoryChange>>(Categories.checkEdit(false, "none", "  Ride apps ", "want", "cat_transport_taxi", siblings)).value
        assertEquals(CategoryChange("Ride apps", "want", "cat_transport_taxi"), change)
        assertEquals("BR-CAT-003", rule(Categories.checkEdit(false, "none", " ", "none", "i", siblings)))
        assertEquals("BR-CAT-003", rule(Categories.checkEdit(false, "none", "A".repeat(31), "none", "i", siblings)))
        assertEquals("BR-CAT-001", rule(Categories.checkEdit(false, "none", "Rides", "luxury", "i", siblings)))
    }

    @Test
    fun `AC-CAT-004-02 rename to a sibling's name`() {
        assertEquals("BR-CAT-003", rule(Categories.checkEdit(false, "none", "públic TRANSPORT", "none", "i", siblings)))
    }

    @Test
    fun `AC-CAT-003-06 default names count in both languages`() {
        // Siblings under "Food & drinks": the default "Groceries" / "Comestibles" and the own "Mercado".
        val keys = Categories.siblingKeys(listOf("Mercado"), listOf("Groceries", "Comestibles"))
        assertEquals("BR-CAT-003", rule(Categories.checkCreate("comestibles", "none", "i", keys)))
        assertEquals("BR-CAT-003", rule(Categories.checkCreate("GROCERIES", "none", "i", keys)))
        assertEquals("BR-CAT-003", rule(Categories.checkCreate("mércado", "none", "i", keys)))
        assertEquals(NewCategory("Pet food", "need", "i"), assertIs<RuleResult.Ok<NewCategory>>(Categories.checkCreate(" Pet food ", "need", "i", keys)).value)
        assertEquals("BR-CAT-003", rule(Categories.checkEdit(false, "none", "Comestibles", "none", "i", keys)))
    }

    @Test
    fun `AC-CAT-003-02 no third level`() {
        assertEquals("BR-CAT-002", rule(Categories.checkCreate("Snacks", "none", "i", emptySet(), parentIsTopLevel = false)))
        assertEquals("BR-CAT-008", rule(Categories.checkCreate("Snacks", "none", "i", emptySet(), parentHasSameType = false)))
    }

    @Test
    fun `AC-CAT-004-04 a default category is never edited, not even its icon`() {
        assertEquals("BR-CAT-009", rule(Categories.checkEdit(true, "need", null, "need", "cat_transport_bus", siblings)))
    }

    @Test
    fun `AC-CAT-004-05 name and nature of a default are fixed`() {
        assertEquals("BR-CAT-009", rule(Categories.checkEdit(true, "need", "Ride apps", "need", "i", siblings)))
        assertEquals("BR-CAT-009", rule(Categories.checkEdit(true, "need", null, "want", "i", siblings)))
    }

    @Test
    fun `AC-CAT-006-05 a default category is never deleted`() {
        assertEquals("BR-CAT-009", rule(Categories.checkDelete(CategoryReferences(0, 0, 0, 0), isDefault = true)))
        assertIs<RuleResult.Ok<Unit>>(Categories.checkDelete(CategoryReferences(0, 0, 0, 0)))
    }
}
