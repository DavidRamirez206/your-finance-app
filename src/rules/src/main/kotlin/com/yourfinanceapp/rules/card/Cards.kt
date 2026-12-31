package com.yourfinanceapp.rules.card

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.planned.RecurrenceSpec
import com.yourfinanceapp.rules.text.TextLimits
import java.time.LocalDate

/** How often a bank charges the handling fee of a card (BR-ACC-030). */
enum class FeeFrequency(val code: String, private val unit: String, private val every: Int) {
    MONTHLY("monthly", "month", 1),
    QUARTERLY("quarterly", "month", 3),
    YEARLY("yearly", "year", 1);

    /** The recurrence of a fee whose first charge is on [first]. */
    fun recurrence(first: LocalDate) = if (unit == "year") RecurrenceSpec(unit, every) else RecurrenceSpec(unit, every, monthlyMode = "by_day", monthDay = first.dayOfMonth)

    companion object {
        /** The frequency of a stored recurrence; null when it is not one of a fee. */
        fun of(spec: RecurrenceSpec?): FeeFrequency? = entries.firstOrNull { it.unit == spec?.unit && it.every == spec.every }
    }
}

/** A charge of a fee that was not paid yet. */
data class FeeCharge(val id: String, val dueDate: LocalDate, val amountMinor: Long)

/** BR-ACC-031: what is owed of a fee, and the charges that the money of the account covers whole, oldest first. */
data class FeeOwed(val charges: List<FeeCharge>, val covered: List<FeeCharge>) {
    val totalMinor: Long get() = charges.sumOf { it.amountMinor }
    val coveredMinor: Long get() = covered.sumOf { it.amountMinor }
}

/** The two kinds of card (DEC-247). */
enum class CardKind(val code: String) {
    /** It spends the money of the account it is linked to, and has none of its own. */
    DEBIT("debit"),

    /** It lends money: its debt, limit and rate are its own. */
    CREDIT("credit");

    companion object { fun fromCode(code: String): CardKind = entries.first { it.code == code } }
}

/**
 * Cards are things of their own (DEC-247) and may have a handling fee (DEC-248). A debit card always has the savings,
 * checking or general account it spends from; a credit card can have the one it is paid from.
 */
object Cards {
    /** Every month has these days, so no charge is skipped. */
    const val LAST_FEE_DAY = 28

    /** BR-ACC-027: the name of a debit card; a credit card has the name of its own record. */
    fun checkName(name: String): RuleResult<String> = TextLimits.checkRequired(name, TextLimits.NAME, "BR-ACC-027")

    /** BR-ACC-027: a debit card needs an account and a credit card may have none; either way it is a savings, checking or general account. */
    fun checkAccount(kind: CardKind, accountType: AccountType?): RuleResult<Unit> = when {
        accountType == null -> if (kind == CardKind.DEBIT) RuleResult.rejected("BR-ACC-027", "account_required") else RuleResult.ok(Unit)
        !accountType.acceptsDebitCard -> RuleResult.rejected("BR-ACC-027", "not_offered")
        else -> RuleResult.ok(Unit)
    }

    /** BR-ACC-030: a fee is an expense that repeats without an end, on a day every month has, in the currency of the account it is charged to. */
    fun checkFee(type: TransactionType, firstCharge: LocalDate, recurrence: RecurrenceSpec?, currency: String, accountCurrency: String): RuleResult<Unit> = when {
        type != TransactionType.EXPENSE || FeeFrequency.of(recurrence) == null || recurrence?.end != "never" -> RuleResult.rejected("BR-ACC-030", "schedule")
        firstCharge.dayOfMonth > LAST_FEE_DAY -> RuleResult.rejected("BR-ACC-030", "day")
        currency != accountCurrency -> RuleResult.rejected("BR-ACC-030", "currency")
        else -> RuleResult.ok(Unit)
    }

    /**
     * BR-ACC-031: every charge up to [today] that was not paid adds up. [availableMinor] is what the account can spend:
     * its balance, or what is left of the limit of a credit card. Each charge is paid whole and the oldest goes first,
     * so one that does not fit stops the ones after it.
     */
    fun owed(pending: List<FeeCharge>, today: LocalDate, availableMinor: Long): FeeOwed {
        val charges = pending.filter { it.dueDate <= today }.sortedBy { it.dueDate }
        var left = availableMinor
        return FeeOwed(charges, charges.takeWhile { charge -> (charge.amountMinor <= left).also { if (it) left -= charge.amountMinor } })
    }
}
