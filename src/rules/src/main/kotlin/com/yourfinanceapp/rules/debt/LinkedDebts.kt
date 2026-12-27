package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult

/** What one side of a linked debt proposes to the other (FR-DBT-013). */
enum class LinkProposal(val code: String) {
    ADJUSTMENT("adjustment"),
    DUE_DATE("due_date"),
    ;

    companion object {
        fun of(code: String?): LinkProposal? = entries.firstOrNull { it.code == code }
    }
}

/** Linked debts between friends (FR-DBT-010 to FR-DBT-013, DEC-113, DEC-141 to DEC-143). */
object LinkedDebts {
    const val LINK_RULE = "BR-DBT-012"
    const val CHANGE_RULE = "BR-DBT-013"
    const val REPAY_RULE = "BR-DBT-014"

    /** BR-DBT-012, BR-SHR-003: a linked debt is lent to a friend, never to oneself. */
    fun checkFriend(isFriend: Boolean, toSelf: Boolean): RuleResult<Unit> = when {
        toSelf -> RuleResult.rejected(LINK_RULE, "self")
        !isFriend -> RuleResult.rejected("BR-SHR-003", "not_friend")
        else -> RuleResult.ok(Unit)
    }

    /** BR-DBT-013: only the borrower answers a debt lent to them, and only while it waits. */
    fun checkAnswer(pending: Boolean): RuleResult<Unit> =
        if (pending) RuleResult.ok(Unit) else RuleResult.rejected(CHANGE_RULE, "answered")

    /**
     * DEC-142: an adjustment of [deltaMinor] (positive or negative, never 0) leaves the pending balance
     * [outstandingMinor] at 0 or above; the new pending balance.
     */
    fun adjust(outstandingMinor: Long, deltaMinor: Long): RuleResult<Long> = when {
        deltaMinor == 0L -> RuleResult.rejected(CHANGE_RULE, "zero")
        outstandingMinor + deltaMinor < 0 -> RuleResult.rejected(CHANGE_RULE, "below_zero")
        else -> RuleResult.ok(outstandingMinor + deltaMinor)
    }

    /** DEC-142: the currency of an accepted linked debt does not change. */
    fun checkCurrencyChange(current: String, proposed: String?): RuleResult<Unit> =
        if (proposed == null || proposed.trim().uppercase() == current) RuleResult.ok(Unit) else RuleResult.rejected(CHANGE_RULE, "currency")

    /** BR-DBT-013: a proposal is answered by the other side, once. */
    fun checkProposalAnswer(proposerIsMe: Boolean, pending: Boolean): RuleResult<Unit> = when {
        proposerIsMe -> RuleResult.rejected(CHANGE_RULE, "own_proposal")
        !pending -> RuleResult.rejected(CHANGE_RULE, "answered")
        else -> RuleResult.ok(Unit)
    }

    /** BR-DBT-014: a repayment is confirmed or rejected once, by the person who did not record it (DEC-252). */
    fun checkRepaymentAnswer(pending: Boolean, recordedByMe: Boolean = false): RuleResult<Unit> = when {
        recordedByMe -> RuleResult.rejected(REPAY_RULE, "own_repayment")
        !pending -> RuleResult.rejected(REPAY_RULE, "answered")
        else -> RuleResult.ok(Unit)
    }
}
