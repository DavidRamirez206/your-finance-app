package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.time.CalendarUnit
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import java.time.LocalDate

/** Rolling presets of the history (FR-TRX-017): they end today and ignore the month start day. */
enum class RollingPreset { DAYS_7, DAYS_30, WEEKS_12, MONTHS_6, YEAR_1 }

/** The period filter of the history: none, one rolling preset, one calendar period or one custom range. */
sealed interface HistoryPeriod {
    data object All : HistoryPeriod

    data class Rolling(val preset: RollingPreset) : HistoryPeriod

    /** FR-TRX-018: [offset] 0 is the current period, -1 the previous one (BR-TRX-020). */
    data class Calendar(val unit: CalendarUnit, val offset: Int = 0) : HistoryPeriod

    /** FR-TRX-019: both dates included (BR-TRX-019). */
    data class Custom(val start: LocalDate, val end: LocalDate) : HistoryPeriod
}

/** BR-TRX-021: exactly one option; "none" by default. */
enum class KindFilter { NONE, NO_TRANSFERS, FROM_PLANNED_PAYMENTS }

/** What the user can do with a transaction they open (FR-TRX-024). */
data class TransactionActions(val fullEdit: Boolean, val reclassify: Boolean, val delete: Boolean)

/** The transaction history (FR-TRX-013 to FR-TRX-024). */
object History {
    /** BR-TRX-019: a custom range whose start is after its end is not applied. */
    fun checkRange(start: LocalDate, end: LocalDate): RuleResult<Period> =
        if (start.isAfter(end)) RuleResult.rejected("BR-TRX-019", "the start date is after the end date") else RuleResult.ok(Period(start, end))

    /** The dates a period filter covers, in the device time zone; null for no period filter. */
    fun period(filter: HistoryPeriod, today: LocalDate, calculator: PeriodCalculator): Period? = when (filter) {
        HistoryPeriod.All -> null
        is HistoryPeriod.Rolling -> when (filter.preset) {
            RollingPreset.DAYS_7 -> calculator.lastDays(7, today)
            RollingPreset.DAYS_30 -> calculator.lastDays(30, today)
            RollingPreset.WEEKS_12 -> calculator.lastWeeks(12, today)
            RollingPreset.MONTHS_6 -> calculator.lastMonths(6, today)
            RollingPreset.YEAR_1 -> calculator.lastYears(1, today)
        }
        is HistoryPeriod.Calendar -> {
            var period = calculator.current(filter.unit, today)
            repeat(kotlin.math.abs(filter.offset)) {
                period = if (filter.offset < 0) calculator.previous(filter.unit, period) else calculator.next(filter.unit, period)
            }
            period
        }
        is HistoryPeriod.Custom -> (checkRange(filter.start, filter.end) as? RuleResult.Ok)?.value
    }

    /** BR-TRX-021. */
    fun kindMatches(kind: KindFilter, type: TransactionType, origin: TransactionOrigin): Boolean = when (kind) {
        KindFilter.NONE -> true
        KindFilter.NO_TRANSFERS -> type != TransactionType.TRANSFER
        KindFilter.FROM_PLANNED_PAYMENTS -> origin == TransactionOrigin.PLANNED_PAYMENT
    }

    /**
     * BR-TRX-017: the account whose balance a transaction shows. A transfer shows the account the history is
     * filtered by: the source when it is among [filteredAccounts] or no account filter applies, the
     * destination otherwise.
     */
    fun balanceAccount(accountId: String?, sourceAccountId: String?, destinationAccountId: String?, filteredAccounts: Set<String>): String? =
        accountId ?: when {
            filteredAccounts.isEmpty() || sourceAccountId in filteredAccounts -> sourceAccountId
            else -> destinationAccountId
        }

    /** FR-TRX-024, BR-TRX-010, BR-TRX-011: full editing and deletion only for the latest transaction. */
    fun actions(latest: Boolean, deleted: Boolean): TransactionActions =
        if (deleted) TransactionActions(false, false, false) else TransactionActions(fullEdit = latest, reclassify = true, delete = latest)
}
