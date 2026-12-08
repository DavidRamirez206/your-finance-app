package com.yourfinanceapp.rules.budget

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextLimits
import com.yourfinanceapp.rules.time.CalendarUnit
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Budget periods (BR-BUD-002). There is no "none" period. */
enum class BudgetPeriod(val code: String) {
    WEEKLY("weekly"),
    MONTHLY("monthly"),
    YEARLY("yearly"),
    ONE_TIME("one_time");

    companion object {
        fun fromCode(code: String): BudgetPeriod = entries.first { it.code == code }
    }
}

/**
 * Scope of a budget (BR-BUD-003). An expense must match every filled dimension; an empty dimension
 * does not restrict. A chosen category includes its subcategories.
 */
data class BudgetScope(
    val categoryIds: Set<String> = emptySet(),
    val accountIds: Set<String> = emptySet(),
    val tagIds: Set<String> = emptySet(),
) {
    fun matches(transaction: BudgetTransaction): Boolean =
        (categoryIds.isEmpty() || transaction.categoryId in categoryIds || transaction.parentCategoryId in categoryIds) &&
            (accountIds.isEmpty() || transaction.accountId in accountIds) &&
            (tagIds.isEmpty() || transaction.tagIds.any { it in tagIds })
}

/**
 * A transaction as a budget sees it. [date] is its local date in the device time zone;
 * [rateToBudgetCurrency] is the rate of that date from the transaction's currency to the budget's
 * currency, 1 when they are the same (BR-BUD-005).
 */
data class BudgetTransaction(
    val type: TransactionType,
    val origin: TransactionOrigin,
    val deleted: Boolean,
    val accountExcludedFromStatistics: Boolean,
    val date: LocalDate,
    val amountMinor: Long,
    val rateToBudgetCurrency: BigDecimal,
    val categoryId: String?,
    val parentCategoryId: String?,
    val accountId: String?,
    val tagIds: Set<String> = emptySet(),
)

/** Spent, left and percentage used of a budget period (FR-BUD-003). [leftMinor] is negative when over. */
data class BudgetProgress(val amountMinor: Long, val spentMinor: Long) {
    val leftMinor: Long get() = amountMinor - spentMinor

    /** BR-BUD-007: exceeded only when spent is greater than the amount. */
    val exceeded: Boolean get() = spentMinor > amountMinor

    /** Percentage of the amount already spent: exact, rounded only when shown (BR-XCT-003). */
    val percentUsed: BigDecimal
        get() = BigDecimal.valueOf(spentMinor).multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(amountMinor), MathContext.DECIMAL128)
}

/** Projected spending of a period (BR-BUD-006). */
data class BudgetProjection(val projectedMinor: Long, val elapsedDays: Int, val totalDays: Int, val atRisk: Boolean)

/** Which alerts were already sent in the current period (BR-BUD-008). A new period starts from the default. */
data class BudgetAlertState(val tendencyFired: Boolean = false, val exceededFired: Boolean = false)

/** Notifications to send now, and the state to keep for the period. */
data class BudgetAlertOutcome(val notifyTendency: Boolean, val notifyExceeded: Boolean, val state: BudgetAlertState)

/** What the budget list needs to order its rows (FR-BUD-002). */
data class BudgetListItem(val id: String, val name: String, val amountMinor: Long, val spentMinor: Long, val finished: Boolean)

object Budgets {
    const val DESCRIPTION_MAX = 500

    /** BR-BUD-001 and BR-BUD-002: required data, limits and the dates of a one-time budget. */
    fun checkDefinition(
        name: String,
        amountMinor: Long,
        period: BudgetPeriod,
        startDate: LocalDate? = null,
        endDate: LocalDate? = null,
        description: String? = null,
    ): RuleResult<Unit> {
        val nameCheck = TextLimits.checkRequired(name, TextLimits.NAME, "BR-BUD-001")
        if (nameCheck is RuleResult.Rejected) return nameCheck
        val descriptionCheck = TextLimits.checkOptional(description, DESCRIPTION_MAX, "BR-BUD-001")
        if (descriptionCheck is RuleResult.Rejected) return descriptionCheck
        if (amountMinor < 1 || amountMinor > Money.MAX_AMOUNT_MINOR) {
            return RuleResult.rejected("BR-BUD-001", "amount must be between 0.01 and 999,999,999.99")
        }
        if (period == BudgetPeriod.ONE_TIME) {
            if (startDate == null || endDate == null) {
                return RuleResult.rejected("BR-BUD-002", "a one-time budget needs start and end dates")
            }
            if (startDate.isAfter(endDate)) {
                return RuleResult.rejected("BR-BUD-002", "start date must not be after the end date")
            }
        }
        return RuleResult.ok(Unit)
    }

