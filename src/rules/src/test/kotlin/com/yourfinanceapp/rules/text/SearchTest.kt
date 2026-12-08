package com.yourfinanceapp.rules.text

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchTest {
    private val names = listOf("Ana Pérez", "Luis Ana", "Luis Gómez", "Marta Ruiz")

    @Test
    fun `BR-XCT-012 any word, without case or accents, more words first`() {
        assertEquals(listOf("Ana Pérez", "Luis Ana"), Search.filter(names, "ana") { listOf(it) })
        assertEquals(listOf("Ana Pérez"), Search.filter(names, "PEREZ") { listOf(it) })
        assertEquals(listOf("Luis Ana", "Ana Pérez", "Luis Gómez"), Search.filter(names, "luis ana") { listOf(it) })
        assertEquals(names, Search.filter(names, "  ") { listOf(it) })
    }
}
