package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.notification.ReminderTimes
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Lent: the user is owed money. Borrowed: the user owes money. */
enum class DebtKind(val code: String) {
    LENT("lent"),
    BORROWED("borrowed");

    companion object {
        fun fromCode(code: String): DebtKind = entries.first { it.code == code }
    }
}

/** Who the money comes from or goes to (FR-DBT-001 to FR-DBT-003). */
enum class DebtSource(val code: String) {
    PERSON("person"),
    BANK_LOAN("bank_loan"),
    CREDIT_CARD("credit_card");

    companion object {
        fun fromCode(code: String): DebtSource = entries.first { it.code == code }
    }
}

enum class DebtStatus(val code: String) {
    ACTIVE("active"),
    CLOSED("closed");

    companion object {
        fun fromCode(code: String): DebtStatus = entries.first { it.code == code }
    }
}

/** Action of a debt record (FR-DBT-004). */
enum class DebtAction(val code: String) {
    REPAY("repay"),
    INCREASE("increase");

    companion object {
        fun fromCode(code: String): DebtAction = entries.first { it.code == code }
    }
}

/** Every movement of money a debt causes: its creation and its records. */
enum class DebtMovement { CREATE, REPAY, INCREASE }

/** Outstanding amount, in the debt's currency, and status (FR-DBT-009). */
data class DebtState(val outstandingMinor: Long, val status: DebtStatus)

/** Current due date, null while there is none, the earlier ones and whether the overdue notification was sent (FR-DBT-007, FR-DBT-008). */
data class DueDates(val current: LocalDate?, val previous: List<LocalDate> = emptyList(), val overdueNotified: Boolean = false)

data class OverdueOutcome(val notify: Boolean, val overdueNotified: Boolean)

/** What the debt lists need to filter and order (FR-DBT-005, FR-DBT-006). */
data class DebtListItem(val id: String, val kind: DebtKind, val status: DebtStatus, val createdAt: LocalDateTime)

object Debts {
    /** BR-DBT-009: what a debt brings never enters a credit card, which takes no incomes (BR-TRX-003). [deltaMinor] is what it moves in the account. */
    fun checkArrives(type: com.yourfinanceapp.rules.ledger.AccountType, deltaMinor: Long): RuleResult<Unit> =
        if (deltaMinor > 0 && type == com.yourfinanceapp.rules.ledger.AccountType.CREDIT_CARD) RuleResult.rejected("BR-DBT-009", "into_credit_card") else RuleResult.ok(Unit)

    /** BR-DBT-008: the active list shows this many debts. */
    const val ACTIVE_LIST_SIZE = 10

    /**
     * BR-DBT-009, BR-DBT-007 and BR-DBT-005: account and amount are required; a debt with a person names a
     * counterparty; the due date, which only a debt shared with a friend needs ([needsDueDate]), is not earlier than
     * [today], the creation date. Only borrowed money can come from a bank loan or a credit card.
     */
    fun checkDefinition(
        kind: DebtKind,
        source: DebtSource,
        amountMinor: Long,
        dueDate: LocalDate?,
        today: LocalDate,
        hasCounterparty: Boolean,
        hasAccount: Boolean,
        needsDueDate: Boolean = false,
        /** BR-DBT-020: it was owed before the user recorded it, so its due date can be past. */
        existed: Boolean = false,
    ): RuleResult<Unit> {
        if (existed && needsDueDate) return RuleResult.rejected("BR-DBT-020", "linked")
        if (kind == DebtKind.LENT && source != DebtSource.PERSON) {
            return RuleResult.rejected("BR-DBT-009", "money is lent to a person")
        }
        // DEC-172: a bank loan is owed to a saved bank, as a debt with a person is owed to that person.
        if ((source == DebtSource.PERSON || source == DebtSource.BANK_LOAN) && !hasCounterparty) return RuleResult.rejected("BR-DBT-007", "counterparty required")
        if (!hasAccount) return RuleResult.rejected("BR-DBT-009", "account required")
        val amountCheck = Money.checkAmount(amountMinor)
        if (amountCheck is RuleResult.Rejected) return amountCheck
        if (dueDate == null) return if (needsDueDate) RuleResult.rejected("BR-DBT-009", "due date required") else RuleResult.ok(Unit)
        if (!existed && dueDate.isBefore(today)) return RuleResult.rejected("BR-DBT-005", "due date cannot be earlier than the creation date")
        return RuleResult.ok(Unit)
    }

