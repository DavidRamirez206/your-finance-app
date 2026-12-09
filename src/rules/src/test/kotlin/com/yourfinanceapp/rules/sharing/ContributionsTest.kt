package com.yourfinanceapp.rules.sharing

import com.yourfinanceapp.rules.ledger.TransactionType
import kotlin.test.Test
import kotlin.test.assertEquals

class ContributionsTest {
    @Test
    fun `AC-SHR-005-01 joint account contributions`() {
        val march = listOf(
            JointMovement("ana", TransactionType.TRANSFER, intoAccount = true, amountMinor = 30_000_000),
            JointMovement("ana", TransactionType.EXPENSE, intoAccount = false, amountMinor = 10_000_000),
            JointMovement("luis", TransactionType.TRANSFER, intoAccount = true, amountMinor = 20_000_000),
        )
        assertEquals<Map<String?, Long>>(mapOf("ana" to 20_000_000L, "luis" to 20_000_000L), Contributions.jointAccount(march))
        // A transfer out counts against its author too.
        assertEquals<Map<String?, Long>>(mapOf("ana" to -500L), Contributions.jointAccount(listOf(JointMovement("ana", TransactionType.TRANSFER, false, 500))))
        // An income cannot be recorded in a joint account (BR-ACC-019); an old one counts nothing.
        assertEquals<Map<String?, Long>>(mapOf("ana" to 0L), Contributions.jointAccount(listOf(JointMovement("ana", TransactionType.INCOME, true, 500))))
    }

    @Test
    fun `AC-SHR-005-02 shopping list contributions`() {
        val items = List(3) { AddedItem("ana", 1_000_000) } + AddedItem("luis", 500_000)
        assertEquals<Map<String?, ListContribution>>(
            mapOf("ana" to ListContribution(3, 3_000_000), "luis" to ListContribution(1, 500_000)),
            Contributions.shoppingList(items),
        )
    }

    @Test
    fun `AC-SHR-005-03 a deleted user's contributions keep counting`() {
        val movements = listOf(JointMovement(null, TransactionType.TRANSFER, true, 20_000_000))
        assertEquals(mapOf<String?, Long>(null to 20_000_000L), Contributions.jointAccount(movements))
        assertEquals(mapOf<String?, ListContribution>(null to ListContribution(1, 5)), Contributions.shoppingList(listOf(AddedItem(null, 5))))
    }
}
