package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.statistics.CashLine
import com.yourfinanceapp.rules.statistics.CashMove
import com.yourfinanceapp.rules.statistics.CashStatements
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Refunds and cashback (BR-TRX-031) and installments without interest (BR-TRX-032). */
class RefundsTest {
    private val shoes = RefundableExpense(TransactionType.EXPENSE, TransactionOrigin.MANUAL, hasCategory = true, amountMinor = 100_000_00)

    private fun refusal(result: RuleResult<*>) = (result as RuleResult.Rejected).violation.let { "${it.ruleId}.${it.detail}" }

    @Test
    fun `AC-TRX-031-03 up to what has not come back yet`() {
        assertEquals(RuleResult.ok(100_000_00L), Refunds.check(shoes, 100_000_00))
        assertEquals("BR-TRX-031.above", refusal(Refunds.check(shoes, 100_000_01)))
        val partly = shoes.copy(refundedMinor = 40_000_00)
        assertEquals(60_000_00L, partly.leftMinor)
        assertEquals(RuleResult.ok(60_000_00L), Refunds.check(partly, 60_000_00))
        assertEquals("BR-TRX-031.above", refusal(Refunds.check(partly, 60_000_01)))
        assertEquals("BR-TRX-031.all_back", refusal(Refunds.check(shoes.copy(refundedMinor = 100_000_00), 1)))
        assertEquals("BR-TRX-001", (Refunds.check(shoes, 0) as RuleResult.Rejected).violation.ruleId)
    }

    @Test
    fun `AC-TRX-031-04 only an expense the user recorded and shares with nobody`() {
        assertEquals("BR-TRX-031.not_expense", refusal(Refunds.checkExpense(shoes.copy(type = TransactionType.INCOME))))
        assertEquals("BR-TRX-031.not_expense", refusal(Refunds.checkExpense(shoes.copy(hasCategory = false))))
        for (origin in listOf(TransactionOrigin.DEBT, TransactionOrigin.INSTALLMENT, TransactionOrigin.REFUND)) {
            assertEquals("BR-TRX-031.not_expense", refusal(Refunds.checkExpense(shoes.copy(origin = origin))))
        }
        assertTrue(Refunds.checkExpense(shoes.copy(origin = TransactionOrigin.PLANNED_PAYMENT)) is RuleResult.Ok)
        assertEquals("BR-TRX-031.shared", refusal(Refunds.checkExpense(shoes.copy(shared = true))))
        assertTrue(Refunds.checkDivide(0) is RuleResult.Ok)
        assertEquals("BR-TRX-031.divide", refusal(Refunds.checkDivide(1)))
    }

    @Test
    fun `BR-TRX-031 the money returns in cash to cash and by bank transfer to any other account`() {
        assertEquals(PaymentMethod.CASH, Refunds.method(AccountType.CASH))
        assertEquals(PaymentMethod.BANK_TRANSFER, Refunds.method(AccountType.CREDIT_CARD))
        assertEquals(setOf(TransactionOrigin.REFUND, TransactionOrigin.CASHBACK), TransactionOrigin.entries.filter { it.givesBack }.toSet())
    }

    @Test
    fun `BR-ACC-038 what comes back beyond the installments left of the purchase is in favor of the user`() {
        val pending = Amortization.card(120_000_000, 3, PlanTerms(BigDecimal("0.02")), LocalDate.of(2026, 1, 15)).drop(1)
        val left = pending.sumOf { it.principalMinor }
        val kept = PrepaidPlan("plan", 1, pending).encode()
        assertEquals(listOf(0L, 0L, 1L), listOf(1L, left, left + 1).map { Refunds.besideInstallments(it, kept) })
        assertEquals(5L, Refunds.besideInstallments(5, null))
    }

