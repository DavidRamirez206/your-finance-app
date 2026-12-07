package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.LatestTransaction
import com.yourfinanceapp.rules.ledger.LedgerEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PlanNamesTest {
    @Test
    fun `AC-ACC-014-08 planned payment named after the purchase`() {
        assertEquals("Visa · Laptop", PlanNames.of("Visa", "Laptop"))
        assertEquals("Visa · Laptop", PlanNames.of(" Visa ", "  Laptop "))
    }

    @Test
    fun `AC-ACC-014-09 category when there is no note, cut to 30 characters`() {
        val name = PlanNames.of("Visa Platinum Banco", "Restaurant, fast food")
        assertEquals("Visa Platinum Banco · Restaura", name)
        assertEquals(30, name.length)
        // The detail never ends in a space and is left out when nothing of it fits.
        assertEquals("Visa Platinum Banco XYZ · New", PlanNames.of("Visa Platinum Banco XYZ", "New laptop"))
        assertEquals("A".repeat(28), PlanNames.of("A".repeat(28), "Laptop"))
        assertEquals("A".repeat(30), PlanNames.of("A".repeat(30), "Laptop"))
    }

    @Test
    fun `AC-ACC-015-05 planned payment named after the account`() {
        assertEquals("Car loan", PlanNames.of("Car loan"))
        assertEquals("Visa", PlanNames.of("Visa", "  "))
    }

    private fun entries(vararg transactions: String) = transactions.mapIndexed { index, id -> LedgerEntry("a", index + 1L, id) }

    @Test
    fun `AC-PLN-005-06 deleting a confirmed installment deletes both transactions`() {
        val pair = setOf("transfer", "interest")
        // On the paying account the pair counts as one, with the interest after the transfer.
        val accounts = mapOf("checking" to entries("old", "transfer", "interest"), "visa" to entries("purchase", "transfer"))
        assertIs<RuleResult.Ok<Unit>>(LatestTransaction.checkGroupDelete(pair, accounts))
        // An installment without interest is a group of one.
        assertIs<RuleResult.Ok<Unit>>(LatestTransaction.checkGroupDelete(setOf("transfer"), mapOf("checking" to entries("transfer"), "loan" to entries("transfer"))))
        // Deleted later entries do not count.
        val withDeleted = mapOf("checking" to entries("transfer", "interest") + LedgerEntry("a", 3, "gone", deleted = true), "visa" to entries("transfer"))
        assertIs<RuleResult.Ok<Unit>>(LatestTransaction.checkGroupDelete(pair, withDeleted))
    }

    @Test
    fun `AC-PLN-005-07 not the latest in an affected account`() {
        val pair = setOf("transfer", "interest")
        val laterOnCard = mapOf("checking" to entries("transfer", "interest"), "visa" to entries("transfer", "coffee"))
        val laterOnPaying = mapOf("checking" to entries("transfer", "interest", "coffee"), "visa" to entries("transfer"))
        val between = mapOf("checking" to entries("transfer", "coffee", "interest"), "visa" to entries("transfer"))
        for (accounts in listOf(laterOnCard, laterOnPaying, between, emptyMap(), mapOf("visa" to entries("other")))) {
            assertEquals("BR-PLN-013", assertIs<RuleResult.Rejected>(LatestTransaction.checkGroupDelete(pair, accounts)).violation.ruleId)
        }
    }
}
