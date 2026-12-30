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
    private val equal = PlanTerms(BigDecimal("0.02"))
    private val down = PlanTerms(BigDecimal("0.02"), PlanMethod.CONSTANT_PRINCIPAL)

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
    fun `AC-ACC-014-01 installments that go down`() {
        val plan = Amortization.card(120_000_000, 3, down.copy(monthlyRate = Rates.monthly(BigDecimal("24"), RateType.NAMV)), d("2026-01-15"))
        assertEquals(listOf(42_400_000L, 41_600_000L, 40_800_000L), plan.map { it.amountMinor })
        assertEquals(listOf(2_400_000L, 1_600_000L, 800_000L), plan.map { it.interestMinor })
        assertEquals(listOf(d("2026-02-15"), d("2026-03-15"), d("2026-04-15")), plan.map { it.dueDate })
    }

    @Test
    fun `AC-ACC-014-02 rounding absorbed by the last installment`() {
        val plan = Amortization.card(10_000_000, 3, down, d("2026-01-15"))
        assertEquals(listOf(3_333_333L, 3_333_333L, 3_333_334L), plan.map { it.principalMinor })
        assertEquals(listOf(200_000L, 133_333L, 66_667L), plan.map { it.interestMinor })
    }

    @Test
    fun `AC-TRX-032-03 one installment with interest costs a month`() {
        for (terms in listOf(equal, down, equal.copy(firstInterestFree = true))) {
            assertEquals(listOf(Installment(1, d("2026-02-15"), 120_000_000, 2_400_000)), Amortization.card(120_000_000, 1, terms, d("2026-01-15")))
        }
    }

    @Test
    fun `AC-ACC-014-11 the installments of a card are the same every month`() {
        val plan = Amortization.card(60_000_000, 6, equal, d("2026-01-15"))
        assertEquals(List(5) { 10_711_549L } + 10_711_546L, plan.map { it.amountMinor })
        assertEquals(9_511_549L to 1_200_000L, plan.first().principalMinor to plan.first().interestMinor)
        assertEquals(4_269_291L, plan.sumOf { it.interestMinor })
        assertEquals(60_000_000L, plan.sumOf { it.principalMinor })
        assertEquals(listOf(1, 2, 3, 4, 5, 6), plan.map { it.number })
        assertEquals(d("2026-02-15") to d("2026-07-15"), plan.first().dueDate to plan.last().dueDate)
    }

    @Test
    fun `AC-ACC-014-12 the first payment has no interest and the second one has that of both`() {
        val usual = Amortization.card(60_000_000, 6, equal, d("2026-01-15"))
        val plan = Amortization.card(60_000_000, 6, equal.copy(firstInterestFree = true), d("2026-01-15"))
        assertEquals(9_511_549L to 0L, plan[0].amountMinor to plan[0].interestMinor)
        assertEquals(11_911_549L to 2_209_769L, plan[1].amountMinor to plan[1].interestMinor)
        assertEquals(usual.drop(2), plan.drop(2))
        assertEquals(usual.map { it.principalMinor }, plan.map { it.principalMinor })
        assertEquals(4_269_291L, plan.sumOf { it.interestMinor })
    }

    @Test
    fun `BR-ACC-013 free of interest, each one is what is owed divided by their number, whatever the card does`() {
        for (terms in listOf(PlanTerms(BigDecimal.ZERO), PlanTerms(BigDecimal.ZERO, PlanMethod.CONSTANT_PRINCIPAL), PlanTerms(BigDecimal.ZERO, firstInterestFree = true))) {
            assertEquals(listOf(3_333_333L to 0L, 3_333_333L to 0L, 3_333_334L to 0L), Amortization.card(10_000_000, 3, terms, d("2026-01-15")).map { it.principalMinor to it.interestMinor })
        }
    }

    @Test
    fun `AC-ACC-014-04 EA converted to monthly`() {
        for (terms in listOf(equal, down)) {
            val plan = Amortization.card(100_000_000, 2, terms.copy(monthlyRate = Rates.monthly(BigDecimal("26.82"), RateType.EA)), d("2026-01-15"))
            assertEquals(1_999_720L, plan.first().interestMinor)
        }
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
