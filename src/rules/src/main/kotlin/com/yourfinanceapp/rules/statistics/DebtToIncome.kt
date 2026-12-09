package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.time.CalendarUnit
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import java.math.BigDecimal
import java.time.LocalDate

/**
 * The debt-to-income ratio of the payables gauge and of its card (BR-STA-006, DEC-154). [percent] is null
 * when the period has no income: the ratio is then shown as "no income yet", never as a percentage.
 */
data class DebtToIncomeRatio(val period: Period, val paymentsMinor: Long, val income: RatioIncome, val percent: BigDecimal?) {
    val noIncome: Boolean get() = percent == null
}

/** DEC-154: which month the ratio looks at, and the ratio itself. */
object DebtToIncome {
    /** The last complete month by the user's month start day; the current month while there is none yet. */
    fun period(today: LocalDate, calculator: PeriodCalculator, historyStart: LocalDate): Period =
        Flows.completeMonths(today, calculator, historyStart, count = 1).lastOrNull() ?: calculator.current(CalendarUnit.MONTH, today)

    fun of(payments: Collection<DebtPayment>, transactions: Collection<StatTransaction>, today: LocalDate, calculator: PeriodCalculator, historyStart: LocalDate): DebtToIncomeRatio {
        val period = period(today, calculator, historyStart)
        val paid = Credit.recurringDebtPayments(payments, period).sumOf { it.amountMinor }
        val income = Flows.incomeForRatio(transactions, period)
        return DebtToIncomeRatio(period, paid, income, Credit.debtToIncome(paid, income.amountMinor))
    }
}
