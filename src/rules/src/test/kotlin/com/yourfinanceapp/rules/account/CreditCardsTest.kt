package com.yourfinanceapp.rules.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a credit card owes and the account proposed to pay it (FR-ACC-023, BR-ACC-028). */
class CreditCardsTest {
    private val savings = PayingAccount("savings", "COP", 100_000_000)
    private val checking = PayingAccount("checking", "COP", 20_000_000)
    private val dollars = PayingAccount("dollars", "USD", 50_000)

    @Test
    fun `AC-ACC-023-01 what has no installments is what is left to pay`() {
        val debt = CreditCards.debt(balanceMinor = -60_000_000, pendingPrincipalMinor = 40_000_000)
        assertEquals(listOf(60_000_000L, 40_000_000L, 20_000_000L), listOf(debt.owedMinor, debt.inInstallmentsMinor, debt.toPayMinor))
    }

    @Test
    fun `BR-ACC-028 a card in favor owes nothing, and one paid ahead of its installments has nothing else to pay`() {
        assertEquals(CardDebt(0, 0), CreditCards.debt(balanceMinor = 5_000_000, pendingPrincipalMinor = 0))
        assertEquals(CardDebt(0, 0), CreditCards.debt(balanceMinor = 0, pendingPrincipalMinor = 40_000_000))
        assertEquals(0L, CreditCards.debt(balanceMinor = -10_000_000, pendingPrincipalMinor = 40_000_000).toPayMinor)
    }

    @Test
    fun `AC-ACC-023-03 the account that paid it last is proposed again`() {
        assertEquals("checking", CreditCards.payer(listOf(savings, checking), "COP", 20_000_000, lastId = "checking"))
        assertEquals("dollars", CreditCards.payer(listOf(savings, checking, dollars), "COP", 20_000_000, lastId = "dollars"))
    }

    @Test
    fun `AC-ACC-023-03 without enough money in it, the first account that can pay is proposed`() {
        assertEquals("savings", CreditCards.payer(listOf(checking, savings), "COP", 20_000_001, lastId = "checking"))
        assertEquals("checking", CreditCards.payer(listOf(savings, checking), "COP", 900_000_000, lastId = "checking"))
    }

    @Test
    fun `AC-ACC-023-04 the first time, the first account in the card's currency that has enough`() {
        assertEquals("savings", CreditCards.payer(listOf(dollars, checking, savings), "COP", 60_000_000, lastId = null))
        assertEquals("checking", CreditCards.payer(listOf(dollars, checking, savings), "COP", 900_000_000, lastId = "deleted"))
        assertNull(CreditCards.payer(listOf(dollars), "COP", 1, lastId = null))
        assertNull(CreditCards.payer(emptyList(), "COP", 1, lastId = "savings"))
    }
}
