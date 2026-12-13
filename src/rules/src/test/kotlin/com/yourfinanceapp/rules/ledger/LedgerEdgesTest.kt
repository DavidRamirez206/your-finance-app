package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.time.CalendarUnit
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Balances, the latest-transaction rule, a whole transaction and the history, each at its edges. */
class LedgerEdgesTest {
    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    private fun entry(account: String, sequence: Long, transaction: String, deleted: Boolean = false) = LedgerEntry(account, sequence, transaction, deleted)

    @Test
    fun `BR-ACC-004 the lowest balance of each kind of account, and what can still leave it`() {
        val cash = AccountLimits(AccountType.CASH)
        assertIs<RuleResult.Ok<*>>(cash.checkBalance(0))
        assertEquals("BR-ACC-004" to "balance would be below the allowed minimum by 1", reason(cash.checkBalance(-1)))
        assertEquals(300L, cash.availableMinor(300))
        val card = AccountLimits(AccountType.CREDIT_CARD, 1_000)
        assertIs<RuleResult.Ok<*>>(card.checkBalance(-1_000))
        assertEquals("BR-ACC-004", reason(card.checkBalance(-1_001)).first)
        assertEquals(400L, card.availableMinor(-600))
        for (type in listOf(AccountType.LOAN, AccountType.MORTGAGE)) {
            val debt = AccountLimits(type)
            assertIs<RuleResult.Ok<*>>(debt.checkBalance(-Money.MAX_AMOUNT_MINOR * 10))
            assertNull(debt.availableMinor(-5))
        }
        assertFailsWith<IllegalArgumentException> { AccountLimits(AccountType.CREDIT_CARD) }
        // A limit on an account that is not a card changes nothing.
        assertEquals(0L, AccountLimits(AccountType.SAVINGS, 500).floorMinor)
    }

    @Test
    fun `BR-TRX-010 the latest of every account - no accounts, empty accounts and deleted entries`() {
        assertFalse(LatestTransaction.canFullyEdit("t1", emptyMap()))
        assertFalse(LatestTransaction.canFullyEdit("t1", mapOf("a" to emptyList())))
        assertFalse(LatestTransaction.canFullyEdit("t1", mapOf("a" to listOf(entry("a", 1, "t1", deleted = true)))))
        assertTrue(LatestTransaction.canFullyEdit("t1", mapOf("a" to listOf(entry("a", 1, "t1"), entry("a", 2, "t2", deleted = true)))))
        // A transfer: latest in one account is not enough.
        val both = mapOf("a" to listOf(entry("a", 1, "t1")), "b" to listOf(entry("b", 1, "t1"), entry("b", 2, "t2")))
        assertFalse(LatestTransaction.canFullyEdit("t1", both))
        assertEquals("BR-TRX-010", reason(LatestTransaction.checkFullEdit("t1", both)).first)
        assertIs<RuleResult.Ok<*>>(LatestTransaction.checkFullEdit("t2", mapOf("b" to both.getValue("b"))))
        assertNull(LatestTransaction.latestOf(emptyList()))
    }

    @Test
    fun `BR-PLN-013 the transactions of an installment are deleted together or not at all`() {
        val pair = setOf("principal", "interest")
        val paying = listOf(entry("pay", 1, "old"), entry("pay", 2, "principal"), entry("pay", 3, "interest"))
        val debt = listOf(entry("debt", 1, "principal"))
        assertIs<RuleResult.Ok<*>>(LatestTransaction.checkGroupDelete(pair, mapOf("pay" to paying, "debt" to debt)))
        // A later transaction that was deleted does not stand in the way; a live one does.
        assertIs<RuleResult.Ok<*>>(LatestTransaction.checkGroupDelete(pair, mapOf("pay" to paying + entry("pay", 4, "new", deleted = true))))
        assertEquals("BR-PLN-013", reason(LatestTransaction.checkGroupDelete(pair, mapOf("pay" to paying + entry("pay", 4, "new")))).first)
        // Between the two of them is also after the first.
        val between = listOf(entry("pay", 2, "principal"), entry("pay", 3, "other"), entry("pay", 4, "interest"))
        assertEquals("BR-PLN-013", reason(LatestTransaction.checkGroupDelete(pair, mapOf("pay" to between))).first)
        assertEquals("BR-PLN-013", reason(LatestTransaction.checkGroupDelete(pair, emptyMap())).first)
        assertEquals("BR-PLN-013", reason(LatestTransaction.checkGroupDelete(pair, mapOf("pay" to listOf(entry("pay", 1, "old"))))).first)
        assertEquals("BR-PLN-013", reason(LatestTransaction.checkGroupDelete(pair, mapOf("pay" to listOf(entry("pay", 1, "principal", deleted = true))))).first)
    }

