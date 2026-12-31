package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.budget.BudgetProgress
import com.yourfinanceapp.rules.budget.BudgetProjection
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How much a piece of advice presses: what can end badly soon, what is worth a change, and what goes well. */
enum class AdviceTone { URGENT, CARE, GOOD }

/** A piece of advice with the figures that explain it (FR-STA-027), in local currency unless it says another one. */
sealed interface Advice {
    /** Tells it apart from the others, so the user can hide just this one. */
    val key: String
    val tone: AdviceTone

    /** The money was not enough and part of it was borrowed. */
    data class Borrowing(val days: Int, val expensesMinor: Long, val incomeMinor: Long, val borrowedMinor: Long) : Advice {
        override val key get() = "borrowing"
        override val tone get() = AdviceTone.URGENT
    }

    /** What is there does not cover the payments of the next 30 days; [cardsMinor] of them is asked for by the credit cards without being planned. */
    data class PaymentsShort(val paymentsMinor: Long, val reachMinor: Long, val cardsMinor: Long = 0) : Advice {
        val missingMinor: Long get() = paymentsMinor - reachMinor
        override val key get() = "payments_short"
        override val tone get() = AdviceTone.URGENT
    }

    data class Overspending(val days: Int, val excessMinor: Long) : Advice {
        override val key get() = "overspending"
        override val tone get() = AdviceTone.URGENT
    }

    data class DebtLoad(val percent: BigDecimal) : Advice {
        override val key get() = "debt_load"
        override val tone get() = AdviceTone.URGENT
    }

    data class CardUse(val credit: Utilization) : Advice {
        override val key get() = "card_use"
        override val tone get() = AdviceTone.CARE
    }

    data class BudgetOver(val budgetId: String, val name: String, val excessMinor: Long, val currency: String) : Advice {
        override val key get() = "budget_over:$budgetId"
        override val tone get() = AdviceTone.CARE
    }

    /** What is left of a budget that would not last at this pace, and how much that is for each day to come. */
    data class BudgetPace(val budgetId: String, val name: String, val leftMinor: Long, val daysLeft: Int, val currency: String) : Advice {
        val perDayMinor: Long get() = leftMinor / daysLeft
        override val key get() = "budget_pace:$budgetId"
        override val tone get() = AdviceTone.CARE
    }

    /** How many days of expenses the available money covers, and what a month of them is. */
    data class NoCushion(val days: Int, val monthMinor: Long) : Advice {
        override val key get() = "no_cushion"
        override val tone get() = AdviceTone.CARE
    }

    data object RecordIncome : Advice {
        override val key get() = "record_income"
        override val tone get() = AdviceTone.CARE
    }

    data class Wants(val percent: BigDecimal, val days: Int) : Advice {
        override val key get() = "wants"
        override val tone get() = AdviceTone.CARE
    }

    data class SmallOnes(val count: Int, val totalMinor: Long, val yearlyMinor: Long) : Advice {
        override val key get() = "small_expenses"
        override val tone get() = AdviceTone.CARE
    }

    data class Saving(val percent: BigDecimal, val days: Int) : Advice {
        override val key get() = "saving"
        override val tone get() = AdviceTone.GOOD
    }
}

/** Where a budget stands in its period; finished budgets are not among them. */
data class BudgetState(val id: String, val name: String, val currency: String, val progress: BudgetProgress, val projection: BudgetProjection)

/** What the user's own records say of how they handle their money; everything in local currency but the budgets. */
data class MoneyHabits(
    /** The days looked at: [AdviceRules.window]. */
    val days: Int,
    val flow: CashFlow,
    /** Borrowed in those days from people, banks and credit cards, mortgages aside. */
    val borrowedMinor: Long,
    /** Spent in those days in categories of nature "want". */
    val wantMinor: Long,
    val liquidMinor: Long,
    /** What has to be paid up to 30 days from today, overdue ones included, and the planned income pending until then. */
    val paymentsMinor: Long,
    val plannedIncomeMinor: Long,
    /** Average of the last complete months; null without one. */
    val averageExpensesMinor: Long?,
    val debtRatioPercent: BigDecimal?,
    val credit: Utilization?,
    /** The small expenses of the last 30 days. */
    val small: SmallSpending?,
    val budgets: List<BudgetState> = emptyList(),
    /** What of [paymentsMinor] the credit cards ask for without being planned. */
    val cardsMinor: Long = 0,
)

