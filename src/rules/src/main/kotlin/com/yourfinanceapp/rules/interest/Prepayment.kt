package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

/** How a plan splits its debt: equal principal (BR-ACC-013) or equal installments (BR-ACC-014). */
enum class PlanMethod(val code: String) {
    CONSTANT_PRINCIPAL("constant_principal"), FIXED_INSTALLMENT("fixed_installment");

    companion object {
        fun fromCode(code: String?): PlanMethod? = entries.firstOrNull { it.code == code }
    }
}

/** What paying ahead changes in a plan (DEC-241): it ends sooner, or each installment is lower. */
enum class PrepayMode(val code: String) {
    FEWER("fewer"), LOWER("lower");

    companion object {
        fun fromCode(code: String?): PrepayMode? = entries.firstOrNull { it.code == code }
    }
}

/** What is left after paying ahead, against what was left before: how many installments, the next one and the interest saved. */
data class PrepayOutcome(val installments: List<Installment>, val savedInterestMinor: Long)

/**
 * Paying installments ahead (FR-ACC-024, BR-ACC-029): the amount lowers the debt at once and what is
 * pending is calculated again with the rate of the plan, on the same dates.
 */
object Prepayment {
    const val RULE = "BR-ACC-029"

    /** [pending] in order of date; the most that can be paid is all their principal, and overdue ones go first. */
    fun check(pending: List<Installment>, amountMinor: Long, today: LocalDate): RuleResult<Long> {
        if (pending.isEmpty()) return RuleResult.rejected(RULE, "nothing_pending")
        if (pending.first().dueDate.isBefore(today)) return RuleResult.rejected(RULE, "overdue")
        val checked = Money.checkAmount(amountMinor)
        if (checked is RuleResult.Rejected) return checked
        if (amountMinor > pending.sumOf { it.principalMinor }) return RuleResult.rejected(RULE, "above_pending")
        return RuleResult.ok(amountMinor)
    }

    /**
     * What is pending after [amountMinor], already checked. With [PrepayMode.FEWER] each installment keeps what it paid
     * and the last ones disappear; with [PrepayMode.LOWER] all of them stay and share what is left. None when
     * everything was paid.
     */
    fun apply(pending: List<Installment>, amountMinor: Long, mode: PrepayMode, method: PlanMethod, monthlyRate: BigDecimal): PrepayOutcome {
        val owed = pending.sumOf { it.principalMinor } - amountMinor
        val first = pending.first()
        val left = if (owed <= 0) emptyList() else when (method) {
            PlanMethod.CONSTANT_PRINCIPAL -> {
                val share = if (mode == PrepayMode.FEWER) first.principalMinor
                else Money.toMinor(Money.fromMinor(owed).divide(BigDecimal(pending.size), MathContext.DECIMAL128))
                schedule(pending, owed, monthlyRate) { share }
            }
            PlanMethod.FIXED_INSTALLMENT -> {
                val payment = if (mode == PrepayMode.FEWER) first.principalMinor + first.interestMinor else Amortization.fixedPayment(owed, pending.size, monthlyRate)
                schedule(pending, owed, monthlyRate) { interest -> payment - interest }
            }
        }
        return PrepayOutcome(left, pending.sumOf { it.interestMinor } - left.sumOf { it.interestMinor })
    }

    /** On the dates of [pending] until nothing is owed; the last date takes whatever is left. */
    private fun schedule(pending: List<Installment>, owedMinor: Long, monthlyRate: BigDecimal, principal: (Long) -> Long): List<Installment> {
        var outstanding = owedMinor
        return buildList {
            for (old in pending) {
                if (outstanding == 0L) break
                val interest = Money.toMinor(Money.fromMinor(outstanding).multiply(monthlyRate))
                val repaid = if (old === pending.last()) outstanding else principal(interest).coerceIn(0, outstanding)
                outstanding -= repaid
                add(Installment(old.number, old.dueDate, repaid, interest, old.insuranceMinor))
            }
        }
    }
}

/**
 * The installments a payment ahead replaced, kept with its transaction so deleting it leaves the plan
 * as it was (BR-ACC-029). Written as text: `payment id|amount shown|date:principal:interest;…`, each
 * with `:insurance` when it has it.
 */
data class PrepaidPlan(val paymentId: String, val amountMinor: Long, val installments: List<Installment>) {
    fun encode(): String = "$paymentId|$amountMinor|" + installments.joinToString(";") { "${it.dueDate}:${it.principalMinor}:${it.interestMinor}" + if (it.insuranceMinor > 0) ":${it.insuranceMinor}" else "" }

    companion object {
        /** Null for anything that is not a plan written by [encode]. */
        fun decode(text: String?): PrepaidPlan? = try {
            text?.split('|')?.takeIf { it.size == 3 }?.let { (payment, amount, rows) ->
                PrepaidPlan(payment, amount.toLong(), rows.split(';').mapIndexed { i, row ->
                    val parts = row.split(':')
                    Installment(i + 1, LocalDate.parse(parts[0]), parts[1].toLong(), parts[2].toLong(), parts.getOrNull(3)?.toLong() ?: 0)
                })
            }
        } catch (_: RuntimeException) {
            null
        }
    }
}
