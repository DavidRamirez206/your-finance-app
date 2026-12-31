package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.CalendarUnit
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Nature of a category (BR-CAT, BR-STA-012). */
enum class Nature(val code: String) {
    NONE("none"),
    MUST("must"),
    NEED("need"),
    WANT("want");

    companion object {
        fun fromCode(code: String): Nature = entries.first { it.code == code }

        /** BR-STA-012: the subcategory's nature, or the category's when there is no subcategory. */
        fun resolve(subcategoryNature: Nature?, categoryNature: Nature): Nature = subcategoryNature ?: categoryNature
    }
}

/**
 * A transaction as statistics see it. [date] is its local date in the device time zone; [rateToLocal]
 * is the rate of that date to the local currency, 1 when equal (BR-STA-003). [categoryId] is the
 * category or subcategory chosen, [topCategoryId] its top-level category and [nature] the nature
 * resolved with [Nature.resolve]. [accountExcluded] tells whether its account is excluded from
 * statistics, and [onCredit] whether it is a credit card, loan or mortgage account. [inInstallments] is a
 * credit card purchase in more than one installment: its installments are planned payments.
 */
data class StatTransaction(
    val id: String,
    val type: TransactionType,
    val origin: TransactionOrigin,
    val deleted: Boolean,
    val accountExcluded: Boolean,
    val date: LocalDate,
    val amountMinor: Long,
    val rateToLocal: BigDecimal = BigDecimal.ONE,
    val grossAmountMinor: Long? = null,
    val categoryId: String? = null,
    val topCategoryId: String? = categoryId,
    val nature: Nature = Nature.NONE,
    val tagIds: Set<String> = emptySet(),
    val counterpartyId: String? = null,
    val onCredit: Boolean = false,
    val inInstallments: Boolean = false,
) {
    internal val local: BigDecimal get() = Conversion.convertExact(amountMinor, rateToLocal)
}

/** An amount in local currency under a key (account, category, tag…); a null key is "none". */
data class KeyAmount(val key: String?, val amountMinor: Long)

/** Income and expenses of a period in local currency (FR-STA-010). */
data class CashFlow(val incomeMinor: Long, val expensesMinor: Long) {
    val netMinor: Long get() = incomeMinor - expensesMinor
}

/** One column of the money flow table (BR-STA-010); averages are null when there are no transactions. */
data class FlowSummary(val count: Int, val totalMinor: Long, val averagePerDayMinor: Long?, val averagePerTransactionMinor: Long?)

data class MoneyFlowTable(val income: FlowSummary, val expenses: FlowSummary)

/** Income by category and expenses by top-level category (FR-STA-020). */
data class IncomeExpenseLedger(
    val incomeMinor: Long,
    val incomeByCategory: List<KeyAmount>,
    val expensesMinor: Long,
    val expensesByCategory: List<KeyAmount>,
)

/** What the income of a period is grouped by (FR-STA-024). */
enum class IncomeView { CATEGORY, PAYER, TAG }

/** Income for the debt-to-income ratio; [usedGross] tells whether any gross amount was used (BR-STA-006). */
data class RatioIncome(val amountMinor: Long, val usedGross: Boolean)

/** Flow statistics. Every sum adds exact converted values and rounds once (BR-XCT-003). */
object Flows {
    /** BR-STA-001, BR-STA-002: not deleted, on an included account, and not a debt transaction. */
    private fun counts(transaction: StatTransaction, type: TransactionType): Boolean =
        transaction.type == type &&
            transaction.origin != TransactionOrigin.DEBT &&
            !transaction.deleted &&
            !transaction.accountExcluded

    fun isIncome(transaction: StatTransaction): Boolean = counts(transaction, TransactionType.INCOME)

    fun isExpense(transaction: StatTransaction): Boolean = counts(transaction, TransactionType.EXPENSE)

    private fun total(transactions: Iterable<StatTransaction>): Long =
        Money.toMinor(transactions.fold(BigDecimal.ZERO) { sum, it -> sum + it.local })

    private fun expenses(transactions: Collection<StatTransaction>, period: Period) =
        transactions.filter { isExpense(it) && it.date in period }

