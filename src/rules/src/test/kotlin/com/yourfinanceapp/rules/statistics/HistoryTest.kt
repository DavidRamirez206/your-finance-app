package com.yourfinanceapp.rules.statistics

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class HistoryTest {
    private val bogota = ZoneId.of("America/Bogota")
    private fun at(text: String) = Instant.parse(text)
    private fun d(text: String) = LocalDate.parse(text)

    @Test
    fun `AC-STA-016-02 the limit in force at the end of each day`() {
        val changes = listOf(LimitChange(at("2026-02-01T15:00:00Z"), 100_000_000), LimitChange(at("2026-03-02T18:00:00Z"), 200_000_000))
        val days = listOf(d("2026-03-01"), d("2026-03-02"), d("2026-03-03"))
        val limits = days.map { CreditLimits.limitOn(it, bogota, changes, 200_000_000) }
        assertEquals(listOf(100_000_000L, 200_000_000L, 200_000_000L), limits)
        val result = Credit.cardUtilization(limits.map { CardDay(50_000_000, it) })!!
        assertEquals(BigDecimal("33.33"), result.average.setScale(2, RoundingMode.HALF_UP))
        assertEquals(BigDecimal("50.00"), result.maximum.setScale(2, RoundingMode.HALF_UP))
    }

    @Test
    fun `AC-STA-016-03 a day before the first record uses the current limit`() {
        val changes = listOf(LimitChange(at("2026-03-10T15:00:00Z"), 100_000_000))
        assertEquals(200_000_000, CreditLimits.limitOn(d("2026-03-05"), bogota, changes, 200_000_000))
        assertEquals(200_000_000, CreditLimits.limitOn(d("2026-03-05"), bogota, emptyList(), 200_000_000))
        // A change at 11 pm in Bogotá is already 4 am UTC of the next day: it counts for its local day.
        val late = listOf(LimitChange(at("2026-03-11T04:00:00Z"), 300_000_000))
        assertEquals(300_000_000, CreditLimits.limitOn(d("2026-03-10"), bogota, late, 200_000_000))
    }

    @Test
    fun `DEC-164 a limit change has the same id wherever it is computed`() {
        val time = at("2026-03-02T18:00:00.123Z")
        assertEquals(CreditLimits.changeId("acc-1", time), CreditLimits.changeId("acc-1", time))
        assertNotEquals(CreditLimits.changeId("acc-1", time), CreditLimits.changeId("acc-2", time))
        assertNotEquals(CreditLimits.changeId("acc-1", time), CreditLimits.changeId("acc-1", time.plusMillis(1)))
    }

    @Test
    fun `AC-STA-021-03 debts as they stood on each day`() {
        // Luis: 300,000.00 on March 1, repaid 100,000.00 on March 10; today 200,000.00.
        val luis = { day: LocalDate -> DebtHistory.outstandingAt(day, bogota, at("2026-03-01T15:00:00Z"), 20_000_000, listOf(DebtDelta(at("2026-03-10T15:00:00Z"), -10_000_000))) }
        // Eva: linked, 50,000.00 on March 12, adjusted +20,000.00 on March 20; today 70,000.00.
        val eva = { day: LocalDate -> DebtHistory.outstandingAt(day, bogota, at("2026-03-12T15:00:00Z"), 7_000_000, listOf(DebtDelta(at("2026-03-20T15:00:00Z"), 2_000_000))) }
        assertEquals(listOf(30_000_000L, 25_000_000L, 27_000_000L), listOf("2026-03-05", "2026-03-15", "2026-03-25").map { d(it) }.map { luis(it) + eva(it) })
    }

    @Test
    fun `AC-STA-021-03 a debt not created yet counts 0 and never goes below 0`() {
        assertEquals(0, DebtHistory.outstandingAt(d("2026-03-01"), bogota, at("2026-03-02T15:00:00Z"), 5_000, emptyList()))
        assertEquals(0, DebtHistory.outstandingAt(d("2026-03-05"), bogota, at("2026-03-01T15:00:00Z"), 0, listOf(DebtDelta(at("2026-03-10T15:00:00Z"), 5_000))))
    }
}
