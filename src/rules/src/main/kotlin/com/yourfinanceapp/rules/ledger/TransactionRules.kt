package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.text.TextLimits
import com.yourfinanceapp.rules.warranty.Warranties

/** Payment methods and the transaction types that accept them (BR-TRX-005). */
enum class PaymentMethod(val code: String, val forIncome: Boolean, val forExpense: Boolean, val forTransfer: Boolean) {
    CASH("cash", true, true, true),
    BANK_TRANSFER("bank_transfer", true, true, true),
    DEBIT_CARD("debit_card", false, true, false),
    CREDIT_CARD("credit_card", false, true, false),
    MOBILE_PAYMENT("mobile_payment", false, true, false),
    WEB_PAYMENT("web_payment", false, true, false);

    fun allowedFor(type: TransactionType): Boolean = when (type) {
        TransactionType.INCOME -> forIncome
        TransactionType.EXPENSE -> forExpense
        TransactionType.TRANSFER -> forTransfer
    }

    companion object {
        fun fromCode(code: String): PaymentMethod? = entries.firstOrNull { it.code == code }
    }
}

/**
 * A transaction as the user filled it, with what the checks need to know about the items it names.
 * Income and expense use [accountType] and [categoryType]; a transfer uses [sourceType] and
 * [destinationType]. A null type means the item was not chosen.
 */
data class TransactionDraft(
    val type: TransactionType,
    val amountMinor: Long,
    val accountType: AccountType? = null,
    val categoryType: TransactionType? = null,
    val sourceType: AccountType? = null,
    val destinationType: AccountType? = null,
    /** True when source and destination are the same account. */
    val sameAccount: Boolean = false,
    /** True when source and destination use different currencies (FR-CUR-005). */
    val crossCurrency: Boolean = false,
    val destinationAmountMinor: Long? = null,
    val paymentMethod: PaymentMethod? = null,
    val note: String? = null,
    val tagIds: List<String> = emptyList(),
    val hasCounterparty: Boolean = false,
    val warrantyMonths: Int? = null,
    val grossAmountMinor: Long? = null,
    val installments: Int = 1,
    /** DEC-190: the operating costs between the gross and the net amount of an income. */
    val operatingCosts: List<OperatingCost> = emptyList(),
    /** The account's currency, in which the amount is recorded. */
    val currency: String? = null,
    /** BR-TRX-027: what the user typed, when it was in another currency. */
    val original: OriginalAmount? = null,
    /** BR-TRX-032: the shop or the card charges no interest for these installments. */
    val interestFree: Boolean = false,
    /** BR-TRX-032: paid in one installment, and even so with a month of interest; always so in a cash advance. */
    val interestInOne: Boolean = false,
)

/** BR-TRX-027: the amount as it was typed, in another currency than the account's. */
data class OriginalAmount(val amountMinor: Long, val currency: String) {
    companion object {
        /** Both or none; an amount without its currency, or the other way round, says nothing. */
        fun of(amountMinor: Long?, currency: String?): OriginalAmount? =
            if (amountMinor != null && currency != null) OriginalAmount(amountMinor, currency.trim().uppercase()) else null

        /**
         * BR-CUR-002: the rate to [target] of a transaction of [amountMinor] that was typed in [target] itself: the one that
         * gives back exactly what was typed. Null for any other, which uses the rate of its date.
         */
        fun exactRate(amountMinor: Long, original: OriginalAmount?, target: String): java.math.BigDecimal? =
            original?.takeIf { it.currency == target }?.let { com.yourfinanceapp.rules.currency.Conversion.effectiveRate(amountMinor, it.amountMinor) }
    }
}

/** One operating cost of an income (DEC-190): a concept and its amount. */
data class OperatingCost(val concept: String, val amountMinor: Long) : java.io.Serializable

/** DEC-190: gross income = net amount + operating costs. */
object OperatingCosts {
    const val MAX_ITEMS = 20
    const val CONCEPT_MAX = 50

    /** The net amount of a gross amount and its costs; may be 0 or below, which [check] refuses. */
    fun net(grossMinor: Long, costs: List<OperatingCost>): Long = grossMinor - costs.sumOf { it.amountMinor }