    /**
     * DEC-172: the terms of a bank loan: a rate from 0 to 100 %, its type, and a term of 1 to 480 months.
     * Its installments are fixed (D44, D46) and its due date is that of the last one.
     */
    fun bankLoanPlan(amountMinor: Long, rate: java.math.BigDecimal?, rateType: com.yourfinanceapp.rules.interest.RateType?, termMonths: Int?, start: LocalDate, insuranceMinor: Long = 0): RuleResult<List<com.yourfinanceapp.rules.interest.Installment>> {
        if (rate == null || !com.yourfinanceapp.rules.interest.Rates.isPercent(rate)) return RuleResult.rejected("BR-DBT-015", "rate")
        if (rateType == null) return RuleResult.rejected("BR-DBT-015", "rate_type")
        if (termMonths == null || termMonths !in 1..480) return RuleResult.rejected("BR-DBT-015", "term")
        if (amountMinor <= 0) return RuleResult.rejected("BR-TRX-001", "amount must be greater than 0")
        checkInsurance(true, insuranceMinor).let { if (it is RuleResult.Rejected) return it }
        val monthly = com.yourfinanceapp.rules.interest.Rates.monthly(rate, rateType)
        return RuleResult.ok(com.yourfinanceapp.rules.interest.Amortization.fixedInstallment(amountMinor, termMonths, monthly, start).map { it.copy(insuranceMinor = insuranceMinor) })
    }

    /** BR-DBT-021: only a bank loan has a monthly insurance; 0 is none. */
    fun checkInsurance(bankLoan: Boolean, insuranceMinor: Long): RuleResult<Unit> = when {
        insuranceMinor == 0L -> RuleResult.ok(Unit)
        !bankLoan -> RuleResult.rejected("BR-DBT-021", "bank_only")
        insuranceMinor !in 1..com.yourfinanceapp.rules.money.Money.MAX_AMOUNT_MINOR -> RuleResult.rejected("BR-DBT-021", "amount")
        else -> RuleResult.ok(Unit)
    }

    /**
     * BR-DBT-020: what recording a debt changes in its account. The money of one that [existed] moved before the user
     * recorded it: the system puts it into the account, or takes it out, together with the movement of the debt, so
     * the balance never goes below zero for it and ends as it was.
     */
    fun openingDelta(kind: DebtKind, accountAmountMinor: Long, existed: Boolean): Long {
        val movement = accountDelta(kind, DebtMovement.CREATE, accountAmountMinor)
        val injected = if (existed) -movement else 0L
        return injected + movement
    }

    /** FR-DBT-019: only a debt without a movement of its own is deleted by itself, while it has no records. */
    fun checkDelete(existed: Boolean, records: Int): RuleResult<Unit> = when {
        !existed -> RuleResult.rejected("BR-DBT-020", "movement")
        records > 0 -> RuleResult.rejected("BR-DBT-001", "has_records")
        else -> RuleResult.ok(Unit)
    }

    /** A new debt is active with its whole amount outstanding. */
    fun open(amountMinor: Long): DebtState = DebtState(amountMinor, DebtStatus.ACTIVE)

    /**
     * BR-DBT-003: amount that moves in the account when its currency differs from the debt's, converted
     * like a cross-currency transfer. [rateDebtToAccount] is 1 when both currencies are the same.
     */
    fun accountAmountMinor(debtAmountMinor: Long, rateDebtToAccount: BigDecimal): Long =
        Conversion.convert(debtAmountMinor, rateDebtToAccount)

    /**
     * Change of the account balance (BR-DBT-006): money leaves when lending, increasing a lent debt or
     * repaying a borrowed one, and enters otherwise. The result still passes the account's balance check.
     */
    fun accountDelta(kind: DebtKind, movement: DebtMovement, accountAmountMinor: Long): Long {
        val leaves = when (kind) {
            DebtKind.LENT -> movement != DebtMovement.REPAY
            DebtKind.BORROWED -> movement == DebtMovement.REPAY
        }
        return if (leaves) -accountAmountMinor else accountAmountMinor
    }

    /**
     * FR-DBT-004, BR-DBT-004, FR-DBT-009: a repayment cannot exceed the outstanding amount (the detail
     * of the rejection is that amount in minor units) and closes the debt when it reaches zero. A
     * closed debt accepts no records.
     */
    fun applyRecord(state: DebtState, action: DebtAction, amountMinor: Long): RuleResult<DebtState> {
        val amountCheck = Money.checkAmount(amountMinor)
        if (amountCheck is RuleResult.Rejected) return amountCheck
        if (state.status == DebtStatus.CLOSED) return RuleResult.rejected("BR-DBT-004", state.outstandingMinor.toString())
        return when (action) {
            DebtAction.INCREASE -> RuleResult.ok(state.copy(outstandingMinor = Math.addExact(state.outstandingMinor, amountMinor)))
            DebtAction.REPAY ->
                if (amountMinor > state.outstandingMinor) {
                    RuleResult.rejected("BR-DBT-004", state.outstandingMinor.toString())
                } else {
                    val left = state.outstandingMinor - amountMinor
                    RuleResult.ok(DebtState(left, if (left == 0L) DebtStatus.CLOSED else DebtStatus.ACTIVE))
                }
        }
    }

