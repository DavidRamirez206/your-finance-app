package com.yourfinanceapp.rules.planned

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionDraft
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.ledger.Transactions
import com.yourfinanceapp.rules.recurrence.End
import com.yourfinanceapp.rules.recurrence.Recurrence
import com.yourfinanceapp.rules.recurrence.Recurrences
import com.yourfinanceapp.rules.recurrence.Repeat
import com.yourfinanceapp.rules.text.TextLimits
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

/**
 * A recurrence as it is stored and sent: the columns of `planned_payment` (BR-PLN-004, BR-PLN-005).
 * Weekdays are codes 0 (Sunday) to 6 (Saturday); [weekdays] is a bit mask of them (bit n = code n).
 */
data class RecurrenceSpec(
    val unit: String,
    val every: Int = 1,
    val weekdays: Int? = null,
    val monthlyMode: String? = null,
    val monthDay: Int? = null,
    val ordinal: Int? = null,
    val weekday: Int? = null,
    val end: String = "never",
    val untilDate: LocalDate? = null,
    val count: Int? = null,
) {
    companion object {
        fun code(day: DayOfWeek): Int = day.value % 7
        fun day(code: Int): DayOfWeek = DayOfWeek.of(if (code == 0) 7 else code)
        fun mask(days: Collection<DayOfWeek>): Int = days.fold(0) { mask, day -> mask or (1 shl code(day)) }
        fun days(mask: Int): Set<DayOfWeek> = (0..6).filter { mask and (1 shl it) != 0 }.map(::day).toSet()
    }
}

/** A planned payment as the user fills it in (FR-PLN-001, FR-PLN-003). */
data class PlannedDraft(
    val type: TransactionType,
    val name: String,
    val description: String? = null,
    val amountMinor: Long,
    val accountType: AccountType?,
    val categoryType: TransactionType?,
    val paymentMethod: PaymentMethod?,
    val tagIds: List<String> = emptyList(),
    val hasCounterparty: Boolean = false,
    val paymentDate: LocalDate,
    val reminder: String = "none",
    /** Null for a one-time planned payment. */
    val recurrence: RecurrenceSpec? = null,
    /** DEC-206: every reminder, earliest first; null keeps the single [reminder]. */
    val reminders: List<String>? = null,
    /** BR-PLN-019: of a planned transfer, where it goes; [accountType] is where it leaves from. */
    val destinationType: AccountType? = null,
    val sameAccount: Boolean = false,
    /** BR-PLN-019: whether the amount is in the currency of the account it leaves. */
    val inAccountCurrency: Boolean = true,
)

/** The checked planned payment: what is stored, with the recurrence completed with its defaults. */
data class CheckedPlanned(val draft: PlannedDraft, val recurrence: Recurrence?, val warnMissingDays: Boolean)

object PlannedPayments {
    /** BR-PLN-006. */
    val REMINDERS = listOf("none", "same_day", "one_day", "three_days", "one_week")

    /**
     * BR-PLN-001 to BR-PLN-006. Account type, category, payment method, amount and tags follow the rules
     * of a transaction of the same type (BR-PLN-003). The payment date cannot be before [today] when it is
     * new or changed ([paymentDateChanged]); an end date must be later than [today] (BR-PLN-005).
     */
    fun check(draft: PlannedDraft, today: LocalDate, paymentDateChanged: Boolean = true): RuleResult<CheckedPlanned> {
        val transfer = draft.type == TransactionType.TRANSFER
        if (transfer && draft.accountType?.isDebt == true) return RuleResult.rejected(PlannedConfirmation.TRANSFER_RULE, "source")
        if (transfer && !draft.inAccountCurrency) return RuleResult.rejected(PlannedConfirmation.TRANSFER_RULE, "currency")
        val name = when (val checked = TextLimits.checkRequired(draft.name, TextLimits.NAME, "BR-PLN-001")) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        val description = when (val checked = TextLimits.checkOptional(draft.description, TextLimits.NOTE, "BR-PLN-001")) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        val transaction = when (
            val checked = Transactions.check(
                TransactionDraft(
                    type = draft.type, amountMinor = draft.amountMinor, accountType = draft.accountType.takeUnless { transfer }, categoryType = draft.categoryType,
                    sourceType = draft.accountType.takeIf { transfer }, destinationType = draft.destinationType, sameAccount = draft.sameAccount,
                    paymentMethod = if (transfer) PlannedConfirmation.transferMethod(draft.accountType, draft.destinationType) else draft.paymentMethod,
                    tagIds = draft.tagIds, hasCounterparty = draft.hasCounterparty,
                ),
            )
        ) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        if (paymentDateChanged && draft.paymentDate.isBefore(today)) return RuleResult.rejected("BR-PLN-002", "the payment date cannot be in the past")
        if (draft.reminder !in REMINDERS) return RuleResult.rejected("BR-PLN-006", "unknown reminder")
        draft.reminders?.let { (com.yourfinanceapp.rules.notification.PlannedReminders.check(it) as? RuleResult.Rejected)?.let { r -> return r } }

        val spec = draft.recurrence?.let { complete(it, draft.paymentDate) }
        val recurrence = spec?.let {
            when (val built = build(it)) {
                is RuleResult.Rejected -> return built
                is RuleResult.Ok -> built.value
            }
        }
        val warn = recurrence?.let {
            when (val checked = Recurrences.check(it, today)) {
                is RuleResult.Rejected -> return checked
                is RuleResult.Ok -> checked.value
            }
        } ?: false
        return RuleResult.ok(
            CheckedPlanned(
                draft.copy(name = name, description = description, paymentMethod = transaction.paymentMethod, tagIds = transaction.tagIds, recurrence = spec),
                recurrence, warn,
            ),
        )
    }

