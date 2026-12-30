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

    private val down = PlanTerms(two, PlanMethod.CONSTANT_PRINCIPAL)
    private val equal = PlanTerms(two)
    private val firstFree = PlanTerms(two, firstInterestFree = true)
    private val loanTerms = PlanTerms(one)

    /** 1,200,000.00 in 12 installments that go down, at 2 % a month, on a card. */
    private val purchase = Amortization.card(1_200_000_00, 12, down, start)

    /** 10,000,000.00 in 12 months at 1 % a month. */
    private val loan = Amortization.fixedInstallment(10_000_000_00, 12, one, start)

    private fun refusal(result: RuleResult<Long>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-ACC-024-01 a card purchase paid ahead with fewer installments ends sooner`() {
        val outcome = Prepayment.apply(purchase, 400_000_00, PrepayMode.FEWER, down)
        assertEquals(purchase.take(8).map { it.dueDate }, outcome.installments.map { it.dueDate })
        assertTrue(outcome.installments.all { it.principalMinor == 100_000_00L })
        assertEquals(listOf(16_000_00L, 2_000_00L), listOf(outcome.installments.first().interestMinor, outcome.installments.last().interestMinor))
        // Interest: 24,000 + 22,000 + … + 2,000 = 156,000; then 16,000 + … + 2,000 = 72,000.
        assertEquals(84_000_00L, outcome.savedInterestMinor)
    }

    @Test
    fun `AC-ACC-024-02 a card purchase paid ahead with lower installments keeps their number`() {
        val outcome = Prepayment.apply(purchase, 600_000_00, PrepayMode.LOWER, down)
        assertEquals(purchase.map { it.dueDate }, outcome.installments.map { it.dueDate })
        assertTrue(outcome.installments.all { it.principalMinor == 50_000_00L })
        assertEquals(12_000_00L, outcome.installments.first().interestMinor)
        assertEquals(78_000_00L, outcome.savedInterestMinor)
    }

    @Test
    fun `AC-ACC-024-03 a loan paid ahead keeps its installment and ends sooner, or lowers it`() {
        val fewer = Prepayment.apply(loan, 3_000_000_00, PrepayMode.FEWER, loanTerms)
        assertEquals(888_487_89L, loan.first().amountMinor)
        assertEquals(9, fewer.installments.size)
        assertTrue(fewer.installments.dropLast(1).all { it.amountMinor == 888_487_89L })
        assertTrue(fewer.installments.last().amountMinor <= 888_487_89L)
        val lower = Prepayment.apply(loan, 3_000_000_00, PrepayMode.LOWER, loanTerms)
        assertEquals(12, lower.installments.size)
        assertEquals(Amortization.fixedInstallment(7_000_000_00, 12, one, start).map { it.principalMinor to it.interestMinor }, lower.installments.map { it.principalMinor to it.interestMinor })
        // Ending sooner always saves more.
        assertTrue(fewer.savedInterestMinor > lower.savedInterestMinor && lower.savedInterestMinor > 0)
        for (outcome in listOf(fewer, lower)) assertEquals(7_000_000_00L, outcome.installments.sumOf { it.principalMinor })
    }

    @Test
    fun `AC-ACC-024-04 paying everything leaves no installments and saves all their interest`() {
        for (mode in PrepayMode.entries) {
            val outcome = Prepayment.apply(loan, 10_000_000_00, mode, loanTerms)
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
    fun `AC-ACC-024-10 a purchase with equal installments ends sooner or has them lower`() {
        val pending = Amortization.card(600_000_00, 6, equal, start).drop(1)
        val fewer = Prepayment.apply(pending, 200_000_00, PrepayMode.FEWER, equal)
        assertEquals(listOf(107_115_49L, 107_115_49L, 102_845_12L), fewer.installments.map { it.amountMinor })
        assertEquals(18_501_32L, fewer.savedInterestMinor)
        assertEquals(pending.take(3).map { it.dueDate }, fewer.installments.map { it.dueDate })
        val lower = Prepayment.apply(pending, 200_000_00, PrepayMode.LOWER, equal)
        assertEquals(List(4) { 64_683_81L } + 64_683_80L, lower.installments.map { it.amountMinor })
        assertEquals(12_158_38L, lower.savedInterestMinor)
        assertEquals(pending.map { it.dueDate }, lower.installments.map { it.dueDate })
    }

    @Test
    fun `AC-ACC-024-11 the interest of the first month that was waiting stays in the next installment`() {
        val pending = Amortization.card(600_000_00, 6, firstFree, start).drop(1)
        val usual = Amortization.card(600_000_00, 6, equal, start).drop(1)
        for (mode in PrepayMode.entries) {
            val left = Prepayment.apply(pending, 200_000_00, mode, firstFree)
            val without = Prepayment.apply(usual, 200_000_00, mode, equal)
            assertEquals(without.installments.first().interestMinor + 12_000_00L, left.installments.first().interestMinor)
            assertEquals(without.installments.first().principalMinor, left.installments.first().principalMinor)
            assertEquals(without.installments.drop(1), left.installments.drop(1))
            assertEquals(without.savedInterestMinor, left.savedInterestMinor)
            // Everything paid ahead: only what was already owed is left.
            assertEquals(listOf(pending.first().copy(principalMinor = 0, interestMinor = 12_000_00)), Prepayment.apply(pending, 504_884_51, mode, firstFree).installments)
        }
        // And paying again: there is no principal left to pay ahead.
        assertEquals("BR-ACC-029" to "nothing_pending", refusal(Prepayment.check(listOf(pending.first().copy(principalMinor = 0, interestMinor = 12_000_00)), 1, today)))
    }

    @Test
    fun `BR-ACC-029 paid ahead before the first payment, it still has no interest`() {
        val plan = Amortization.card(600_000_00, 6, firstFree, start)
        val left = Prepayment.apply(plan, 100_000_00, PrepayMode.LOWER, firstFree).installments
        assertEquals(Amortization.card(500_000_00, 6, firstFree, start), left)
        assertEquals(emptyList(), Prepayment.apply(plan, 600_000_00, PrepayMode.LOWER, firstFree).installments)
        // Fewer installments of the same size: the amount without interest is not taken for the size of all.
        val fewer = Prepayment.apply(plan, 200_000_00, PrepayMode.FEWER, firstFree).installments
        assertEquals(Prepayment.apply(Amortization.card(600_000_00, 6, equal, start), 200_000_00, PrepayMode.FEWER, equal).installments.map { it.principalMinor }, fewer.map { it.principalMinor })
        assertEquals(0L, fewer.first().interestMinor)
    }

    @Test
    fun `BR-ACC-029 a loan has nothing waiting, even with a later installment paid first`() {
        // The second one was paid before the first: its interest was calculated when more was owed.
        val pending = loan.filterIndexed { i, _ -> i != 1 }
        assertEquals(emptyList(), Prepayment.apply(pending, pending.sumOf { it.principalMinor }, PrepayMode.LOWER, loanTerms).installments)
    }

    @Test
    fun `BR-ACC-029 any amount and mode leave exactly what is owed, on the first dates of the plan`() {
        val plans = listOf(
            purchase.drop(5) to down, loan.drop(11) to loanTerms, loan.drop(3) to loanTerms, Amortization.card(10, 48, down, start) to down,
            Amortization.card(30, 60, down, start) to down, Amortization.card(30, 60, equal, start) to equal, Amortization.card(600_000_00, 60, firstFree, start).drop(1) to firstFree,
            Amortization.fixedInstallment(1_000_01, 7, BigDecimal.ZERO, start) to PlanTerms(BigDecimal.ZERO),
        )
        for ((pending, terms) in plans) for (mode in PrepayMode.entries) {
            val total = pending.sumOf { it.principalMinor }
            for (amount in listOf(1L, total / 3, total / 2, total - 1).filter { it > 0 }) {
                val left = Prepayment.apply(pending, amount, mode, terms).installments
                assertEquals(total - amount, left.sumOf { it.principalMinor })
                assertEquals(pending.take(left.size).map { it.dueDate }, left.map { it.dueDate })
                assertTrue(left.all { it.principalMinor > 0 && it.interestMinor >= 0 })
            }
        }
    }

    @Test
    fun `BR-ACC-029 the replaced installments are written and read back the same`() {
        val plan = PrepaidPlan("p1", 888_487_89, loan.drop(2).mapIndexed { i, it -> it.copy(number = i + 1) })
        assertEquals(listOf(plan), PrepaidPlan.decode(plan.encode()))
        for (bad in listOf(null, "", "p1|1", "p1|x|2026-01-01:1:1", "p1|1|2026-01-01:1", "p1|1|soon:1:1")) assertEquals(emptyList(), PrepaidPlan.decode(bad))
        assertNull(PlanMethod.fromCode("other"))
        assertNull(PrepayMode.fromCode(null))
        assertEquals(PlanMethod.FIXED_INSTALLMENT to PrepayMode.LOWER, PlanMethod.fromCode("fixed_installment") to PrepayMode.fromCode("lower"))
    }
}