    /**
     * BR-BUD-002: the period a budget is in on [today]. Weeks start on Monday, months on the month
     * start day, years on January 1; a one-time budget always has its own dates.
     */
    fun currentPeriod(
        period: BudgetPeriod,
        today: LocalDate,
        monthStartDay: Int = 1,
        startDate: LocalDate? = null,
        endDate: LocalDate? = null,
    ): Period {
        val calculator = PeriodCalculator(monthStartDay)
        return when (period) {
            BudgetPeriod.WEEKLY -> calculator.current(CalendarUnit.WEEK, today)
            BudgetPeriod.MONTHLY -> calculator.current(CalendarUnit.MONTH, today)
            BudgetPeriod.YEARLY -> calculator.current(CalendarUnit.YEAR, today)
            BudgetPeriod.ONE_TIME -> Period(
                requireNotNull(startDate) { "a one-time budget has a start date" },
                requireNotNull(endDate) { "a one-time budget has an end date" },
            )
        }
    }

    /**
     * BR-BUD-004: only non-deleted expenses count; transfers, debt transactions and expenses on
     * accounts excluded from statistics never do.
     */
    fun counts(transaction: BudgetTransaction): Boolean =
        transaction.type == TransactionType.EXPENSE &&
            transaction.origin != TransactionOrigin.DEBT &&
            !transaction.deleted &&
            !transaction.accountExcludedFromStatistics

    /**
     * Spending of [period] in the budget's currency (BR-BUD-003, BR-BUD-004, BR-BUD-005). Converted
     * amounts are added exactly and rounded once (BR-XCT-003).
     */
    fun spentMinor(scope: BudgetScope, period: Period, transactions: Collection<BudgetTransaction>): Long =
        Money.toMinor(
            transactions
                .filter { counts(it) && it.date in period && scope.matches(it) }
                .fold(BigDecimal.ZERO) { total, it -> total + Conversion.convertExact(it.amountMinor, it.rateToBudgetCurrency) },
        )

    fun progress(amountMinor: Long, spentMinor: Long): BudgetProgress {
        require(amountMinor > 0) { "BR-BUD-001: a budget amount is greater than 0" }
        return BudgetProgress(amountMinor, spentMinor)
    }

    /**
     * BR-BUD-006: projected = spent ÷ elapsed days × total days. Elapsed days are whole days of the
     * period up to [today], today included. At risk when projected > amount and at least 20% of the
     * period has elapsed.
     */
    fun projection(amountMinor: Long, spentMinor: Long, period: Period, today: LocalDate): BudgetProjection {
        val totalDays = ChronoUnit.DAYS.between(period.start, period.end).toInt() + 1
        val elapsedDays = (ChronoUnit.DAYS.between(period.start, today) + 1).coerceIn(0, totalDays.toLong()).toInt()
        if (elapsedDays == 0) return BudgetProjection(0, 0, totalDays, atRisk = false)
        val projected = BigDecimal.valueOf(spentMinor).multiply(BigDecimal.valueOf(totalDays.toLong()))
            .divide(BigDecimal.valueOf(elapsedDays.toLong()), 0, RoundingMode.HALF_UP).longValueExact()
        // Compared without dividing, so a projection that only rounds up to the amount is not at risk.
        val above = Math.multiplyExact(spentMinor, totalDays.toLong()) > Math.multiplyExact(amountMinor, elapsedDays.toLong())
        val enoughElapsed = elapsedDays * 5 >= totalDays
        return BudgetProjection(projected, elapsedDays, totalDays, atRisk = above && enoughElapsed)
    }

    /**
     * BR-BUD-007 and BR-BUD-008: each alert notifies when its condition becomes true while the alert is
     * on, once per crossing (BR-NOT-006); when the condition stops holding, the alert can fire once more.
     * The state follows the condition also while the alert is off, so an alert turned on while its
     * condition already holds stays fired without notifying.
     */
    fun evaluateAlerts(
        amountMinor: Long,
        spentMinor: Long,
        period: Period,
        today: LocalDate,
        tendencyAlert: Boolean,
        exceededAlert: Boolean,
        state: BudgetAlertState,
    ): BudgetAlertOutcome {
        val atRisk = projection(amountMinor, spentMinor, period, today).atRisk
        val exceeded = spentMinor > amountMinor
        return BudgetAlertOutcome(
            notifyTendency = tendencyAlert && atRisk && !state.tendencyFired,
            notifyExceeded = exceededAlert && exceeded && !state.exceededFired,
            state = BudgetAlertState(tendencyFired = atRisk, exceededFired = exceeded),
        )
    }

    /**
     * FR-BUD-002: exceeded budgets first, finished one-time budgets last; inside each group, by name
     * ignoring letter case and accents.
     */
    fun listOrder(items: List<BudgetListItem>): List<BudgetListItem> =
        items.sortedWith(
            compareBy<BudgetListItem> {
                when {
                    it.finished -> 2
                    it.spentMinor > it.amountMinor -> 0
                    else -> 1
                }
            }.thenBy { TextKey.of(it.name) },
        )
}
