package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult

/** Account types (FR-ACC-002) with the transactions they accept (BR-TRX-003). */
enum class AccountType(val code: String, val acceptsIncome: Boolean, val acceptsExpense: Boolean, val isDebt: Boolean) {
    GENERAL("general", true, true, false),
    CASH("cash", true, true, false),
    CHECKING("checking", true, true, false),
    CREDIT_CARD("credit_card", false, true, true),
    SAVINGS("savings", true, true, false),
    BONUS("bonus", true, true, false),
    INSURANCE("insurance", true, true, false),
    INVESTMENT("investment", true, true, false),
    LOAN("loan", true, true, true),
    MORTGAGE("mortgage", true, true, true);

    /** BR-STA-014: money the user can use now, also that of a digital wallet, which is a general account. */
    val isLiquid: Boolean get() = this == GENERAL || this == CASH || this == CHECKING || this == SAVINGS

    /** BR-ACC-027: a debit card takes its money from a savings, checking or general account. */
    val acceptsDebitCard: Boolean get() = isLiquid && this != CASH

    /** BR-ACC-032: money is set aside in pockets where it is kept to be spent. */
    val acceptsPockets: Boolean get() = isLiquid

    /** FR-ACC-002: whether a new account can have this type; the accounts that already have another one keep it. */
    val offered: Boolean get() = isLiquid || this == CREDIT_CARD

    companion object {
        fun fromCode(code: String): AccountType = entries.first { it.code == code }
    }
}

/** What an account allows its balance to reach (BR-ACC-004); [pocketedMinor] is what its pockets hold (BR-ACC-032). */
data class AccountLimits(val type: AccountType, val creditLimitMinor: Long? = null, val pocketedMinor: Long = 0) {
    init {
        require(pocketedMinor >= 0) { "a pocket never holds less than 0" }
        require(type != AccountType.CREDIT_CARD || creditLimitMinor != null) { "a credit card has a credit limit" }
    }

    /** Lowest allowed balance, or null when there is none (loans and mortgages). */
    val floorMinor: Long?
        get() = when (type) {
            AccountType.CREDIT_CARD -> -creditLimitMinor!!
            AccountType.LOAN, AccountType.MORTGAGE -> null
            else -> pocketedMinor
        }

    /** Money that can still leave the account; null when unbounded (shown when an operation is rejected). */
    fun availableMinor(balanceMinor: Long): Long? = floorMinor?.let { balanceMinor - it }

    /** Checks the balance an operation would leave (BR-ACC-004, BR-TRX-008). */
    fun checkBalance(newBalanceMinor: Long): RuleResult<Long> {
        val floor = floorMinor
        return when {
            floor == null || newBalanceMinor >= floor -> RuleResult.ok(newBalanceMinor)
            // The account has the money, but it is set aside.
            !type.isDebt && newBalanceMinor >= 0 -> RuleResult.rejected("BR-ACC-032", "in_pockets")
            else -> RuleResult.rejected("BR-ACC-004", "balance would be below the allowed minimum by ${floor - newBalanceMinor}")
        }
    }
}

/** One account's view of a transaction, in recording order (BR-TRX-009). */
data class LedgerEntry(val accountId: String, val sequence: Long, val transactionId: String, val deleted: Boolean = false)

/**
 * The latest-transaction rule (BR-TRX-009, BR-TRX-010): a transaction can be fully edited or deleted
 * only when it is the last non-deleted entry of every account it affects (both, for a transfer).
 * Older transactions only allow note, category and tags (BR-TRX-011).
 */
object LatestTransaction {
    fun latestOf(entries: Collection<LedgerEntry>): LedgerEntry? =
        entries.filter { !it.deleted }.maxByOrNull { it.sequence }

    /** [entriesByAccount] holds, for every account the transaction affects, that account's entries. */
    fun canFullyEdit(transactionId: String, entriesByAccount: Map<String, Collection<LedgerEntry>>): Boolean =
        entriesByAccount.isNotEmpty() && entriesByAccount.values.all { latestOf(it)?.transactionId == transactionId }

    fun checkFullEdit(transactionId: String, entriesByAccount: Map<String, Collection<LedgerEntry>>): RuleResult<Unit> =
        if (canFullyEdit(transactionId, entriesByAccount)) {
            RuleResult.ok(Unit)
        } else {
            RuleResult.rejected("BR-TRX-010", "only the latest transaction of every affected account can be edited or deleted")
        }

    /**
     * BR-PLN-013: the transactions of a confirmed installment are deleted together, and only when, taken
     * together, they are the latest non-deleted transactions of every account they affect: no other
     * transaction comes after any of them in any of those accounts. [entriesByAccount] holds the entries
     * of every account the transactions affect.
     */
    fun checkGroupDelete(transactionIds: Set<String>, entriesByAccount: Map<String, Collection<LedgerEntry>>): RuleResult<Unit> {
        val together = entriesByAccount.isNotEmpty() && entriesByAccount.values.all { entries ->
            val active = entries.filter { !it.deleted }
            val first = active.filter { it.transactionId in transactionIds }.minOfOrNull { it.sequence }
            first != null && active.none { it.sequence > first && it.transactionId !in transactionIds }
        }
        return if (together) {
            RuleResult.ok(Unit)
        } else {
            RuleResult.rejected("BR-PLN-013", "a confirmed installment is deleted only while its transactions are the latest of every affected account")
        }
    }
}

/**
 * Effect of a transaction on one account. An edit reverts the old effect and applies the new one in a
 * single operation (BR-TRX-012); the resulting balance must respect the account's limits.
 */
object BalanceChange {
    fun apply(limits: AccountLimits, balanceMinor: Long, deltaMinor: Long): RuleResult<Long> =
        limits.checkBalance(Math.addExact(balanceMinor, deltaMinor))

    fun replace(limits: AccountLimits, balanceMinor: Long, oldDeltaMinor: Long, newDeltaMinor: Long): RuleResult<Long> =
        limits.checkBalance(Math.addExact(Math.subtractExact(balanceMinor, oldDeltaMinor), newDeltaMinor))
}
