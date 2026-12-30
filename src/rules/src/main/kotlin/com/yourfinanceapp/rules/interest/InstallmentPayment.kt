package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.RuleResult

/** What leaves the paying account for the principal and for the interest of an installment. */
data class PaidAmounts(val principalMinor: Long, val interestMinor: Long)

/** Paying an installment (FR-PLN-005, BR-ACC-016). */
object InstallmentPayment {
    /**
     * The amounts taken from the paying account. In the currency of the debt they are those of the
     * installment, which the user cannot change (BR-PLN-011). In another currency they are the converted
     * amounts the user accepted or adjusted, as in a transfer between currencies (BR-PLN-010, FR-CUR-005): one for
     * each part the installment has. It may have no interest, or only interest that was waiting (BR-ACC-029).
     */
    fun amounts(sameCurrency: Boolean, principalMinor: Long, interestMinor: Long, paidPrincipalMinor: Long?, paidInterestMinor: Long?): RuleResult<PaidAmounts> {
        if (sameCurrency) {
            if ((paidPrincipalMinor ?: principalMinor) != principalMinor || (paidInterestMinor ?: interestMinor) != interestMinor) {
                return RuleResult.rejected("BR-PLN-011", "the amounts of an installment are fixed")
            }
            return RuleResult.ok(PaidAmounts(principalMinor, interestMinor))
        }
        val principal = converted("principal", principalMinor, paidPrincipalMinor).let { if (it is RuleResult.Rejected) return it else (it as RuleResult.Ok).value }
        val interest = converted("interest", interestMinor, paidInterestMinor).let { if (it is RuleResult.Rejected) return it else (it as RuleResult.Ok).value }
        return RuleResult.ok(PaidAmounts(principal, interest))
    }

    private fun converted(part: String, owedMinor: Long, paidMinor: Long?): RuleResult<Long> = when {
        owedMinor == 0L -> if ((paidMinor ?: 0) == 0L) RuleResult.ok(0) else RuleResult.rejected("BR-PLN-010", "this installment has no $part")
        paidMinor == null || paidMinor <= 0 -> RuleResult.rejected("BR-PLN-010", "the converted $part is required")
        else -> RuleResult.ok(paidMinor)
    }
}