    private val expense = TransactionDraft(TransactionType.EXPENSE, 5_000, AccountType.CASH, TransactionType.EXPENSE, paymentMethod = PaymentMethod.CASH)
    private val transfer = TransactionDraft(TransactionType.TRANSFER, 5_000, sourceType = AccountType.CASH, destinationType = AccountType.SAVINGS, paymentMethod = PaymentMethod.BANK_TRANSFER)

    private fun refused(draft: TransactionDraft) = reason(Transactions.check(draft))

    @Test
    fun `BR-TRX-002 a transaction - each required part that is missing and each part that does not belong`() {
        assertIs<RuleResult.Ok<*>>(Transactions.check(expense))
        assertEquals("BR-TRX-001", refused(expense.copy(amountMinor = 0)).first)
        assertEquals("BR-TRX-002" to "the account is required", refused(expense.copy(accountType = null)))
        assertEquals("BR-TRX-002" to "the category is required", refused(expense.copy(categoryType = null)))
        assertEquals("BR-TRX-002" to "the payment method is required", refused(expense.copy(accountType = AccountType.SAVINGS, paymentMethod = null)))
        assertEquals("BR-CAT-008", refused(expense.copy(categoryType = TransactionType.INCOME)).first)
        assertEquals("BR-TRX-003", refused(TransactionDraft(TransactionType.INCOME, 100, AccountType.CREDIT_CARD, TransactionType.INCOME, paymentMethod = PaymentMethod.CASH)).first)
        assertEquals("BR-TRX-005", refused(TransactionDraft(TransactionType.INCOME, 100, AccountType.SAVINGS, TransactionType.INCOME, paymentMethod = PaymentMethod.DEBIT_CARD)).first)
        assertEquals("BR-XCT-004", refused(expense.copy(note = "x".repeat(501))).first)
        assertEquals("BR-TRX-006", refused(expense.copy(tagIds = listOf("a", "b", "c", "d"))).first)
        assertEquals(listOf("a"), assertIs<RuleResult.Ok<TransactionDraft>>(Transactions.check(expense.copy(tagIds = listOf("a", "a")))).value.tagIds)

        assertIs<RuleResult.Ok<*>>(Transactions.check(transfer))
        assertEquals("BR-TRX-002" to "source and destination accounts are required", refused(transfer.copy(sourceType = null)))
        assertEquals("BR-TRX-002" to "source and destination accounts are required", refused(transfer.copy(destinationType = null)))
        assertEquals("BR-TRX-004", refused(transfer.copy(sameAccount = true)).first)
        assertEquals("BR-TRX-024", refused(transfer.copy(categoryType = TransactionType.EXPENSE)).first)
        assertEquals("FR-TRX-007", refused(transfer.copy(hasCounterparty = true)).first)
        assertEquals("BR-TRX-005", refused(transfer.copy(sourceType = AccountType.SAVINGS, paymentMethod = PaymentMethod.DEBIT_CARD)).first)
    }

