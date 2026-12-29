package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.account.CardCycle
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

/** How a rate is expressed (FR-ACC-011): effective annual, monthly, or nominal annual paid monthly. */
enum class RateType(val code: String) { EA("ea"), MV("mv"), NAMV("namv") }

object Rates {
    /** Scale of stored monthly rates, as in `installment_plan.monthly_rate` (NUMERIC(14,12)). */
    const val MONTHLY_RATE_SCALE = 12

    /** DEC-275: banks publish their rates with four decimals, such as 2.1594 %. */
    const val DECIMALS = 4
    private val HUNDRED = BigDecimal(100)

    /** From 0 to 100 % with up to [DECIMALS] decimals (BR-ACC-010, BR-ACC-011, BR-DBT-015). */
    fun isPercent(percent: BigDecimal): Boolean = percent.signum() >= 0 && percent <= HUNDRED && percent.stripTrailingZeros().scale() <= DECIMALS

    /**
     * Monthly effective rate as a fraction (BR-ACC-012): from EA, (1 + EA)^(1/12) − 1; from MV, MV;
     * from NAMV, NAMV ÷ 12. [percent] is the rate as typed, for example 26.82 for 26.82 %.
     */
    fun monthly(percent: BigDecimal, type: RateType): BigDecimal {
        require(percent.signum() >= 0 && percent <= BigDecimal(100)) { "rate is 0.00–100.00" }
        val fraction = percent.movePointLeft(2)
        val monthly = when (type) {
            RateType.EA -> BigDecimal(Math.pow(1.0 + fraction.toDouble(), 1.0 / 12.0) - 1.0)
            RateType.MV -> fraction
            RateType.NAMV -> fraction.divide(BigDecimal(12), MathContext.DECIMAL128)
        }
        return monthly.setScale(MONTHLY_RATE_SCALE, RoundingMode.HALF_UP)
    }

    /**
     * The effective annual rate, in percent, of a [monthly] rate as a fraction: (1 + i)^12 − 1. With two decimals:
     * the monthly rate was already rounded by the bank, so the next ones would not match its page.
     */
    fun effectiveAnnual(monthly: BigDecimal): BigDecimal = BigDecimal.ONE.add(monthly).pow(12).subtract(BigDecimal.ONE).movePointRight(2).setScale(2, RoundingMode.HALF_UP)
}

/** One installment of a plan: due date and its principal and interest in minor units, and the insurance paid with it (BR-DBT-021). */
data class Installment(val number: Int, val dueDate: LocalDate, val principalMinor: Long, val interestMinor: Long, val insuranceMinor: Long = 0) {
    val amountMinor: Long get() = principalMinor + interestMinor + insuranceMinor
}

object Amortization {
    private fun round(value: BigDecimal): Long = Money.toMinor(value)

    /** BR-ACC-014: what each fixed installment of [principalMinor] pays over [months], principal and interest. */
    internal fun fixedPayment(principalMinor: Long, months: Int, monthlyRate: BigDecimal): Long {
        val principal = Money.fromMinor(principalMinor)
        if (monthlyRate.signum() == 0) return round(principal.divide(BigDecimal(months), MathContext.DECIMAL128))
        val factor = BigDecimal.ONE.subtract(
            BigDecimal.ONE.divide(BigDecimal.ONE.add(monthlyRate).pow(months, MathContext.DECIMAL128), MathContext.DECIMAL128),
        )
        return round(principal.multiply(monthlyRate).divide(factor, MathContext.DECIMAL128))
    }

    /**
     * Credit card purchases and cash advances (BR-ACC-013): installment k repays P ÷ n plus interest on
     * the outstanding principal before it; which movements in one installment have a plan is said by
     * [com.yourfinanceapp.rules.ledger.Transactions.hasPlan]. The last installment absorbs rounding. They fall due with the statements of the card (BR-ACC-034), or the first
     * one month after [start] when its [cycle] is not known.
     */
    fun constantPrincipal(principalMinor: Long, installments: Int, monthlyRate: BigDecimal, start: LocalDate, cycle: CardCycle? = null): List<Installment> {
        require(principalMinor > 0) { "principal must be positive" }
        require(installments in 1..48) { "BR-TRX-022: 1–48 installments" }
        val principal = Money.fromMinor(principalMinor)
        val share = round(principal.divide(BigDecimal(installments), MathContext.DECIMAL128))
        var outstanding = principalMinor
        return (1..installments).map { k ->
            val interest = round(Money.fromMinor(outstanding).multiply(monthlyRate))
            val repaid = if (k == installments) outstanding else share
            outstanding -= repaid
            Installment(k, cycle?.dueDate(start, k) ?: start.plusMonths(k.toLong()), repaid, interest)
        }
    }

    /**
     * Loans and mortgages (BR-ACC-014): fixed installment P × i ÷ (1 − (1 + i)^−n), or P ÷ n when i = 0;
     * each splits into interest on the outstanding debt and principal. The last installment absorbs
     * rounding. The first falls due one month after [start].
     */
    fun fixedInstallment(principalMinor: Long, months: Int, monthlyRate: BigDecimal, start: LocalDate): List<Installment> {
        require(principalMinor > 0) { "principal must be positive" }
        require(months in 1..480) { "term is 1–480 months" }
        val payment = fixedPayment(principalMinor, months, monthlyRate)
        var outstanding = principalMinor
        return (1..months).map { k ->
            val interest = round(Money.fromMinor(outstanding).multiply(monthlyRate))
            val repaid = if (k == months) outstanding else payment - interest
            outstanding -= repaid
            Installment(k, start.plusMonths(k.toLong()), repaid, interest)
        }
    }
}
