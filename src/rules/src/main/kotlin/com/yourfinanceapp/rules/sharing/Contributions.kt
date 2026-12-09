package com.yourfinanceapp.rules.sharing

import com.yourfinanceapp.rules.ledger.TransactionType

/** A transaction of a joint account as the contributions need it; [authorId] null is "Deleted user". */
data class JointMovement(val authorId: String?, val type: TransactionType, val intoAccount: Boolean, val amountMinor: Long)

/** An item of a shopping list as the contributions need it; [addedBy] null is "Deleted user". */
data class AddedItem(val addedBy: String?, val priceMinor: Long)

/** BR-SHR-007: items added and the sum of their prices, of one member. */
data class ListContribution(val items: Int, val totalMinor: Long)

/** BR-SHR-007: what each member put into a shared thing. The key null stands for "Deleted user". */
object Contributions {
    /**
     * A joint account: each member's transfers into the account minus the outflows they recorded from it,
     * in the account's currency, for the movements of the selected period.
     */
    fun jointAccount(movements: List<JointMovement>): Map<String?, Long> =
        movements.groupBy { it.authorId }.mapValues { (_, own) ->
            own.sumOf { movement ->
                when {
                    movement.type == TransactionType.TRANSFER && movement.intoAccount -> movement.amountMinor
                    movement.intoAccount -> 0L
                    else -> -movement.amountMinor
                }
            }
        }

    /** A shopping list: the number of items each member added and the sum of their prices. */
    fun shoppingList(items: List<AddedItem>): Map<String?, ListContribution> =
        items.groupBy { it.addedBy }.mapValues { (_, own) -> ListContribution(own.size, own.sumOf { it.priceMinor }) }
}
