package com.yourfinanceapp.rules.statistics

import java.math.BigDecimal
import java.math.MathContext

enum class Band { LOW, MEDIUM, GOOD }

enum class GaugeKind { BALANCE, CASH_FLOW, OUTLOOK, EXPENSES, CREDIT, RECEIVABLES, PAYABLES }

/**
 * A gauge of BR-STA-014. [value] is exact (months for balance, a ratio for outlook, a percentage for
 * the rest) and is rounded only when shown. Both [value] and [band] are null when the gauge has no data.
 */
data class Gauge(val kind: GaugeKind, val value: BigDecimal?, val band: Band?) {
    val available: Boolean get() = value != null
}

/** BR-STA-014: the seven gauges. A value exactly on a limit falls where the rule's "≥" or "to" puts it. */
object Gauges {
    private val hundred = BigDecimal.valueOf(100)

    private fun ratio(numerator: Long, denominator: Long): BigDecimal =
        BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), MathContext.DECIMAL128)

    private fun unavailable(kind: GaugeKind) = Gauge(kind, null, null)

    /** Low below [medium], medium from [medium] to below [good], good from [good]. */
    private fun higherIsBetter(kind: GaugeKind, value: BigDecimal, medium: String, good: String) = Gauge(
        kind,
        value,
        when {
            value < BigDecimal(medium) -> Band.LOW
            value < BigDecimal(good) -> Band.MEDIUM
            else -> Band.GOOD
        },
    )

    /** Good below [medium], medium from [medium] to [low] inclusive, low above [low]. */
    private fun lowerIsBetter(kind: GaugeKind, value: BigDecimal, medium: String, low: String) = Gauge(
        kind,
        value,
        when {
            value > BigDecimal(low) -> Band.LOW
            value >= BigDecimal(medium) -> Band.MEDIUM
            else -> Band.GOOD
        },
    )

    /** Liquid balance ÷ average monthly expenses, in months. Low < 1, medium 1 to < 3, good ≥ 3. */
    fun balance(liquidMinor: Long, averageMonthlyExpensesMinor: Long?): Gauge =
        if (averageMonthlyExpensesMinor == null || averageMonthlyExpensesMinor <= 0) {
            unavailable(GaugeKind.BALANCE)
        } else {
            higherIsBetter(GaugeKind.BALANCE, ratio(liquidMinor, averageMonthlyExpensesMinor), "1", "3")
        }

    /** (Income − expenses) ÷ income of the current month. Low < 0%, medium 0% to < 20%, good ≥ 20%. */
    fun cashFlow(incomeMinor: Long, expensesMinor: Long): Gauge =
        if (incomeMinor <= 0) {
            unavailable(GaugeKind.CASH_FLOW)
        } else {
            higherIsBetter(GaugeKind.CASH_FLOW, ratio(incomeMinor - expensesMinor, incomeMinor).multiply(hundred), "0", "20")
        }

    /**
     * (Liquid balance + planned and expected income of the next 30 days) ÷ (planned payments + expected
     * expenses of the next 30 days). Low < 1, medium 1 to < 1.2, good ≥ 1.2.
     */
    fun outlook(liquidMinor: Long, incomeNext30Minor: Long, outgoingNext30Minor: Long): Gauge =
        if (outgoingNext30Minor <= 0) {
            unavailable(GaugeKind.OUTLOOK)
        } else {
            higherIsBetter(GaugeKind.OUTLOOK, ratio(Math.addExact(liquidMinor, incomeNext30Minor), outgoingNext30Minor), "1", "1.2")
        }

    /**
     * Expenses so far this month ÷ (average monthly expenses × elapsed fraction of the month).
     * Low > 110%, medium 90% to 110%, good < 90%.
     */
    fun expenses(expensesSoFarMinor: Long, averageMonthlyExpensesMinor: Long?, elapsedDays: Int, totalDays: Int): Gauge {
        require(elapsedDays in 1..totalDays) { "elapsed days are within the month" }
        if (averageMonthlyExpensesMinor == null || averageMonthlyExpensesMinor <= 0) return unavailable(GaugeKind.EXPENSES)
        val usual = BigDecimal.valueOf(averageMonthlyExpensesMinor).multiply(BigDecimal.valueOf(elapsedDays.toLong()))
        val value = BigDecimal.valueOf(expensesSoFarMinor).multiply(BigDecimal.valueOf(totalDays.toLong())).multiply(hundred)
            .divide(usual, MathContext.DECIMAL128)
        return lowerIsBetter(GaugeKind.EXPENSES, value, "90", "110")
    }

    /** Credit utilization (BR-STA-008). Low > 50%, medium 30% to 50%, good < 30%. */
    fun credit(utilizationPercent: BigDecimal?): Gauge =
        if (utilizationPercent == null) unavailable(GaugeKind.CREDIT) else lowerIsBetter(GaugeKind.CREDIT, utilizationPercent, "30", "50")

    /** Overdue lent debts ÷ outstanding lent debts. Low > 25%, medium > 0% to 25%, good 0%. */
    fun receivables(overdueLentMinor: Long, outstandingLentMinor: Long): Gauge {
        if (outstandingLentMinor <= 0) return unavailable(GaugeKind.RECEIVABLES)
        val value = ratio(overdueLentMinor, outstandingLentMinor).multiply(hundred)
        val band = when {
            value > BigDecimal(25) -> Band.LOW
            value.signum() > 0 -> Band.MEDIUM
            else -> Band.GOOD
        }
        return Gauge(GaugeKind.RECEIVABLES, value, band)
    }

    /** Debt-to-income ratio (BR-STA-006). Low > 43%, medium 36% to 43%, good < 36%. */
    fun payables(debtToIncomePercent: BigDecimal?): Gauge =
        if (debtToIncomePercent == null) unavailable(GaugeKind.PAYABLES) else lowerIsBetter(GaugeKind.PAYABLES, debtToIncomePercent, "36", "43")
}
