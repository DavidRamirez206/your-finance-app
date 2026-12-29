package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.RateType
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** DEC-172: a bank loan is a debt with a bank, with fixed installments. */
class BankLoanTest {
    private val start = LocalDate.of(2026, 12, 10)

    private fun rule(r: RuleResult<*>) = assertIs<RuleResult.Rejected>(r).violation.ruleId

    @Test
    fun `BR-DBT-015 a bank loan has a rate, its type and a term, and its installments repay it`() {
        val plan = assertIs<RuleResult.Ok<List<com.yourfinanceapp.rules.interest.Installment>>>(Debts.bankLoanPlan(1_200_000_00, BigDecimal("24"), RateType.NAMV, 12, start)).value
        assertEquals(12, plan.size)
        assertEquals(1_200_000_00, plan.sumOf { it.principalMinor })
        assertEquals(LocalDate.of(2027, 12, 10), plan.last().dueDate)
        // Without interest, twelve equal parts.
        assertEquals(0, assertIs<RuleResult.Ok<List<com.yourfinanceapp.rules.interest.Installment>>>(Debts.bankLoanPlan(1_200_000_00, BigDecimal.ZERO, RateType.EA, 12, start)).value.sumOf { it.interestMinor })
    }

    @Test
    fun `BR-DBT-015 a rate above 100 or below 0, no rate type or a term out of 1 to 480 is refused`() {
        assertEquals("BR-DBT-015", rule(Debts.bankLoanPlan(100_00, BigDecimal("100.5"), RateType.EA, 12, start)))
        assertEquals("BR-DBT-015", rule(Debts.bankLoanPlan(100_00, BigDecimal("2.15945"), RateType.EA, 12, start)))
        assertEquals("BR-DBT-015", rule(Debts.bankLoanPlan(100_00, BigDecimal("-1"), RateType.EA, 12, start)))
        assertEquals("BR-DBT-015", rule(Debts.bankLoanPlan(100_00, BigDecimal("10"), null, 12, start)))
        assertEquals("BR-DBT-015", rule(Debts.bankLoanPlan(100_00, BigDecimal("10"), RateType.EA, 0, start)))
        assertEquals("BR-DBT-015", rule(Debts.bankLoanPlan(100_00, BigDecimal("10"), RateType.EA, 481, start)))
    }

    @Test
    fun `BR-DBT-007 a bank loan needs its bank`() {
        assertEquals("BR-DBT-007", rule(Debts.checkDefinition(DebtKind.BORROWED, DebtSource.BANK_LOAN, 100_00, start.plusMonths(1), start, hasCounterparty = false, hasAccount = true)))
        assertIs<RuleResult.Ok<Unit>>(Debts.checkDefinition(DebtKind.BORROWED, DebtSource.BANK_LOAN, 100_00, start.plusMonths(1), start, hasCounterparty = true, hasAccount = true))
    }

    @Test
    fun `BR-DBT-021 the insurance is paid with each installment and paying ahead does not change it`() {
        val start = java.time.LocalDate.parse("2026-03-10")
        fun plan(insurance: Long) = Debts.bankLoanPlan(1_200_000_00, java.math.BigDecimal("24"), com.yourfinanceapp.rules.interest.RateType.NAMV, 12, start, insurance)
        val bare = (plan(0) as com.yourfinanceapp.rules.RuleResult.Ok).value
        val insured = (plan(15_000_00) as com.yourfinanceapp.rules.RuleResult.Ok).value
        kotlin.test.assertEquals(bare.map { it.amountMinor + 15_000_00 }, insured.map { it.amountMinor })
        for (mode in com.yourfinanceapp.rules.interest.PrepayMode.entries) {
            fun left(pending: List<com.yourfinanceapp.rules.interest.Installment>) = com.yourfinanceapp.rules.interest.Prepayment.apply(pending, 300_000_00, mode,
                com.yourfinanceapp.rules.interest.PlanMethod.FIXED_INSTALLMENT, java.math.BigDecimal("0.02")).installments
            kotlin.test.assertEquals(left(bare).map { it.copy(insuranceMinor = 15_000_00) }, left(insured))
        }
        // What a payment ahead replaced is kept with its insurance, and one written before there was any is still read.
        val kept = com.yourfinanceapp.rules.interest.PrepaidPlan("p", 1, insured)
        kotlin.test.assertEquals(kept, com.yourfinanceapp.rules.interest.PrepaidPlan.decode(kept.encode()))
        kotlin.test.assertEquals(0L, com.yourfinanceapp.rules.interest.PrepaidPlan.decode("p|1|2026-04-10:100:2")!!.installments.single().insuranceMinor)
        fun detail(result: com.yourfinanceapp.rules.RuleResult<*>) = (result as com.yourfinanceapp.rules.RuleResult.Rejected).violation.let { it.ruleId to it.detail }
        kotlin.test.assertEquals("BR-DBT-021" to "amount", detail(plan(-1)))
        kotlin.test.assertEquals("BR-DBT-021" to "bank_only", detail(Debts.checkInsurance(false, 1)))
    }
}
