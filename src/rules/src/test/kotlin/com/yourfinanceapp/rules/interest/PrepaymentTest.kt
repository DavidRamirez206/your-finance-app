package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.RuleResult
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrepaymentTest {
    private val start = LocalDate.parse("2026-01-15")
    private val today = LocalDate.parse("2026-02-01")
    private val two = BigDecimal("0.020000000000")
    private val one = BigDecimal("0.010000000000")

    /** 1,200,000.00 in 12 installments at 2 % a month on a card. */
    private val purchase = Amortization.constantPrincipal(1_200_000_00, 12, two, start)

    /** 10,000,000.00 in 12 months at 1 % a month. */
    private val loan = Amortization.fixedInstallment(10_000_000_00, 12, one, start)

    private fun refusal(result: RuleResult<Long>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-ACC-024-01 a card purchase paid ahead with fewer installments ends sooner`() {
        val outcome = Prepayment.apply(purchase, 400_000_00, PrepayMode.FEWER, PlanMethod.CONSTANT_PRINCIPAL, two)
        assertEquals(purchase.take(8).map { it.dueDate }, outcome.installments.map { it.dueDate })
        assertTrue(outcome.installments.all { it.principalMinor == 100_000_00L })
        assertEquals(listOf(16_000_00L, 2_000_00L), listOf(outcome.installments.first().interestMinor, outcome.installments.last().interestMinor))
        // Interest: 24,000 + 22,000 + … + 2,000 = 156,000; then 16,000 + … + 2,000 = 72,000.
        assertEquals(84_000_00L, outcome.savedInterestMinor)
    }

    @Test
    fun `AC-ACC-024-02 a card purchase paid ahead with lower installments keeps their number`() {
        val outcome = Prepayment.apply(purchase, 600_000_00, PrepayMode.LOWER, PlanMethod.CONSTANT_PRINCIPAL, two)
        assertEquals(purchase.map { it.dueDate }, outcome.installments.map { it.dueDate })
        assertTrue(outcome.installments.all { it.principalMinor == 50_000_00L })
        assertEquals(12_000_00L, outcome.installments.first().interestMinor)
        assertEquals(78_000_00L, outcome.savedInterestMinor)
    }

    @Test
    fun `AC-ACC-024-03 a loan paid ahead keeps its installment and ends sooner, or lowers it`() {
        val fewer = Prepayment.apply(loan, 3_000_000_00, PrepayMode.FEWER, PlanMethod.FIXED_INSTALLMENT, one)
        assertEquals(888_487_89L, loan.first().amountMinor)
        assertEquals(9, fewer.installments.size)
        assertTrue(fewer.installments.dropLast(1).all { it.amountMinor == 888_487_89L })
        assertTrue(fewer.installments.last().amountMinor <= 888_487_89L)
        val lower = Prepayment.apply(loan, 3_000_000_00, PrepayMode.LOWER, PlanMethod.FIXED_INSTALLMENT, one)
        assertEquals(12, lower.installments.size)
        assertEquals(Amortization.fixedInstallment(7_000_000_00, 12, one, start).map { it.principalMinor to it.interestMinor }, lower.installments.map { it.principalMinor to it.interestMinor })
        // Ending sooner always saves more.
        assertTrue(fewer.savedInterestMinor > lower.savedInterestMinor && lower.savedInterestMinor > 0)
        for (outcome in listOf(fewer, lower)) assertEquals(7_000_000_00L, outcome.installments.sumOf { it.principalMinor })
    }

    @Test
    fun `AC-ACC-024-04 paying everything leaves no installments and saves all their interest`() {
        for (mode in PrepayMode.entries) {
            val outcome = Prepayment.apply(loan, 10_000_000_00, mode, PlanMethod.FIXED_INSTALLMENT, one)
            assertEquals(emptyList(), outcome.installments)
            assertEquals(loan.sumOf { it.interestMinor }, outcome.savedInterestMinor)
        }
    }

    @Test
    fun `AC-ACC-024-05 what cannot be paid ahead`() {
        assertEquals("BR-ACC-029" to "nothing_pending", refusal(Prepayment.check(emptyList(), 100, today)))
        assertEquals("BR-ACC-029" to "overdue", refusal(Prepayment.check(purchase, 100, LocalDate.parse("2026-02-16"))))
        assertEquals("BR-ACC-029" to "above_pending", refusal(Prepayment.check(purchase, 1_200_000_01, today)))
        assertTrue(Prepayment.check(purchase, 0, today) is RuleResult.Rejected)
        // On its due date an installment is not overdue yet, and everything pending can be paid.
        assertEquals(RuleResult.ok(1_200_000_00L), Prepayment.check(purchase, 1_200_000_00, LocalDate.parse("2026-02-15")))
    }

    @Test
    fun `BR-ACC-029 any amount and mode leave exactly what is owed, on the first dates of the plan`() {
        val tiny = Amortization.constantPrincipal(10, 48, two, start)
        val plans = listOf(
            Triple(purchase.drop(5), PlanMethod.CONSTANT_PRINCIPAL, two), Triple(loan.drop(11), PlanMethod.FIXED_INSTALLMENT, one),
            Triple(loan.drop(3), PlanMethod.FIXED_INSTALLMENT, one), Triple(tiny, PlanMethod.CONSTANT_PRINCIPAL, two),
            Triple(Amortization.fixedInstallment(1_000_01, 7, BigDecimal.ZERO, start), PlanMethod.FIXED_INSTALLMENT, BigDecimal.ZERO),
        )
        for ((pending, method, rate) in plans) for (mode in PrepayMode.entries) {
            val total = pending.sumOf { it.principalMinor }
            for (amount in listOf(1L, total / 3, total / 2, total - 1).filter { it > 0 }) {
                val left = Prepayment.apply(pending, amount, mode, method, rate).installments
                assertEquals(total - amount, left.sumOf { it.principalMinor })
                assertEquals(pending.take(left.size).map { it.dueDate }, left.map { it.dueDate })
                assertTrue(left.all { it.principalMinor >= 0 && it.interestMinor >= 0 })
            }
        }
    }

    @Test
    fun `BR-ACC-029 the replaced installments are written and read back the same`() {
        val plan = PrepaidPlan("p1", 888_487_89, loan.drop(2).mapIndexed { i, it -> it.copy(number = i + 1) })
        assertEquals(plan, PrepaidPlan.decode(plan.encode()))
        for (bad in listOf(null, "", "p1|1", "p1|x|2026-01-01:1:1", "p1|1|2026-01-01:1", "p1|1|soon:1:1")) assertNull(PrepaidPlan.decode(bad))
        assertNull(PlanMethod.fromCode("other"))
        assertNull(PrepayMode.fromCode(null))
        assertEquals(PlanMethod.FIXED_INSTALLMENT to PrepayMode.LOWER, PlanMethod.fromCode("fixed_installment") to PrepayMode.fromCode("lower"))
    }
}