    /** The costs as they would be stored: concepts trimmed, each one checked. */
    fun check(grossMinor: Long?, netMinor: Long, costs: List<OperatingCost>): RuleResult<List<OperatingCost>> {
        if (costs.isEmpty()) return RuleResult.ok(costs)
        if (grossMinor == null) return RuleResult.rejected("BR-TRX-023", "operating costs need a gross amount")
        if (costs.size > MAX_ITEMS) return RuleResult.rejected("BR-TRX-023", "at most 20 operating costs")
        val clean = costs.map { it.copy(concept = it.concept.trim()) }
        clean.forEach { c ->
            if (c.concept.isEmpty() || c.concept.codePointCount(0, c.concept.length) > CONCEPT_MAX) return RuleResult.rejected("BR-TRX-023", "concept of 1 to 50 characters")
            if (c.amountMinor <= 0) return RuleResult.rejected("BR-TRX-023", "operating cost must be greater than 0")
        }
        val net = net(grossMinor, clean)
        if (net <= 0) return RuleResult.rejected("BR-TRX-023", "operating costs reach the gross amount")
        if (net != netMinor) return RuleResult.rejected("BR-TRX-023", "net amount must be the gross amount minus the operating costs")
        return RuleResult.ok(clean)
    }
}

/** Change of one account's balance caused by a transaction. */
enum class AccountRole { ACCOUNT, SOURCE, DESTINATION }

data class AccountEffect(val role: AccountRole, val deltaMinor: Long)

/** Field rules of transactions (BR-TRX-001 to BR-TRX-006, BR-TRX-022 to BR-TRX-024, BR-TRX-026 to BR-TRX-028). */
object Transactions {
    const val MAX_TAGS = 3
    /** BR-TRX-022. */
    const val MAX_INSTALLMENTS = 60

    /**
     * BR-TRX-005, BR-TRX-026 and DEC-178: the methods offered for a transaction of [type] on an account (the
     * source account of a transfer) of [accountType]. A cash account pays in cash, a checking account by
     * bank transfer, a credit card expense by credit card; on any other account the user chooses cash or
     * bank transfer. An expense on an account with a [debitCard] can be paid with it too (BR-TRX-028).
     */
    fun paymentMethods(type: TransactionType, accountType: AccountType?, debitCard: Boolean = false): List<PaymentMethod> {
        forcedMethod(type, accountType, debitCard)?.let { return listOf(it) }
        val transferOnly = accountType == AccountType.CHECKING
        return listOfNotNull(PaymentMethod.CASH.takeUnless { transferOnly }, PaymentMethod.BANK_TRANSFER, PaymentMethod.DEBIT_CARD.takeIf { debitCard && paysWithDebitCard(type, accountType) })
    }

    /** DEC-178: the method an account sets by itself, or null when the user chooses it. */
    fun forcedMethod(type: TransactionType, accountType: AccountType?, debitCard: Boolean = false): PaymentMethod? = when {
        accountType == AccountType.CASH -> PaymentMethod.CASH
        accountType == AccountType.CHECKING -> PaymentMethod.BANK_TRANSFER.takeUnless { debitCard && paysWithDebitCard(type, accountType) }
        type == TransactionType.EXPENSE && accountType == AccountType.CREDIT_CARD -> PaymentMethod.CREDIT_CARD
        else -> null
    }

    /** BR-TRX-028: whether a transaction of [type] on an account of [accountType] may be paid by debit card. */
    fun paysWithDebitCard(type: TransactionType, accountType: AccountType?): Boolean = type == TransactionType.EXPENSE && accountType?.acceptsDebitCard == true

    /** BR-TRX-003: whether an account of this type can be chosen for an income or an expense. */
    fun accepts(accountType: AccountType, type: TransactionType): Boolean = when (type) {
        TransactionType.INCOME -> accountType.acceptsIncome
        TransactionType.EXPENSE -> accountType.acceptsExpense
        TransactionType.TRANSFER -> true
    }

    /** BR-TRX-022: installments are asked on credit card expenses and on transfers out of a credit card. */
    fun asksInstallments(draft: TransactionDraft): Boolean = when (draft.type) {
        TransactionType.EXPENSE -> draft.accountType == AccountType.CREDIT_CARD
        TransactionType.TRANSFER -> draft.sourceType == AccountType.CREDIT_CARD
        TransactionType.INCOME -> false
    }

    /** BR-TRX-032: only a purchase; a cash advance always has interest. */
    fun allowsInterestFree(draft: TransactionDraft): Boolean = draft.type == TransactionType.EXPENSE && draft.accountType == AccountType.CREDIT_CARD

    /** BR-ACC-013: what is paid in several installments has a plan, and what is paid in one, only when it has interest. */
    fun hasPlan(installments: Int, interestInOne: Boolean): Boolean = installments > 1 || interestInOne

