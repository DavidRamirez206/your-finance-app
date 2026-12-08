package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

/** BR-STA-008: debt and limits of the included credit cards, in local currency. */
data class Utilization(val percent: BigDecimal, val debtMinor: Long, val limitMinor: Long)

/** End-of-day debt and limit of one card (BR-STA-009). */
data class CardDay(val debtMinor: Long, val limitMinor: Long)

data class CardUtilization(val average: BigDecimal, val maximum: BigDecimal)

/**
 * A debt payment due on [dueDate], in local currency: an installment (principal plus interest) of a
 * credit card, loan or mortgage plan, or a planned payment in "Loans, interest" (BR-STA-007).
 * [groupId] is its account or planned payment; installments are always recurring.
 */
data class DebtPayment(val groupId: String, val dueDate: LocalDate, val amountMinor: Long, val recurring: Boolean)

/** Credit statistics. Percentages are exact; they are rounded only when shown (BR-XCT-003). */
object Credit {
    private val hundred = BigDecimal.valueOf(100)

    private fun percent(part: BigDecimal, whole: BigDecimal): BigDecimal = part.multiply(hundred).divide(whole, MathContext.DECIMAL128)

    /** BR-STA-008: Σ debt ÷ Σ limits × 100 today; null without included credit cards. */
    fun utilization(accounts: Collection<StatAccount>): Utilization? {
        val cards = Balances.included(accounts).filter { it.type == AccountType.CREDIT_CARD && it.creditLimitMinor != null }
        if (cards.isEmpty()) return null
        val debt = cards.fold(BigDecimal.ZERO) { sum, it -> sum + Conversion.convertExact(maxOf(0L, -it.balanceMinor), it.rateToLocal) }
        val limit = cards.fold(BigDecimal.ZERO) { sum, it -> sum + Conversion.convertExact(it.creditLimitMinor!!, it.rateToLocal) }
        if (limit.signum() <= 0) return null
        return Utilization(percent(debt, limit), Money.toMinor(debt), Money.toMinor(limit))
    }

    /** BR-STA-009: average and maximum of the daily utilization, each day with its own limit. */
    fun cardUtilization(days: List<CardDay>): CardUtilization? {
        val daily = days.filter { it.limitMinor > 0 }.map { percent(BigDecimal.valueOf(maxOf(0L, it.debtMinor)), BigDecimal.valueOf(it.limitMinor)) }
        if (daily.isEmpty()) return null
        val average = daily.fold(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(daily.size.toLong()), MathContext.DECIMAL128)
        return CardUtilization(average, daily.max())
    }

    /** BR-STA-006: recurring debt payments ÷ income × 100; null without income. */
    fun debtToIncome(paymentsMinor: Long, incomeMinor: Long): BigDecimal? =
        if (incomeMinor <= 0) null else percent(BigDecimal.valueOf(paymentsMinor), BigDecimal.valueOf(incomeMinor))

    /** BR-STA-007, FR-STA-018: recurring debt payments due in [period], by group, largest first. */
    fun recurringDebtPayments(payments: Collection<DebtPayment>, period: Period): List<KeyAmount> =
        payments.filter { it.recurring && it.dueDate in period }
            .groupBy { it.groupId }
            .map { (group, list) -> KeyAmount(group, list.sumOf { it.amountMinor }) }
            .sortedByDescending { it.amountMinor }
}
