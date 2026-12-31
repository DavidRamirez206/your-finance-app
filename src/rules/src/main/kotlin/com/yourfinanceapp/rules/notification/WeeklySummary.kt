package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.statistics.Flows
import com.yourfinanceapp.rules.statistics.StatTransaction
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * How a week went, in the local currency: what was spent, how much more than the week before in percent (less, when
 * negative; null when it cannot be told) and the top-level category with the most expenses.
 */
data class WeekSummary(val spentMinor: Long, val change: Int?, val topCategoryId: String?)

/** FR-NOT-011, BR-NOT-012: the summary that comes on Mondays, of the week from Monday to Sunday that ended the day before. */
object WeeklySummary {
    /** Above it the comparison says nothing: the week before was almost without expenses. */
    private const val MAX_CHANGE = 999

    fun comesOn(day: LocalDate): Boolean = day.dayOfWeek == DayOfWeek.MONDAY

    /** The week that starts on [monday], whose payments are counted. */
    fun weekOf(monday: LocalDate): Period = Period(monday, monday.plusDays(6))

    /** What the summary of [monday] says of the week before it, with the figures of the statistics; null without incomes nor expenses. */
    fun of(transactions: Collection<StatTransaction>, monday: LocalDate): WeekSummary? {
        val ended = weekOf(monday.minusWeeks(1))
        val flow = Flows.cashFlow(transactions, ended)
        if (flow.incomeMinor == 0L && flow.expensesMinor == 0L) return null
        val before = Flows.cashFlow(transactions, weekOf(monday.minusWeeks(2))).expensesMinor
        return WeekSummary(flow.expensesMinor, change(flow.expensesMinor, before), Flows.expensesByCategory(transactions, ended).firstNotNullOfOrNull { it.key })
    }

    private fun change(spentMinor: Long, beforeMinor: Long): Int? {
        if (spentMinor <= 0 || beforeMinor <= 0) return null
        val percent = BigDecimal(spentMinor - beforeMinor).multiply(BigDecimal(100)).divide(BigDecimal(beforeMinor), 0, RoundingMode.HALF_UP)
        return percent.takeIf { it <= BigDecimal(MAX_CHANGE) }?.toInt()
    }
}