    /**
     * BR-PLN-011: on the planned payment of an installment plan only name, description, category,
     * reminder, payer or payee and tags change; they follow BR-PLN-001, BR-PLN-006 and BR-CAT-008.
     */
    fun checkInstallmentEdit(name: String, description: String?, categoryType: TransactionType?, reminder: String, tagIds: List<String>): RuleResult<Pair<String, String?>> {
        val clean = when (val checked = TextLimits.checkRequired(name, TextLimits.NAME, "BR-PLN-001")) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        val text = when (val checked = TextLimits.checkOptional(description, TextLimits.NOTE, "BR-PLN-001")) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        if (categoryType != TransactionType.EXPENSE) return RuleResult.rejected("BR-CAT-008", "an installment is an expense")
        if (reminder !in REMINDERS) return RuleResult.rejected("BR-PLN-006", "unknown reminder")
        Transactions.checkTags(tagIds).let { if (it is RuleResult.Rejected) return it }
        return RuleResult.ok(clean to text)
    }

    /** Defaults of BR-PLN-004: the payment date's weekday (weekly) and day of the month (monthly by day). */
    fun complete(spec: RecurrenceSpec, paymentDate: LocalDate): RecurrenceSpec = when (spec.unit) {
        "week" -> spec.copy(weekdays = spec.weekdays?.takeIf { it != 0 } ?: RecurrenceSpec.mask(listOf(paymentDate.dayOfWeek)))
        "month" -> {
            val mode = spec.monthlyMode ?: "by_day"
            if (mode == "by_day") spec.copy(monthlyMode = mode, monthDay = spec.monthDay ?: paymentDate.dayOfMonth) else spec.copy(monthlyMode = mode)
        }
        else -> spec
    }

    /** The recurrence a stored or sent [spec] describes. */
    fun build(spec: RecurrenceSpec): RuleResult<Recurrence> {
        val repeat = when (spec.unit) {
            "day" -> Repeat.Daily(spec.every)
            "week" -> Repeat.Weekly(spec.every, RecurrenceSpec.days(spec.weekdays ?: 0))
            "month" -> when (spec.monthlyMode) {
                "by_day" -> Repeat.MonthlyByDay(spec.every, spec.monthDay ?: return RuleResult.rejected("BR-PLN-004", "day D is required"))
                "by_ordinal_weekday" -> Repeat.MonthlyByWeekday(
                    spec.every,
                    spec.ordinal ?: return RuleResult.rejected("BR-PLN-004", "first to fourth is required"),
                    RecurrenceSpec.day(spec.weekday?.takeIf { it in 0..6 } ?: return RuleResult.rejected("BR-PLN-004", "the weekday is required")),
                )
                else -> return RuleResult.rejected("BR-PLN-004", "monthly by day or by weekday")
            }
            "year" -> Repeat.Yearly(spec.every)
            else -> return RuleResult.rejected("BR-PLN-004", "day, week, month or year")
        }
        val end = when (spec.end) {
            "never" -> End.Never
            "until_date" -> End.Until(spec.untilDate ?: return RuleResult.rejected("BR-PLN-005", "the end date is required"))
            "after_count" -> End.AfterCount(spec.count ?: return RuleResult.rejected("BR-PLN-005", "the number of occurrences is required"))
            else -> return RuleResult.rejected("BR-PLN-005", "never, until a date or after a number of occurrences")
        }
        return RuleResult.ok(Recurrence(repeat, end))
    }
}

/**
 * ADR-0024: the id of an occurrence is derived from its planned payment and due date, so the device
 * offline and the server never create two occurrences for the same date.
 */
object OccurrenceIds {
    fun of(plannedPaymentId: String, dueDate: LocalDate): String =
        UUID.nameUUIDFromBytes("occurrence:$plannedPaymentId:$dueDate".toByteArray(Charsets.UTF_8)).toString()
}

/**
 * ADR-0024: which occurrences exist. A recurrence has those due up to 12 months after today, at most 99
 * of them dated today or later; it is completed when an occurrence is confirmed or skipped and by the
 * daily job. A one-time planned payment has its single occurrence.
 */
