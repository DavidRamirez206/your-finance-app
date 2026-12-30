package com.yourfinanceapp.rules.money

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.account.AccountDefinition
import com.yourfinanceapp.rules.account.Accounts
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.InstallmentPayment
import com.yourfinanceapp.rules.interest.PaidAmounts
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import com.yourfinanceapp.rules.ledger.AccountType
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Amounts typed, rates and account data at their exact limits, and every way they are refused. */
class MoneyEdgesTest {
    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    private fun value(text: String, format: NumberFormat = NumberFormat.COMMA_DOT, bounds: AmountExpression.Bounds = AmountExpression.Bounds()) =
        assertIs<RuleResult.Ok<Long>>(AmountExpression.evaluate(text, format, bounds), text).value

    private fun refused(text: String, format: NumberFormat = NumberFormat.COMMA_DOT, bounds: AmountExpression.Bounds = AmountExpression.Bounds()) =
        reason(AmountExpression.evaluate(text, format, bounds)).also { assertEquals("BR-XCT-001", it.first) }.second

    @Test
    fun `BR-XCT-001 every operator symbol, in both number formats`() {
        assertEquals(700, value("3 + 4"))
        assertEquals(100, value("4 - 3"))
        assertEquals(100, value("4 − 3"))
        for (times in listOf("*", "×", "x")) assertEquals(1200, value("3 $times 4"), times)
        for (over in listOf("/", "÷")) assertEquals(150, value("6 $over 4"), over)
        assertEquals(1400, value("(3 + 4) * 2"))
        assertEquals(1100, value("3 + 4 * 2"))
        assertEquals(50, value("0.5"))
        assertEquals(123_456, value("1,234.56"))
        assertEquals(123_456, value("1.234,56", NumberFormat.DOT_COMMA))
        assertEquals(50, value("0,5", NumberFormat.DOT_COMMA))
        // The other format's thousands separator reads as decimals: three of them are not an amount.
        assertEquals("more than two decimals in '1.234'", refused("1.234").removePrefix("malformed expression: "))
        assertEquals(100_000, value("1.000", NumberFormat.DOT_COMMA))
    }

    @Test
    fun `BR-XCT-001 what is not an expression, named`() {
        fun malformed(text: String) = refused(text).also { assert(it.startsWith("malformed expression: ")) { it } }.removePrefix("malformed expression: ")
        assertEquals("empty", malformed(""))
        assertEquals("empty", malformed("   "))
        assertEquals("unexpected 'a'", malformed("3 + a"))
        assertEquals("bad number '1.2.3'", malformed("1.2.3"))
        assertEquals("bad number '.'", malformed("."))
        // A number starts with a digit.
        assertEquals("bad number '.5'", malformed(".5"))
        assertEquals("missing operand", malformed("3 +"))
        assertEquals("missing operand", malformed("* 3"))
        assertEquals("missing operand", malformed("()"))
        assertEquals("missing operand", malformed("3 + )"))
        assertEquals("unbalanced parentheses", malformed("(3 + 4"))
        assertEquals("unexpected token at 2", malformed("3 4"))
        assertEquals("unexpected token at 4", malformed("3 + 4)"))
        assertEquals("division by zero", refused("5 / 0"))
        assertEquals("division by zero", refused("5 / (2 - 2)"))
        assertEquals("negative result", refused("3 - 4"))
    }

    @Test
    fun `BR-XCT-001 the result lies within the bounds of the field, both included`() {
        assertEquals(1, value("0.01"))
        assertEquals("result below the minimum", refused("0"))
        assertEquals("result below the minimum", refused("0.01 / 4"))
        assertEquals(1, value("0.01 / 2")) // 0.005 rounds half away from zero
        assertEquals(Money.MAX_AMOUNT_MINOR, value("999,999,999.99"))
        assertEquals("result above the maximum", refused("999,999,999.99 + 0.01"))
        val zeroAllowed = AmountExpression.Bounds(minMinor = 0, maxMinor = 500)
        assertEquals(0, value("3 - 3", bounds = zeroAllowed))
        assertEquals(500, value("5", bounds = zeroAllowed))
        assertEquals("result above the maximum", refused("5.01", bounds = zeroAllowed))
    }

    @Test
    fun `BR-XCT-002 a typed number in each format, or not a number`() {
        assertEquals(BigDecimal("1234.5"), NumberFormat.DOT_COMMA.parse(" 1.234,5 "))
        assertEquals(BigDecimal("1234.5"), NumberFormat.COMMA_DOT.parse("1,234.5"))
        assertEquals(BigDecimal("7"), NumberFormat.COMMA_DOT.parse("7"))
        for (text in listOf("", "  ", ",", "abc", "1.", ".5", "1.2.3", "-1", "1e3")) assertNull(NumberFormat.COMMA_DOT.parse(text), "'$text'")
        assertEquals("-1.234,56", NumberFormat.DOT_COMMA.format(-123_456))
        assertEquals("0.05", NumberFormat.COMMA_DOT.format(5))
        assertEquals(NumberFormat.DOT_COMMA, NumberFormat.fromCode("dot_comma"))
        assertFailsWith<NoSuchElementException> { NumberFormat.fromCode("spaces") }
    }

