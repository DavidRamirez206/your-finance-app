package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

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
    /** Whether the initial balance is expected too: the period starts after today. */
    val initialExpected: Boolean = false,
) {
    val finalBalanceMinor: Long
        get() = initialBalanceMinor - plannedExpensesMinor + plannedIncomeMinor - expectedExpensesMinor + expectedIncomeMinor
}

/** Outlook statistics: only pending occurrences are upcoming. */
object Outlook {
    /**
     * BR-STA-019: the pending occurrences of [type] due in [period] on [today]. What is overdue still has to be paid, so a
     * period that has today in it takes it too; one that starts later has only what is due in it.
     */
    private fun due(occurrences: Collection<PlannedOccurrence>, period: Period, today: LocalDate, type: TransactionType) =
        occurrences.filter { it.state == OccurrenceState.PENDING && it.type == type && (it.dueDate in period || (today in period && it.dueDate < today)) }

    /** Planned income or expenses due in [period] (BR-STA-019), in local currency. */
    fun plannedTotalMinor(occurrences: Collection<PlannedOccurrence>, period: Period, today: LocalDate, type: TransactionType): Long =
        Money.toMinor(due(occurrences, period, today, type).fold(BigDecimal.ZERO) { sum, it -> sum + it.local })

    /** FR-STA-007: planned expenses due in [period] (BR-STA-019) by top-level category, largest first. */
    fun plannedByCategory(occurrences: Collection<PlannedOccurrence>, period: Period, today: LocalDate): List<KeyAmount> =
        due(occurrences, period, today, TransactionType.EXPENSE)
            .groupBy { it.topCategoryId }
            .map { (category, list) -> KeyAmount(category, Money.toMinor(list.fold(BigDecimal.ZERO) { sum, it -> sum + it.local })) }
            .sortedByDescending { it.amountMinor }

    /** FR-STA-008: planned expenses due in [period] (BR-STA-019) by date with a running total, so the overdue ones come first. */
    fun timeline(occurrences: Collection<PlannedOccurrence>, period: Period, today: LocalDate): List<TimelineEntry> {
        var running = 0L
        return due(occurrences, period, today, TransactionType.EXPENSE)
            .sortedBy { it.dueDate }
            .map {
                val amount = Money.toMinor(it.local)
                running += amount
                TimelineEntry(it.id, it.dueDate, amount, running, overdue = it.dueDate < today)
            }
    }

    /**
     * BR-STA-005: the forecast of [period] on [today]. It starts from the liquid balance, [liquidMinor], or, when the period
     * starts later, from the balance expected at the end of the days until then.
     */
    fun forecast(
        liquidMinor: Long,
        occurrences: Collection<PlannedOccurrence>,
        period: Period,
        today: LocalDate,
        averageMonthlyExpensesMinor: Long?,
        averageMonthlyIncomeMinor: Long?,
    ): Forecast {
        val until = if (period.start > today) Period(today, period.start.minusDays(1)) else null
        return forecast(
            until?.let { forecast(liquidMinor, occurrences, it, today, averageMonthlyExpensesMinor, averageMonthlyIncomeMinor).finalBalanceMinor } ?: liquidMinor,
            plannedTotalMinor(occurrences, period, today, TransactionType.EXPENSE),
            plannedTotalMinor(occurrences, period, today, TransactionType.INCOME),
            averageMonthlyExpensesMinor,
            averageMonthlyIncomeMinor,
            ChronoUnit.DAYS.between(period.start, period.end).toInt() + 1,
        ).copy(initialExpected = until != null)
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