/** BR-STA-018: which advice the user's figures call for, the most pressing first. */
object AdviceRules {
    const val WINDOW_DAYS = 90L

    /** With fewer days nothing is said about income and expenses: a salary may not have arrived yet. */
    const val MIN_DAYS = 30

    /** Hidden advice comes back after these days if its reason is still there. */
    const val HIDDEN_DAYS = 30L

    private val DEBT_LOAD = BigDecimal("43")
    private val CARD_USE = BigDecimal("50")
    private val SAVING_WELL = BigDecimal("20")
    private val MANY_WANTS = BigDecimal("30")
    private val MANY_SMALL = BigDecimal("10")

    /** The last [WINDOW_DAYS] days, today included, or since the first transaction when that is later. */
    fun window(today: LocalDate, historyStart: LocalDate): Period = Period(minOf(today, maxOf(today.minusDays(WINDOW_DAYS - 1), historyStart)), today)

    fun daysOf(period: Period): Int = ChronoUnit.DAYS.between(period.start, period.end).toInt() + 1

    fun of(habits: MoneyHabits): List<Advice> {
        val flow = habits.flow
        val known = habits.days >= MIN_DAYS
        val short = known && flow.netMinor < 0
        val savings = Flows.savingsRate(flow)?.takeIf { known }
        val savesWell = savings != null && savings >= SAVING_WELL
        val reach = habits.liquidMinor + habits.plannedIncomeMinor
        val advice = listOfNotNull(
            if (short && habits.borrowedMinor > 0) Advice.Borrowing(habits.days, flow.expensesMinor, flow.incomeMinor, habits.borrowedMinor) else null,
            if (habits.paymentsMinor > reach) Advice.PaymentsShort(habits.paymentsMinor, reach, habits.cardsMinor) else null,
            if (short && habits.borrowedMinor <= 0 && flow.incomeMinor > 0) Advice.Overspending(habits.days, -flow.netMinor) else null,
            habits.debtRatioPercent?.takeIf { it > DEBT_LOAD }?.let(Advice::DebtLoad),
            habits.credit?.takeIf { it.percent > CARD_USE }?.let(Advice::CardUse),
            habits.budgets.filter { it.progress.exceeded }.maxByOrNull { it.progress.percentUsed }
                ?.let { Advice.BudgetOver(it.id, it.name, -it.progress.leftMinor, it.currency) },
            habits.budgets.filter { !it.progress.exceeded && it.projection.atRisk && it.projection.elapsedDays < it.projection.totalDays }.maxByOrNull { it.progress.percentUsed }
                ?.let { Advice.BudgetPace(it.id, it.name, it.progress.leftMinor, it.projection.totalDays - it.projection.elapsedDays, it.currency) },
            habits.averageExpensesMinor?.takeIf { it > 0 && habits.liquidMinor < it }
                ?.let { month -> Advice.NoCushion((BigDecimal(maxOf(0, habits.liquidMinor)) * BigDecimal(30)).divideToIntegralValue(BigDecimal(month)).toInt(), month) },
            if (known && flow.incomeMinor == 0L && flow.expensesMinor > 0) Advice.RecordIncome else null,
            if (known && !savesWell && flow.incomeMinor > 0) Credit.debtToIncome(habits.wantMinor, flow.incomeMinor)?.takeIf { it > MANY_WANTS }?.let { Advice.Wants(it, habits.days) } else null,
            habits.small?.takeIf { !savesWell && (it.percent ?: BigDecimal.ZERO) >= MANY_SMALL }?.let { small -> small.yearlyMinor?.let { Advice.SmallOnes(small.count, small.totalMinor, it) } },
        )
        // Someone in trouble is not told that all goes well.
        return if (savesWell && advice.none { it.tone == AdviceTone.URGENT }) advice + Advice.Saving(savings!!, habits.days) else advice
    }

    /** What is worth knowing before borrowing more: that the money is not enough, or that debts already take too much of it. */
    fun beforeBorrowing(advice: List<Advice>): Advice? = advice.firstOrNull { it is Advice.Borrowing || it is Advice.Overspending || it is Advice.DebtLoad }
}
