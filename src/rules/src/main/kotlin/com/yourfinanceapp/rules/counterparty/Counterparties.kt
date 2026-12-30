package com.yourfinanceapp.rules.counterparty

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.Search
import com.yourfinanceapp.rules.text.SafeText
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextKind
import com.yourfinanceapp.rules.text.TextLimits

/** The names of a counterparty, trimmed (BR-CPT-001); without a last name it is empty. */
data class CounterpartyNames(val firstName: String, val lastName: String) {
    val fullName: String get() = "$firstName $lastName".trim()
}

/** What a counterparty is (BR-CPT-001): only a person can have a last name. A bank also lends (DEC-172); like the others, it pays and is paid (BR-CPT-002). */
enum class CounterpartyKind(val code: String) {
    PERSON("person"),
    COMPANY("company"),
    BANK("bank");

    companion object {
        fun ofOrNull(code: String?): CounterpartyKind? = entries.firstOrNull { it.code == code }
    }
}

/** What references a counterparty and is not deleted (BR-CPT-004, DEC-093). */
data class CounterpartyReferences(val transactions: Long = 0, val plannedPayments: List<String> = emptyList(), val debts: Long = 0) {
    val none: Boolean get() = transactions == 0L && plannedPayments.isEmpty() && debts == 0L
}

/** A counterparty as the registry lists it (FR-CPT-002). */
data class CounterpartyItem(val id: String, val firstName: String, val lastName: String, val username: String? = null)

/** Counterparties: payers, payees and debt parties (FR-CPT-001 to FR-CPT-005). */
object Counterparties {
    /** BR-CPT-001: a name of 1–50 characters and, for a person, a last name of up to 50 when it has one (DEC-288), with spaces counted, after trimming. */
    fun check(kind: CounterpartyKind, firstName: String?, lastName: String?): RuleResult<CounterpartyNames> = when (kind) {
        CounterpartyKind.PERSON -> checkNames(firstName, lastName)
        CounterpartyKind.COMPANY -> checkOnlyName(firstName, "company_name")
        CounterpartyKind.BANK -> checkBankName(firstName)
    }

    /** DEC-172: a bank has one name, 1 to 50 characters, and no last name. */
    fun checkBankName(name: String?): RuleResult<CounterpartyNames> = checkOnlyName(name, "bank_name")

    /** BR-CPT-001: one can turn from person into company and back, unless it is a friend of the user, who is a person. A bank stays one. */
    fun checkKind(current: CounterpartyKind, next: CounterpartyKind, linked: Boolean): RuleResult<Unit> = when {
        current == next -> RuleResult.ok(Unit)
        current == CounterpartyKind.BANK || next == CounterpartyKind.BANK -> RuleResult.rejected("BR-CPT-001", "kind")
        linked -> RuleResult.rejected("BR-CPT-001", "linked")
        else -> RuleResult.ok(Unit)
    }

    private fun checkOnlyName(name: String?, field: String): RuleResult<CounterpartyNames> =
        when (val r = TextLimits.checkRequired(name.orEmpty(), TextLimits.PERSON_NAME, "BR-CPT-001")) {
            is RuleResult.Ok -> RuleResult.ok(CounterpartyNames(r.value, ""))
            is RuleResult.Rejected -> if (TextLimits.isTextRule(r.violation.ruleId)) r else RuleResult.rejected("BR-CPT-001", "$field ${r.violation.detail}")
        }

    fun checkNames(firstName: String?, lastName: String?): RuleResult<CounterpartyNames> {
        val first = when (val r = TextLimits.checkRequired(firstName.orEmpty(), TextLimits.PERSON_NAME, "BR-CPT-001")) {
            is RuleResult.Ok -> r.value
            is RuleResult.Rejected -> return if (TextLimits.isTextRule(r.violation.ruleId)) r else RuleResult.rejected("BR-CPT-001", "first_name ${r.violation.detail}")
        }
        val last = when (val r = TextLimits.checkOptional(lastName, TextLimits.PERSON_NAME, "BR-CPT-001", TextKind.NAME)) {
            is RuleResult.Ok -> r.value.orEmpty()
            is RuleResult.Rejected -> return if (TextLimits.isTextRule(r.violation.ruleId)) r else RuleResult.rejected("BR-CPT-001", "last_name ${r.violation.detail}")
        }
        return RuleResult.ok(CounterpartyNames(first, last))
    }

    /**
     * BR-CPT-003 (DEC-108): a counterparty links only a current friend, chosen from the friends list. Anything
     * else gets one answer, so nothing is revealed about other users.
     */
    fun checkLinkTarget(isFriend: Boolean): RuleResult<Unit> =
        if (isFriend) RuleResult.ok(Unit) else RuleResult.rejected("BR-CPT-003", "not_friend")

    /** BR-CPT-004: a counterparty something references cannot be deleted; the answer names what. */
    fun checkDelete(references: CounterpartyReferences): RuleResult<Unit> =
        if (references.none) RuleResult.ok(Unit) else RuleResult.rejected("BR-CPT-004", "in_use")

    /** FR-CPT-002, BR-CPT-002: one registry, by last name and then first name, whoever has no last name by the name, ignoring case and accents. */
    fun sorted(items: List<CounterpartyItem>): List<CounterpartyItem> =
        items.sortedWith(compareBy({ TextKey.of(it.lastName.ifEmpty { it.firstName }) }, { TextKey.of(it.firstName) }, { it.id }))

    /** FR-CPT-002, BR-XCT-012: search by any of the names. */
    fun search(items: List<CounterpartyItem>, query: String): List<CounterpartyItem> =
        Search.filter(sorted(items), query) { listOf(it.firstName, it.lastName) }
}
