package com.yourfinanceapp.rules.shopping

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.text.TextLimits

/** A shopping list's own data as it is stored (BR-SHP-001). */
data class ListFields(val name: String, val description: String?, val currency: String)

/** An item as it is stored (BR-SHP-001, BR-SHP-005). */
data class ItemFields(val name: String, val priceMinor: Long)

/** FR-SHP-005: the sum of every price and the sum of the items not bought, in the list's currency. */
data class ListTotals(val totalMinor: Long, val remainingMinor: Long)

/** An item as the totals need it. */
data class PricedItem(val priceMinor: Long, val bought: Boolean)

/** BR-SHP-002: who someone is on a list. */
enum class ListRole { OWNER, MEMBER, NONE }

/** Shopping lists (FR-SHP-001 to FR-SHP-009). */
object ShoppingLists {
    /** BR-SHP-001: an item name has 1–50 characters. */
    const val ITEM_NAME = 50

    /** BR-SHP-006 (DEC-198). */
    const val MAX_ITEMS = 50
    const val ITEMS_RULE = "BR-SHP-006"

    /**
     * BR-SHP-001: a name of 1–30 characters, an optional description of up to 500 and a currency among
     * [currencies], the user's currencies.
     */
    fun checkList(name: String, description: String?, currency: String?, currencies: Set<String>): RuleResult<ListFields> {
        val checkedName = TextLimits.checkRequired(name, TextLimits.NAME, LIST_RULE)
        if (checkedName is RuleResult.Rejected) return checkedName
        val checkedDescription = TextLimits.checkOptional(description, TextLimits.NOTE, LIST_RULE)
        if (checkedDescription is RuleResult.Rejected) return checkedDescription
        val code = currency?.trim()?.uppercase()
        if (code.isNullOrEmpty() || code !in currencies) return RuleResult.rejected(LIST_RULE, "currency")
        return RuleResult.ok(ListFields((checkedName as RuleResult.Ok).value, (checkedDescription as RuleResult.Ok).value, code))
    }

    /** BR-SHP-001 and BR-SHP-005: a name of 1–50 characters and a price from 0.00 to 999,999,999.99. */
    fun checkItem(name: String, priceMinor: Long): RuleResult<ItemFields> {
        val checkedName = TextLimits.checkRequired(name, ITEM_NAME, LIST_RULE)
        if (checkedName is RuleResult.Rejected) return checkedName
        val price = Money.checkAmountOrZero(priceMinor, PRICE_RULE)
        if (price is RuleResult.Rejected) return price
        return RuleResult.ok(ItemFields((checkedName as RuleResult.Ok).value, priceMinor))
    }

    /** BR-SHP-006: a list holds at most [MAX_ITEMS] items, so one more fits only below that. */
    fun checkRoomFor(existing: Int, adding: Int = 1): RuleResult<Unit> =
        if (existing + adding <= MAX_ITEMS) RuleResult.ok(Unit) else RuleResult.rejected(ITEMS_RULE, "full")

    /** BR-SHP-002: only the owner changes the list's name, description and currency, and deletes it. */
    fun checkEditList(role: ListRole): RuleResult<Unit> =
        if (role == ListRole.OWNER) RuleResult.ok(Unit) else RuleResult.rejected(ROLE_RULE, "not_owner")

    /** BR-SHP-002: the owner and the members add, edit, check off and remove items. */
    fun checkEditItems(role: ListRole): RuleResult<Unit> =
        if (role == ListRole.NONE) RuleResult.rejected(ROLE_RULE, "not_member") else RuleResult.ok(Unit)

    /** FR-SHP-005: totals may exceed 999,999,999.99. */
    fun totals(items: List<PricedItem>): ListTotals =
        ListTotals(items.sumOf { it.priceMinor }, items.filterNot { it.bought }.sumOf { it.priceMinor })

    const val LIST_RULE = "BR-SHP-001"
    const val ROLE_RULE = "BR-SHP-002"
    const val PRICE_RULE = "BR-SHP-005"
}
