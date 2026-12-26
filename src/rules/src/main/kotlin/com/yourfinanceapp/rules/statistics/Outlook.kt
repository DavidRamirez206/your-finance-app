package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

enum class OccurrenceState(val code: String) {
    PENDING("pending"),
    CONFIRMED("confirmed"),
    SKIPPED("skipped");

    companion object {
        fun fromCode(code: String): OccurrenceState = entries.first { it.code == code }
    }
}

/** An occurrence of a planned payment; [rateToLocal] is the latest rate to the local currency. */
data class PlannedOccurrence(
    val id: String,
    val type: TransactionType,
    val state: OccurrenceState,
    val dueDate: LocalDate,
    val amountMinor: Long,
    val rateToLocal: BigDecimal = BigDecimal.ONE,
    val topCategoryId: String? = null,
) {
    internal val local: BigDecimal get() = Conversion.convertExact(amountMinor, rateToLocal)
}

/** One row of the planned payments timeline (FR-STA-008). */
data class TimelineEntry(val id: String, val dueDate: LocalDate, val amountMinor: Long, val runningTotalMinor: Long, val overdue: Boolean)

/** BR-STA-005. */
data class Forecast(
    val initialBalanceMinor: Long,
    val plannedExpensesMinor: Long,
    val plannedIncomeMinor: Long,
    val expectedExpensesMinor: Long,
    val expectedIncomeMinor: Long,
    val estimateAvailable: Boolean,
) {
    val finalBalanceMinor: Long
        get() = initialBalanceMinor - plannedExpensesMinor + plannedIncomeMinor - expectedExpensesMinor + expectedIncomeMinor
}

/** Outlook statistics: only pending occurrences are upcoming. */
object Outlook {
    private fun pending(occurrences: Collection<PlannedOccurrence>, type: TransactionType) =
        occurrences.filter { it.state == OccurrenceState.PENDING && it.type == type }

    /** Pending planned income or expenses due in [period], in local currency. */
    fun plannedTotalMinor(occurrences: Collection<PlannedOccurrence>, period: Period, type: TransactionType): Long =
        Money.toMinor(pending(occurrences, type).filter { it.dueDate in period }.fold(BigDecimal.ZERO) { sum, it -> sum + it.local })

    /** FR-STA-007: pending planned expenses due in [period] by top-level category, largest first. */
    fun plannedByCategory(occurrences: Collection<PlannedOccurrence>, period: Period): List<KeyAmount> =
        pending(occurrences, TransactionType.EXPENSE).filter { it.dueDate in period }
            .groupBy { it.topCategoryId }
            .map { (category, list) -> KeyAmount(category, Money.toMinor(list.fold(BigDecimal.ZERO) { sum, it -> sum + it.local })) }
            .sortedByDescending { it.amountMinor }

    /**
     * FR-STA-008: pending planned expenses by due date with a running total. Those due before the
     * period starts are overdue and come first.
     */
    fun timeline(occurrences: Collection<PlannedOccurrence>, period: Period): List<TimelineEntry> {
        var running = 0L
        return pending(occurrences, TransactionType.EXPENSE)
            .filter { !it.dueDate.isAfter(period.end) }
            .sortedBy { it.dueDate }
            .map {
                val amount = Money.toMinor(it.local)
                running += amount
                TimelineEntry(it.id, it.dueDate, amount, running, overdue = it.dueDate.isBefore(period.start))
            }
    }

    /**
     * BR-STA-005: the initial balance is the liquid one: what cards and loans owe is not in it, so it counts
     * once, in the installments that pay it (DEC-236). Expected income and expenses are the monthly averages ×
     * [days] ÷ 30. With a null average (less than one complete month of history) they are 0 and the estimate
     * is not available.
     */
    fun forecast(
        initialBalanceMinor: Long,
        plannedExpensesMinor: Long,
        plannedIncomeMinor: Long,
        averageMonthlyExpensesMinor: Long?,
        averageMonthlyIncomeMinor: Long?,
        days: Int,
    ): Forecast {
        fun expected(average: Long?): Long = if (average == null) 0 else Money.toMinor(
            Money.fromMinor(average).multiply(BigDecimal.valueOf(days.toLong())).divide(BigDecimal.valueOf(30), MathContext.DECIMAL128),
        )
        return Forecast(
            initialBalanceMinor,
            plannedExpensesMinor,
            plannedIncomeMinor,
            expected(averageMonthlyExpensesMinor),
            expected(averageMonthlyIncomeMinor),
            estimateAvailable = averageMonthlyExpensesMinor != null && averageMonthlyIncomeMinor != null,
        )
    }
}
