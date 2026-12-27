package com.yourfinanceapp.rules.group

import com.yourfinanceapp.rules.RuleResult

/**
 * BR-GRP-006: of an expense shared with others, each person spends only their part. Whoever paid counts the expense less
 * the parts the others owe; whoever owes a part counts it as an expense of theirs, on the date of the expense and in the
 * category they choose. Paying it back is neither an expense nor an income: it only settles the debt.
 */
object SharedExpenses {
    const val RULE = "BR-GRP-006"

    /** What whoever paid [amountMinor] spent, when others owe [othersMinor] of it; never below 0. */
    fun ownPart(amountMinor: Long, othersMinor: Long): Long = maxOf(0, amountMinor - othersMinor)

    /** The parts others owe, or were asked for, fit in the expense; so it is not lowered below them. */
    fun checkFits(amountMinor: Long, othersMinor: Long): RuleResult<Unit> =
        if (othersMinor <= amountMinor) RuleResult.ok(Unit) else RuleResult.rejected(RULE, "amount")

    /** While somebody owes a part of it, an expense is neither deleted nor turned into something else. */
    fun checkRemove(othersMinor: Long): RuleResult<Unit> =
        if (othersMinor == 0L) RuleResult.ok(Unit) else RuleResult.rejected(RULE, "owed")

    /** A part of someone without the app is given up only while nothing of it was paid back. */
    fun checkGiveUp(linked: Boolean, records: Int): RuleResult<Unit> = when {
        linked -> RuleResult.rejected(RULE, "linked")
        records > 0 -> RuleResult.rejected(RULE, "has_records")
        else -> RuleResult.ok(Unit)
    }
}
