package com.yourfinanceapp.rules.counterparty

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.Search
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextLimits
import com.yourfinanceapp.rules.text.Usernames

/** The names of a counterparty, trimmed (BR-CPT-001). */
data class CounterpartyNames(val firstName: String, val lastName: String) {
    val fullName: String get() = "$firstName $lastName"
}

/** What a counterparty is referenced by (BR-CPT-004); soft-deleted transactions count. */
data class CounterpartyReferences(val transactions: Long = 0, val plannedPayments: List<String> = emptyList(), val debts: Long = 0) {
    val none: Boolean get() = transactions == 0L && plannedPayments.isEmpty() && debts == 0L
}

/** A counterparty as the registry lists it (FR-CPT-002). */
data class CounterpartyItem(val id: String, val firstName: String, val lastName: String, val username: String? = null)

/** Counterparties: payers, payees and debt parties (FR-CPT-001 to FR-CPT-005). */
object Counterparties {
    /** BR-CPT-001: first and last name, each 1–50 characters with spaces counted, after trimming. */
    fun checkNames(firstName: String?, lastName: String?): RuleResult<CounterpartyNames> {
        val first = when (val r = TextLimits.checkRequired(firstName.orEmpty(), TextLimits.PERSON_NAME, "BR-CPT-001")) {
            is RuleResult.Ok -> r.value
            is RuleResult.Rejected -> return RuleResult.rejected("BR-CPT-001", "first_name ${r.violation.detail}")
        }
        val last = when (val r = TextLimits.checkRequired(lastName.orEmpty(), TextLimits.PERSON_NAME, "BR-CPT-001")) {
            is RuleResult.Ok -> r.value
            is RuleResult.Rejected -> return RuleResult.rejected("BR-CPT-001", "last_name ${r.violation.detail}")
        }
        return RuleResult.ok(CounterpartyNames(first, last))
    }

    /**
     * BR-CPT-003, BR-AUT-008: the username to link, normalized as stored, or null to remove the link. A text
     * that cannot be a username is refused with the same answer as an unknown one, so nothing is revealed.
     */
    fun checkUsername(username: String?): RuleResult<String?> {
        val text = username?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return RuleResult.ok(null)
        return if (Usernames.isValid(text)) RuleResult.ok(text) else RuleResult.rejected("BR-CPT-003", "no_match")
    }

    /** BR-CPT-004: a counterparty something references cannot be deleted; the answer names what. */
    fun checkDelete(references: CounterpartyReferences): RuleResult<Unit> =
        if (references.none) RuleResult.ok(Unit) else RuleResult.rejected("BR-CPT-004", "in_use")

    /** FR-CPT-002, BR-CPT-002: one registry, by last name and then first name, ignoring case and accents. */
    fun sorted(items: List<CounterpartyItem>): List<CounterpartyItem> =
        items.sortedWith(compareBy({ TextKey.of(it.lastName) }, { TextKey.of(it.firstName) }, { it.id }))

    /** FR-CPT-002, BR-XCT-012: search by any of the names. */
    fun search(items: List<CounterpartyItem>, query: String): List<CounterpartyItem> =
        Search.filter(sorted(items), query) { listOf("${it.firstName} ${it.lastName}") }
}
