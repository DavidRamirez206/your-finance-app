package com.yourfinanceapp.rules.tag

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.color.TextOnColor
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextLimits

/** A tag as it is stored: trimmed name and color in `#RRGGBB` (BR-TAG-001). */
data class TagFields(val name: String, val color: String)

/**
 * What references a tag (BR-TAG-002, DEC-096): transactions that are not deleted, planned payments, and
 * the names of the budgets whose scope includes it. Deleted transactions do not count.
 */
data class TagReferences(val transactions: Long, val plannedPayments: Long, val budgetNames: List<String>) {
    val inUse: Boolean get() = transactions > 0 || plannedPayments > 0 || budgetNames.isNotEmpty()
}

/** Tags (FR-TAG-001 to FR-TAG-004). */
object Tags {
    /**
     * BR-TAG-001: a name of 1–30 characters, unique among the user's other tags ignoring letter case and
     * accents ([otherKeys] are their [TextKey]s), and a color in `#RRGGBB`.
     */
    fun check(name: String, color: String?, otherKeys: Set<String>): RuleResult<TagFields> {
        val checked = TextLimits.checkRequired(name, TextLimits.NAME, RULE)
        if (checked is RuleResult.Rejected) return checked
        val trimmed = (checked as RuleResult.Ok).value
        if (TextKey.of(trimmed) in otherKeys) return RuleResult.rejected(RULE, "duplicate")
        val hex = color?.trim()?.uppercase()
        if (hex == null || !TextOnColor.isValidHex(hex)) return RuleResult.rejected(RULE, "color")
        return RuleResult.ok(TagFields(trimmed, hex))
    }

    /** BR-TAG-002: a tag in use cannot be deleted; the rejection is `in_use`. */
    fun checkDelete(references: TagReferences): RuleResult<Unit> =
        if (references.inUse) RuleResult.rejected("BR-TAG-002", "in_use") else RuleResult.ok(Unit)

    /** FR-TAG-002: tags listed by name, ignoring letter case and accents. */
    fun <T> sorted(tags: List<T>, name: (T) -> String): List<T> = tags.sortedWith(compareBy<T> { TextKey.of(name(it)) }.thenBy(name))

    private const val RULE = "BR-TAG-001"
}
