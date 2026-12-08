package com.yourfinanceapp.rules.text

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchTest {
    private fun search(items: List<String>, query: String) = Search.filter(items, query) { listOf(it) }

    @Test
    fun `AC-XCT-003-01 the typed text as a whole`() {
        assertEquals(listOf("Family trip"), search(listOf("Family trip", "Trip family", "Trip"), "family  trip"))
    }

    @Test
    fun `AC-XCT-003-02 accents and case ignored`() {
        assertEquals(listOf("Educación"), search(listOf("Educación", "Salud"), "EDUCACION"))
    }

    @Test
    fun `BR-XCT-012 words together and in order, list order kept, empty query matches all`() {
        val names = listOf("Luis Gómez", "Gómez Luis", "Luis Ana")
        assertEquals(listOf("Luis Gómez"), search(names, " luis go "))
        assertEquals(listOf("Luis Gómez", "Gómez Luis", "Luis Ana"), search(names, "luis"))
        assertEquals(names, search(names, "   "))
    }

    @Test
    fun `AC-ACC-007-01 the typed text as a whole`() {
        assertEquals(listOf("Bank checking"), search(listOf("Bank savings", "Wallet", "Bank checking"), "bank ch"))
    }

    @Test
    fun `AC-TRX-014-01 the typed text as a whole`() {
        assertEquals(listOf("taxi airport"), search(listOf("taxi airport", "airport taxi", "coffee"), "taxi air"))
    }

    @Test
    fun `AC-CAT-007-04 search`() {
        assertEquals(listOf("Books, audio, subscriptions"), search(listOf("TV, streaming", "Books, audio, subscriptions"), "audio, sub"))
    }
}
