package com.yourfinanceapp.rules.currency

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OfferedCurrenciesTest {
    @Test
    fun `DEC-163 the country suggests its currency only when the app offers it`() {
        assertEquals("COP", OfferedCurrencies.suggestedFor("CO"))
        assertEquals("EUR", OfferedCurrencies.suggestedFor("es"))
        assertEquals("USD", OfferedCurrencies.suggestedFor("EC"))
        assertNull(OfferedCurrencies.suggestedFor("PE"))
        assertNull(OfferedCurrencies.suggestedFor("AQ"))
        assertNull(OfferedCurrencies.suggestedFor("ZZZ"))
        assertNull(OfferedCurrencies.suggestedFor("1!"))
        assertNull(OfferedCurrencies.suggestedFor(null))
    }

    @Test
    fun `BR-CUR-003 offered currencies are unique ISO codes with names in both languages`() {
        val codes = OfferedCurrencies.all.map { it.code }
        assertEquals(codes.distinct(), codes)
        assertEquals(31, codes.size)
        assertEquals("Peso colombiano", OfferedCurrencies.of(" cop ")!!.name("es"))
        assertEquals("Colombian peso", OfferedCurrencies.of("COP")!!.name("en"))
        assertNull(OfferedCurrencies.of("PEN"))
    }
}