    @Test
    fun `BR-ACC-012 a rate is 0 to 100, both included, in its three types`() {
        assertEquals(0, Rates.monthly(BigDecimal.ZERO, RateType.EA).signum())
        assertEquals(BigDecimal("1.000000000000"), Rates.monthly(BigDecimal(100), RateType.MV))
        assertEquals(BigDecimal("0.010000000000"), Rates.monthly(BigDecimal(12), RateType.NAMV))
        assertEquals(BigDecimal("0.020000000000"), Rates.monthly(BigDecimal("26.82"), RateType.EA).setScale(3, java.math.RoundingMode.HALF_UP).setScale(12))
        assertFailsWith<IllegalArgumentException> { Rates.monthly(BigDecimal("-0.01"), RateType.MV) }
        assertFailsWith<IllegalArgumentException> { Rates.monthly(BigDecimal("100.01"), RateType.MV) }
    }

    @Test
    fun `BR-ACC-013 BR-ACC-014 plans at the limits of principal, installments and term`() {
        val start = LocalDate.of(2026, 1, 31)
        val rate = BigDecimal("0.02")
        for (terms in listOf(PlanTerms(rate), PlanTerms(rate, PlanMethod.CONSTANT_PRINCIPAL))) {
            assertEquals(listOf(100_00L to 2_00L), Amortization.card(100_00, 1, terms, start).map { it.principalMinor to it.interestMinor })
            // So little that not every month has a cent: there are as many payments as cents, never one of nothing.
            for ((cents, installments) in listOf(1L to 2, 10L to 48, 30L to 60)) {
                val few = Amortization.card(cents, installments, terms, start)
                assertEquals(cents, few.sumOf { it.principalMinor })
                assertEquals(true, few.size <= installments && few.all { it.principalMinor > 0 })
            }
            val most = Amortization.card(100_00, 60, terms, start)
            assertEquals(60, most.size)
            assertEquals(100_00, most.sumOf { it.principalMinor })
            assertEquals(LocalDate.of(2026, 2, 28), most.first().dueDate)
            assertFailsWith<IllegalArgumentException> { Amortization.card(0, 2, terms, start) }
            assertFailsWith<IllegalArgumentException> { Amortization.card(-1, 2, terms, start) }
            assertFailsWith<IllegalArgumentException> { Amortization.card(100, 0, terms, start) }
            assertFailsWith<IllegalArgumentException> { Amortization.card(100, 61, terms, start) }
        }

        val single = Amortization.fixedInstallment(100_00, 1, rate, start)
        assertEquals(listOf(100_00L to 2_00L), single.map { it.principalMinor to it.interestMinor })
        assertEquals(102_00, single.single().amountMinor)
        val longest = Amortization.fixedInstallment(100_000_00, 480, BigDecimal.ZERO, start)
        assertEquals(480, longest.size)
        assertEquals(100_000_00, longest.sumOf { it.principalMinor })
        assertEquals(0, longest.sumOf { it.interestMinor })
        assertFailsWith<IllegalArgumentException> { Amortization.fixedInstallment(0, 12, rate, start) }
        assertFailsWith<IllegalArgumentException> { Amortization.fixedInstallment(100, 0, rate, start) }
        assertFailsWith<IllegalArgumentException> { Amortization.fixedInstallment(100, 481, rate, start) }
    }

    @Test
    fun `BR-PLN-010 BR-PLN-011 what is taken from the account that pays an installment`() {
        fun paid(same: Boolean, principal: Long?, interest: Long?, owedInterest: Long = 20) = InstallmentPayment.amounts(same, 100, owedInterest, principal, interest)
        assertEquals(PaidAmounts(100, 20), assertIs<RuleResult.Ok<PaidAmounts>>(paid(true, null, null)).value)
        assertEquals(PaidAmounts(100, 20), assertIs<RuleResult.Ok<PaidAmounts>>(paid(true, 100, 20)).value)
        assertEquals("BR-PLN-011" to "the amounts of an installment are fixed", reason(paid(true, 99, null)))
        assertEquals("BR-PLN-011" to "the amounts of an installment are fixed", reason(paid(true, null, 21)))
        assertEquals(PaidAmounts(400, 80), assertIs<RuleResult.Ok<PaidAmounts>>(paid(false, 400, 80)).value)
        for (principal in listOf(null, 0L, -1L)) assertEquals("BR-PLN-010" to "the converted principal is required", reason(paid(false, principal, 80)))
        for (interest in listOf(null, 0L, -1L)) assertEquals("BR-PLN-010" to "the converted interest is required", reason(paid(false, 400, interest)))
        // An installment without interest: none is taken, and none can be sent.
        assertEquals(PaidAmounts(400, 0), assertIs<RuleResult.Ok<PaidAmounts>>(paid(false, 400, null, owedInterest = 0)).value)
        assertEquals(PaidAmounts(400, 0), assertIs<RuleResult.Ok<PaidAmounts>>(paid(false, 400, 0, owedInterest = 0)).value)
        assertEquals("BR-PLN-010" to "this installment has no interest", reason(paid(false, 400, 5, owedInterest = 0)))
    }

