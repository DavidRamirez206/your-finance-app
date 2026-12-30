package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.account.CardCycle
import com.yourfinanceapp.rules.ledger.Transactions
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

    /** What [owedMinor] costs in one month. */
    internal fun interest(owedMinor: Long, monthlyRate: BigDecimal): Long = round(Money.fromMinor(owedMinor).multiply(monthlyRate))

    /** BR-ACC-014: what each fixed installment of [principalMinor] pays over [months], principal and interest. */
    private fun fixedPayment(principalMinor: Long, months: Int, monthlyRate: BigDecimal): Long {
        val principal = Money.fromMinor(principalMinor)
        if (monthlyRate.signum() == 0) return round(principal.divide(BigDecimal(months), MathContext.DECIMAL128))
        val factor = BigDecimal.ONE.subtract(
            BigDecimal.ONE.divide(BigDecimal.ONE.add(monthlyRate).pow(months, MathContext.DECIMAL128), MathContext.DECIMAL128),
        )
        return round(principal.multiply(monthlyRate).divide(factor, MathContext.DECIMAL128))
    }

    /** What each of [installments] is: the principal it repays when they go down, or its total when they are equal. */
    internal fun size(owedMinor: Long, installments: Int, terms: PlanTerms): Long = when (terms.method) {
        PlanMethod.CONSTANT_PRINCIPAL -> round(Money.fromMinor(owedMinor).divide(BigDecimal(installments), MathContext.DECIMAL128))
        PlanMethod.FIXED_INSTALLMENT -> fixedPayment(owedMinor, installments, terms.monthlyRate)
    }

    /**
     * [owedMinor] on the dates of [slots] until nothing is owed, each one of [sizeMinor]: it has the interest of what was
     * owed before it and repays at least a cent. The last date takes whatever is left, with the rounding.
     */
    internal fun spread(slots: List<Installment>, owedMinor: Long, terms: PlanTerms, sizeMinor: Long): List<Installment> {
        var owed = owedMinor
        return buildList {
            for ((i, slot) in slots.withIndex()) {
                if (owed == 0L) break
                val interest = interest(owed, terms.monthlyRate)
                val share = if (terms.method == PlanMethod.CONSTANT_PRINCIPAL) sizeMinor else sizeMinor - interest
                val repaid = if (i == slots.lastIndex) owed else share.coerceIn(1, owed)
                owed -= repaid
                add(slot.copy(principalMinor = repaid, interestMinor = interest))
            }
        }
    }

    /** BR-ACC-013: the interest of the first month waits for the second payment. */
    internal fun firstWithoutInterest(plan: List<Installment>): List<Installment> =
        if (plan.size < 2) plan else listOf(plan[0].copy(interestMinor = 0), plan[1].copy(interestMinor = plan[0].interestMinor + plan[1].interestMinor)) + plan.drop(2)

    /** [owedMinor] on the dates of [slots], with nothing paid yet. */
    internal fun whole(slots: List<Installment>, owedMinor: Long, terms: PlanTerms): List<Installment> =
        spread(slots, owedMinor, terms, size(owedMinor, slots.size, terms)).let { if (terms.firstInterestFree) firstWithoutInterest(it) else it }

    /**
     * Credit card purchases and cash advances (BR-ACC-013), charged as [terms] say; which movements in one installment
     * have a plan is said by [Transactions.hasPlan]. They fall due with the statements of the card (BR-ACC-034), or the
     * first one month after [start] when its [cycle] is not known.
     */
    fun card(principalMinor: Long, installments: Int, terms: PlanTerms, start: LocalDate, cycle: CardCycle? = null): List<Installment> {
        require(principalMinor > 0) { "principal must be positive" }
        require(installments in 1..Transactions.MAX_INSTALLMENTS) { "BR-TRX-022: 1–${Transactions.MAX_INSTALLMENTS} installments" }
        return whole((1..installments).map { k -> Installment(k, cycle?.dueDate(start, k) ?: start.plusMonths(k.toLong()), 0, 0) }, principalMinor, terms)
    }

    /**
     * Loans and mortgages (BR-ACC-014): fixed installment P × i ÷ (1 − (1 + i)^−n), or P ÷ n when i = 0;
     * each splits into interest on the outstanding debt and principal. The last installment absorbs
     * rounding. The first falls due one month after [start].
     */
    fun fixedInstallment(principalMinor: Long, months: Int, monthlyRate: BigDecimal, start: LocalDate): List<Installment> {
        require(principalMinor > 0) { "principal must be positive" }
        require(months in 1..480) { "term is 1–480 months" }
        return whole((1..months).map { k -> Installment(k, start.plusMonths(k.toLong()), 0, 0) }, principalMinor, PlanTerms(monthlyRate))
    }
}
