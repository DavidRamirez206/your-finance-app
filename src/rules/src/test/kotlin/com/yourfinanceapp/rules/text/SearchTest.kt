package com.yourfinanceapp.rules.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchTest {
    private fun search(items: List<String>, query: String) = Search.filter(items, query) { listOf(it) }

    private val tags = listOf("Takeaway Ljubljana", "Takeaway", "Ljubljana")

    @Test
    fun `AC-XCT-003-01 fragment anywhere in the text`() {
        assertEquals(listOf("Akira", "Takeaway", "Breakfast"), search(listOf("Akira", "Takeaway", "Breakfast", "Trip"), "ak"))
    }

    @Test
    fun `AC-XCT-003-02 accents and case ignored`() {
        assertEquals(listOf("cafe"), search(listOf("cafe", "Tea"), "CAFÉ"))
        assertEquals(listOf("Café"), search(listOf("Café", "Tea"), "cafe"))
        assertEquals(listOf("Educación"), search(listOf("Educación", "Salud"), "EDUCACION"))
    }

    @Test
    fun `AC-XCT-003-03 every fragment, in any order`() {
        assertEquals(listOf("Takeaway Ljubljana"), search(tags, "ak lj"))
        assertEquals(listOf("Takeaway Ljubljana"), search(tags, "lj ak"))
    }

    @Test
    fun `AC-XCT-003-04 repeated spaces ignored`() {
        assertEquals(listOf("Takeaway Ljubljana"), search(tags, "ak  lj"))
        assertEquals(listOf("Takeaway Ljubljana"), search(tags, " ak lj "))
        assertEquals(listOf("ak", "lj"), Search.fragments("  AK \t lj  "))
    }

    @Test
    fun `AC-XCT-003-05 a fragment without matches`() {
        assertEquals(emptyList(), search(tags, "ak zz"))
    }

    @Test
    fun `BR-XCT-012 one character searches, empty query matches all, list order kept`() {
        assertEquals(listOf("Takeaway Ljubljana", "Takeaway"), search(tags, "y"))
        assertEquals(tags, search(tags, "   "))
        assertEquals(emptyList(), Search.fragments(""))
    }

    @Test
    fun `BR-XCT-012 each fragment may be in a different field`() {
        assertTrue(Search.matches("air taxi", listOf("taxi", null, "Airport")))
        assertFalse(Search.matches("air taxi", listOf("taxi", null)))
    }

    @Test
    fun `AC-ACC-007-01 every fragment`() {
        assertEquals(listOf("Bank checking"), search(listOf("Bank savings", "Wallet", "Bank checking"), "ch bank"))
    }

    @Test
    fun `AC-TRX-014-01 fragments across fields`() {
        val expenses = listOf(listOf("taxi", "Airport"), listOf("taxi"), listOf("coffee"))
        assertEquals(listOf(listOf("taxi", "Airport")), Search.filter(expenses, "air taxi") { it })
    }

    @Test
    fun `AC-CAT-007-04 search by fragments`() {
        assertEquals(listOf("Books, audio, subscriptions"), search(listOf("TV, streaming", "Books, audio, subscriptions"), "audio, sub"))
    }
}