    @Test
    fun `AC-TRX-031-05 the pending installments of the purchase are lowered on the same dates`() {
        val terms = PlanTerms(BigDecimal("0.02"))
        val plan = Amortization.card(120_000_000, 3, terms, LocalDate.of(2026, 1, 15))
        val left = Refunds.pendingAfter(plan, 60_000_000, terms)
        assertEquals(plan.map { it.dueDate }, left.map { it.dueDate })
        assertEquals(listOf(20_805_280L, 20_805_280L, 20_805_281L), left.map { it.amountMinor })
        assertEquals(listOf(1_200_000L, 807_894L, 407_947L), left.map { it.interestMinor })
        // With an installment paid, what is pending ends and the rest stays in favor in the card.
        assertTrue(Refunds.pendingAfter(plan.drop(1), 120_000_000, terms).isEmpty())
        assertTrue(Refunds.pendingAfter(emptyList(), 1, terms).isEmpty())
    }

    @Test
    fun `AC-TRX-031-09 on a card whose installments go down, the pending ones still do`() {
        val terms = PlanTerms(BigDecimal("0.02"), PlanMethod.CONSTANT_PRINCIPAL)
        val left = Refunds.pendingAfter(Amortization.card(120_000_000, 3, terms, LocalDate.of(2026, 1, 15)), 60_000_000, terms)
        assertEquals(listOf(20_000_000L to 1_200_000L, 20_000_000L to 800_000L, 20_000_000L to 400_000L), left.map { it.principalMinor to it.interestMinor })
    }

    @Test
    fun `BR-TRX-031 in the cash flow it lowers the expenses`() {
        val back = CashMove(LocalDate.of(2026, 1, 20), 30_000_00, TransactionType.INCOME, origin = TransactionOrigin.REFUND, categoryId = "clothes")
        assertEquals(CashLine.EXPENSE, CashStatements.lineOf(back))
        assertEquals(CashLine.INCOME, CashStatements.lineOf(back.copy(origin = TransactionOrigin.MANUAL)))
    }

    @Test
    fun `AC-TRX-032-02 only a card purchase in installments has no interest`() {
        val purchase = TransactionDraft(TransactionType.EXPENSE, 100, AccountType.CREDIT_CARD, TransactionType.EXPENSE, installments = 6, interestFree = true)
        assertTrue((Transactions.check(purchase) as RuleResult.Ok).value.interestFree)
        assertEquals(false, (Transactions.check(purchase.copy(installments = 1)) as RuleResult.Ok).value.interestFree)
        val advance = TransactionDraft(TransactionType.TRANSFER, 100, sourceType = AccountType.CREDIT_CARD, destinationType = AccountType.SAVINGS, paymentMethod = PaymentMethod.BANK_TRANSFER, installments = 6, interestFree = true)
        assertEquals("BR-TRX-032.purchase_only", refusal(Transactions.check(advance)))
        assertEquals("BR-TRX-032.purchase_only", refusal(Transactions.check(purchase.copy(accountType = AccountType.SAVINGS, paymentMethod = PaymentMethod.CASH, installments = 1))))
    }

    @Test
    fun `BR-TRX-032 a purchase in one installment has interest only when its card charges it, and a cash advance always`() {
        fun checked(draft: TransactionDraft) = (Transactions.check(draft) as RuleResult.Ok).value.interestInOne
        val purchase = TransactionDraft(TransactionType.EXPENSE, 100, AccountType.CREDIT_CARD, TransactionType.EXPENSE)
        assertEquals(false, checked(purchase))
        assertEquals(true, checked(purchase.copy(interestInOne = true)))
        assertEquals(false, checked(purchase.copy(interestInOne = true, installments = 2)))
        val advance = TransactionDraft(TransactionType.TRANSFER, 100, sourceType = AccountType.CREDIT_CARD, destinationType = AccountType.SAVINGS, paymentMethod = PaymentMethod.BANK_TRANSFER)
        assertEquals(true, checked(advance))
        assertEquals(false, checked(advance.copy(sourceType = AccountType.SAVINGS, destinationType = AccountType.CASH)))
        assertEquals("BR-TRX-032.card_only", refusal(Transactions.check(purchase.copy(accountType = AccountType.SAVINGS, paymentMethod = PaymentMethod.CASH, interestInOne = true))))
        assertEquals(listOf(false, true, true), listOf(Transactions.hasPlan(1, false), Transactions.hasPlan(1, true), Transactions.hasPlan(2, false)))
    }
}
