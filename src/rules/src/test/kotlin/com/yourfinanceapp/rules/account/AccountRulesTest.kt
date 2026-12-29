package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.getOrThrow
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class AccountRulesTest {
    private fun rejectedRule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private fun account(
        name: String = "Savings",
        description: String = "Emergency fund",
        type: AccountType = AccountType.SAVINGS,
        color: String = "#2E7D32",
        initial: Long = 0,
    ) = AccountDefinition(name, description, type, color, initial)

    private fun card(limit: Long? = 200_000_000, rate: String? = "26.82", rateType: RateType? = RateType.EA, initial: Long = 0) =
        AccountDefinition("Visa", "Card", AccountType.CREDIT_CARD, "#2E7D32", initial, limit, rate?.let(::BigDecimal), rateType)

    private fun loan(term: Int? = 12, rate: String? = "1", rateType: RateType? = RateType.MV, type: AccountType = AccountType.LOAN) =
        AccountDefinition("Car loan", "Loan", type, "#2E7D32", 0, null, rate?.let(::BigDecimal), rateType, term)

    @Test
    fun `AC-ACC-001-02 name at the length limit`() {
        assertEquals("x".repeat(30), Accounts.check(account(name = "x".repeat(30))).getOrThrow().name)
        assertEquals("Wallet", Accounts.check(account(name = "  Wallet ")).getOrThrow().name)
    }

    @Test
    fun `AC-ACC-001-03 name above the limit`() {
        assertEquals("BR-ACC-001", rejectedRule(Accounts.check(account(name = "x".repeat(31)))))
        assertEquals("BR-ACC-001", rejectedRule(Accounts.check(account(name = "   ")))) // only spaces
    }

    @Test
    fun `AC-ACC-001-05 description optional`() {
        assertEquals("", assertIs<RuleResult.Ok<com.yourfinanceapp.rules.account.AccountDefinition>>(Accounts.check(account(description = ""))).value.description)
        assertEquals("", assertIs<RuleResult.Ok<com.yourfinanceapp.rules.account.AccountDefinition>>(Accounts.check(account(description = "   "))).value.description)
    }

    @Test
    fun `AC-ACC-001-06 description at 500 characters`() {
        assertIs<RuleResult.Ok<*>>(Accounts.check(account(description = "x".repeat(500))))
        assertEquals("BR-ACC-002", rejectedRule(Accounts.check(account(description = "x".repeat(501)))))
    }

    @Test
    fun `AC-ACC-001-07 negative initial balance on a non-debt account`() {
        assertEquals("BR-ACC-003", rejectedRule(Accounts.check(account(type = AccountType.CASH, initial = -100))))
    }

    @Test
    fun `AC-ACC-001-08 maximum initial balance`() {
        assertIs<RuleResult.Ok<*>>(Accounts.check(account(type = AccountType.CHECKING, initial = 99_999_999_999)))
        assertEquals("BR-ACC-003", rejectedRule(Accounts.check(account(type = AccountType.CHECKING, initial = 100_000_000_000))))
    }

    @Test
    fun `AC-ACC-001-09 credit card starting with debt`() {
        val saved = Accounts.check(card(initial = -150_000_000)).getOrThrow()
        assertEquals(-150_000_000L, saved.initialBalanceMinor)
        assertEquals(50_000_000L, AccountLimits(AccountType.CREDIT_CARD, saved.creditLimitMinor).availableMinor(saved.initialBalanceMinor))
    }

    @Test
    fun `AC-ACC-001-10 credit card debt above the limit`() {
        assertEquals("BR-ACC-003", rejectedRule(Accounts.check(card(initial = -200_000_001))))
        assertIs<RuleResult.Ok<*>>(Accounts.check(card(initial = -200_000_000)))
        assertEquals("BR-ACC-003", rejectedRule(Accounts.check(card(initial = 1)))) // a debt is never positive
    }

    @Test
    fun `AC-ACC-003-01 custom color by code`() {
        assertEquals("#E7181E", Accounts.check(account(color = "#E7181E")).getOrThrow().color)
        assertEquals("#E7181E", Accounts.check(account(color = "#e7181e")).getOrThrow().color) // stored in uppercase
    }

    @Test
    fun `AC-ACC-003-02 invalid code`() {
        assertEquals("FR-ACC-003", rejectedRule(Accounts.check(account(color = "#E7181"))))
        assertEquals("FR-ACC-003", rejectedRule(Accounts.check(account(color = "E7181E0"))))
    }

    @Test
    fun `AC-ACC-004-05 AC-ACC-005-04 loans and mortgages keep no alert`() {
        for (type in listOf(AccountType.LOAN, AccountType.MORTGAGE)) {
            // A threshold that would be refused elsewhere does not stop the account: there is no alert to check.
            val saved = Accounts.check(loan().copy(type = type, minAlertEnabled = true, minAlertThresholdMinor = -1, maxAlertEnabled = true)).getOrThrow()
            assertEquals(listOf<Any?>(false, null, false, null), listOf(saved.minAlertEnabled, saved.minAlertThresholdMinor, saved.maxAlertEnabled, saved.maxAlertThresholdMinor), type.code)
        }
    }

    @Test
    fun `AC-ACC-005-04 a credit card keeps the minimum alert and not the maximum`() {
        val saved = Accounts.check(card().copy(minAlertEnabled = true, minAlertThresholdMinor = 100, maxAlertEnabled = true, maxAlertThresholdMinor = 500)).getOrThrow()
        assertEquals(listOf<Any?>(true, 100L, false, null), listOf(saved.minAlertEnabled, saved.minAlertThresholdMinor, saved.maxAlertEnabled, saved.maxAlertThresholdMinor))
    }

    @Test
    fun `BR-ACC-006 and BR-ACC-007 alert thresholds are checked with the account`() {
        val saved = Accounts.check(account().copy(minAlertEnabled = true, maxAlertEnabled = true, maxAlertThresholdMinor = 500)).getOrThrow()
        assertEquals(0L, saved.minAlertThresholdMinor)
        assertEquals(500L, saved.maxAlertThresholdMinor)
        assertEquals("BR-ACC-007", rejectedRule(Accounts.check(account().copy(maxAlertEnabled = true))))
        assertEquals("BR-ACC-006", rejectedRule(Accounts.check(account().copy(minAlertEnabled = true, minAlertThresholdMinor = -1))))
        // A threshold left on an alert that is off is not kept.
        assertNull(Accounts.check(account().copy(maxAlertThresholdMinor = 500)).getOrThrow().maxAlertThresholdMinor)
    }

    @Test
    fun `AC-ACC-011-02 credit limit required`() {
        assertEquals("BR-ACC-010", rejectedRule(Accounts.check(card(limit = null))))
        assertEquals("BR-ACC-010", rejectedRule(Accounts.check(card(limit = 0))))
        assertEquals("BR-ACC-010", rejectedRule(Accounts.check(card(rate = null))))
        assertEquals("BR-ACC-010", rejectedRule(Accounts.check(card(rateType = null))))
    }

    @Test
    fun `AC-ACC-011-05 a rate with the four decimals the bank gives, monthly or effective annual`() {
        // The same card on its bank's page: 2.1594 % each month is 29.2230 % effective each year.
        for (rate in listOf("2.1594", "29.2230")) assertEquals(BigDecimal(rate), (Accounts.check(card(rate = rate)) as RuleResult.Ok).value.interestRate)
        val monthly = com.yourfinanceapp.rules.interest.Rates.monthly(BigDecimal("2.1594"), RateType.MV)
        assertEquals(BigDecimal("0.021594000000"), monthly)
        assertEquals(BigDecimal("29.22"), com.yourfinanceapp.rules.interest.Rates.effectiveAnnual(monthly))
        assertEquals(0, BigDecimal("0.021594").compareTo(com.yourfinanceapp.rules.interest.Rates.monthly(BigDecimal("29.2230"), RateType.EA).setScale(6, java.math.RoundingMode.HALF_UP)))
    }

    @Test
    fun `AC-ACC-011-03 rate out of range`() {
        assertEquals("BR-ACC-010", rejectedRule(Accounts.check(card(rate = "100.01"))))
        assertEquals("BR-ACC-010", rejectedRule(Accounts.check(card(rate = "-0.01"))))
        assertEquals("BR-ACC-010", rejectedRule(Accounts.check(card(rate = "2.15945"))))
        assertIs<RuleResult.Ok<*>>(Accounts.check(card(rate = "100.00")))
        assertIs<RuleResult.Ok<*>>(Accounts.check(card(rate = "0")))
    }

    @Test
    fun `AC-ACC-012-01 mortgage saved`() {
        val saved = Accounts.check(loan(term = 240, rate = "12.00", rateType = RateType.NAMV, type = AccountType.MORTGAGE)).getOrThrow()
        assertEquals(240, saved.termMonths)
        assertNull(saved.creditLimitMinor)
    }

    @Test
    fun `AC-ACC-012-02 term out of range`() {
        assertEquals("BR-ACC-011", rejectedRule(Accounts.check(loan(term = 481))))
        assertEquals("BR-ACC-011", rejectedRule(Accounts.check(loan(term = 0))))
        assertEquals("BR-ACC-011", rejectedRule(Accounts.check(loan(term = null))))
        assertIs<RuleResult.Ok<*>>(Accounts.check(loan(term = 480)))
    }

    @Test
    fun `BR-ACC-010 credit data is kept only on the types that use it`() {
        val saved = Accounts.check(account().copy(creditLimitMinor = 5, interestRate = BigDecimal.ONE, rateType = RateType.EA, termMonths = 3)).getOrThrow()
        assertNull(saved.creditLimitMinor)
        assertNull(saved.interestRate)
        assertNull(saved.rateType)
        assertNull(saved.termMonths)
        assertNull(Accounts.check(card().copy(termMonths = 12)).getOrThrow().termMonths)
    }

    @Test
    fun `BR-ACC-004 a credit limit cannot drop below the current debt`() {
        assertEquals("BR-ACC-004", rejectedRule(Accounts.checkCreditLimitChange(100_000, balanceMinor = -100_001)))
        assertIs<RuleResult.Ok<*>>(Accounts.checkCreditLimitChange(100_000, balanceMinor = -100_000))
    }
}
