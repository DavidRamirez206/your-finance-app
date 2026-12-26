package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.notification.BalanceAlerts
import com.yourfinanceapp.rules.text.TextKind
import com.yourfinanceapp.rules.text.TextLimits
import java.math.BigDecimal

/** The data of an account that the user enters (FR-ACC-001, FR-ACC-009, FR-ACC-011, FR-ACC-012). */
data class AccountDefinition(
    val name: String,
    val description: String,
    val type: AccountType,
    val color: String,
    val initialBalanceMinor: Long = 0,
    val creditLimitMinor: Long? = null,
    val interestRate: BigDecimal? = null,
    val rateType: RateType? = null,
    val termMonths: Int? = null,
    val minAlertEnabled: Boolean = false,
    val minAlertThresholdMinor: Long? = null,
    val maxAlertEnabled: Boolean = false,
    val maxAlertThresholdMinor: Long? = null,
    /** DEC-173: the rate of a credit card's cash advances, 1 to 100 %, of the card's rate type. */
    val cashAdvanceRate: BigDecimal? = null,
    /** DEC-235: the name of the account's debit card; null without one. */
    val debitCard: String? = null,
)

/** Validation of account data. */
object Accounts {
    const val DESCRIPTION_MAX = 500
    const val MAX_TERM_MONTHS = 480
    private val colorCode = Regex("^#[0-9A-Fa-f]{6}$")
    private val maxRate = BigDecimal(100)

    /** FR-ACC-003: `#` and six hexadecimal digits, stored in uppercase. */
    fun checkColor(color: String): RuleResult<String> =
        if (colorCode.matches(color)) RuleResult.ok(color.uppercase()) else RuleResult.rejected("FR-ACC-003", "invalid color code")

    /**
     * BR-ACC-006: the minimum balance alert is off until the user turns it on, on every account type;
     * loans and mortgages can turn it on like any other account.
     */
    fun minimumAlertEnabledByDefault(@Suppress("UNUSED_PARAMETER") type: AccountType): Boolean = false

    /**
     * DEC-173: the rate of a card's installments: its cash advance rate for a cash advance, when the card has
     * one, else its purchase rate.
     */
    fun cardRate(interestRate: BigDecimal, cashAdvanceRate: BigDecimal?, cashAdvance: Boolean): BigDecimal =
        if (cashAdvance) cashAdvanceRate ?: interestRate else interestRate

    /** BR-ACC-010, BR-ACC-011: 0% to 100% with up to two decimals. */
    private fun rateInRange(rate: BigDecimal): Boolean =
        rate.signum() >= 0 && rate <= maxRate && rate.stripTrailingZeros().scale() <= 2

