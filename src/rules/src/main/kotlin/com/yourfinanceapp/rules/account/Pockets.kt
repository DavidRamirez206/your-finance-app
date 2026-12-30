package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextLimits
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/**
 * Pockets (FR-ACC-027, FR-ACC-028, FR-ACC-031, BR-ACC-032, BR-ACC-035): money of an account set aside under a name. It is still in the account,
 * whose balance does not change, but nothing is paid with it until it is taken out.
 */
object Pockets {
    const val RULE = "BR-ACC-032"
    const val INCOME_RULE = "BR-ACC-035"
    const val MAX_PER_ACCOUNT = 10
    const val PERCENT_DECIMALS = 2
    private val WHOLE = BigDecimal(100)

    /** What the account can spend: its balance less what its pockets hold. */
    fun availableMinor(balanceMinor: Long, pocketedMinor: Long): Long = balanceMinor - pocketedMinor

    /** An account of the user alone, of a type that has pockets and with room for one more. */
    fun checkNew(type: AccountType, joint: Boolean, existing: Int): RuleResult<Unit> = when {
        !type.acceptsPockets -> RuleResult.rejected(RULE, "type")
        joint -> RuleResult.rejected(RULE, "joint")
        existing >= MAX_PER_ACCOUNT -> RuleResult.rejected(RULE, "too_many")
        else -> RuleResult.ok(Unit)
    }

    /** The name, trimmed; [others] are those of the other pockets of the account. */
    fun checkName(name: String, others: Collection<String>): RuleResult<String> {
        val checked = TextLimits.checkRequired(name, TextLimits.NAME, RULE)
        return if (checked is RuleResult.Ok && others.any { TextKey.sameName(it, name) }) RuleResult.rejected(RULE, "duplicate") else checked
    }

    /** Puts [amountMinor] in a pocket that holds [pocketMinor]; answers what it holds then. */
    fun put(amountMinor: Long, pocketMinor: Long, availableMinor: Long): RuleResult<Long> = when (val checked = Money.checkAmount(amountMinor)) {
        is RuleResult.Rejected -> checked
        is RuleResult.Ok -> if (amountMinor > availableMinor) RuleResult.rejected(RULE, "not_available") else RuleResult.ok(Math.addExact(pocketMinor, amountMinor))
    }

    /** Takes [amountMinor] out of a pocket that holds [pocketMinor]; answers what it holds then. */
    fun take(amountMinor: Long, pocketMinor: Long): RuleResult<Long> = when (val checked = Money.checkAmount(amountMinor)) {
        is RuleResult.Rejected -> checked
        is RuleResult.Ok -> if (amountMinor > pocketMinor) RuleResult.rejected(RULE, "not_in_pocket") else RuleResult.ok(pocketMinor - amountMinor)
    }

    /** DEC-279: only an empty pocket is deleted; what it holds is taken out first, so nothing goes back unseen. */
    fun checkDelete(pocketMinor: Long): RuleResult<Unit> = if (pocketMinor == 0L) RuleResult.ok(Unit) else RuleResult.rejected(RULE, "not_empty")

    /**
     * BR-ACC-035: the part of each new income of the account that goes to the pocket, in percent; null or 0 is none.
     * [others] are those of the other pockets of the account: together they never take more than the whole income.
     */
    fun checkIncomePercent(percent: BigDecimal?, others: Collection<BigDecimal>): RuleResult<BigDecimal?> = when {
        percent == null || percent.signum() == 0 -> RuleResult.ok(null)
        percent.signum() < 0 || percent > WHOLE || percent.stripTrailingZeros().scale() > PERCENT_DECIMALS -> RuleResult.rejected(INCOME_RULE, "percent")
        others.fold(percent, BigDecimal::add) > WHOLE -> RuleResult.rejected(INCOME_RULE, "total")
        else -> RuleResult.ok(percent.setScale(PERCENT_DECIMALS))
    }

    /** What [percent] of [incomeMinor] is, rounded down: the parts never add up to more than the income. */
    fun incomePartMinor(incomeMinor: Long, percent: BigDecimal): Long =
        BigDecimal(incomeMinor).multiply(percent).divide(WHOLE, 0, RoundingMode.DOWN).longValueExact()

    /**
     * A pocket and an income: the [percent] it takes of it, what the income already left in it ([givenMinor], in
     * [moves] times) and what it holds now.
     */
    data class IncomePart(val pocketId: String, val percent: BigDecimal, val heldMinor: Long, val givenMinor: Long = 0, val moves: Int = 0)

    /** Money that an income puts in a pocket, positive, or that leaves it because the income changed, negative. */
    data class IncomeMove(val id: String, val pocketId: String, val percent: BigDecimal, val deltaMinor: Long, val afterMinor: Long)

    /**
     * What each pocket receives of the income [transactionId], or gives back when it is corrected or deleted:
     * [incomeMinor] is null when it is no longer an income of the account. A pocket gives back what it still holds at most.
     */
    fun shareIncome(transactionId: String, incomeMinor: Long?, parts: Collection<IncomePart>): List<IncomeMove> = parts.mapNotNull { part ->
        val target = if (incomeMinor == null) 0 else incomePartMinor(incomeMinor, part.percent)
        val delta = maxOf(target - part.givenMinor, -part.heldMinor)
        if (delta == 0L) null else IncomeMove(moveId(transactionId, part.pocketId, part.moves), part.pocketId, part.percent, delta, Math.addExact(part.heldMinor, delta))
    }

    /** The device and the server derive the same id, so a move made offline is the one of the server. */
    fun moveId(transactionId: String, pocketId: String, number: Int): String =
        UUID.nameUUIDFromBytes("pocket-income:$transactionId:$pocketId:$number".toByteArray(Charsets.UTF_8)).toString()

    /**
     * An account with pockets keeps a type that has them and its currency, and its opening balance still holds them:
     * [balanceMinor] is the one it would have.
     */
    fun checkAccountChange(pockets: Int, pocketedMinor: Long, type: AccountType, sameCurrency: Boolean, balanceMinor: Long): RuleResult<Unit> = when {
        pockets == 0 -> RuleResult.ok(Unit)
        !type.acceptsPockets -> RuleResult.rejected(RULE, "type")
        !sameCurrency -> RuleResult.rejected(RULE, "currency")
        balanceMinor < pocketedMinor -> RuleResult.rejected(RULE, "in_pockets")
        else -> RuleResult.ok(Unit)
    }
}
