package com.yourfinanceapp.rules.interest

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InterestRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private fun percent(rate: BigDecimal, decimals: Int) = rate.movePointRight(2).setScale(decimals, RoundingMode.HALF_UP)

    @Test
    fun `AC-ACC-011-01 EA rate converted to monthly`() {
        assertEquals(BigDecimal("1.9997"), percent(Rates.monthly(BigDecimal("26.82"), RateType.EA), 4))
    }

    @Test
    fun `AC-ACC-012-03 MV is already monthly`() {
        assertEquals(BigDecimal("1.50"), percent(Rates.monthly(BigDecimal("1.50"), RateType.MV), 2))
    }

    @Test
    fun `AC-ACC-015-03 NAMV converted`() {
        assertEquals(BigDecimal("1.00"), percent(Rates.monthly(BigDecimal("12"), RateType.NAMV), 2))
    }

    @Test
    fun `AC-ACC-014-01 constant principal with interest`() {
        val plan = Amortization.constantPrincipal(120_000_000, 3, Rates.monthly(BigDecimal("24"), RateType.NAMV), d("2026-01-15"))
        assertEquals(listOf(42_400_000L, 41_600_000L, 40_800_000L), plan.map { it.amountMinor })
        assertEquals(listOf(2_400_000L, 1_600_000L, 800_000L), plan.map { it.interestMinor })
        assertEquals(listOf(d("2026-02-15"), d("2026-03-15"), d("2026-04-15")), plan.map { it.dueDate })
    }

    @Test
    fun `AC-ACC-014-02 rounding absorbed by the last installment`() {
        val plan = Amortization.constantPrincipal(10_000_000, 3, BigDecimal("0.02"), d("2026-01-15"))
        assertEquals(listOf(3_333_333L, 3_333_333L, 3_333_334L), plan.map { it.principalMinor })
        assertEquals(listOf(200_000L, 133_333L, 66_667L), plan.map { it.interestMinor })
    }

    @Test
    fun `AC-TRX-032-03 one installment with interest costs a month`() {
        assertEquals(listOf(Installment(1, d("2026-02-15"), 120_000_000, 2_400_000)), Amortization.constantPrincipal(120_000_000, 1, BigDecimal("0.02"), d("2026-01-15")))
    }

    @Test
    fun `AC-ACC-014-04 EA converted to monthly`() {
        val plan = Amortization.constantPrincipal(100_000_000, 2, Rates.monthly(BigDecimal("26.82"), RateType.EA), d("2026-01-15"))
        assertEquals(1_999_720L, plan.first().interestMinor)
    }

    @Test
    fun `AC-ACC-015-01 fixed installment`() {
        val plan = Amortization.fixedInstallment(1_000_000_000, 12, Rates.monthly(BigDecimal("1"), RateType.MV), d("2026-01-10"))
        assertTrue(plan.dropLast(1).all { it.amountMinor == 88_848_789L })
        assertEquals(88_848_785L, plan.last().amountMinor)
        assertEquals(10_000_000L, plan.first().interestMinor)
        assertEquals(78_848_789L, plan.first().principalMinor)
        assertEquals(1_000_000_000L, plan.sumOf { it.principalMinor })
    }

    @Test
    fun `AC-ACC-015-02 zero rate`() {
        val plan = Amortization.fixedInstallment(1_000_000_000, 12, BigDecimal.ZERO, d("2026-01-10"))
        assertTrue(plan.dropLast(1).all { it.amountMinor == 83_333_333L })
        assertEquals(83_333_337L, plan.last().amountMinor)
    }
}