    /**
     * Checks every field (BR-ACC-001, BR-ACC-002, BR-ACC-003, BR-ACC-006, BR-ACC-007, BR-ACC-010,
     * BR-ACC-011, BR-ACC-027) and returns the definition as it is stored: texts trimmed, the color in uppercase,
     * the minimum threshold defaulted, and no credit data nor debit card on types that do not use them.
     * Uniqueness of the name needs the user's other accounts and is checked by the caller.
     */
    fun check(definition: AccountDefinition): RuleResult<AccountDefinition> {
        val name = TextLimits.checkRequired(definition.name, TextLimits.NAME, "BR-ACC-001")
        if (name is RuleResult.Rejected) return name
        // DEC-167: optional; an empty description is kept as an empty text.
        val description = TextLimits.checkOptional(definition.description, DESCRIPTION_MAX, "BR-ACC-002", TextKind.NOTE)
        if (description is RuleResult.Rejected) return description
        val color = checkColor(definition.color)
        if (color is RuleResult.Rejected) return color

        val type = definition.type
        var creditLimit: Long? = null
        var rate: BigDecimal? = null
        var rateType: RateType? = null
        var term: Int? = null
        if (type == AccountType.CREDIT_CARD) {
            creditLimit = definition.creditLimitMinor ?: return RuleResult.rejected("BR-ACC-010", "credit limit required")
            if (creditLimit < 1 || creditLimit > Money.MAX_AMOUNT_MINOR) {
                return RuleResult.rejected("BR-ACC-010", "credit limit must be between 0.01 and 999,999,999.99")
            }
            rate = definition.interestRate ?: return RuleResult.rejected("BR-ACC-010", "interest rate required")
            if (!rateInRange(rate)) return RuleResult.rejected("BR-ACC-010", "interest rate must be between 0 and 100 with two decimals")
            rateType = definition.rateType ?: return RuleResult.rejected("BR-ACC-010", "rate type required")
            definition.cashAdvanceRate?.let { advance ->
                if (advance < BigDecimal.ONE || !rateInRange(advance)) return RuleResult.rejected("BR-ACC-010", "cash advance rate must be between 1 and 100 with two decimals")
            }
        } else if (type == AccountType.LOAN || type == AccountType.MORTGAGE) {
            rate = definition.interestRate ?: return RuleResult.rejected("BR-ACC-011", "interest rate required")
            if (!rateInRange(rate)) return RuleResult.rejected("BR-ACC-011", "interest rate must be between 0 and 100 with two decimals")
            rateType = definition.rateType ?: return RuleResult.rejected("BR-ACC-011", "rate type required")
            term = definition.termMonths ?: return RuleResult.rejected("BR-ACC-011", "term required")
            if (term !in 1..MAX_TERM_MONTHS) return RuleResult.rejected("BR-ACC-011", "term must be between 1 and $MAX_TERM_MONTHS months")
        }

        // BR-ACC-027: only a savings or checking account has a debit card, and it has a name.
        val debitCard = definition.debitCard?.takeIf { type.acceptsDebitCard }?.let { TextLimits.checkRequired(it, TextLimits.NAME, "BR-ACC-027") }
        if (debitCard is RuleResult.Rejected) return debitCard

        val initial = checkInitialBalance(type, definition.initialBalanceMinor, creditLimit)
        if (initial is RuleResult.Rejected) return initial

        var minThreshold: Long? = null
        if (definition.minAlertEnabled) {
            when (val check = BalanceAlerts.checkMinimumThreshold(definition.minAlertThresholdMinor)) {
                is RuleResult.Rejected -> return check
                is RuleResult.Ok -> minThreshold = check.value
            }
        }
        var maxThreshold: Long? = null
        if (definition.maxAlertEnabled) {
            when (val check = BalanceAlerts.checkMaximumThreshold(definition.maxAlertThresholdMinor)) {
                is RuleResult.Rejected -> return check
                is RuleResult.Ok -> maxThreshold = check.value
            }
        }

        return RuleResult.ok(
            definition.copy(
                name = (name as RuleResult.Ok).value,
                description = (description as RuleResult.Ok).value.orEmpty(),
                color = (color as RuleResult.Ok).value,
                creditLimitMinor = creditLimit,
                interestRate = rate,
                cashAdvanceRate = definition.cashAdvanceRate.takeIf { type == AccountType.CREDIT_CARD },
                debitCard = (debitCard as? RuleResult.Ok)?.value,
                rateType = rateType,
                termMonths = term,
                minAlertThresholdMinor = minThreshold,
                maxAlertThresholdMinor = maxThreshold,
            ),
        )
    }

    /**
     * BR-ACC-003: on credit card, loan and mortgage accounts the initial balance is the current debt,
     * zero or negative, down to −999,999,999.99 and, for a credit card, not beyond its credit limit.
     * On every other type it is between 0 and 999,999,999.99.
     */
    fun checkInitialBalance(type: AccountType, initialBalanceMinor: Long, creditLimitMinor: Long?): RuleResult<Long> = when {
        !type.isDebt && (initialBalanceMinor < 0 || initialBalanceMinor > Money.MAX_AMOUNT_MINOR) ->
            RuleResult.rejected("BR-ACC-003", "initial balance must be between 0 and 999,999,999.99")
        type.isDebt && (initialBalanceMinor > 0 || initialBalanceMinor < -Money.MAX_AMOUNT_MINOR) ->
            RuleResult.rejected("BR-ACC-003", "the initial debt must be between 0 and 999,999,999.99")
        type == AccountType.CREDIT_CARD && creditLimitMinor != null && -initialBalanceMinor > creditLimitMinor ->
            RuleResult.rejected("BR-ACC-003", "the initial debt cannot exceed the credit limit")
        else -> RuleResult.ok(initialBalanceMinor)
    }

    /** FR-ACC-009: a credit limit below the current debt would break BR-ACC-004. */
    fun checkCreditLimitChange(newCreditLimitMinor: Long, balanceMinor: Long): RuleResult<Long> =
        if (-balanceMinor > newCreditLimitMinor) {
            RuleResult.rejected("BR-ACC-004", "the credit limit cannot be lower than the current debt")
        } else {
            RuleResult.ok(newCreditLimitMinor)
        }
}
