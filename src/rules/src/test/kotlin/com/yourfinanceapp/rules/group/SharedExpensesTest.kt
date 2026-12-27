package com.yourfinanceapp.rules.group

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.statistics.CashMove
import com.yourfinanceapp.rules.statistics.CashStatements
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedExpensesTest {
    private fun reason(result: RuleResult<*>) = (result as? RuleResult.Rejected)?.violation?.let { "${it.ruleId} ${it.detail}" } ?: "ok"

    @Test
    fun `BR-GRP-006 whoever paid spends the expense less what others owe`() {
        assertEquals(10_000_000, SharedExpenses.ownPart(15_000_000, 5_000_000))
        assertEquals(15_000_000, SharedExpenses.ownPart(15_000_000, 0))
        assertEquals(0, SharedExpenses.ownPart(15_000_000, 15_000_000))
        assertEquals(0, SharedExpenses.ownPart(1, 2))
    }

    @Test
    fun `BR-GRP-006 the parts fit in the expense, and it stays while somebody owes one`() {
        assertEquals("ok", reason(SharedExpenses.checkFits(15_000_000, 15_000_000)))
        assertEquals("BR-GRP-006 amount", reason(SharedExpenses.checkFits(15_000_000, 15_000_001)))
        assertEquals("ok", reason(SharedExpenses.checkRemove(0)))
        assertEquals("BR-GRP-006 owed", reason(SharedExpenses.checkRemove(1)))
    }

    @Test
    fun `BR-GRP-006 a part is given up only without payments and by who keeps it alone`() {
        assertEquals("ok", reason(SharedExpenses.checkGiveUp(linked = false, records = 0)))
        assertEquals("BR-GRP-006 has_records", reason(SharedExpenses.checkGiveUp(linked = false, records = 1)))
        assertEquals("BR-GRP-006 linked", reason(SharedExpenses.checkGiveUp(linked = true, records = 0)))
    }

    @Test
    fun `BR-GRP-006 in the cash flow the parts of others were lent and the rest was spent`() {
        val paid = CashMove(LocalDate.of(2026, 6, 1), -15_000_000, TransactionType.EXPENSE, categoryId = "food")
        assertEquals(listOf(paid), CashStatements.shared(paid, 0))
        val lent = paid.copy(deltaMinor = -5_000_000, origin = TransactionOrigin.DEBT, debt = DebtKind.LENT, categoryId = null)
        assertEquals(listOf(paid.copy(deltaMinor = -10_000_000), lent), CashStatements.shared(paid, 5_000_000))
        assertEquals(listOf(lent.copy(deltaMinor = -15_000_000)), CashStatements.shared(paid, 15_000_000))
        // The money that left is the same.
        assertEquals(-15_000_000, CashStatements.shared(paid, 5_000_000).sumOf { it.deltaMinor })
    }
}
