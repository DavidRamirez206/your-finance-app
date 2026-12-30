package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.ledger.AccountType
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How a credit card charges what is paid in installments (FR-ACC-033, FR-ACC-034, BR-ACC-037). */
class CardChargingTest {
    private val start = LocalDate.parse("2026-01-15")
    private val two = BigDecimal("0.020000000000")
    private val goingDown = PlanTerms(two, PlanMethod.CONSTANT_PRINCIPAL)
    private val equal = CardCharging(PlanMethod.FIXED_INSTALLMENT)
    private fun refusal(result: RuleResult<*>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-ACC-033-01 the installments a card proposes for each use`() {
        val visa = CardCharging(advanceInstallments = 36, abroadInstallments = 24)
        assertEquals(listOf(36, 24, 1), listOf(CardUse.ADVANCE, CardUse.ABROAD, CardUse.PURCHASE).map(visa::installments))
        assertEquals(listOf(1, 1, 1), CardUse.entries.map(CardCharging()::installments))
        // A cash advance is one in any currency; a purchase is abroad when its amount is in another one.
        assertEquals(listOf(CardUse.ADVANCE, CardUse.ADVANCE, CardUse.ABROAD, CardUse.PURCHASE), listOf(true to true, true to false, false to true, false to false).map { (advance, abroad) -> CardUse.of(advance, abroad) })
    }

    @Test
    fun `AC-ACC-033-02 what is kept while recording is only of that use`() {
        val kept = CardCharging().remember(CardUse.ADVANCE, 36)
        assertEquals(CardCharging(advanceInstallments = 36), kept)
        assertEquals(listOf(36, 1), listOf(kept.installments(CardUse.ADVANCE), kept.installments(CardUse.PURCHASE)))
        assertEquals(CardCharging(advanceInstallments = 36, abroadInstallments = 24, purchaseInstallments = 12), kept.remember(CardUse.ABROAD, 24).remember(CardUse.PURCHASE, 12))
    }

    @Test
    fun `AC-ACC-033-03 from 1 to 60 installments, and only a credit card`() {
        for (use in CardUse.entries) {
            for (n in listOf(1, 60)) assertEquals(n, (CardCharging().remember(use, n).check(AccountType.CREDIT_CARD) as RuleResult.Ok).value.installments(use))
            for (n in listOf(0, 61, -1)) assertEquals("BR-ACC-037" to "installments", refusal(CardCharging().remember(use, n).check(AccountType.CREDIT_CARD)))
        }
        for (type in AccountType.entries - AccountType.CREDIT_CARD) assertEquals("BR-ACC-037" to "credit_card_only", refusal(equal.check(type)))
    }

    @Test
    fun `AC-ACC-033-05 each purchase keeps how it was charged, whatever the card does next`() {
        val before = Amortization.card(600_000_00, 6, CardCharging().terms(two, advance = false), start)
        assertEquals(107_115_49L, before.first().amountMinor)
        val next = CardCharging(PlanMethod.CONSTANT_PRINCIPAL).terms(two, advance = false)
        assertEquals(listOf(112_000_00L, 110_000_00L), Amortization.card(600_000_00, 6, next, start).take(2).map { it.amountMinor })
    }

    @Test
    fun `AC-ACC-033-06 what is pending is charged again on its dates, with its rate`() {
        val pending = Amortization.card(1_200_000_00, 12, goingDown, start).drop(3)
        val again = equal.again(pending, goingDown, untouchedPurchase = false)
        assertEquals(List(8) { 110_263_89L } + 110_263_92L, again.installments.map { it.amountMinor })
        assertEquals(pending.map { it.number to it.dueDate }, again.installments.map { it.number to it.dueDate })
        assertEquals(900_000_00L, again.installments.sumOf { it.principalMinor })
        assertEquals(PlanTerms(two, PlanMethod.FIXED_INSTALLMENT), again.terms)
        // And back.
        assertEquals(pending, CardCharging(PlanMethod.CONSTANT_PRINCIPAL).again(again.installments, again.terms, untouchedPurchase = false).installments)
    }

    @Test
    fun `BR-ACC-037 the first payment without interest is only for purchases nothing was paid of`() {
        val free = equal.copy(firstInterestFree = true)
        assertEquals(PlanTerms(two, PlanMethod.FIXED_INSTALLMENT, firstInterestFree = true), free.terms(two, advance = false))
        assertEquals(PlanTerms(two), free.terms(two, advance = true))

        val whole = Amortization.card(600_000_00, 6, goingDown, start)
        val untouched = free.again(whole, goingDown, untouchedPurchase = true)
        assertEquals(Amortization.card(600_000_00, 6, free.terms(two, advance = false), start), untouched.installments)
        assertTrue(untouched.terms.firstInterestFree)
        val started = free.again(whole.drop(1), goingDown, untouchedPurchase = false)
        assertEquals(10_000_00L, started.installments.first().interestMinor)
        assertFalse(started.terms.firstInterestFree)
        // Turned off, one with nothing paid has its interest from the first, and one already paid keeps what was waiting.
        assertEquals(Amortization.card(600_000_00, 6, PlanTerms(two), start), equal.again(untouched.installments, untouched.terms, untouchedPurchase = true).installments)
        val waiting = CardCharging(PlanMethod.CONSTANT_PRINCIPAL).again(untouched.installments.drop(1), untouched.terms, untouchedPurchase = false)
        assertEquals(12_000_00L + 10_097_69L, waiting.installments.first().interestMinor)
        assertTrue(waiting.terms.firstInterestFree)
        assertEquals(504_884_51L, waiting.installments.sumOf { it.principalMinor })
    }

    @Test
    fun `AC-ACC-033-07 what a payment ahead replaced is charged again too`() {
        val pending = Amortization.card(1_200_000_00, 12, goingDown, start).drop(3)
        val left = Prepayment.apply(pending, 200_000_00, PrepayMode.FEWER, goingDown).installments
        val now = equal.again(left, goingDown, untouchedPurchase = false).installments
        assertEquals(left.map { it.dueDate }, now.map { it.dueDate })
        assertEquals(700_000_00L, now.sumOf { it.principalMinor })
        assertTrue(now.dropLast(1).all { it.amountMinor == now.first().amountMinor })
        // Nothing left after paying everything ahead is still nothing.
        assertEquals(emptyList(), equal.again(emptyList(), goingDown, untouchedPurchase = false).installments)
    }

    @Test
    fun `BR-ACC-037 a plan already charged in that way stays, with the lower last installment of a payment ahead`() {
        val same = PlanTerms(two)
        val left = Prepayment.apply(Amortization.card(600_000_00, 6, same, start).drop(1), 200_000_00, PrepayMode.FEWER, same).installments
        assertTrue(left.last().amountMinor < left.first().amountMinor)
        assertEquals(ChargedAgain(same, left), equal.again(left, same, untouchedPurchase = false))
        assertEquals(ChargedAgain(goingDown, left), CardCharging(PlanMethod.CONSTANT_PRINCIPAL).again(left, goingDown, untouchedPurchase = false))
    }

    @Test
    fun `AC-ACC-034-01 it asks only with two or more pending installments that go down, with interest, until it is answered`() {
        val plan = CardPlan(goingDown, pending = 12)
        assertTrue(CardCharging().asks(listOf(plan)))
        assertTrue(CardCharging().asks(listOf(plan.copy(pending = 1), plan.copy(pending = 2))))
        // Keeping the installments of cash advances does not answer it.
        assertTrue(CardCharging().remember(CardUse.ADVANCE, 36).asks(listOf(plan)))
        assertFalse(CardCharging().asks(emptyList()))
        assertFalse(CardCharging().asks(listOf(plan.copy(pending = 1))))
        assertFalse(CardCharging().asks(listOf(plan.copy(terms = PlanTerms(BigDecimal.ZERO, PlanMethod.CONSTANT_PRINCIPAL)))))
        assertFalse(CardCharging().asks(listOf(plan.copy(terms = PlanTerms(two)))))
        for (method in PlanMethod.entries) assertFalse(CardCharging(method).asks(listOf(plan)))
    }
}
