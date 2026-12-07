package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.RuleResult

/** What leaves the paying account for the principal and for the interest of an installment. */
data class PaidAmounts(val principalMinor: Long, val interestMinor: Long)

/** Paying an installment (FR-PLN-005, BR-ACC-016). */
object InstallmentPayment {
    /**
     * The amounts taken from the paying account. In the currency of the debt they are those of the
     * installment, which the user cannot change (BR-PLN-011). In another currency they are the converted
     * amounts the user accepted or adjusted, as in a transfer between currencies (BR-PLN-010, FR-CUR-005):
     * both are required, the interest only when the installment has interest.
     */
    fun amounts(sameCurrency: Boolean, principalMinor: Long, interestMinor: Long, paidPrincipalMinor: Long?, paidInterestMinor: Long?): RuleResult<PaidAmounts> {
        if (sameCurrency) {
            if ((paidPrincipalMinor ?: principalMinor) != principalMinor || (paidInterestMinor ?: interestMinor) != interestMinor) {
                return RuleResult.rejected("BR-PLN-011", "the amounts of an installment are fixed")
            }
            return RuleResult.ok(PaidAmounts(principalMinor, interestMinor))
        }
        if (paidPrincipalMinor == null || paidPrincipalMinor <= 0) return RuleResult.rejected("BR-PLN-010", "the converted principal is required")
        if (interestMinor == 0L) {
            if ((paidInterestMinor ?: 0) != 0L) return RuleResult.rejected("BR-PLN-010", "this installment has no interest")
            return RuleResult.ok(PaidAmounts(paidPrincipalMinor, 0))
        }
        if (paidInterestMinor == null || paidInterestMinor <= 0) return RuleResult.rejected("BR-PLN-010", "the converted interest is required")
        return RuleResult.ok(PaidAmounts(paidPrincipalMinor, paidInterestMinor))
    }
}
