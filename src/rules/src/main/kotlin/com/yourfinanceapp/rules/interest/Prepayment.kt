package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.money.Money
import java.time.LocalDate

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
        val owed = pending.sumOf { it.principalMinor }
        if (owed == 0L) return RuleResult.rejected(RULE, "nothing_pending")
        if (pending.first().dueDate.isBefore(today)) return RuleResult.rejected(RULE, "overdue")
        val checked = Money.checkAmount(amountMinor)
        if (checked is RuleResult.Rejected) return checked
        if (amountMinor > owed) return RuleResult.rejected(RULE, "above_pending")
        return RuleResult.ok(amountMinor)
    }

    /**
     * What is pending after [amountMinor], already checked. With [PrepayMode.FEWER] each installment keeps its size and
     * the last ones disappear; with [PrepayMode.LOWER] all of them stay and share what is left. None when everything was
     * paid, but for interest that was already owed ([keepOwedInterest]).
     */
    fun apply(pending: List<Installment>, amountMinor: Long, mode: PrepayMode, terms: PlanTerms): PrepayOutcome {
        val owed = pending.sumOf { it.principalMinor }
        val left = owed - amountMinor
        val next = pending.first()
        val size = when {
            mode == PrepayMode.LOWER -> Amortization.size(left, pending.size, terms)
            terms.method == PlanMethod.CONSTANT_PRINCIPAL -> next.principalMinor
            // Not the amount of the next one: its interest may wait for the second, or be that of two months (BR-ACC-013).
            else -> next.principalMinor + Amortization.interest(owed, terms.monthlyRate)
        }
        val installments = keepOwedInterest(pending, Amortization.spread(pending, left, terms, size), terms)
        return PrepayOutcome(installments, pending.sumOf { it.interestMinor } - installments.sumOf { it.interestMinor })
    }

    /**
     * BR-ACC-013, BR-ACC-029: when the first payment has no interest, that of the first month is not lost in [left], what
     * replaces [pending]: it still waits for the second payment, or stays in the next one, alone when nothing else is owed.
     */
    internal fun keepOwedInterest(pending: List<Installment>, left: List<Installment>, terms: PlanTerms): List<Installment> {
        if (!terms.firstInterestFree || pending.isEmpty()) return left
        val next = pending.first()
        if (next.interestMinor == 0L) return Amortization.firstWithoutInterest(left)
        val waiting = next.interestMinor - Amortization.interest(pending.sumOf { it.principalMinor }, terms.monthlyRate)
        return when {
            waiting <= 0 -> left
            left.isEmpty() -> listOf(next.copy(principalMinor = 0, interestMinor = waiting))
            else -> listOf(left.first().let { it.copy(interestMinor = it.interestMinor + waiting) }) + left.drop(1)
        }
    }
}

/**
 * The installments a payment ahead replaced, kept with its transaction so deleting it leaves the plan
 * as it was (BR-ACC-029). Written as text: `payment id|amount shown|date:principal:interest;…`, each
 * with `:insurance` when it has it. The payment of a whole credit card can lower several plans (BR-ACC-044), one per line;
 * one that ends in `|billed` has what was calculated of the installments it paid for which the bank charged another amount
 * (BR-ACC-046). With the id of the card, one without installments says what it put in it aside from them ([aside]), one that
 * ends in `|unpaid`, what was missing of the last ones ([unpaid]), and one that ends in `|said`, what it paid of what the
 * user had said of a statement ([said]).
 */
data class PrepaidPlan(val paymentId: String, val amountMinor: Long, val installments: List<Installment>, val kind: Kind = Kind.LOWERED) {
    enum class Kind { LOWERED, BILLED, SAID, UNPAID }

    val billed: Boolean get() = kind == Kind.BILLED

    fun encode(): String = "$paymentId|$amountMinor|" + installments.joinToString(";") { "${it.dueDate}:${it.principalMinor}:${it.interestMinor}" + if (it.insuranceMinor > 0) ":${it.insuranceMinor}" else "" } +
        if (kind == Kind.LOWERED) "" else "|${kind.name.lowercase()}"

    companion object {
        /** Of the plans written by [encode], those that a movement lowered, with what was pending before it. */
        fun lowered(text: String?): List<PrepaidPlan> = decode(text).filter { it.kind == Kind.LOWERED && it.installments.isNotEmpty() }

        /** What a payment put in the card [accountId] besides the principal of its installments; null when it is nothing. */
        fun aside(accountId: String, amountMinor: Long): PrepaidPlan? = if (amountMinor == 0L) null else PrepaidPlan(accountId, amountMinor, emptyList())

        /** What the movement that keeps [text] put aside in the card [accountId], as [aside] wrote it. */
        fun asideIn(text: String?, accountId: String): Long = decode(text).filter { it.paymentId == accountId && it.kind == Kind.LOWERED }.sumOf { it.amountMinor }

        /** BR-ACC-044: what was missing of the installments due [on] a day that a payment of the card [accountId] paid. */
        fun unpaid(accountId: String, on: LocalDate, amountMinor: Long): PrepaidPlan = PrepaidPlan(accountId, amountMinor, listOf(Installment(1, on, amountMinor, 0)), Kind.UNPAID)

        /** What the movement that keeps [text] left missing of the installments of the card [accountId], as [unpaid] wrote it, by their date. */
        fun unpaidIn(text: String?, accountId: String): List<Pair<LocalDate, Long>> =
            decode(text).filter { it.paymentId == accountId && it.kind == Kind.UNPAID }.flatMap { it.installments }.map { it.dueDate to it.principalMinor }

        /**
         * BR-ACC-047: what a payment of the card [accountId] paid of the interest, and of the late interest, that the user had
         * said of the statement due [on] a day; null when it is nothing.
         */
        fun said(accountId: String, on: LocalDate?, moreInterestMinor: Long, lateInterestMinor: Long): PrepaidPlan? =
            if (on == null || moreInterestMinor == 0L && lateInterestMinor == 0L) null else PrepaidPlan(accountId, moreInterestMinor + lateInterestMinor, listOf(Installment(1, on, moreInterestMinor, lateInterestMinor)), Kind.SAID)

        /** What the movement that keeps [text] paid of that, as [said] wrote it: the interest and the late interest. */
        fun saidIn(text: String?, accountId: String, on: LocalDate): Pair<Long, Long> =
            decode(text).filter { it.paymentId == accountId && it.kind == Kind.SAID }.flatMap { it.installments }.filter { it.dueDate == on }.let { rows -> rows.sumOf { it.principalMinor } to rows.sumOf { it.interestMinor } }

        /** Null when there is none, so nothing is kept. */
        fun encode(plans: List<PrepaidPlan>): String? = plans.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.encode() }

        /** The plans written by [encode]; none for anything else. */
        fun decode(text: String?): List<PrepaidPlan> = try {
            text?.split('\n')?.map { line ->
                val parts = line.split('|').also { require(it.size in 3..4) }
                val (payment, amount, rows) = parts
                PrepaidPlan(payment, amount.toLong(), if (rows.isEmpty()) emptyList() else rows.split(';').mapIndexed { i, row ->
                    val values = row.split(':')
                    Installment(i + 1, LocalDate.parse(values[0]), values[1].toLong(), values[2].toLong(), values.getOrNull(3)?.toLong() ?: 0)
                }, if (parts.size == 3) Kind.LOWERED else Kind.entries.first { it != Kind.LOWERED && it.name.lowercase() == parts[3] })
            }.orEmpty()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }
}
