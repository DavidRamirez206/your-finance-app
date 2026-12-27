package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextLimits

/**
 * Pockets (FR-ACC-027, FR-ACC-028, BR-ACC-032): money of an account set aside under a name. It is still in the account,
 * whose balance does not change, but nothing is paid with it until it is taken out.
 */
object Pockets {
    const val RULE = "BR-ACC-032"
    const val MAX_PER_ACCOUNT = 10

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
