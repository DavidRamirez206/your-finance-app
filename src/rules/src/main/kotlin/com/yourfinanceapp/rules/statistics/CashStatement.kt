package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.time.LocalDate

/** The three kinds of activity of a detailed cash flow, the ones companies report (BR-STA-016). */
enum class CashActivity { OPERATING, INVESTING, FINANCING }

/** What each line of a detailed cash flow adds up, in the order it is read (BR-STA-016). */
enum class CashLine(val activity: CashActivity) {
    INCOME(CashActivity.OPERATING),
    EXPENSE(CashActivity.OPERATING),
    LENT(CashActivity.INVESTING),
    LENT_RETURNED(CashActivity.INVESTING),
    PUT_ASIDE(CashActivity.INVESTING),
    TAKEN_BACK(CashActivity.INVESTING),
    BORROWED(CashActivity.FINANCING),
    BORROWED_PAID(CashActivity.FINANCING),
    CREDIT_TAKEN(CashActivity.FINANCING),
    CREDIT_PAID(CashActivity.FINANCING),
}

/**
 * What one transaction added to the everyday money, or took from it when [deltaMinor] is negative, in the currency of its
 * account; [rateToLocal] is the rate of its date (BR-STA-003). [categoryId] is the category its line shows: the one chosen
 * for an income, the top-level one of an expense. [debt] is the kind of the debt a debt transaction belongs to. [other] is
 * the account at the other side of a transfer, null when that one is everyday money too. [byOthers] tells that another
 * member of a joint account recorded it.
 */
data class CashMove(
    val date: LocalDate,
    val deltaMinor: Long,
    val type: TransactionType,
    val rateToLocal: BigDecimal = BigDecimal.ONE,
    val origin: TransactionOrigin = TransactionOrigin.MANUAL,
    val categoryId: String? = null,
    val debt: DebtKind? = null,
    val other: AccountType? = null,
    val byOthers: Boolean = false,
)

/** One line of the detailed cash flow, signed; only income and expenses have a category, null for "none". */
data class CashLineAmount(val line: CashLine, val categoryId: String?, val amountMinor: Long)

/**
 * The detailed cash flow of a period in local currency (FR-STA-025): the everyday money at its start and at its end, and
 * everything that explains the difference.
 */
data class CashStatement(
    val openingMinor: Long,
    val lines: List<CashLineAmount>,
    /** What the accounts created in the period already had. */
    val addedMinor: Long,
    /** What other members recorded in joint accounts. */
    val othersMinor: Long,
    val closingMinor: Long,
    /** Bought with credit in the period: it moves no everyday money until it is paid. */
    val onCreditMinor: Long,
) {
    fun net(activity: CashActivity): Long = lines.filter { it.line.activity == activity }.sumOf { it.amountMinor }

    /** What no transaction explains: how much the value of the money in other currencies changed. */
    val exchangeMinor: Long get() = closingMinor - openingMinor - addedMinor - othersMinor - lines.sumOf { it.amountMinor }

    val changeMinor: Long get() = closingMinor - openingMinor
}

/** BR-STA-016: the detailed cash flow, as companies report theirs, over the user's everyday money. */
object CashStatements {
    /** Everyday money is what every account holds, save insurance, investments and what is owed. */
    fun isEveryday(type: AccountType): Boolean = !type.isDebt && type != AccountType.INSURANCE && type != AccountType.INVESTMENT

    /** The line of [move]; null when it is between everyday accounts or someone else recorded it. */
    fun lineOf(move: CashMove): CashLine? {
        fun either(incoming: CashLine, outgoing: CashLine) = if (move.deltaMinor > 0) incoming else outgoing
        return when {
            move.byOthers -> null
            move.type == TransactionType.TRANSFER -> when (move.other?.isDebt) {
                null -> null
                true -> either(CashLine.CREDIT_TAKEN, CashLine.CREDIT_PAID)
                false -> either(CashLine.TAKEN_BACK, CashLine.PUT_ASIDE)
            }
            // BR-TRX-031: what comes back of an expense lowers the expenses.
            move.origin.givesBack -> CashLine.EXPENSE
            move.origin != TransactionOrigin.DEBT -> if (move.type == TransactionType.INCOME) CashLine.INCOME else CashLine.EXPENSE
            move.debt == DebtKind.LENT -> either(CashLine.LENT_RETURNED, CashLine.LENT)
            else -> either(CashLine.BORROWED, CashLine.BORROWED_PAID)
        }
    }

    /** BR-GRP-006: of an expense shared with others, the parts they owe were lent and the rest was spent. */
    fun shared(move: CashMove, othersMinor: Long): List<CashMove> {
        val lent = minOf(othersMinor, -move.deltaMinor)
        if (lent <= 0) return listOf(move)
        val part = move.copy(deltaMinor = -lent, origin = TransactionOrigin.DEBT, debt = DebtKind.LENT, categoryId = null)
        return if (lent == -move.deltaMinor) listOf(part) else listOf(move.copy(deltaMinor = move.deltaMinor + lent), part)
    }

    private fun total(moves: Collection<CashMove>): Long =
        Money.toMinor(moves.fold(BigDecimal.ZERO) { sum, it -> sum + Conversion.convertExact(it.deltaMinor, it.rateToLocal) })

    /**
     * The statement of [period] from the balances at its limits and what moved them. Each line is rounded once
     * (BR-XCT-003), and the lines add up exactly to the closing balance.
     */
    fun of(period: Period, openingMinor: Long, addedMinor: Long, closingMinor: Long, moves: Collection<CashMove>, onCreditMinor: Long): CashStatement {
        val inPeriod = moves.filter { it.date in period }
        val lines = inPeriod.groupBy { move -> lineOf(move)?.let { it to move.categoryId.takeIf { _ -> it.activity == CashActivity.OPERATING } } }
            .mapNotNull { (key, list) -> key?.let { (line, category) -> CashLineAmount(line, category, total(list)) } }
            .sortedWith(compareBy<CashLineAmount> { it.line }.thenByDescending { kotlin.math.abs(it.amountMinor) })
        return CashStatement(openingMinor, lines, addedMinor, total(inPeriod.filter { it.byOthers }), closingMinor, onCreditMinor)
    }
}