    private fun income(transactions: Collection<StatTransaction>, period: Period) =
        transactions.filter { isIncome(it) && it.date in period }

    private fun grouped(transactions: List<StatTransaction>, key: (StatTransaction) -> String?): List<KeyAmount> =
        transactions.groupBy(key).map { (k, list) -> KeyAmount(k, total(list)) }.sortedByDescending { it.amountMinor }

    /** FR-STA-010: income, expenses and net of [period]. */
    fun cashFlow(transactions: Collection<StatTransaction>, period: Period): CashFlow =
        CashFlow(total(income(transactions, period)), total(expenses(transactions, period)))

    /**
     * DEC-193: the local date with the largest expenses of [period] and their total in local currency; the
     * earliest of equal days. Null without expenses.
     */
    fun topExpenseDay(transactions: Collection<StatTransaction>, period: Period): Pair<java.time.LocalDate, Long>? =
        expenses(transactions, period).groupBy { it.date }.map { (day, list) -> day to total(list) }
            .filter { it.second > 0 }.sortedWith(compareByDescending<Pair<java.time.LocalDate, Long>> { it.second }.thenBy { it.first }).firstOrNull()

    /** DEC-193: net as a share of income, in percent with one decimal (half away from zero); null without income. */
    fun savingsRate(flow: CashFlow): java.math.BigDecimal? =
        if (flow.incomeMinor <= 0) null
        else java.math.BigDecimal(flow.netMinor).multiply(java.math.BigDecimal(100)).divide(java.math.BigDecimal(flow.incomeMinor), 1, java.math.RoundingMode.HALF_UP)

    /** FR-STA-011: the cash flow of every sub-period of [period] (BR-STA-004). */
    fun trend(transactions: Collection<StatTransaction>, period: Period, calculator: PeriodCalculator): List<Pair<Period, CashFlow>> =
        SubPeriods.split(period, calculator).map { it to cashFlow(transactions, it) }

    /** FR-STA-013: expenses by top-level category, largest first. */
    fun expensesByCategory(transactions: Collection<StatTransaction>, period: Period): List<KeyAmount> =
        grouped(expenses(transactions, period)) { it.topCategoryId }

    /**
     * FR-STA-013: expenses by tag, largest first; untagged expenses under a null key. An expense with
     * several tags counts in each, so the totals can exceed the period's expenses.
     */
    fun expensesByTag(transactions: Collection<StatTransaction>, period: Period): List<KeyAmount> = byTag(expenses(transactions, period))

    private fun byTag(transactions: List<StatTransaction>): List<KeyAmount> {
        val byTag = LinkedHashMap<String?, MutableList<StatTransaction>>()
        for (transaction in transactions) {
            val keys: Collection<String?> = if (transaction.tagIds.isEmpty()) listOf(null) else transaction.tagIds
            keys.forEach { byTag.getOrPut(it) { mutableListOf() }.add(transaction) }
        }
        return byTag.map { (tag, list) -> KeyAmount(tag, total(list)) }.sortedByDescending { it.amountMinor }
    }

    /**
     * FR-STA-024: where the income of the period came from, largest first: by the category the user chose, by who
     * paid it or by tag, where an income with several tags counts in each. What lacks one goes under a null key.
     */
    fun incomeBySource(transactions: Collection<StatTransaction>, period: Period, view: IncomeView): List<KeyAmount> =
        income(transactions, period).let { incomes ->
            when (view) {
                IncomeView.CATEGORY -> grouped(incomes) { it.categoryId }
                IncomeView.PAYER -> grouped(incomes) { it.counterpartyId }
                IncomeView.TAG -> byTag(incomes)
            }
        }

    /** BR-STA-016: the expenses of the period recorded in a credit card, loan or mortgage account. */
    fun expensesOnCredit(transactions: Collection<StatTransaction>, period: Period): Long = total(expenses(transactions, period).filter { it.onCredit })

    /** BR-STA-013: the largest expense transactions of the period in local currency, keyed by id. */
    fun topExpenses(transactions: Collection<StatTransaction>, period: Period, limit: Int = 5): List<KeyAmount> =
        expenses(transactions, period).map { KeyAmount(it.id, Money.toMinor(it.local)) }.sortedByDescending { it.amountMinor }.take(limit)

