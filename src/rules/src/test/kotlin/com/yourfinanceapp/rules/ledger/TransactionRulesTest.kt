package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.getOrThrow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransactionRulesTest {
    private fun rule(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.ruleId

    private fun income(amount: Long = 200_000_000) = TransactionDraft(
        TransactionType.INCOME, amount, accountType = AccountType.CHECKING, categoryType = TransactionType.INCOME,
        paymentMethod = PaymentMethod.BANK_TRANSFER,
    )

    private fun expense(amount: Long = 2_500_000, account: AccountType = AccountType.CASH, method: PaymentMethod? = PaymentMethod.CASH) =
        TransactionDraft(TransactionType.EXPENSE, amount, accountType = account, categoryType = TransactionType.EXPENSE, paymentMethod = method)

    private fun transfer(amount: Long = 30_000_000, source: AccountType = AccountType.CHECKING, destination: AccountType = AccountType.SAVINGS) =
        TransactionDraft(TransactionType.TRANSFER, amount, sourceType = source, destinationType = destination, paymentMethod = PaymentMethod.BANK_TRANSFER)

    @Test
    fun `AC-TRX-001-01 record an income`() {
        val checked = Transactions.check(income()).getOrThrow()
        assertEquals(listOf(AccountEffect(AccountRole.ACCOUNT, 200_000_000)), Transactions.effects(checked))
    }

    @Test
    fun `AC-TRX-001-02 category required`() {
        assertEquals("BR-TRX-002", rule(Transactions.check(income().copy(categoryType = null))))
        assertEquals("BR-TRX-002", rule(Transactions.check(income().copy(accountType = null))))
        // DEC-178: only an account that does not set the method needs one.
        assertEquals("BR-TRX-002", rule(Transactions.check(income().copy(accountType = AccountType.SAVINGS, paymentMethod = null))))
        assertEquals(PaymentMethod.BANK_TRANSFER, Transactions.check(income().copy(paymentMethod = null)).getOrThrow().paymentMethod)
    }

    @Test
    fun `AC-TRX-001-03 credit card not offered`() {
        assertTrue(Transactions.accepts(AccountType.CHECKING, TransactionType.INCOME))
        assertFalse(Transactions.accepts(AccountType.CREDIT_CARD, TransactionType.INCOME))
        assertEquals("BR-TRX-003", rule(Transactions.check(income().copy(accountType = AccountType.CREDIT_CARD))))
    }

    @Test
    fun `AC-TRX-001-04 amount bounds`() {
        assertEquals("BR-TRX-001", rule(Transactions.check(income(0))))
        assertEquals("BR-TRX-001", rule(Transactions.check(income(100_000_000_000))))
        Transactions.check(income(1)).getOrThrow()
        Transactions.check(income(99_999_999_999)).getOrThrow()
    }

    @Test
    fun `BR-TRX-027 an expense typed in another currency keeps what was typed`() {
        val typed = expense().copy(currency = "COP", original = OriginalAmount(1_000, "USD"))
        assertEquals(OriginalAmount(1_000, "USD"), Transactions.check(typed).getOrThrow().original)
        // In the account's own currency there is nothing more to keep.
        assertEquals(null, Transactions.check(typed.copy(original = OriginalAmount(2_500_000, "COP"))).getOrThrow().original)
        assertEquals("BR-TRX-001", rule(Transactions.check(typed.copy(original = OriginalAmount(0, "USD")))))
        assertEquals("BR-TRX-001", rule(Transactions.check(typed.copy(original = OriginalAmount(100_000_000_000, "USD")))))
    }

    @Test
    fun `BR-TRX-027 neither a transfer nor a gross amount is typed in another currency`() {
        assertEquals("BR-TRX-027", rule(Transactions.check(transfer().copy(currency = "COP", original = OriginalAmount(1_000, "USD")))))
        assertEquals("BR-TRX-027", rule(Transactions.check(income().copy(currency = "COP", grossAmountMinor = 200_000_000, original = OriginalAmount(1_000, "USD")))))
    }

    @Test
    fun `BR-CUR-002 what is typed in the local currency is worth exactly that`() {
        // 13,000.00 COP paid from a dollar account that recorded 3.17 USD.
        val rate = OriginalAmount.exactRate(317, OriginalAmount(1_300_000, "COP"), "COP")!!
        assertEquals(1_300_000L, com.yourfinanceapp.rules.currency.Conversion.convert(317, rate))
        assertEquals(null, OriginalAmount.exactRate(317, OriginalAmount(300, "EUR"), "COP"))
        assertEquals(null, OriginalAmount.exactRate(317, null, "COP"))
        assertEquals(null, OriginalAmount.of(300, null))
        assertEquals(OriginalAmount(300, "EUR"), OriginalAmount.of(300, " eur "))
    }

    @Test
    fun `AC-TRX-002-01 record an expense`() {
        assertEquals(listOf(AccountEffect(AccountRole.ACCOUNT, -2_500_000)), Transactions.effects(Transactions.check(expense()).getOrThrow()))
    }

    @Test
    fun `AC-TRX-002-07 expense category required`() {
        assertEquals("BR-CAT-008", rule(Transactions.check(expense().copy(categoryType = TransactionType.INCOME))))
    }

    @Test
    fun `AC-TRX-002-08 amount bounds`() {
        assertEquals("BR-TRX-001", rule(Transactions.check(expense(100_000_000_000))))
    }

    @Test
    fun `AC-TRX-003-01 transfer between same-currency accounts`() {
        val checked = Transactions.check(transfer()).getOrThrow()
        assertEquals(
            listOf(AccountEffect(AccountRole.SOURCE, -30_000_000), AccountEffect(AccountRole.DESTINATION, 30_000_000)),
            Transactions.effects(checked),
        )
        // A destination amount is meaningless without a currency change.
        assertNull(Transactions.check(transfer().copy(destinationAmountMinor = 5)).getOrThrow().destinationAmountMinor)
    }

    @Test
    fun `AC-TRX-003-02 same account rejected`() {
        assertEquals("BR-TRX-004", rule(Transactions.check(transfer().copy(sameAccount = true))))
    }

    @Test
    fun `AC-TRX-003-04 between currencies`() {
        val draft = transfer(10_000).copy(crossCurrency = true, destinationAmountMinor = 40_000_000)
        val effects = Transactions.effects(Transactions.check(draft).getOrThrow())
        assertEquals(listOf(-10_000L, 40_000_000L), effects.map { it.deltaMinor })
        assertEquals("BR-TRX-002", rule(Transactions.check(draft.copy(destinationAmountMinor = null))))
        // BR-TRX-001 applies to the destination amount too.
        assertEquals("BR-TRX-001", rule(Transactions.check(draft.copy(destinationAmountMinor = 100_000_000_000))))
    }

    @Test
    fun `AC-TRX-003-06 no category`() {
        assertEquals("BR-TRX-024", rule(Transactions.check(transfer().copy(categoryType = TransactionType.EXPENSE))))
    }

    @Test
    fun `AC-TRX-003-07 amount bounds`() {
        assertEquals("BR-TRX-001", rule(Transactions.check(transfer(0))))
    }

    @Test
    fun `AC-TRX-005-01 note limit`() {
        assertEquals(500, Transactions.check(expense().copy(note = "x".repeat(500))).getOrThrow().note!!.length)
        assertEquals("BR-XCT-004", rule(Transactions.check(expense().copy(note = "x".repeat(501)))))
    }

    @Test
    fun `AC-TRX-005-02 trimmed`() {
        assertEquals("lunch", Transactions.check(expense().copy(note = "  lunch  ")).getOrThrow().note)
        assertNull(Transactions.check(expense().copy(note = "   ")).getOrThrow().note)
    }

    @Test
    fun `AC-TRX-006-01 three tags maximum`() {
        Transactions.check(expense().copy(tagIds = listOf("trip", "family", "car"))).getOrThrow()
        assertEquals("BR-TRX-006", rule(Transactions.check(expense().copy(tagIds = listOf("trip", "family", "car", "work")))))
    }

    @Test
    fun `AC-TRX-006-02 no duplicates`() {
        assertEquals(listOf("trip"), Transactions.check(expense().copy(tagIds = listOf("trip", "trip"))).getOrThrow().tagIds)
    }

    @Test
    fun `AC-TRX-007-02 no counterparty on transfers`() {
        assertEquals("FR-TRX-007", rule(Transactions.check(transfer().copy(hasCounterparty = true))))
        Transactions.check(expense().copy(hasCounterparty = true)).getOrThrow()
    }

    @Test
    fun `AC-TRX-008-01 methods for income`() {
        // DEC-178: a checking account pays by bank transfer, a cash account in cash; any other offers both.
        assertEquals(listOf(PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(TransactionType.INCOME, AccountType.CHECKING))
        assertEquals(listOf(PaymentMethod.CASH), Transactions.paymentMethods(TransactionType.INCOME, AccountType.CASH))
        assertEquals(listOf(PaymentMethod.CASH, PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(TransactionType.INCOME, AccountType.SAVINGS))
        assertEquals("BR-TRX-005", rule(Transactions.check(income().copy(accountType = AccountType.SAVINGS, paymentMethod = PaymentMethod.DEBIT_CARD))))
        assertEquals("BR-TRX-005", rule(Transactions.check(transfer(source = AccountType.SAVINGS, destination = AccountType.CASH).copy(paymentMethod = PaymentMethod.WEB_PAYMENT))))
        // The account's own method replaces another one.
        assertEquals(PaymentMethod.BANK_TRANSFER, Transactions.check(income().copy(paymentMethod = PaymentMethod.CASH)).getOrThrow().paymentMethod)
    }

    @Test
    fun `AC-TRX-008-02 methods for expense`() {
        assertEquals(listOf(PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(TransactionType.EXPENSE, AccountType.CHECKING))
        assertEquals(listOf(PaymentMethod.CASH, PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(TransactionType.EXPENSE, AccountType.SAVINGS))
        assertEquals("BR-TRX-026", rule(Transactions.check(expense(account = AccountType.SAVINGS, method = PaymentMethod.CREDIT_CARD))))
    }

    @Test
    fun `AC-TRX-008-05 an account with a debit card pays expenses with it too`() {
        val expense = TransactionType.EXPENSE
        assertEquals(listOf(PaymentMethod.CASH, PaymentMethod.BANK_TRANSFER, PaymentMethod.DEBIT_CARD), Transactions.paymentMethods(expense, AccountType.SAVINGS, debitCard = true))
        assertEquals(listOf(PaymentMethod.BANK_TRANSFER, PaymentMethod.DEBIT_CARD), Transactions.paymentMethods(expense, AccountType.CHECKING, debitCard = true))
        assertNull(Transactions.forcedMethod(expense, AccountType.CHECKING, debitCard = true))
        // The card pays: it does not receive an income nor makes a transfer.
        for (type in listOf(TransactionType.INCOME, TransactionType.TRANSFER)) {
            assertEquals(listOf(PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(type, AccountType.CHECKING, debitCard = true))
            assertEquals(listOf(PaymentMethod.CASH, PaymentMethod.BANK_TRANSFER), Transactions.paymentMethods(type, AccountType.SAVINGS, debitCard = true))
        }
        // Any other account has none.
        for (other in AccountType.entries.filterNot { it.acceptsDebitCard }) assertFalse(PaymentMethod.DEBIT_CARD in Transactions.paymentMethods(expense, other, debitCard = true), other.code)
    }

    @Test
    fun `BR-TRX-028 only an expense of a savings, checking or general account is paid by debit card`() {
        for (type in listOf(AccountType.SAVINGS, AccountType.CHECKING, AccountType.GENERAL)) {
            assertEquals(PaymentMethod.DEBIT_CARD, Transactions.check(expense(account = type, method = PaymentMethod.DEBIT_CARD)).getOrThrow().paymentMethod)
        }
        for (type in listOf(AccountType.BONUS, AccountType.INSURANCE, AccountType.INVESTMENT)) {
            assertEquals("BR-TRX-028", rule(Transactions.check(expense(account = type, method = PaymentMethod.DEBIT_CARD))))
        }
        // A cash account keeps paying in cash, and a credit card with credit.
        assertEquals(PaymentMethod.CASH, Transactions.check(expense(account = AccountType.CASH, method = PaymentMethod.DEBIT_CARD)).getOrThrow().paymentMethod)
        assertEquals("BR-TRX-026", rule(Transactions.check(expense(account = AccountType.CREDIT_CARD, method = PaymentMethod.DEBIT_CARD))))
        assertEquals("BR-TRX-005", rule(Transactions.check(income().copy(accountType = AccountType.SAVINGS, paymentMethod = PaymentMethod.DEBIT_CARD))))
    }

    @Test
    fun `AC-TRX-008-03 fixed on credit card accounts`() {
        assertEquals(listOf(PaymentMethod.CREDIT_CARD), Transactions.paymentMethods(TransactionType.EXPENSE, AccountType.CREDIT_CARD))
        // The system sets it…
        assertEquals(PaymentMethod.CREDIT_CARD, Transactions.check(expense(account = AccountType.CREDIT_CARD, method = null)).getOrThrow().paymentMethod)
        // …and it cannot be another one.
        assertEquals("BR-TRX-026", rule(Transactions.check(expense(account = AccountType.CREDIT_CARD, method = PaymentMethod.CASH))))
    }

    @Test
    fun `AC-TRX-008-04 promise of payment does not exist`() {
        assertNull(PaymentMethod.fromCode("promise_of_payment"))
        assertEquals(6, PaymentMethod.entries.size)
    }

    @Test
    fun `AC-TRX-009-02 not offered on income`() {
        assertEquals("BR-WAR-001", rule(Transactions.check(income().copy(warrantyMonths = 12))))
    }

    @Test
    fun `AC-TRX-009-03 range`() {
        assertEquals("BR-WAR-001", rule(Transactions.check(expense().copy(warrantyMonths = 121))))
        Transactions.check(expense().copy(warrantyMonths = 120)).getOrThrow()
    }

    @Test
    fun `BR-TRX-023 gross amount only on income and not below the net amount`() {
        Transactions.check(income().copy(grossAmountMinor = 200_000_000)).getOrThrow()
        assertEquals("BR-TRX-023", rule(Transactions.check(income().copy(grossAmountMinor = 199_999_999))))
        assertEquals("BR-TRX-023", rule(Transactions.check(income().copy(grossAmountMinor = 100_000_000_000))))
        assertEquals("BR-TRX-023", rule(Transactions.check(expense().copy(grossAmountMinor = 3_000_000))))
    }

    @Test
    fun `DEC-190 the net amount is the gross amount minus the itemized operating costs`() {
        val net = income().amountMinor
        val costs = listOf(OperatingCost(" Fuel ", 30_000_00), OperatingCost("Tolls", 20_000_00))
        val gross = net + 50_000_00
        assertEquals(net, OperatingCosts.net(gross, costs))
        assertEquals(listOf("Fuel", "Tolls"), OperatingCosts.check(gross, net, costs).getOrThrow().map { it.concept })
        Transactions.check(income().copy(grossAmountMinor = gross, operatingCosts = costs)).getOrThrow()
        // The net amount must match, the items need a gross amount, a concept and a positive amount, and leave something.
        assertEquals("BR-TRX-023", rule(OperatingCosts.check(gross, net - 1, costs)))
        assertEquals("BR-TRX-023", rule(OperatingCosts.check(null, net, costs)))
        assertEquals("BR-TRX-023", rule(OperatingCosts.check(gross, net, listOf(OperatingCost("  ", 50_000_00)))))
        assertEquals("BR-TRX-023", rule(OperatingCosts.check(gross, net + 50_000_00, listOf(OperatingCost("Fuel", 0)))))
        assertEquals("BR-TRX-023", rule(OperatingCosts.check(100, 0, listOf(OperatingCost("All", 100)))))
        assertEquals("BR-TRX-023", rule(OperatingCosts.check(gross, net, List(21) { OperatingCost("c$it", 1) })))
        assertEquals("BR-TRX-023", rule(OperatingCosts.check(gross, net, listOf(OperatingCost("x".repeat(51), 50_000_00)))))
    }

    @Test
    fun `AC-TRX-028-01 installments asked only on credit cards`() {
        assertFalse(Transactions.asksInstallments(expense(account = AccountType.CHECKING)))
        assertTrue(Transactions.asksInstallments(expense(account = AccountType.CREDIT_CARD, method = null)))
        assertEquals("BR-TRX-022", rule(Transactions.check(expense(account = AccountType.CHECKING).copy(installments = 2))))
        assertEquals("BR-TRX-022", rule(Transactions.check(income().copy(installments = 2))))
    }

    @Test
    fun `AC-TRX-028-02 range`() {
        val purchase = expense(account = AccountType.CREDIT_CARD, method = null)
        assertEquals("BR-TRX-022", rule(Transactions.check(purchase.copy(installments = 61))))
        assertEquals("BR-TRX-022", rule(Transactions.check(purchase.copy(installments = 0))))
        assertEquals(60, Transactions.check(purchase.copy(installments = 60)).getOrThrow().installments)
    }

    @Test
    fun `BR-TRX-022 installments on a transfer only when its source is a credit card`() {
        val advance = transfer(source = AccountType.CREDIT_CARD, destination = AccountType.CASH)
        assertTrue(Transactions.isCashAdvance(advance))
        assertEquals(2, Transactions.check(advance.copy(installments = 2)).getOrThrow().installments)
        // Card to card is a cash advance too.
        Transactions.check(transfer(source = AccountType.CREDIT_CARD, destination = AccountType.CREDIT_CARD).copy(installments = 48)).getOrThrow()
        // Paying a card from a checking account is not.
        val payment = transfer(source = AccountType.CHECKING, destination = AccountType.CREDIT_CARD)
        assertFalse(Transactions.isCashAdvance(payment))
        assertEquals("BR-TRX-022", rule(Transactions.check(payment.copy(installments = 2))))
        assertEquals("BR-TRX-022", rule(Transactions.check(advance.copy(installments = 61))))
    }

    @Test
    fun `AC-TRX-026-02 an older transaction changes note, category and tags only`() {
        val (note, tags) = Transactions.checkReclassification(TransactionType.EXPENSE, TransactionType.EXPENSE, " dinner ", listOf("a", "a")).getOrThrow()
        assertEquals("dinner", note)
        assertEquals(listOf("a"), tags)
        assertEquals("BR-CAT-008", rule(Transactions.checkReclassification(TransactionType.EXPENSE, TransactionType.INCOME, null, emptyList())))
        assertEquals("BR-TRX-002", rule(Transactions.checkReclassification(TransactionType.EXPENSE, null, null, emptyList())))
        assertEquals("BR-TRX-024", rule(Transactions.checkReclassification(TransactionType.TRANSFER, TransactionType.EXPENSE, null, emptyList())))
        assertEquals("BR-TRX-006", rule(Transactions.checkReclassification(TransactionType.TRANSFER, null, null, listOf("a", "b", "c", "d"))))
    }

    @Test
    fun `AC-TRX-026-04 no category on a debt movement`() {
        val debt = TransactionOrigin.DEBT
        assertEquals("BR-DBT-010", rule(Transactions.checkReclassification(TransactionType.INCOME, TransactionType.INCOME, null, emptyList(), debt)))
        // AC-DBT-004-07: note and tags still change.
        val (note, tags) = Transactions.checkReclassification(TransactionType.INCOME, null, " Paid back ", listOf("t1"), debt).getOrThrow()
        assertEquals("Paid back", note)
        assertEquals(listOf("t1"), tags)
    }
}
