package com.yourfinanceapp.rules.shopping

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.SafeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ShoppingListsTest {
    private val currencies = setOf("COP", "USD")

    private fun rule(result: RuleResult<*>): String = (result as RuleResult.Rejected).violation.ruleId

    @Test
    fun `AC-SHP-001-01 create a list with items`() {
        val list = ShoppingLists.checkList(" Market ", null, "cop", currencies)
        assertEquals(ListFields("Market", null, "COP"), (list as RuleResult.Ok).value)
        val items = listOf("Rice" to 450_000L, "Eggs" to 1_500_000L).map { ShoppingLists.checkItem(it.first, it.second) }
        assertEquals(2, items.count { it is RuleResult.Ok })
    }

    @Test
    fun `AC-SHP-001-02 price zero allowed and negative rejected`() {
        assertEquals(ItemFields("Free sample", 0), (ShoppingLists.checkItem("Free sample", 0) as RuleResult.Ok).value)
        assertEquals("BR-SHP-005", rule(ShoppingLists.checkItem("Free sample", -100)))
        assertEquals("BR-SHP-005", rule(ShoppingLists.checkItem("Too much", 100_000_000_000)))
        assertIs<RuleResult.Ok<*>>(ShoppingLists.checkItem("Max", 99_999_999_999))
    }

    @Test
    fun `AC-SHP-001-03 item name of 51 characters is rejected`() {
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkItem("a".repeat(51), 100)))
        assertIs<RuleResult.Ok<*>>(ShoppingLists.checkItem("a".repeat(50), 100))
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkItem("  ", 100)))
    }

    @Test
    fun `AC-SHP-003-03 empty list name is rejected`() {
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkList("", null, "COP", currencies)))
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkList("a".repeat(31), null, "COP", currencies)))
    }

    @Test
    fun `BR-SHP-001 description and currency`() {
        val list = ShoppingLists.checkList("Party", "  Saturday  ", "USD", currencies)
        assertEquals("Saturday", (list as RuleResult.Ok).value.description)
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkList("Party", "a".repeat(501), "USD", currencies)))
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkList("Party", null, "EUR", currencies)))
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkList("Party", null, null, currencies)))
        assertEquals("BR-SHP-001", rule(ShoppingLists.checkList("Party", null, " ", currencies)))
        assertEquals(SafeText.RULE, rule(ShoppingLists.checkList("Party", "<b>x</b>", "USD", currencies)))
    }

    @Test
    fun `AC-SHP-003-02 a member cannot change the list`() {
        assertEquals("BR-SHP-002", rule(ShoppingLists.checkEditList(ListRole.MEMBER)))
        assertEquals("BR-SHP-002", rule(ShoppingLists.checkEditList(ListRole.NONE)))
        assertIs<RuleResult.Ok<*>>(ShoppingLists.checkEditList(ListRole.OWNER))
    }

    @Test
    fun `AC-SHP-003-01 owner and members edit items, nobody else`() {
        assertIs<RuleResult.Ok<*>>(ShoppingLists.checkEditItems(ListRole.MEMBER))
        assertIs<RuleResult.Ok<*>>(ShoppingLists.checkEditItems(ListRole.OWNER))
        assertEquals("BR-SHP-002", rule(ShoppingLists.checkEditItems(ListRole.NONE)))
    }

    @Test
    fun `AC-SHP-005-01 total and remaining`() {
        val totals = ShoppingLists.totals(listOf(PricedItem(450_000, true), PricedItem(1_500_000, false)))
        assertEquals(ListTotals(1_950_000, 1_500_000), totals)
        assertEquals(ListTotals(0, 0), ShoppingLists.totals(emptyList()))
        assertEquals(199_999_999_998, ShoppingLists.totals(List(2) { PricedItem(99_999_999_999, false) }).totalMinor)
    }

    @Test
    fun `AC-SHP-003-05 BR-SHP-006 a list holds at most 50 items`() {
        assertIs<RuleResult.Ok<Unit>>(ShoppingLists.checkRoomFor(49))
        assertEquals("BR-SHP-006", (ShoppingLists.checkRoomFor(50) as RuleResult.Rejected).violation.ruleId)
        assertIs<RuleResult.Ok<Unit>>(ShoppingLists.checkRoomFor(0, 50))
        assertIs<RuleResult.Rejected>(ShoppingLists.checkRoomFor(0, 51))
    }
}
