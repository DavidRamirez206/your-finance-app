package com.yourfinanceapp.rules.planned

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant

/** How a shared fixed expense is divided among the members of its joint account (BR-PLN-015). */
enum class PlanSplit(val code: String) {
    EQUAL("equal"),
    PER_PERSON("per_person");

    companion object {
        fun of(code: String?): PlanSplit? = entries.firstOrNull { it.code == code }
    }
}

/** A member of the joint account; the owner is the oldest whatever their date (DEC-125). */
data class PlanMember(val userId: String, val owner: Boolean, val joinedAt: Instant)

/** What one member transfers into the joint account for one occurrence. */
data class PlanShare(val userId: String, val amountMinor: Long)

/**
 * Shared fixed expenses (FR-PLN-009 to FR-PLN-011): the planned payment of a joint account's owner, split
 * among the account's members, each of whom transfers their share; any member pays the expense.
 */
object SharedPlans {
    const val SHARE_RULE = "BR-PLN-015"
    const val PAY_RULE = "BR-PLN-016"
    const val CHANGE_RULE = "BR-PLN-017"

    /** DEC-125: the owner first, then by the date they joined, then by id so the order never ties. */
    fun seniority(members: List<PlanMember>): List<PlanMember> =
        members.sortedWith(compareBy<PlanMember>({ !it.owner }, { it.joinedAt }, { it.userId }))

    /** FR-PLN-009: only the owner of a joint account creates a shared fixed expense charged to it. */
    fun checkCreate(isJoint: Boolean, ownsAccount: Boolean): RuleResult<Unit> = when {
        !isJoint -> RuleResult.rejected(SHARE_RULE, "not_joint")
        !ownsAccount -> RuleResult.rejected(CHANGE_RULE, "owner_only")
        else -> RuleResult.ok(Unit)
    }

    /** BR-PLN-017: only the owner changes amount, split, recurrence or date, or deletes the plan. */
    fun checkOwner(isOwner: Boolean): RuleResult<Unit> =
        if (isOwner) RuleResult.ok(Unit) else RuleResult.rejected(CHANGE_RULE, "owner_only")

    /**
     * BR-PLN-015: amounts per person are set for members of the account only, none below zero, and they
     * add up exactly to the expense's amount. A member without an amount transfers nothing.
     */
    fun checkPerPerson(amountMinor: Long, amounts: Map<String, Long>, memberIds: Set<String>): RuleResult<Map<String, Long>> = when {
        amounts.keys.any { it !in memberIds } -> RuleResult.rejected(SHARE_RULE, "not_member")
        amounts.values.any { it < 0 } -> RuleResult.rejected(SHARE_RULE, "amount")
        amounts.values.sum() != amountMinor -> RuleResult.rejected(SHARE_RULE, "sum")
        else -> RuleResult.ok(amounts.filterValues { it > 0 })
    }

    /**
     * BR-PLN-015, BR-PLN-017: each current member's share. In equal parts the cents left go one each in
     * order of seniority (DEC-125). By amount per person, the amount of someone no longer a member passes
     * to the owner. The shares always add up to the expense; members whose share is zero are left out.
     */
    fun shares(split: PlanSplit, amountMinor: Long, members: List<PlanMember>, perPerson: Map<String, Long>): List<PlanShare> {
        val ordered = seniority(members)
        val shares = when (split) {
            PlanSplit.EQUAL -> {
                val base = amountMinor / ordered.size
                val left = (amountMinor % ordered.size).toInt()
                ordered.mapIndexed { index, it -> PlanShare(it.userId, base + if (index < left) 1 else 0) }
            }
            PlanSplit.PER_PERSON -> {
                val current = ordered.map { it.userId }.toSet()
                val departed = perPerson.filterKeys { it !in current }.values.sum()
                ordered.map { PlanShare(it.userId, (perPerson[it.userId] ?: 0) + if (it.owner) departed else 0) }
            }
        }
        return shares.filter { it.amountMinor > 0 }
    }

    /**
     * BR-PLN-016, DEC-145: the category of a payment. The owner's is the plan's; another member uses the one
     * they choose, or else the one remembered for them. A plan passed to a new owner may have none until
     * they choose one (DEC-148): then whoever pays chooses.
     */
    fun paymentCategory(isOwner: Boolean, planCategory: String?, chosen: String?, remembered: String?): RuleResult<String> = when {
        chosen != null -> RuleResult.ok(chosen)
        isOwner && planCategory != null -> RuleResult.ok(planCategory)
        remembered != null -> RuleResult.ok(remembered)
        else -> RuleResult.rejected(PAY_RULE, "category")
    }

    /** BR-PLN-016: an occurrence is paid once; the first payment closes it for everyone. */
    fun checkPayment(pending: Boolean): RuleResult<Unit> =
        if (pending) RuleResult.ok(Unit) else RuleResult.rejected(PAY_RULE, "paid")

    /**
     * BR-PLN-015, DEC-144: a member confirms their share of an occurrence once, after accepting it with a
     * source account, and only while they have a share in it.
     */
    fun checkShare(accepted: Boolean, shareMinor: Long, alreadyConfirmed: Boolean, occurrenceSkipped: Boolean): RuleResult<Unit> = when {
        !accepted -> RuleResult.rejected(SHARE_RULE, "not_accepted")
        shareMinor <= 0 -> RuleResult.rejected(SHARE_RULE, "no_share")
        alreadyConfirmed -> RuleResult.rejected(SHARE_RULE, "confirmed")
        occurrenceSkipped -> RuleResult.rejected(SHARE_RULE, "skipped")
        else -> RuleResult.ok(Unit)
    }
}
