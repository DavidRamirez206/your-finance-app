package com.yourfinanceapp.rules.home

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import com.yourfinanceapp.rules.time.PeriodOption
import java.time.LocalDate

/** Which periods a card offers: none, those of BR-HOM-002, or the outlook ones of BR-STA-004. */
enum class CardPeriods(val options: List<PeriodOption>) {
    NONE(emptyList()),
    HISTORY(PeriodOption.history),
    OUTLOOK(PeriodOption.outlook),

    /** The upcoming planned payments look forward: a month already over has none (FR-HOM-011). */
    UPCOMING(PeriodOption.history - PeriodOption.LAST_MONTH),
}

/** The dashboard cards of the catalog (FR-HOM-004), with their periods and default period (FR-STA-004 to FR-STA-021, FR-STA-024). */
enum class CardKind(val code: String, val periods: CardPeriods, val defaultPeriod: PeriodOption?) {
    SPENDING_BREAKDOWN("spending_breakdown", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    LATEST_TRANSACTIONS("latest_transactions", CardPeriods.NONE, null),
    UPCOMING_PLANNED_PAYMENTS("upcoming_planned_payments", CardPeriods.UPCOMING, PeriodOption.THIS_MONTH),
    BALANCE_TREND("balance_trend", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    BALANCE_BY_ACCOUNT("balance_by_account", CardPeriods.NONE, null),
    BALANCE_BY_CURRENCY("balance_by_currency", CardPeriods.NONE, null),
    PLANNED_BY_CATEGORY("planned_by_category", CardPeriods.OUTLOOK, PeriodOption.NEXT_30_DAYS),
    PLANNED_TIMELINE("planned_timeline", CardPeriods.OUTLOOK, PeriodOption.NEXT_30_DAYS),
    BALANCE_FORECAST("balance_forecast", CardPeriods.OUTLOOK, PeriodOption.NEXT_30_DAYS),
    CASH_FLOW("cash_flow", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    CASH_FLOW_TREND("cash_flow_trend", CardPeriods.HISTORY, PeriodOption.LAST_6_MONTHS),
    PERIOD_COMPARISON("period_comparison", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    SPENDING_BY_CATEGORY("spending_by_category", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    SPENDING_BY_NATURE("spending_by_nature", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    CREDIT_UTILIZATION("credit_utilization", CardPeriods.NONE, null),
    UTILIZATION_BY_CARD("utilization_by_card", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    DEBT_TO_INCOME("debt_to_income", CardPeriods.NONE, null), // DEC-154: its month is fixed by rule
    RECURRING_DEBT_PAYMENTS("recurring_debt_payments", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    MONEY_FLOW("money_flow", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    INCOME_EXPENSE_LEDGER("income_expense_ledger", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    ASSETS("assets", CardPeriods.HISTORY, PeriodOption.LAST_1_YEAR),
    INCOME_BY_SOURCE("income_by_source", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    SMALL_EXPENSES("small_expenses", CardPeriods.HISTORY, PeriodOption.THIS_MONTH),
    ;

    companion object {
        fun fromCode(code: String): CardKind? = entries.firstOrNull { it.code == code }
    }
}

/** The fixed cards, always first and in this order (FR-HOM-002). */
enum class FixedCard { GAUGES, ACCOUNTS }

/** The home layout: its movable cards (FR-HOM-003 to FR-HOM-006) and each card's period (FR-HOM-012, FR-STA-023). */
object HomeLayout {
    /** FR-HOM-002: gauges, then accounts; neither is removed or moved. */
    val FIXED: List<FixedCard> = listOf(FixedCard.GAUGES, FixedCard.ACCOUNTS)

    /** FR-HOM-003: the movable cards of a new user. */
    val DEFAULT: List<CardKind> = listOf(CardKind.SPENDING_BREAKDOWN, CardKind.LATEST_TRANSACTIONS, CardKind.UPCOMING_PLANNED_PAYMENTS)

    /** BR-HOM-004: a list of known cards, each at most once. */
    fun check(codes: List<String>): RuleResult<List<CardKind>> {
        val kinds = codes.map { CardKind.fromCode(it) ?: return RuleResult.rejected("BR-HOM-004", "unknown card") }
        if (kinds.distinct().size != kinds.size) return RuleResult.rejected("BR-HOM-004", "a card is on the home once")
        return RuleResult.ok(kinds)
    }

    /** FR-HOM-004: the card goes last; a card already on the home is refused (BR-HOM-004). */
    fun add(cards: List<CardKind>, kind: CardKind): RuleResult<List<CardKind>> =
        if (kind in cards) RuleResult.rejected("BR-HOM-004", "the card is already on the home") else RuleResult.ok(cards + kind)

    /** FR-HOM-005: the card returns to the catalog. */
    fun remove(cards: List<CardKind>, kind: CardKind): List<CardKind> = cards - kind

    /** FR-HOM-006: [kind] moves to [index] among the movable cards. */
    fun move(cards: List<CardKind>, kind: CardKind, index: Int): List<CardKind> {
        if (kind !in cards) return cards
        val rest = cards - kind
        return rest.toMutableList().apply { add(index.coerceIn(0, rest.size), kind) }
    }

    /** BR-HOM-002, BR-STA-004: the period must be one the card offers. */
    fun checkPeriod(kind: CardKind, period: PeriodOption): RuleResult<PeriodOption> = when {
        kind.periods == CardPeriods.NONE -> RuleResult.rejected("BR-HOM-002", "the card has no period")
        period !in kind.periods.options -> RuleResult.rejected("BR-HOM-002", "the card does not offer this period")
        else -> RuleResult.ok(period)
    }

    /** The period the card shows: the one chosen, else its default. */
    fun periodOf(kind: CardKind, chosen: Map<CardKind, PeriodOption>): PeriodOption? = chosen[kind] ?: kind.defaultPeriod

    /**
     * FR-HOM-011: the dates the upcoming planned payments card covers, from today forward. A calendar period
     * ends with its current unit; a rolling one counts forward from today, today included.
     */
    fun upcoming(option: PeriodOption, today: LocalDate, calculator: PeriodCalculator): Period = when (option) {
        PeriodOption.TODAY, PeriodOption.THIS_WEEK, PeriodOption.THIS_MONTH, PeriodOption.THIS_YEAR ->
            Period(today, calculator.current(option.calendarUnit!!, today).end)
        PeriodOption.LAST_7_DAYS -> Period(today, today.plusDays(6))
        PeriodOption.LAST_30_DAYS -> Period(today, today.plusDays(29))
        PeriodOption.LAST_12_WEEKS -> Period(today, today.plusWeeks(12).minusDays(1))
        PeriodOption.LAST_6_MONTHS -> Period(today, today.plusMonths(6).minusDays(1))
        PeriodOption.LAST_1_YEAR -> Period(today, today.plusYears(1).minusDays(1))
        PeriodOption.LAST_5_YEARS -> Period(today, today.plusYears(5).minusDays(1))
        else -> option.resolve(today, calculator)
    }
}

/** BR-HOM-001: the accounts of the accounts card. */
object HomeAccounts {
    const val MAX = 3

    /**
     * The accounts shown: the stored selection without deleted accounts; when nothing of it is left, the most
     * recently created accounts, up to 3. [newestFirst] lists the user's accounts, newest first.
     */
    fun shown(selection: List<String>, newestFirst: List<String>): List<String> {
        val kept = selection.filter { it in newestFirst }
        return kept.ifEmpty { newestFirst.take(MAX) }
    }

    /** A selection of 1 to 3 different accounts, all of them existing. */
    fun check(selection: List<String>, existing: Collection<String>): RuleResult<List<String>> = when {
        selection.distinct().size != selection.size -> RuleResult.rejected("BR-HOM-001", "an account is chosen once")
        selection.isEmpty() -> RuleResult.rejected("BR-HOM-001", "at least one account is shown")
        selection.size > MAX -> RuleResult.rejected("BR-HOM-001", "at most $MAX accounts are shown")
        selection.any { it !in existing } -> RuleResult.rejected("BR-XCT-008", "the account no longer exists")
        else -> RuleResult.ok(selection)
    }

    /** FR-HOM-008: selecting a fourth account is refused (A1). */
    fun select(current: List<String>, id: String): RuleResult<List<String>> = when {
        id in current -> RuleResult.ok(current)
        current.size >= MAX -> RuleResult.rejected("BR-HOM-001", "at most $MAX accounts are shown")
        else -> RuleResult.ok(current + id)
    }

    /** FR-HOM-008: deselecting the last account is refused (A2). */
    fun deselect(current: List<String>, id: String): RuleResult<List<String>> = when {
        id !in current -> RuleResult.ok(current)
        current.size == 1 -> RuleResult.rejected("BR-HOM-001", "at least one account is shown")
        else -> RuleResult.ok(current - id)
    }
}