    @Test
    fun `BR-TRX-026 the credit card method is set on a card expense and refused everywhere else`() {
        val onCard = expense.copy(accountType = AccountType.CREDIT_CARD, paymentMethod = null)
        assertEquals(PaymentMethod.CREDIT_CARD, assertIs<RuleResult.Ok<TransactionDraft>>(Transactions.check(onCard)).value.paymentMethod)
        assertEquals("BR-TRX-026", refused(onCard.copy(paymentMethod = PaymentMethod.CASH)).first)
        assertEquals("BR-TRX-026", refused(expense.copy(accountType = AccountType.SAVINGS, paymentMethod = PaymentMethod.CREDIT_CARD)).first)
        assertEquals(listOf(PaymentMethod.CREDIT_CARD), Transactions.paymentMethods(TransactionType.EXPENSE, AccountType.CREDIT_CARD))
        assertFalse(PaymentMethod.CREDIT_CARD in Transactions.paymentMethods(TransactionType.EXPENSE, AccountType.CASH))
        assertFalse(PaymentMethod.CREDIT_CARD in Transactions.paymentMethods(TransactionType.EXPENSE, null))
        assertEquals(listOf(PaymentMethod.CASH, PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(TransactionType.INCOME, AccountType.CREDIT_CARD))
        assertEquals(listOf(PaymentMethod.CASH, PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(TransactionType.TRANSFER, AccountType.CREDIT_CARD))
        for (type in AccountType.entries) assertTrue(Transactions.accepts(type, TransactionType.TRANSFER))
        assertFalse(Transactions.accepts(AccountType.CREDIT_CARD, TransactionType.INCOME))
        assertTrue(Transactions.accepts(AccountType.CREDIT_CARD, TransactionType.EXPENSE))
    }

    @Test
    fun `BR-TRX-022 BR-TRX-023 installments, cash advances, the gross amount and the second amount of a transfer`() {
        val advance = transfer.copy(sourceType = AccountType.CREDIT_CARD)
        assertTrue(Transactions.isCashAdvance(advance) && Transactions.asksInstallments(advance))
        assertFalse(Transactions.isCashAdvance(transfer) || Transactions.asksInstallments(transfer))
        assertFalse(Transactions.isCashAdvance(expense.copy(sourceType = AccountType.CREDIT_CARD)))
        assertFalse(Transactions.asksInstallments(TransactionDraft(TransactionType.INCOME, 1, AccountType.CREDIT_CARD)))
        assertIs<RuleResult.Ok<*>>(Transactions.check(advance.copy(installments = 48)))
        assertEquals("BR-TRX-022", refused(advance.copy(installments = 49)).first)
        assertEquals("BR-TRX-022", refused(advance.copy(installments = 0)).first)
        assertEquals("BR-TRX-022" to "installments only on credit card expenses and cash advances", refused(expense.copy(installments = 2)))
        assertIs<RuleResult.Ok<*>>(Transactions.check(expense.copy(accountType = AccountType.CREDIT_CARD, paymentMethod = null, installments = 2)))

        val income = TransactionDraft(TransactionType.INCOME, 5_000, AccountType.CASH, TransactionType.INCOME, paymentMethod = PaymentMethod.CASH)
        assertIs<RuleResult.Ok<*>>(Transactions.check(income.copy(grossAmountMinor = 5_000)))
        assertIs<RuleResult.Ok<*>>(Transactions.check(income.copy(grossAmountMinor = Money.MAX_AMOUNT_MINOR)))
        assertEquals("BR-TRX-023" to "gross amount cannot be below the net amount", refused(income.copy(grossAmountMinor = 4_999)))
        assertEquals("BR-TRX-023" to "gross amount must be at most 999,999,999.99", refused(income.copy(grossAmountMinor = Money.MAX_AMOUNT_MINOR + 1)))
        assertEquals("BR-TRX-023" to "only income has a gross amount", refused(expense.copy(grossAmountMinor = 6_000)))
        assertEquals("BR-WAR-001", refused(income.copy(warrantyMonths = 12)).first)

        val abroad = transfer.copy(crossCurrency = true)
        assertEquals("BR-TRX-002" to "the destination amount is required", refused(abroad))
        assertEquals("BR-TRX-001", refused(abroad.copy(destinationAmountMinor = 0)).first)
        val checked = assertIs<RuleResult.Ok<TransactionDraft>>(Transactions.check(abroad.copy(destinationAmountMinor = 20_000_00))).value
        assertEquals(listOf(AccountEffect(AccountRole.SOURCE, -5_000), AccountEffect(AccountRole.DESTINATION, 20_000_00)), Transactions.effects(checked))
        // In one currency a second amount is not kept.
        assertNull(assertIs<RuleResult.Ok<TransactionDraft>>(Transactions.check(transfer.copy(destinationAmountMinor = 9))).value.destinationAmountMinor)
        assertEquals(listOf(AccountEffect(AccountRole.SOURCE, -5_000), AccountEffect(AccountRole.DESTINATION, 5_000)), Transactions.effects(transfer))
        assertEquals(listOf(AccountEffect(AccountRole.ACCOUNT, -5_000)), Transactions.effects(expense))
    }

    @Test
    fun `BR-TRX-011 BR-DBT-010 what an older transaction can still change`() {
        fun change(type: TransactionType, category: TransactionType?, note: String? = null, tags: List<String> = emptyList(), origin: TransactionOrigin = TransactionOrigin.MANUAL) =
            Transactions.checkReclassification(type, category, note, tags, origin)
        assertEquals("Lunch" to listOf("a"), assertIs<RuleResult.Ok<Pair<String?, List<String>>>>(change(TransactionType.EXPENSE, TransactionType.EXPENSE, " Lunch ", listOf("a", "a"))).value)
        assertEquals("BR-TRX-002" to "the category is required", reason(change(TransactionType.EXPENSE, null)))
        assertEquals("BR-CAT-008", reason(change(TransactionType.EXPENSE, TransactionType.INCOME)).first)
        assertEquals("BR-TRX-024", reason(change(TransactionType.TRANSFER, TransactionType.EXPENSE)).first)
        assertIs<RuleResult.Ok<*>>(change(TransactionType.TRANSFER, null))
        assertEquals("BR-DBT-010", reason(change(TransactionType.EXPENSE, TransactionType.EXPENSE, origin = TransactionOrigin.DEBT)).first)
        assertIs<RuleResult.Ok<*>>(change(TransactionType.EXPENSE, null, origin = TransactionOrigin.DEBT))
        assertEquals("BR-XCT-004", reason(change(TransactionType.EXPENSE, TransactionType.EXPENSE, "x".repeat(501))).first)
        assertEquals("BR-TRX-006", reason(change(TransactionType.EXPENSE, TransactionType.EXPENSE, tags = listOf("a", "b", "c", "d"))).first)
    }

    @Test
    fun `FR-TRX-017 every rolling preset ends today, and calendar periods move both ways`() {
        val today = LocalDate.of(2026, 3, 10)
        val calculator = PeriodCalculator()
        fun rolling(preset: RollingPreset) = History.period(HistoryPeriod.Rolling(preset), today, calculator)
        assertEquals(Period(LocalDate.of(2026, 3, 4), today), rolling(RollingPreset.DAYS_7))
        assertEquals(Period(LocalDate.of(2026, 2, 9), today), rolling(RollingPreset.DAYS_30))
        assertEquals(Period(LocalDate.of(2025, 12, 17), today), rolling(RollingPreset.WEEKS_12))
        assertEquals(Period(LocalDate.of(2025, 9, 11), today), rolling(RollingPreset.MONTHS_6))
        assertEquals(Period(LocalDate.of(2025, 3, 11), today), rolling(RollingPreset.YEAR_1))
        assertNull(History.period(HistoryPeriod.All, today, calculator))
        assertEquals(Period(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31)), History.period(HistoryPeriod.Calendar(CalendarUnit.MONTH), today, calculator))
        assertEquals(Period(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)), History.period(HistoryPeriod.Calendar(CalendarUnit.MONTH, -2), today, calculator))
        assertEquals(Period(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30)), History.period(HistoryPeriod.Calendar(CalendarUnit.MONTH, 1), today, calculator))
        assertEquals(Period(today, today), History.period(HistoryPeriod.Custom(today, today), today, calculator))
        assertNull(History.period(HistoryPeriod.Custom(today, today.minusDays(1)), today, calculator))
        assertEquals("BR-TRX-019", reason(History.checkRange(today, today.minusDays(1))).first)
        assertFailsWith<IllegalArgumentException> { Period(today, today.minusDays(1)) }
        assertFailsWith<IllegalArgumentException> { PeriodCalculator(0) }
        assertFailsWith<IllegalArgumentException> { PeriodCalculator(32) }
        assertTrue(today in Period(today, today))
        assertFalse(today.plusDays(1) in Period(today, today) || today.minusDays(1) in Period(today, today))
    }

    @Test
    fun `BR-TRX-021 BR-TRX-017 the kind filter, the account a balance belongs to and what can be done`() {
        for (type in TransactionType.entries) assertTrue(History.kindMatches(KindFilter.NONE, type, TransactionOrigin.MANUAL))
        assertFalse(History.kindMatches(KindFilter.NO_TRANSFERS, TransactionType.TRANSFER, TransactionOrigin.MANUAL))
        assertTrue(History.kindMatches(KindFilter.NO_TRANSFERS, TransactionType.EXPENSE, TransactionOrigin.MANUAL))
        assertTrue(History.kindMatches(KindFilter.FROM_PLANNED_PAYMENTS, TransactionType.EXPENSE, TransactionOrigin.PLANNED_PAYMENT))
        assertFalse(History.kindMatches(KindFilter.FROM_PLANNED_PAYMENTS, TransactionType.EXPENSE, TransactionOrigin.INSTALLMENT))

        assertEquals("a", History.balanceAccount("a", "s", "d", setOf("d")))
        assertEquals("s", History.balanceAccount(null, "s", "d", emptySet()))
        assertEquals("s", History.balanceAccount(null, "s", "d", setOf("s", "d")))
        assertEquals("d", History.balanceAccount(null, "s", "d", setOf("d")))
        assertEquals("d", History.balanceAccount(null, "s", "d", setOf("other")))
        assertNull(History.balanceAccount(null, null, null, emptySet()))

        assertEquals(TransactionActions(true, true, true), History.actions(latest = true, deleted = false))
        assertEquals(TransactionActions(false, true, false), History.actions(latest = false, deleted = false))
        assertEquals(TransactionActions(false, false, false), History.actions(latest = true, deleted = true))
        assertEquals(TransactionActions(false, false, false), History.actions(latest = false, deleted = true))
    }
}