    /** FR-STA-014: expenses of each nature; "all" is their sum. */
    fun expensesByNature(transactions: Collection<StatTransaction>, period: Period): Map<Nature, Long> {
        val byNature = expenses(transactions, period).groupBy { it.nature }
        return Nature.entries.associateWith { total(byNature[it].orEmpty()) }
    }

    /** BR-STA-010: count, average per day gone by of the period on [today], average per transaction and total. */
    fun moneyFlowTable(transactions: Collection<StatTransaction>, period: Period, today: LocalDate): MoneyFlowTable {
        val days = period.until(today).days
        fun summary(list: List<StatTransaction>): FlowSummary {
            if (list.isEmpty()) return FlowSummary(0, 0, null, null)
            val exact = list.fold(BigDecimal.ZERO) { sum, it -> sum + it.local }
            return FlowSummary(
                count = list.size,
                totalMinor = Money.toMinor(exact),
                averagePerDayMinor = Money.toMinor(exact.divide(BigDecimal.valueOf(days), MathContext.DECIMAL128)),
                averagePerTransactionMinor = Money.toMinor(exact.divide(BigDecimal.valueOf(list.size.toLong()), MathContext.DECIMAL128)),
            )
        }
        return MoneyFlowTable(summary(income(transactions, period)), summary(expenses(transactions, period)))
    }

    /** FR-STA-020: income by category and expenses by top-level category. */
    fun ledger(transactions: Collection<StatTransaction>, period: Period): IncomeExpenseLedger {
        val incomes = income(transactions, period)
        val spent = expenses(transactions, period)
        return IncomeExpenseLedger(total(incomes), grouped(incomes) { it.categoryId }, total(spent), grouped(spent) { it.topCategoryId })
    }

    /** BR-STA-006: income of the period, using the gross amount where it was recorded. */
    fun incomeForRatio(transactions: Collection<StatTransaction>, period: Period): RatioIncome {
        val incomes = income(transactions, period)
        val exact = incomes.fold(BigDecimal.ZERO) { sum, it ->
            sum + Conversion.convertExact(it.grossAmountMinor ?: it.amountMinor, it.rateToLocal)
        }
        return RatioIncome(Money.toMinor(exact), incomes.any { it.grossAmountMinor != null })
    }

    /**
     * BR-STA-005, BR-STA-014: up to [count] complete months before the month of [today], oldest first.
     * A month is complete history when it starts on or after [historyStart], the user's first day.
     */
    fun completeMonths(today: LocalDate, calculator: PeriodCalculator, historyStart: LocalDate, count: Int = 3): List<Period> {
        val months = ArrayDeque<Period>()
        var month = calculator.previous(CalendarUnit.MONTH, calculator.current(CalendarUnit.MONTH, today))
        while (months.size < count && !month.start.isBefore(historyStart)) {
            months.addFirst(month)
            month = calculator.previous(CalendarUnit.MONTH, month)
        }
        return months.toList()
    }

    /**
     * Average monthly income or expenses over [months]; null when there is no complete month. With
     * [excludePlanned], transactions that came from planned payments or installments are left out
     * (expected amounts of BR-STA-005), and so are the purchases in installments: those are planned
     * payments already, and the same expense counts once (DEC-236).
     */
    fun averageMonthly(
        transactions: Collection<StatTransaction>,
        months: List<Period>,
        type: TransactionType,
        excludePlanned: Boolean = false,
    ): Long? {
        if (months.isEmpty()) return null
        require(type != TransactionType.TRANSFER) { "transfers are neither income nor expense" }
        val exact = transactions
            .filter { counts(it, type) && months.any { month -> it.date in month } }
            .filter { !excludePlanned || (it.origin == TransactionOrigin.MANUAL && !it.inInstallments) }
            .fold(BigDecimal.ZERO) { sum, it -> sum + it.local }
        return Money.toMinor(exact.divide(BigDecimal.valueOf(months.size.toLong()), MathContext.DECIMAL128))
    }
}
