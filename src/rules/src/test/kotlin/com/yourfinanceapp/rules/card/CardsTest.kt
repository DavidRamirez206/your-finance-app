package com.yourfinanceapp.rules.card

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.planned.RecurrenceSpec
import com.yourfinanceapp.rules.text.SafeText
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** Cards and their handling fee (BR-ACC-027, BR-ACC-030, BR-ACC-031). */
class CardsTest {
    private fun day(text: String) = LocalDate.parse(text)
    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-ACC-022-03 BR-ACC-027 a card has a name of 1 to 30 characters`() {
        assertEquals("Visa debit", assertIs<RuleResult.Ok<String>>(Cards.checkName("  Visa debit ")).value)
        assertEquals("BR-ACC-027" to "required", reason(Cards.checkName("   ")))
        assertIs<RuleResult.Ok<String>>(Cards.checkName("x".repeat(30)))
        assertEquals("BR-ACC-027" to "at most 30 characters", reason(Cards.checkName("x".repeat(31))))
        assertEquals(SafeText.RULE, reason(Cards.checkName("<b>Visa</b>")).first)
    }

    @Test
    fun `BR-ACC-027 a debit card needs a savings, checking or general account, and a credit card may have one`() {
        assertEquals("BR-ACC-027" to "account_required", reason(Cards.checkAccount(CardKind.DEBIT, null)))
        assertIs<RuleResult.Ok<Unit>>(Cards.checkAccount(CardKind.CREDIT, null))
        for (kind in CardKind.entries) for (type in AccountType.entries) {
            val checked = Cards.checkAccount(kind, type)
            if (type in setOf(AccountType.SAVINGS, AccountType.CHECKING, AccountType.GENERAL)) assertIs<RuleResult.Ok<Unit>>(checked) else assertEquals("BR-ACC-027" to "not_offered", reason(checked))
        }
        assertEquals(CardKind.CREDIT, CardKind.fromCode("credit"))
    }

    @Test
    fun `BR-ACC-030 a fee is an expense that repeats, on a day every month has, in the currency of its account`() {
        val first = day("2026-01-28")
        val monthly = FeeFrequency.MONTHLY.recurrence(first)
        fun check(type: TransactionType = TransactionType.EXPENSE, on: LocalDate = first, spec: RecurrenceSpec? = monthly, currency: String = "COP") = Cards.checkFee(type, on, spec, currency, "COP")
        assertIs<RuleResult.Ok<Unit>>(check())
        assertEquals("BR-ACC-030" to "schedule", reason(check(type = TransactionType.INCOME)))
        assertEquals("schedule", reason(check(spec = null)).second)
        assertEquals("schedule", reason(check(spec = RecurrenceSpec("week", 1))).second)
        assertEquals("schedule", reason(check(spec = monthly.copy(end = "count", count = 3))).second)
        assertEquals("day", reason(check(on = day("2026-01-29"))).second)
        assertEquals("currency", reason(check(currency = "USD")).second)
    }

    @Test
    fun `BR-ACC-030 it is charged every month, every three months or every year`() {
        val first = day("2026-01-15")
        for (frequency in FeeFrequency.entries) assertEquals(frequency, FeeFrequency.of(frequency.recurrence(first)))
        assertEquals(15, FeeFrequency.QUARTERLY.recurrence(first).monthDay)
        assertNull(FeeFrequency.of(RecurrenceSpec("month", 2)))
        assertNull(FeeFrequency.of(null))
    }

    private val charges = listOf(FeeCharge("c", day("2026-03-05"), 15_000_00), FeeCharge("a", day("2026-01-05"), 15_000_00), FeeCharge("b", day("2026-02-05"), 15_000_00), FeeCharge("d", day("2026-04-05"), 15_000_00))

    @Test
    fun `AC-ACC-026-01 what could not be charged adds up month after month`() {
        val owed = Cards.owed(charges, day("2026-03-05"), 0)
        assertEquals(listOf("a", "b", "c"), owed.charges.map { it.id })
        assertEquals(45_000_00L, owed.totalMinor)
        assertEquals(0L, owed.coveredMinor)
    }

    @Test
    fun `AC-ACC-026-02 the money covers whole charges, the oldest first`() {
        val owed = Cards.owed(charges, day("2026-03-20"), 32_000_00)
        assertEquals(listOf("a", "b"), owed.covered.map { it.id })
        assertEquals(30_000_00L, owed.coveredMinor)
        assertEquals(listOf("a", "b", "c"), Cards.owed(charges, day("2026-03-20"), 45_000_00).covered.map { it.id })
        // The oldest does not fit: the ones after it wait, even a smaller one.
        val raised = listOf(FeeCharge("old", day("2026-01-05"), 20_000_00), FeeCharge("new", day("2026-02-05"), 10_000_00))
        assertEquals(emptyList(), Cards.owed(raised, day("2026-02-05"), 15_000_00).covered)
        assertEquals(0L, Cards.owed(emptyList(), day("2026-02-05"), 15_000_00).totalMinor)
    }
}