    /** FR-DBT-009: deleting a record undoes it; a debt closed by that record becomes active again. */
    fun revertRecord(state: DebtState, action: DebtAction, amountMinor: Long): DebtState {
        val outstanding = when (action) {
            DebtAction.REPAY -> Math.addExact(state.outstandingMinor, amountMinor)
            DebtAction.INCREASE -> state.outstandingMinor - amountMinor
        }
        require(outstanding >= 0) { "outstanding cannot be negative" }
        return DebtState(outstanding, if (outstanding == 0L) DebtStatus.CLOSED else DebtStatus.ACTIVE)
    }

    /**
     * FR-DBT-007, BR-DBT-005: an extension sets a date later than the current one, keeps the previous
     * dates and lets the overdue notification follow the new date. A debt without one takes any from [today] on.
     */
    fun extendDueDate(dates: DueDates, newDate: LocalDate, today: LocalDate): RuleResult<DueDates> = when {
        dates.current == null && newDate.isBefore(today) -> RuleResult.rejected("BR-DBT-005", "due date cannot be earlier than the creation date")
        dates.current != null && !newDate.isAfter(dates.current) -> RuleResult.rejected("BR-DBT-005", "the new due date must be later than the current one")
        else -> RuleResult.ok(DueDates(newDate, dates.previous + listOfNotNull(dates.current), overdueNotified = false))
    }

    /**
     * BR-DBT-019: whoever lent gives up what is still owed, and the debt closes with no money moving. A bank loan has its
     * installments, a debt [linked] with a friend changes when both agree, and a [part] of an expense has its own way
     * (FR-GRP-008).
     */
    fun forgive(state: DebtState, source: DebtSource, linked: Boolean, part: Boolean): RuleResult<DebtState> = when {
        source != DebtSource.PERSON -> RuleResult.rejected("BR-DBT-019", "bank")
        linked -> RuleResult.rejected("BR-DBT-019", "linked")
        part -> RuleResult.rejected("BR-DBT-019", "part")
        state.status == DebtStatus.CLOSED -> RuleResult.rejected("BR-DBT-019", "closed")
        else -> RuleResult.ok(DebtState(0, DebtStatus.CLOSED))
    }

    /** BR-DBT-019: [forgivenMinor] is owed again. */
    fun unforgive(state: DebtState, forgivenMinor: Long): RuleResult<DebtState> =
        if (forgivenMinor <= 0) RuleResult.rejected("BR-DBT-019", "not_forgiven")
        else RuleResult.ok(DebtState(Math.addExact(state.outstandingMinor, forgivenMinor), DebtStatus.ACTIVE))

    /** An active debt is overdue from the day after its due date. */
    fun isOverdue(dueDate: LocalDate, today: LocalDate, status: DebtStatus): Boolean =
        status == DebtStatus.ACTIVE && today.isAfter(dueDate)

    /** FR-DBT-008: one notification when the day after the due date starts. */
    fun evaluateOverdue(dueDate: LocalDate, today: LocalDate, status: DebtStatus, overdueNotified: Boolean): OverdueOutcome {
        val notify = isOverdue(dueDate, today, status) && !overdueNotified
        return OverdueOutcome(notify, overdueNotified || notify)
    }

    /**
     * FR-DBT-008: when a debt due on [dueDate] is told as overdue: at [time] of the first day after it, in [zone]. One that
     * was recorded later than that ([createdAt], BR-DBT-020) is told at the next [time].
     */
    fun overdueMoment(dueDate: LocalDate, createdAt: Instant, time: LocalTime, zone: ZoneId): Instant {
        val moment = ReminderTimes.momentOf(dueDate.plusDays(1), time, zone)
        return if (moment < createdAt) ReminderTimes.momentOf(ReminderTimes.nextDay(createdAt, time, zone), time, zone) else moment
    }

    /** Debts of one status, optionally of one kind, newest first (FR-DBT-005, FR-DBT-006). */
    fun filter(debts: Collection<DebtListItem>, status: DebtStatus, kind: DebtKind?): List<DebtListItem> =
        debts.filter { it.status == status && (kind == null || it.kind == kind) }.sortedByDescending { it.createdAt }

    /** BR-DBT-008: the 10 most recent active debts. */
    fun recentActive(debts: Collection<DebtListItem>): List<DebtListItem> =
        filter(debts, DebtStatus.ACTIVE, kind = null).take(ACTIVE_LIST_SIZE)
}

/** DEC-188: how an active debt stands against its due date. */
enum class DueState { OVERDUE, DUE_SOON, ON_TIME }

object DebtDue {
    /** Days before the due date that count as "due soon", both ends included. */
    const val SOON_DAYS = 3L

    /** Overdue after the due date; due soon from [SOON_DAYS] days before it to the due date itself; on time before. */
    fun state(dueDate: LocalDate, today: LocalDate): DueState = when {
        today.isAfter(dueDate) -> DueState.OVERDUE
        !today.isBefore(dueDate.minusDays(SOON_DAYS)) -> DueState.DUE_SOON
        else -> DueState.ON_TIME
    }
}
