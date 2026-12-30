package com.yourfinanceapp.rules.interest

import java.math.BigDecimal

/** How a plan splits its debt: equal principal, so each installment is lower (BR-ACC-013), or equal installments (BR-ACC-013, BR-ACC-014). */
enum class PlanMethod(val code: String) {
    CONSTANT_PRINCIPAL("constant_principal"), FIXED_INSTALLMENT("fixed_installment");

    companion object {
        fun fromCode(code: String?): PlanMethod? = entries.firstOrNull { it.code == code }
    }
}

/**
 * How a plan is charged since it was recorded (BR-ACC-013, BR-ACC-014): it stays when the card changes (BR-ACC-015).
 * With [firstInterestFree], the interest of the first month is charged with the second payment.
 */
data class PlanTerms(val monthlyRate: BigDecimal, val method: PlanMethod = PlanMethod.FIXED_INSTALLMENT, val firstInterestFree: Boolean = false)