    @Test
    fun `BR-ACC-010 BR-ACC-011 credit data - each missing or out of range part`() {
        fun card(limit: Long? = 1_000_00, rate: String? = "26.82", type: RateType? = RateType.EA) =
            Accounts.check(AccountDefinition("Visa", "Card", AccountType.CREDIT_CARD, "#2e7d32", 0, limit, rate?.let(::BigDecimal), type))
        assertEquals("#2E7D32", assertIs<RuleResult.Ok<AccountDefinition>>(card()).value.color)
        assertIs<RuleResult.Ok<*>>(card(limit = 1))
        assertIs<RuleResult.Ok<*>>(card(limit = Money.MAX_AMOUNT_MINOR))
        assertIs<RuleResult.Ok<*>>(card(rate = "0"))
        assertIs<RuleResult.Ok<*>>(card(rate = "100.00"))
        assertEquals("BR-ACC-010" to "credit limit required", reason(card(limit = null)))
        for (limit in listOf(0L, -1L, Money.MAX_AMOUNT_MINOR + 1)) assertEquals("BR-ACC-010", reason(card(limit = limit)).first, "$limit")
        assertEquals("BR-ACC-010" to "interest rate required", reason(card(rate = null)))
        for (rate in listOf("-0.01", "100.01", "1.23456")) assertEquals("BR-ACC-010", reason(card(rate = rate)).first, rate)
        assertEquals("BR-ACC-010" to "rate type required", reason(card(type = null)))

        fun loan(rate: String? = "1", type: RateType? = RateType.MV, term: Int? = 12, account: AccountType = AccountType.LOAN) =
            Accounts.check(AccountDefinition("Car", "Loan", account, "#2E7D32", 0, null, rate?.let(::BigDecimal), type, term))
        assertIs<RuleResult.Ok<*>>(loan(term = 1))
        assertIs<RuleResult.Ok<*>>(loan(term = 480, account = AccountType.MORTGAGE))
        assertEquals("BR-ACC-011" to "interest rate required", reason(loan(rate = null)))
        for (rate in listOf("-1", "100.5", "0.00001")) assertEquals("BR-ACC-011", reason(loan(rate = rate)).first, rate)
        assertEquals("BR-ACC-011" to "rate type required", reason(loan(type = null)))
        assertEquals("BR-ACC-011" to "term required", reason(loan(term = null)))
        for (term in listOf(0, 481)) assertEquals("BR-ACC-011", reason(loan(term = term, account = AccountType.MORTGAGE)).first, "$term")
        // An account without credit keeps none of it.
        val wallet = assertIs<RuleResult.Ok<AccountDefinition>>(Accounts.check(AccountDefinition("Wallet", "Cash", AccountType.CASH, "#2E7D32", 0, 500, BigDecimal.ONE, RateType.EA, 12))).value
        assertEquals(listOf(null, null, null, null), listOf(wallet.creditLimitMinor, wallet.interestRate, wallet.rateType, wallet.termMonths))
        for (color in listOf("2E7D32", "#2E7D3", "#2E7D3G", "#2E7D321", "")) assertEquals("FR-ACC-003", reason(Accounts.checkColor(color)).first, color)
    }

    @Test
    fun `BR-ACC-003 the initial balance of each kind of account, at both ends`() {
        fun initial(type: AccountType, minor: Long, limit: Long? = null) = Accounts.checkInitialBalance(type, minor, limit)
        assertIs<RuleResult.Ok<*>>(initial(AccountType.CASH, 0))
        assertIs<RuleResult.Ok<*>>(initial(AccountType.CASH, Money.MAX_AMOUNT_MINOR))
        assertEquals("BR-ACC-003", reason(initial(AccountType.CASH, -1)).first)
        assertEquals("BR-ACC-003", reason(initial(AccountType.SAVINGS, Money.MAX_AMOUNT_MINOR + 1)).first)
        assertIs<RuleResult.Ok<*>>(initial(AccountType.LOAN, 0))
        assertIs<RuleResult.Ok<*>>(initial(AccountType.LOAN, -Money.MAX_AMOUNT_MINOR))
        assertEquals("BR-ACC-003" to "the initial debt must be between 0 and 999,999,999.99", reason(initial(AccountType.MORTGAGE, 1)))
        assertEquals("BR-ACC-003" to "the initial debt must be between 0 and 999,999,999.99", reason(initial(AccountType.LOAN, -Money.MAX_AMOUNT_MINOR - 1)))
        assertIs<RuleResult.Ok<*>>(initial(AccountType.CREDIT_CARD, -500, 500))
        assertEquals("BR-ACC-003" to "the initial debt cannot exceed the credit limit", reason(initial(AccountType.CREDIT_CARD, -501, 500)))
        // A loan has no limit to exceed, and a card whose limit is not known yet is not judged by it.
        assertIs<RuleResult.Ok<*>>(initial(AccountType.LOAN, -501, 500))
        assertIs<RuleResult.Ok<*>>(initial(AccountType.CREDIT_CARD, -501, null))
    }
}
