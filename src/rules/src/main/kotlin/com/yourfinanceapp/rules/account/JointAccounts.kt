package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionType

/** What an outflow of a joint account posts in its membership chat (BR-ACC-019, FR-CHT-003). */
enum class JointEvent(val code: String) {
    /** An expense from the joint account. */
    SPENT("spent"),

    /** A transfer out of the joint account. */
    WITHDREW("withdrew"),
}

/** How a transaction touches one joint account, as the other members are told of it (FR-NOT-006, BR-ACC-019). */
enum class JointActivity { OUTFLOW, INFLOW }

/** Joint accounts (FR-ACC-016 to FR-ACC-021, DEC-104, DEC-117). */
object JointAccounts {
    /** BR-ACC-018: debt accounts are never joint, and an account shared with a group cannot become joint. */
    fun checkShareable(type: AccountType, sharedWithGroup: Boolean): RuleResult<Unit> = when {
        type.isDebt -> RuleResult.rejected(SHAREABLE_RULE, "debt_account")
        sharedWithGroup -> RuleResult.rejected(SHAREABLE_RULE, "shared_with_group")
        else -> RuleResult.ok(Unit)
    }

    /** BR-ACC-018: a joint account is never shared with a group. */
    fun checkShareWithGroup(joint: Boolean): RuleResult<Unit> =
        if (joint) RuleResult.rejected(SHAREABLE_RULE, "joint_account") else RuleResult.ok(Unit)

    /** BR-ACC-019: money enters a joint account only by a transfer; no income is recorded in it. */
    fun checkRecord(type: TransactionType, intoJoint: Boolean): RuleResult<Unit> =
        if (type == TransactionType.INCOME && intoJoint) RuleResult.rejected(MONEY_RULE, "income") else RuleResult.ok(Unit)

    /** BR-ACC-021: only the author edits or deletes a transaction; a deleted author's transactions stay as they are. */
    fun checkAuthor(authorId: String?, userId: String): RuleResult<Unit> =
        if (authorId == userId) RuleResult.ok(Unit) else RuleResult.rejected(AUTHOR_RULE, "not_author")

    /** BR-ACC-026 (DEC-137): nobody leaves a joint account while their planned payments on it are active. */
    fun checkLeave(activePlannedPayments: Int): RuleResult<Unit> =
        if (activePlannedPayments == 0) RuleResult.ok(Unit) else RuleResult.rejected(LEAVE_RULE, "planned_payments")

    /**
     * BR-ACC-019: the event an outflow posts. An expense from the joint account is [JointEvent.SPENT], a
     * transfer out of it [JointEvent.WITHDREW]; money coming in posts nothing.
     */
    fun event(type: TransactionType, fromJoint: Boolean): JointEvent? = when {
        !fromJoint -> null
        type == TransactionType.EXPENSE -> JointEvent.SPENT
        type == TransactionType.TRANSFER -> JointEvent.WITHDREW
        else -> null
    }

    /** FR-NOT-006, BR-ACC-019: how the other members are told of a transaction of the joint account. */
    fun activity(fromJoint: Boolean, intoJoint: Boolean): JointActivity? = when {
        fromJoint -> JointActivity.OUTFLOW
        intoJoint -> JointActivity.INFLOW
        else -> null
    }

    const val SHAREABLE_RULE = "BR-ACC-018"
    const val MONEY_RULE = "BR-ACC-019"
    const val ONLINE_RULE = "BR-ACC-020"
    const val AUTHOR_RULE = "BR-ACC-021"
    const val LEAVE_RULE = "BR-ACC-026"
}
