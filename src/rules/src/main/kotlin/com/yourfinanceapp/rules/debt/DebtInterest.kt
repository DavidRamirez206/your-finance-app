package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Rates
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** A month of a debt with interest: what it costs, and what all of them cost until then. */
data class InterestMonth(val date: LocalDate, val interestMinor: Long, val accumulatedMinor: Long)

/**
 * BR-DBT-018: the monthly interest of a debt with a person or a company. It is simple: each month costs the rate of what is
 * still owed, and interest never earns interest. It is a reference: the debt is only what was lent, and interest paid is an
 * expense, or an income for whoever lent, recorded on its own.
 */
object DebtInterest {
    const val RULE = "BR-DBT-018"

    /** Months the outlook shows. */
    const val MONTHS = 6

    private val HUNDRED = BigDecimal(100)
    private val SMALLEST = BigDecimal("0.01")

    /** From 0.01 to 100 % a month, with up to four decimals (DEC-275); null is a debt without interest. A debt shared with a friend has none. */
    fun check(monthlyPercent: BigDecimal?, linked: Boolean = false): RuleResult<Unit> = when {
        monthlyPercent == null -> RuleResult.ok(Unit)
        linked -> RuleResult.rejected(RULE, "linked")
        monthlyPercent < SMALLEST || !Rates.isPercent(monthlyPercent) -> RuleResult.rejected(RULE, "rate")
        else -> RuleResult.ok(Unit)
    }

    /** What a month costs while [outstandingMinor] is owed. */
    fun monthly(outstandingMinor: Long, monthlyPercent: BigDecimal): Long =
        BigDecimal(outstandingMinor).multiply(monthlyPercent).divide(HUNDRED, 0, RoundingMode.HALF_UP).toLong()

    /** The next [months] months after [today] if nothing of the debt is repaid: each falls on the day it was [created], or on the last one of the month. */
    fun outlook(outstandingMinor: Long, monthlyPercent: BigDecimal, created: LocalDate, today: LocalDate, months: Int = MONTHS): List<InterestMonth> {
        val interest = monthly(outstandingMinor, monthlyPercent)
        val next = generateSequence(1L) { it + 1 }.first { created.plusMonths(it).isAfter(today) }
        return (0 until months).map { InterestMonth(created.plusMonths(next + it), interest, Math.multiplyExact(interest, (it + 1).toLong())) }
    }
}
