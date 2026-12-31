package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext

/**
 * An account as statistics see it. [rateToLocal] is the rate of the day the balance refers to: the
 * latest rate for today's values, that day's rate for a historical point (BR-CUR-006).
 */
data class StatAccount(
    val id: String,
    val type: AccountType,
    val currency: String,
    val balanceMinor: Long,
    val rateToLocal: BigDecimal = BigDecimal.ONE,
    val excludedFromStatistics: Boolean = false,
    val creditLimitMinor: Long? = null,
    /** What its pockets hold (BR-ACC-032): part of the balance, but not available. */
    val pocketedMinor: Long = 0,
) {
    internal val local: BigDecimal get() = Conversion.convertExact(balanceMinor, rateToLocal)
}

/** Total of one currency, in that currency and in local currency (FR-STA-006). */
data class CurrencyBalance(val currency: String, val balanceMinor: Long, val localMinor: Long)

/** BR-STA-015. */
data class NetWorth(val assetsMinor: Long, val liabilitiesMinor: Long) {
    val netMinor: Long get() = assetsMinor - liabilitiesMinor
}

/** Balance statistics over the accounts not excluded from statistics (BR-STA-001), in local currency. */
object Balances {
    fun included(accounts: Collection<StatAccount>): List<StatAccount> = accounts.filter { !it.excludedFromStatistics }

    private fun total(accounts: Iterable<StatAccount>): BigDecimal = accounts.fold(BigDecimal.ZERO) { sum, it -> sum + it.local }

    /** Overall balance: one point of the balance trend (FR-STA-004). */
    fun overallMinor(accounts: Collection<StatAccount>): Long = Money.toMinor(total(included(accounts)))

    /** FR-STA-005: each account's balance, largest first; debt accounts are negative contributions. */
    fun byAccount(accounts: Collection<StatAccount>): List<KeyAmount> =
        included(accounts).map { KeyAmount(it.id, Money.toMinor(it.local)) }.sortedByDescending { it.amountMinor }

    /** FR-STA-006: totals by currency. */
    fun byCurrency(accounts: Collection<StatAccount>): List<CurrencyBalance> =
        included(accounts).groupBy { it.currency }.map { (currency, list) ->
            CurrencyBalance(currency, list.sumOf { it.balanceMinor }, Money.toMinor(total(list)))
        }.sortedByDescending { it.localMinor }

    /** BR-STA-014: balances of cash, checking, savings and general accounts, with what their pockets hold. */
    fun liquidMinor(accounts: Collection<StatAccount>): Long =
        Money.toMinor(total(included(accounts).filter { it.type.isLiquid }))

    /** DEC-253: what can be spent now: the liquid balances less what their pockets hold. */
    fun availableMinor(accounts: Collection<StatAccount>): Long =
        Money.toMinor(total(included(accounts).filter { it.type.isLiquid }.map { it.copy(balanceMinor = it.balanceMinor - it.pocketedMinor) }))

    /** BR-STA-015: the accounts with money of the user, a credit card with something in their favor among them. */
    fun owned(accounts: Collection<StatAccount>): List<StatAccount> = included(accounts).filter { it.balanceMinor > 0 }

    private fun assets(accounts: Collection<StatAccount>, lentOutstandingMinor: Long): BigDecimal =
        total(owned(accounts)) + Money.fromMinor(lentOutstandingMinor)

    /**
     * BR-STA-015: assets are the positive balances of the accounts plus outstanding lent debts;
     * liabilities are the debts of credit card, loan and mortgage accounts plus outstanding borrowed
     * debts that are not tracked in those accounts. Debt amounts come in local currency.
     */
    fun netWorth(accounts: Collection<StatAccount>, lentOutstandingMinor: Long, borrowedOutstandingMinor: Long): NetWorth {
        val owed = total(included(accounts).filter { it.type.isDebt && it.balanceMinor < 0 }).negate()
        return NetWorth(
            assetsMinor = Money.toMinor(assets(accounts, lentOutstandingMinor)),
            liabilitiesMinor = Money.toMinor(owed + Money.fromMinor(borrowedOutstandingMinor)),
        )
    }

    /** FR-STA-021: (cash + checking + savings + general) ÷ assets × 100; null without assets. */
    fun liquidity(accounts: Collection<StatAccount>, lentOutstandingMinor: Long): BigDecimal? {
        val assets = assets(accounts, lentOutstandingMinor)
        if (assets.signum() <= 0) return null
        return total(included(accounts).filter { it.type.isLiquid })
            .multiply(BigDecimal.valueOf(100)).divide(assets, MathContext.DECIMAL128)
    }
}
