package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import java.time.LocalDate
import java.time.YearMonth

/**
 * The billing cycle of a credit card (BR-ACC-034): each month its statement is cut on [cutoffDay], with what was
 * bought until that day included, and is paid until the next [paymentDay] after the cut. A month without that day
 * uses its last one (BR-PLN-004).
 */
data class CardCycle(val cutoffDay: Int, val paymentDay: Int) {
    /** The cut of the statement that what happened on [day] enters. */
    fun cutOf(day: LocalDate): LocalDate = firstFrom(day, cutoffDay)

    /** Until when the statement of [cut] is paid: the first payment day after it. */
    fun paymentOf(cut: LocalDate): LocalDate = firstFrom(cut.plusDays(1), paymentDay)

    /** The last statement that is closed on [today]: the day of the cut is still in it. */
    fun lastCut(today: LocalDate): LocalDate = on(YearMonth.from(today), cutoffDay).takeIf { it < today } ?: on(YearMonth.from(today).minusMonths(1), cutoffDay)

    /** When installment [number], from 1, of a purchase of [day] is due: with the payment of its statement, and then once a month. */
    fun dueDate(day: LocalDate, number: Int): LocalDate = on(YearMonth.from(paymentOf(cutOf(day))).plusMonths(number - 1L), paymentDay)

    private fun firstFrom(from: LocalDate, day: Int): LocalDate =
        on(YearMonth.from(from), day).takeIf { it >= from } ?: on(YearMonth.from(from).plusMonths(1), day)

    companion object {
        const val RULE = "BR-ACC-034"
        val DAYS = 1..31

        /** BR-ACC-034: both days from 1 to 31, or none; null is a card without them. */
        fun check(cutoffDay: Int?, paymentDay: Int?): RuleResult<CardCycle?> = when {
            cutoffDay == null && paymentDay == null -> RuleResult.ok(null)
            cutoffDay == null || paymentDay == null -> RuleResult.rejected(RULE, "both")
            cutoffDay !in DAYS || paymentDay !in DAYS -> RuleResult.rejected(RULE, "day")
            else -> RuleResult.ok(CardCycle(cutoffDay, paymentDay))
        }

        /** [day] of [month], or its last one when it has no such day. */
        internal fun on(month: YearMonth, day: Int): LocalDate = month.atDay(minOf(day, month.lengthOfMonth()))

        /** The cycle of a stored card, which was checked when it was saved. */
        fun of(cutoffDay: Int?, paymentDay: Int?): CardCycle? = if (cutoffDay == null || paymentDay == null) null else CardCycle(cutoffDay, paymentDay)
    }
}

/** The last closed statement of a card (BR-ACC-034): what of it is still owed, until when it is paid, and when the next one is cut. */
data class CardStatement(val billedMinor: Long, val payBy: LocalDate, val nextCut: LocalDate)
