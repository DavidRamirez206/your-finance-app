package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What went to one category in small expenses; a null [categoryId] is "without category". */
data class SmallGroup(val categoryId: String?, val totalMinor: Long, val count: Int)

/**
 * FR-STA-026: the small expenses of a period, those of up to [limitMinor], by the category chosen and largest first.
 * [spentMinor] is everything spent in the period, [wantMinor] the part of the small ones in "want" categories and
 * [yearlyMinor] what they would come to in a year at the same pace, null while there are too few days to tell.
 */
data class SmallSpending(
    val limitMinor: Long, val totalMinor: Long, val count: Int, val wantMinor: Long, val spentMinor: Long, val yearlyMinor: Long?, val groups: List<SmallGroup>,
) {
    /** The part of everything spent, in percent with one decimal; null when nothing was spent. */
    val percent: BigDecimal?
        get() = if (spentMinor <= 0) null else BigDecimal(totalMinor).multiply(BigDecimal(100)).divide(BigDecimal(spentMinor), 1, RoundingMode.HALF_UP)
}

/** BR-STA-017: everyday expenses so small that they go unnoticed until they are added up. */
object SmallExpenses {
    /** The limit is suggested from the expenses of these last days, today included. */
    const val SUGGESTION_DAYS = 90L

    /** Fewer days than a week say nothing of a whole year. */
    const val PACE_DAYS = 7L

    private const val DAYS_OF_YEAR = 365L

    /** What the user may choose as the limit. */
    fun checkLimit(minor: Long): RuleResult<Long> =
        if (minor in 1..Money.MAX_AMOUNT_MINOR) RuleResult.ok(minor) else RuleResult.rejected("BR-STA-017", "0.01 to 999,999,999.99")

    /** Only what the user recorded by hand: a planned payment or an installment was decided beforehand. */
    private fun recorded(transactions: Collection<StatTransaction>): List<StatTransaction> =
        transactions.filter { Flows.isExpense(it) && it.origin == TransactionOrigin.MANUAL && amount(it) > 0 }

    private fun amount(transaction: StatTransaction): Long = Money.toMinor(transaction.local)

    private fun total(transactions: Collection<StatTransaction>): BigDecimal = transactions.fold(BigDecimal.ZERO) { sum, it -> sum + it.local }

    /**
     * The limit until the user chooses one: the amount that half of their expenses of the last [SUGGESTION_DAYS] days
     * do not exceed, rounded up to 1, 2 or 5 followed by zeros. Without expenses in those days, from all of them; null
     * when there are none.
     */
    fun suggestedLimit(transactions: Collection<StatTransaction>, today: LocalDate): Long? {
        val all = recorded(transactions)
        val amounts = all.filter { it.date.isAfter(today.minusDays(SUGGESTION_DAYS)) }.ifEmpty { all }.map(::amount).sorted()
        if (amounts.isEmpty()) return null
        return roundUp(amounts[(amounts.size - 1) / 2]).coerceAtMost(Money.MAX_AMOUNT_MINOR)
    }

    private fun roundUp(minor: Long): Long {
        var power = 1L
        while (true) {
            for (step in longArrayOf(1, 2, 5)) if (step * power >= minor) return step * power
            power *= 10
        }
    }

    /**
     * The small expenses of [period] with [limitMinor]. The pace counts the days of the period gone by at [today], from
     * the first one the user has something recorded.
     */
    fun of(transactions: Collection<StatTransaction>, period: Period, limitMinor: Long, today: LocalDate): SmallSpending {
        val small = recorded(transactions).filter { it.date in period && amount(it) <= limitMinor }
        val sum = total(small)
        val first = transactions.filter { !it.deleted }.minOfOrNull { it.date } ?: period.start
        val days = ChronoUnit.DAYS.between(maxOf(period.start, first), minOf(period.end, today)) + 1
        return SmallSpending(
            limitMinor = limitMinor,
            totalMinor = Money.toMinor(sum),
            count = small.size,
            wantMinor = Money.toMinor(total(small.filter { it.nature == Nature.WANT })),
            spentMinor = Flows.cashFlow(transactions, period).expensesMinor,
            yearlyMinor = if (small.isEmpty() || days < PACE_DAYS) null
            else Money.toMinor(sum.multiply(BigDecimal(DAYS_OF_YEAR)).divide(BigDecimal(days), MathContext.DECIMAL128)),
            groups = small.groupBy { it.categoryId }.map { (category, list) -> SmallGroup(category, Money.toMinor(total(list)), list.size) }
                .sortedByDescending { it.totalMinor },
        )
    }
}