    /** FR-TRX-029: a transfer out of a credit card is a cash advance. */
    fun isCashAdvance(draft: TransactionDraft): Boolean =
        draft.type == TransactionType.TRANSFER && draft.sourceType == AccountType.CREDIT_CARD

    /** BR-TRX-006: 0 to 3 distinct tags; choosing a tag twice keeps one. */
    fun checkTags(tagIds: List<String>): RuleResult<List<String>> {
        val distinct = tagIds.distinct()
        return if (distinct.size > MAX_TAGS) RuleResult.rejected("BR-TRX-006", "at most $MAX_TAGS tags") else RuleResult.ok(distinct)
    }

    /** BR-TRX-022: 1 to [MAX_INSTALLMENTS]. */
    fun checkInstallments(installments: Int): RuleResult<Int> =
        if (installments in 1..MAX_INSTALLMENTS) RuleResult.ok(installments) else RuleResult.rejected("BR-TRX-022", "1 to $MAX_INSTALLMENTS installments")

    /**
     * BR-TRX-027: an income or an expense keeps the amount typed in another currency; one typed in the account's own
     * keeps nothing more. A gross amount and its costs are always in the account's currency.
     */
    private fun checkOriginal(draft: TransactionDraft): RuleResult<OriginalAmount?> {
        val original = draft.original?.takeIf { it.currency != draft.currency } ?: return RuleResult.ok(null)
        if (draft.type == TransactionType.TRANSFER) return RuleResult.rejected("BR-TRX-027", "a transfer has no other currency than its accounts'")
        if (draft.grossAmountMinor != null) return RuleResult.rejected("BR-TRX-027", "a gross amount is in the account's currency")
        return when (val amount = Money.checkAmount(original.amountMinor)) {
            is RuleResult.Rejected -> amount
            is RuleResult.Ok -> RuleResult.ok(original)
        }
    }

    /**
     * Checks a whole transaction and returns it as it is stored: note trimmed, tags distinct, the
     * payment method of a credit card expense set by the system.
     */
    fun check(draft: TransactionDraft): RuleResult<TransactionDraft> {
        val type = draft.type
        Money.checkAmount(draft.amountMinor).let { if (it is RuleResult.Rejected) return it }

        // DEC-178: a cash or checking account sets the method by itself (a credit card expense, below, too), unless it was paid by debit card.
        var method = forcedMethod(type, if (type == TransactionType.TRANSFER) draft.sourceType else draft.accountType, debitCard = draft.paymentMethod == PaymentMethod.DEBIT_CARD)
            ?.takeIf { it != PaymentMethod.CREDIT_CARD } ?: draft.paymentMethod
        if (type == TransactionType.TRANSFER) {
            if (draft.sourceType == null || draft.destinationType == null) return RuleResult.rejected("BR-TRX-002", "source and destination accounts are required")
            if (draft.sameAccount) return RuleResult.rejected("BR-TRX-004", "source and destination must differ")
            if (draft.categoryType != null) return RuleResult.rejected("BR-TRX-024", "transfers have no category")
            if (draft.hasCounterparty) return RuleResult.rejected("FR-TRX-007", "transfers have no payer or payee")
        } else {
            val account = draft.accountType ?: return RuleResult.rejected("BR-TRX-002", "the account is required")
            val category = draft.categoryType ?: return RuleResult.rejected("BR-TRX-002", "the category is required")
            if (!accepts(account, type)) return RuleResult.rejected("BR-TRX-003", "the account type does not accept this transaction")
            if (category != type) return RuleResult.rejected("BR-CAT-008", "the category type must match the transaction type")
            // BR-TRX-026: on a credit card account the method is set by the system.
            val onCard = type == TransactionType.EXPENSE && account == AccountType.CREDIT_CARD
            if (onCard && method == null) method = PaymentMethod.CREDIT_CARD
            if (method != null && onCard != (method == PaymentMethod.CREDIT_CARD)) {
                return RuleResult.rejected("BR-TRX-026", "credit card method only and always on credit card accounts")
            }
            if (method == PaymentMethod.DEBIT_CARD && type == TransactionType.EXPENSE && !account.acceptsDebitCard) {
                return RuleResult.rejected("BR-TRX-028", "a debit card pays from a savings, checking or general account")
            }
        }
        if (method == null) return RuleResult.rejected("BR-TRX-002", "the payment method is required")
        if (!method.allowedFor(type)) return RuleResult.rejected("BR-TRX-005", "payment method not allowed for this transaction")

        var destinationAmount: Long? = null
        if (type == TransactionType.TRANSFER && draft.crossCurrency) {
            val amount = draft.destinationAmountMinor ?: return RuleResult.rejected("BR-TRX-002", "the destination amount is required")
            Money.checkAmount(amount).let { if (it is RuleResult.Rejected) return it }
            destinationAmount = amount
        }

        val note = when (val result = TextLimits.checkOptional(draft.note, TextLimits.NOTE, "BR-XCT-004")) {
            is RuleResult.Rejected -> return result
            is RuleResult.Ok -> result.value
        }
        val tags = when (val result = checkTags(draft.tagIds)) {
            is RuleResult.Rejected -> return result
            is RuleResult.Ok -> result.value
        }
        Warranties.checkMonths(draft.warrantyMonths, type).let { if (it is RuleResult.Rejected) return it }

        draft.grossAmountMinor?.let { gross ->
            if (type != TransactionType.INCOME) return RuleResult.rejected("BR-TRX-023", "only income has a gross amount")
            if (gross < draft.amountMinor) return RuleResult.rejected("BR-TRX-023", "gross amount cannot be below the net amount")
            if (gross > Money.MAX_AMOUNT_MINOR) return RuleResult.rejected("BR-TRX-023", "gross amount must be at most 999,999,999.99")
        }
        OperatingCosts.check(draft.grossAmountMinor, draft.amountMinor, draft.operatingCosts).let { if (it is RuleResult.Rejected) return it }

        checkInstallments(draft.installments).let { if (it is RuleResult.Rejected) return it }
        if (draft.installments > 1 && !asksInstallments(draft)) {
            return RuleResult.rejected("BR-TRX-022", "installments only on credit card expenses and cash advances")
        }
        if (draft.interestFree && !allowsInterestFree(draft)) return RuleResult.rejected("BR-TRX-032", "purchase_only")
        if (draft.interestInOne && !asksInstallments(draft)) return RuleResult.rejected("BR-TRX-032", "card_only")

        val original = when (val result = checkOriginal(draft)) {
            is RuleResult.Rejected -> return result
            is RuleResult.Ok -> result.value
        }

        return RuleResult.ok(draft.copy(paymentMethod = method, note = note, tagIds = tags, destinationAmountMinor = destinationAmount, original = original,
            interestFree = draft.interestFree && draft.installments > 1,
            interestInOne = draft.installments == 1 && (draft.interestInOne || isCashAdvance(draft))))
    }