object Horizon {
    const val MONTHS = 12L
    const val MAX_AHEAD = 99

    /**
     * Due dates to create, given the dates that already have an occurrence ([existing], in any state).
     * Completing ([regenerate] false) continues after the last existing date and fills the gaps from [today] on:
     * recurrences saved before DEC-257 lack the months without their day. Regenerating, after the recurrence was
     * edited and its future pending occurrences removed, takes every date from [today] on.
     */
    fun dueDates(recurrence: Recurrence?, paymentDate: LocalDate, today: LocalDate, existing: Collection<LocalDate>, regenerate: Boolean = false): List<LocalDate> {
        val taken = existing.toSet()
        if (recurrence == null) return if (paymentDate in taken) emptyList() else listOf(paymentDate)
        val latest = taken.maxOrNull()
        val from = if (regenerate) today else latest?.plusDays(1)?.let { minOf(it, today) } ?: paymentDate
        val count = (recurrence.end as? End.AfterCount)?.count ?: Int.MAX_VALUE
        val last = today.plusMonths(MONTHS)
        var ahead = taken.count { !it.isBefore(today) }
        val result = mutableListOf<LocalDate>()
        for (date in Recurrences.dates(recurrence, paymentDate)) {
            if (date.isAfter(last)) break
            if (date.isBefore(from) || date in taken) continue
            // A gap filled later never makes more occurrences than the ones chosen.
            val gap = !regenerate && latest != null && date.isBefore(latest)
            if (gap && taken.size + result.size >= count) continue
            if (!date.isBefore(today)) {
                if (ahead >= MAX_AHEAD) break
                ahead++
            }
            result += date
        }
        return result
    }
}

/** What a confirmed planned payment records: the amount in the account's currency and the rate used. */
data class ConfirmedAmount(val paidMinor: Long, val effectiveRate: BigDecimal?)

/** FR-PLN-005: confirming an occurrence of a planned payment. */
object PlannedConfirmation {
    const val ACCOUNT_RULE = "BR-PLN-018"
    const val TRANSFER_RULE = "BR-PLN-019"

    /** BR-PLN-018: the user pays from any account that takes it, except the handling fee of a card, charged where the card says. */
    fun checkAccount(cardFee: Boolean, transfer: Boolean, accountType: AccountType): RuleResult<Unit> = when {
        cardFee -> RuleResult.rejected(ACCOUNT_RULE, "card_fee")
        transfer && accountType.isDebt -> RuleResult.rejected(TRANSFER_RULE, "source")
        else -> RuleResult.ok(Unit)
    }

    /** BR-PLN-018: how it is paid from the chosen account: as planned if the account offers it, or else with its debit card or by bank transfer. */
    fun method(type: TransactionType, accountType: AccountType, debitCard: Boolean, planned: PaymentMethod?): PaymentMethod {
        val offered = Transactions.paymentMethods(type, accountType, debitCard)
        return planned?.takeIf { it in offered } ?: listOf(PaymentMethod.DEBIT_CARD, PaymentMethod.BANK_TRANSFER).firstOrNull { it in offered } ?: offered.first()
    }

    /** BR-PLN-019: a transfer from or to cash moves cash; any other one is a bank transfer. */
    fun transferMethod(source: AccountType?, destination: AccountType?): PaymentMethod =
        if (source == AccountType.CASH || destination == AccountType.CASH && source != AccountType.CHECKING) PaymentMethod.CASH else PaymentMethod.BANK_TRANSFER

    /**
     * The amount recorded in the account. In the planned currency it is the planned amount unless the
     * user adjusts it (BR-PLN-007). In another currency [plannedMinor] is what was planned or what the user
     * adjusted it to, and [givenMinor], which is required, what it was converted to; the rate it implies is
     * kept (BR-PLN-010).
     */
    fun amount(sameCurrency: Boolean, plannedMinor: Long, givenMinor: Long?): RuleResult<ConfirmedAmount> {
        if (sameCurrency) {
            val amount = givenMinor ?: plannedMinor
            return Money.checkAmount(amount).let { result ->
                when (result) {
                    is RuleResult.Rejected -> result
                    is RuleResult.Ok -> RuleResult.ok(ConfirmedAmount(amount, null))
                }
            }
        }
        if (givenMinor == null) return RuleResult.rejected("BR-PLN-010", "the converted amount is required")
        Money.checkAmount(plannedMinor).let { if (it is RuleResult.Rejected) return it }
        return when (val result = Money.checkAmount(givenMinor)) {
            is RuleResult.Rejected -> result
            is RuleResult.Ok -> RuleResult.ok(ConfirmedAmount(givenMinor, Conversion.effectiveRate(givenMinor, plannedMinor)))
        }
    }

    /** The note of the transaction: the planned payment's description, or its name without one. */
    fun note(name: String, description: String?): String = description?.takeIf { it.isNotBlank() } ?: name
}
