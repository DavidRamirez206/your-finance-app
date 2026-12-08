package com.yourfinanceapp.rules.category

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.icon.IconCatalog
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Deleting, hiding and choosing categories (FR-CAT-005 to FR-CAT-009). */
class CategoryCatalogTest {
    private val today = LocalDate.parse("2026-03-10")

    @Test
    fun `AC-CAT-006-01 delete unused`() {
        assertIs<RuleResult.Ok<Unit>>(Categories.checkDelete(CategoryReferences()))
    }

    @Test
    fun `AC-CAT-006-02 used by a deleted transaction`() {
        // The count includes deleted transactions: the detail suggests hiding.
        val refused = assertIs<RuleResult.Rejected>(Categories.checkDelete(CategoryReferences(transactions = 1)))
        assertEquals("BR-CAT-004" to "in_use", refused.violation.ruleId to refused.violation.detail)
    }

    @Test
    fun `AC-CAT-006-03 has subcategories`() {
        val refused = assertIs<RuleResult.Rejected>(Categories.checkDelete(CategoryReferences(subcategories = 2)))
        assertEquals("has_subcategories", refused.violation.detail)
    }

    @Test
    fun `AC-CAT-005-01 not offered when hidden`() {
        assertEquals(false, Categories.offered("expense", visible = false, parentVisible = null, categoryType = "expense"))
        // Its subcategories, though visible themselves.
        assertEquals(false, Categories.offered("expense", visible = true, parentVisible = false, categoryType = "expense"))
        assertEquals("BR-CAT-006", assertIs<RuleResult.Rejected>(Categories.checkVisibility(true, parentVisible = false)).violation.ruleId)
    }

    @Test
    fun `AC-CAT-007-01 most frequent`() {
        fun uses(id: String, count: Int, date: String) = List(count) { CategoryUse(id, LocalDate.parse(date)) }
        val all = uses("groceries", 12, "2026-03-01") + uses("taxi", 8, "2026-02-20") + uses("fuel", 5, "2026-03-02") +
            uses("internet", 3, "2026-01-15") + uses("pharmacy", 2, "2026-02-01") + uses("hobbies", 1, "2026-03-09") +
            uses("taxi", 20, "2025-11-10")
        val offered = setOf("groceries", "taxi", "fuel", "internet", "pharmacy", "hobbies")
        assertEquals(listOf("groceries", "taxi", "fuel", "internet", "pharmacy"), Categories.mostFrequent(all, offered, today))
    }

    @Test
    fun `BR-CAT-005 ties by most recent use, only offered ones`() {
        val uses = listOf(CategoryUse("a", LocalDate.parse("2026-03-01")), CategoryUse("b", LocalDate.parse("2026-03-05")), CategoryUse("hidden", today))
        assertEquals(listOf("b", "a"), Categories.mostFrequent(uses, setOf("a", "b"), today))
    }

    @Test
    fun `AC-CAT-007-02 only matching type`() {
        assertEquals(false, Categories.offered("income", visible = true, parentVisible = null, categoryType = "expense"))
        assertEquals(true, Categories.offered("income", visible = true, parentVisible = null, categoryType = "income"))
    }

    @Test
    fun `AC-CAT-009-01 catalog by theme`() {
        assertTrue(IconCatalog.categoryIcons.size >= 120)
        assertTrue(IconCatalog.categoryThemes.size >= 10)
        assertEquals(IconCatalog.categoryIcons.size, IconCatalog.categoryIcons.toSet().size)
    }

    @Test
    fun `AC-CAT-009-03 theme version`() {
        assertTrue(IconCatalog.categoryIcons.all { IconCatalog.resourceName(it, feminine = true) == it + "_feminine" })
        assertEquals("cat_food_groceries", IconCatalog.resourceName("cat_food_groceries", feminine = false))
    }
}
