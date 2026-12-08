package com.yourfinanceapp.rules.currency

import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CurrencyRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private fun table(vararg rates: Pair<String, String>) = RateTable(rates.associate { it.first to BigDecimal(it.second) })
    private fun assertRate(expected: String, actual: BigDecimal?) =
        assertEquals(0, BigDecimal(expected).compareTo(actual), "expected $expected but was $actual")

    @Test
    fun `AC-CUR-003-01 rate and inverse rate rounded to six decimals`() {
        // 1 EUR = 4,400.00 COP
        val rate = table("COP" to "4048", "EUR" to "0.92").rate("EUR", "COP")
        assertRate("4400", rate)
        assertEquals(BigDecimal("0.000227"), Conversion.inverseRate(rate!!))
    }

    @Test
    fun `AC-CUR-005-02 effective rate of an adjusted transfer`() {
        // 10.00 USD credited as 39,500.00 COP
        assertRate("3950", Conversion.effectiveRate(sourceMinor = 1_000, destinationMinor = 3_950_000))
    }

    @Test
    fun `AC-CUR-006-01 flow at its date's rate`() {
        val history = RateHistory(
            mapOf(d("2026-01-10") to table("COP" to "4000"), d("2026-03-10") to table("COP" to "4500")),
        )
        val rate = history.rate("USD", "COP", d("2026-01-10"))!!
        assertEquals(40_000_000L, Conversion.convert(10_000, rate)) // 100.00 USD → 400,000.00 COP
    }

    @Test
    fun `AC-CUR-006-02 balance at today's rate`() {
        val history = RateHistory(
            mapOf(d("2026-01-31") to table("COP" to "4100"), d("2026-03-10") to table("COP" to "4500")),
        )
        assertEquals(45_000_000L, Conversion.convert(10_000, history.latestRate("USD", "COP")!!))
    }

    @Test
    fun `AC-CUR-006-03 historical balance at that day's rate`() {
        val history = RateHistory(
            mapOf(d("2026-01-31") to table("COP" to "4100"), d("2026-03-10") to table("COP" to "4500")),
        )
        assertEquals(41_000_000L, Conversion.convert(10_000, history.rate("USD", "COP", d("2026-01-31"))!!))
    }

    @Test
    fun `AC-CUR-007-02 historical flow converted to the new local currency with its date's rate`() {
        val rate = table("COP" to "4000").rate("COP", "USD")!!
        assertEquals(1_000L, Conversion.convert(4_000_000, rate)) // 40,000.00 COP → 10.00 USD
    }

    @Test
    fun `BR-CUR-002 a date without rate uses the latest earlier rate`() {
        // Friday's rate serves the weekend; nothing exists before the first stored date.
        val history = RateHistory(mapOf(d("2026-03-06") to table("COP" to "4000"), d("2026-03-09") to table("COP" to "4050")))
        assertRate("4000", history.rate("USD", "COP", d("2026-03-08")))
        assertRate("4050", history.rate("USD", "COP", d("2026-03-09")))
        assertNull(history.rate("USD", "COP", d("2026-03-05")))
    }

    @Test
    fun `BR-CUR-002 rate between two foreign currencies goes through the cross rate`() {
        val rates = table("COP" to "4000", "EUR" to "0.8")
        assertRate("0.8", rates.rate("USD", "EUR"))
        assertRate("1.25", rates.rate("EUR", "USD"))
        assertRate("1", rates.rate("EUR", "EUR"))
        assertNull(rates.rate("USD", "JPY"))
    }

    @Test
    fun `BR-XCT-003 conversion rounds half away from zero only at the end`() {
        assertEquals(3_987_456L, Conversion.convert(1_000, BigDecimal("3987.456")))
        assertEquals(1L, Conversion.convert(1, BigDecimal("0.5")))
        assertEquals(-1L, Conversion.convert(-1, BigDecimal("0.5")))
    }
}
