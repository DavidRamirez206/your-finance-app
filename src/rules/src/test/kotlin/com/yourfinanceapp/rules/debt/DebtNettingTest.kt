package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DebtNettingTest {
    private fun debt(id: String, kind: DebtKind, minor: Long, person: String = "luis", currency: String = "COP", due: String = "2026-04-30") = OpenDebt(id, kind, person, currency, minor, LocalDate.parse(due))
    private val lent = debt("lent", DebtKind.LENT, 20_000_00)
    private val borrowed = debt("borrowed", DebtKind.BORROWED, 15_000_00)
    private val dollars = debt("usd", DebtKind.BORROWED, 10_00, currency = "USD")
    private fun parts(r: RuleResult<List<NetRepayment>>) = (r as RuleResult.Ok).value.map { it.debtId to it.amountMinor }

    @Test
    fun `AC-DBT-016-01 there is a net only with debts on both sides, for each currency`() {
        val net = DebtNetting.nets(listOf(lent, borrowed, dollars, debt("ana", DebtKind.LENT, 5, person = "ana"), debt("paid", DebtKind.LENT, 0, currency = "USD"))).single()
        assertEquals(PersonNet("luis", "COP", 20_000_00, 15_000_00), net)
        assertEquals(5_000_00L to 15_000_00L, net.netMinor to net.commonMinor)
        assertEquals(-5_000_00L, DebtNetting.nets(listOf(debt("a", DebtKind.LENT, 15_000_00), debt("b", DebtKind.BORROWED, 20_000_00))).single().netMinor)
    }

    @Test
    fun `AC-DBT-016-02 AC-DBT-016-03 everything is repaid, or only what both owe each other, what comes in first`() {
        val all = listOf(borrowed, dollars, lent)
        assertEquals(listOf("lent" to 20_000_00L, "borrowed" to 15_000_00L), parts(DebtNetting.repayments(all, "luis", "COP", paid = true)))
        assertEquals(listOf("lent" to 15_000_00L, "borrowed" to 15_000_00L), parts(DebtNetting.repayments(all, "luis", "COP", paid = false)))
    }

    @Test
    fun `BR-DBT-017 in each side the debts due first are repaid first`() {
        val late = debt("late", DebtKind.LENT, 10_000_00, due = "2026-06-30")
        val soon = debt("soon", DebtKind.LENT, 10_000_00, due = "2026-04-01")
        val last = debt("last", DebtKind.LENT, 10_000_00, due = "2026-12-31")
        assertEquals(listOf("soon" to 10_000_00L, "late" to 5_000_00L, "borrowed" to 15_000_00L), parts(DebtNetting.repayments(listOf(last, late, soon, borrowed), "luis", "COP", paid = false)))
    }

    @Test
    fun `BR-DBT-017 without something on both sides there is nothing to settle`() {
        assertEquals("one_side", (DebtNetting.repayments(listOf(lent, dollars), "luis", "COP", paid = true) as RuleResult.Rejected).violation.detail)
        assertEquals("BR-DBT-017", (DebtNetting.repayments(emptyList(), "luis", "COP", paid = false) as RuleResult.Rejected).violation.ruleId)
    }
}
