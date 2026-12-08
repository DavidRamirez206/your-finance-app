package com.yourfinanceapp.rules.money

import com.yourfinanceapp.rules.RuleResult
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Money is stored as integer minor units (cents): every currency has exactly two decimals (BR-CUR-001,
 * ADR-0003). Calculations use [BigDecimal] and round only when a value is stored or shown (BR-XCT-003).
 */
object Money {
    const val DECIMALS = 2

    /** 999,999,999.99 — the largest single amount (BR-TRX-001). Totals and balances may exceed it. */
    const val MAX_AMOUNT_MINOR = 99_999_999_999L

    /** Rounds to two decimals, half away from zero (BR-XCT-003), and returns minor units. */
    fun toMinor(value: BigDecimal): Long =
        value.setScale(DECIMALS, RoundingMode.HALF_UP).movePointRight(DECIMALS).longValueExact()

    fun fromMinor(minor: Long): BigDecimal = BigDecimal.valueOf(minor, DECIMALS)

    /** BR-TRX-001: an amount is greater than 0 and at most 999,999,999.99. */
    fun checkAmount(minor: Long): RuleResult<Long> = when {
        minor <= 0 -> RuleResult.rejected("BR-TRX-001", "amount must be greater than 0")
        minor > MAX_AMOUNT_MINOR -> RuleResult.rejected("BR-TRX-001", "amount must be at most 999,999,999.99")
        else -> RuleResult.ok(minor)
    }

    /** Amounts that may be zero, such as shopping list prices and alert thresholds (BR-SHP-005). */
    fun checkAmountOrZero(minor: Long, ruleId: String): RuleResult<Long> = when {
        minor < 0 -> RuleResult.rejected(ruleId, "amount cannot be negative")
        minor > MAX_AMOUNT_MINOR -> RuleResult.rejected(ruleId, "amount must be at most 999,999,999.99")
        else -> RuleResult.ok(minor)
    }
}