    /** What a checked transaction does to the balance of each account it affects. */
    fun effects(draft: TransactionDraft): List<AccountEffect> = when (draft.type) {
        TransactionType.INCOME -> listOf(AccountEffect(AccountRole.ACCOUNT, draft.amountMinor))
        TransactionType.EXPENSE -> listOf(AccountEffect(AccountRole.ACCOUNT, -draft.amountMinor))
        TransactionType.TRANSFER -> listOf(
            AccountEffect(AccountRole.SOURCE, -draft.amountMinor),
            AccountEffect(AccountRole.DESTINATION, draft.destinationAmountMinor ?: draft.amountMinor),
        )
    }

    /**
     * BR-TRX-011 and BR-TRX-024: an older transaction changes note, category and tags; a transfer has no
     * category. BR-DBT-010: a debt movement changes note and tags only and never gets a category.
     */
    fun checkReclassification(
        type: TransactionType,
        categoryType: TransactionType?,
        note: String?,
        tagIds: List<String>,
        origin: TransactionOrigin = TransactionOrigin.MANUAL,
    ): RuleResult<Pair<String?, List<String>>> {
        if (origin == TransactionOrigin.DEBT) {
            if (categoryType != null) return RuleResult.rejected("BR-DBT-010", "debt movements have no category")
        } else if (type == TransactionType.TRANSFER) {
            if (categoryType != null) return RuleResult.rejected("BR-TRX-024", "transfers have no category")
        } else {
            if (categoryType == null) return RuleResult.rejected("BR-TRX-002", "the category is required")
            if (categoryType != type) return RuleResult.rejected("BR-CAT-008", "the category type must match the transaction type")
        }
        val cleanNote = when (val result = TextLimits.checkOptional(note, TextLimits.NOTE, "BR-XCT-004")) {
            is RuleResult.Rejected -> return result
            is RuleResult.Ok -> result.value
        }
        return when (val result = checkTags(tagIds)) {
            is RuleResult.Rejected -> result
            is RuleResult.Ok -> RuleResult.ok(cleanNote to result.value)
        }
    }
}
