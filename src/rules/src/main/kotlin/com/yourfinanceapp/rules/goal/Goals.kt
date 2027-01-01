package com.yourfinanceapp.rules.goal

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.text.TextLimits
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

/** An account as goal linking sees it; [linkedGoalId] is the goal that already holds it, if any. */
data class GoalAccount(val id: String, val type: AccountType, val linkedGoalId: String?)

/** A pocket as goal linking sees it; [linkedGoalId] holds it already, and [accountGoalId] its whole account. */
data class GoalPocket(val id: String, val accountId: String, val linkedGoalId: String?, val accountGoalId: String?)

/** Balance of a linked account, or what a linked pocket holds, and the latest rate to the goal's currency, 1 when equal (BR-CUR-006). */
data class LinkedBalance(val balanceMinor: Long, val rateToGoalCurrency: BigDecimal)

/** Progress of a goal (FR-GOL-003). */
data class GoalProgress(val targetMinor: Long, val savedMinor: Long) {
    /** Reached when the amount saved is at least the target. */
    val reached: Boolean get() = savedMinor >= targetMinor

    /** Percentage of the target already saved: exact, rounded only when shown (BR-XCT-003). */
    val percent: BigDecimal
        get() = BigDecimal.valueOf(savedMinor).multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(targetMinor), MathContext.DECIMAL128)
}

/** Whether to notify that the goal was reached, and the flag to keep (FR-GOL-006). */
data class GoalReachedOutcome(val notify: Boolean, val reachedNotified: Boolean)

/** What the goal list needs to order its rows (FR-GOL-002). */
data class GoalListItem(val id: String, val desiredDate: LocalDate)

object Goals {
    const val DESCRIPTION_MAX = 500

    /**
     * BR-GOL-001 and BR-GOL-004: name, target and amount already saved within their limits, and a
     * desired date later than [today], the day the goal is created or edited.
     */
    fun checkDefinition(
        name: String,
        targetMinor: Long,
        desiredDate: LocalDate,
        today: LocalDate,
        manualSavedMinor: Long = 0,
        description: String? = null,
    ): RuleResult<Unit> {
        val nameCheck = TextLimits.checkRequired(name, TextLimits.NAME, "BR-GOL-001")
        if (nameCheck is RuleResult.Rejected) return nameCheck
        val descriptionCheck = TextLimits.checkOptional(description, DESCRIPTION_MAX, "BR-GOL-001")
        if (descriptionCheck is RuleResult.Rejected) return descriptionCheck
        if (targetMinor < 1 || targetMinor > Money.MAX_AMOUNT_MINOR) {
            return RuleResult.rejected("BR-GOL-001", "target must be between 0.01 and 999,999,999.99")
        }
        val savedCheck = Money.checkAmountOrZero(manualSavedMinor, "BR-GOL-001")
        if (savedCheck is RuleResult.Rejected) return savedCheck
        if (!desiredDate.isAfter(today)) {
            return RuleResult.rejected("BR-GOL-004", "desired date must be later than today")
        }
        return RuleResult.ok(Unit)
    }

    /** BR-GOL-002: the accounts where people save: those of savings and, since many save in a digital wallet, the general ones (DEC-330). */
    val LINKABLE: Set<AccountType> = setOf(AccountType.SAVINGS, AccountType.GENERAL)

    /** BR-GOL-002: a savings or general account that no other goal holds. */
    fun checkLink(account: GoalAccount, goalId: String): RuleResult<Unit> = when {
        account.type !in LINKABLE -> RuleResult.rejected("BR-GOL-002", "only savings and general accounts can be linked")
        account.linkedGoalId != null && account.linkedGoalId != goalId ->
            RuleResult.rejected("BR-GOL-002", "the account is already linked to another goal")
        else -> RuleResult.ok(Unit)
    }

    /**
     * BR-GOL-009: a pocket saves for one goal at most, and never when its whole account does too: the same money would
     * count twice. [accountIds] are the accounts chosen for the goal along with it.
     */
    fun checkPocketLink(pocket: GoalPocket, goalId: String, accountIds: Collection<String>): RuleResult<Unit> = when {
        pocket.linkedGoalId != null && pocket.linkedGoalId != goalId -> RuleResult.rejected("BR-GOL-009", "linked")
        pocket.accountId in accountIds || (pocket.accountGoalId != null && pocket.accountGoalId != goalId) -> RuleResult.rejected("BR-GOL-009", "account_linked")
        else -> RuleResult.ok(Unit)
    }

    /** BR-GOL-009: an account whose pockets save for the goals [pocketGoalIds] is linked to none but [goalId]. */
    fun checkAccountPockets(pocketGoalIds: Collection<String>, goalId: String): RuleResult<Unit> =
        if (pocketGoalIds.all { it == goalId }) RuleResult.ok(Unit) else RuleResult.rejected("BR-GOL-009", "pocket_linked")

    /**
     * BR-GOL-005: a shared goal is linked to exactly one joint account: with [jointAccounts] joint accounts
     * among the [linkedAccounts] linked ones, either none is joint or the only account is.
     */
    fun checkShared(linkedAccounts: Int, jointAccounts: Int): RuleResult<Unit> =
        if (jointAccounts == 0 || linkedAccounts == 1) RuleResult.ok(Unit) else RuleResult.rejected("BR-GOL-005", "one_joint_account")

    /** BR-GOL-006: only the owner of the joint account changes or deletes a shared goal. */
    fun checkOwner(isOwner: Boolean): RuleResult<Unit> =
        if (isOwner) RuleResult.ok(Unit) else RuleResult.rejected("BR-GOL-006", "not_owner")

    /** BR-GOL-002: the accounts offered when linking accounts to [goalId]. */
    fun linkableAccounts(accounts: List<GoalAccount>, goalId: String): List<GoalAccount> =
        accounts.filter { checkLink(it, goalId) is RuleResult.Ok }

    /**
     * BR-GOL-003: with linked accounts, the sum of their balances converted with the latest rate,
     * rounded once; without them, the amount the user entered.
     */
    fun savedMinor(linked: Collection<LinkedBalance>, manualSavedMinor: Long): Long =
        if (linked.isEmpty()) {
            manualSavedMinor
        } else {
            Money.toMinor(
                linked.fold(BigDecimal.ZERO) { total, it -> total + Conversion.convertExact(it.balanceMinor, it.rateToGoalCurrency) },
            )
        }

    /** BR-GOL-003: the amount saved can be typed only while no account is linked. */
    fun manualSavedEditable(linkedAccountCount: Int): Boolean = linkedAccountCount == 0

    fun progress(targetMinor: Long, savedMinor: Long): GoalProgress {
        require(targetMinor > 0) { "BR-GOL-001: a goal target is greater than 0" }
        return GoalProgress(targetMinor, savedMinor)
    }

    /** FR-GOL-006: notified the first time the goal is reached, and never again. */
    fun evaluateReached(targetMinor: Long, savedMinor: Long, reachedNotified: Boolean): GoalReachedOutcome {
        val notify = savedMinor >= targetMinor && !reachedNotified
        return GoalReachedOutcome(notify, reachedNotified || notify)
    }

    /** BR-GOL-010: whether [savedMinor] is half of the target or more; an odd target needs the cent that is over. */
    fun hasHalf(targetMinor: Long, savedMinor: Long): Boolean = savedMinor >= targetMinor - targetMinor / 2

    /** FR-GOL-002: the nearest desired date first; equal dates keep the given order. */
    fun listOrder(items: List<GoalListItem>): List<GoalListItem> = items.sortedBy { it.desiredDate }
}
