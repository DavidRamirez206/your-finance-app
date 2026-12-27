package com.yourfinanceapp.rules.planned

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionType
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PlannedPaymentsTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val today = d("2026-03-10")
    private fun rule(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.ruleId
    private fun ok(result: RuleResult<CheckedPlanned>) = assertIs<RuleResult.Ok<CheckedPlanned>>(result, result.toString()).value

    private val insurance = PlannedDraft(
        type = TransactionType.EXPENSE, name = "Insurance", amountMinor = 30_000_000, accountType = AccountType.CHECKING,
        categoryType = TransactionType.EXPENSE, paymentMethod = PaymentMethod.BANK_TRANSFER, paymentDate = d("2026-03-20"),
    )

    private fun dates(spec: RecurrenceSpec, first: String, existing: List<LocalDate> = emptyList(), on: LocalDate = today): List<LocalDate> {
        val checked = ok(PlannedPayments.check(insurance.copy(paymentDate = d(first), recurrence = spec), d(first).coerceAtMost(on)))
        return Horizon.dueDates(checked.recurrence, d(first), on, existing)
    }

    @Test
    fun `AC-PLN-001-01 one-time expense`() {
        val checked = ok(PlannedPayments.check(insurance, today))
        assertEquals(listOf(d("2026-03-20")), Horizon.dueDates(checked.recurrence, d("2026-03-20"), today, emptyList()))
        // Its single occurrence exists once.
        assertEquals(emptyList(), Horizon.dueDates(null, d("2026-03-20"), today, listOf(d("2026-03-20"))))
    }

    @Test
    fun `AC-PLN-001-02 date in the past`() {
        assertEquals("BR-PLN-002", rule(PlannedPayments.check(insurance.copy(paymentDate = d("2026-03-09")), today)))
        ok(PlannedPayments.check(insurance.copy(paymentDate = d("2026-03-10")), today))
        // An edit that keeps an earlier payment date is accepted.
        ok(PlannedPayments.check(insurance.copy(paymentDate = d("2026-01-10")), today, paymentDateChanged = false))
    }

    @Test
    fun `AC-PLN-001-03 account types by type`() {
        val income = insurance.copy(type = TransactionType.INCOME, categoryType = TransactionType.INCOME, accountType = AccountType.CREDIT_CARD)
        assertEquals("BR-TRX-003", rule(PlannedPayments.check(income, today)))
        assertEquals("BR-CAT-008", rule(PlannedPayments.check(insurance.copy(categoryType = TransactionType.INCOME), today)))
        // A planned expense on a credit card is paid by credit card (BR-TRX-026).
        val card = ok(PlannedPayments.check(insurance.copy(accountType = AccountType.CREDIT_CARD, paymentMethod = null), today))
        assertEquals(PaymentMethod.CREDIT_CARD, card.draft.paymentMethod)
    }

    @Test
    fun `AC-PLN-001-04 monthly on day 31 warns`() {
        val checked = ok(PlannedPayments.check(insurance.copy(paymentDate = d("2026-03-31"), recurrence = RecurrenceSpec("month", monthDay = 31)), today))
        assertTrue(checked.warnMissingDays)
        assertEquals(listOf(d("2026-03-31"), d("2026-04-30"), d("2026-05-31")), Horizon.dueDates(checked.recurrence, d("2026-03-31"), today, emptyList()).take(3))
    }

    @Test
    fun `AC-PLN-001-05 ends after a count`() {
        val weekly = RecurrenceSpec("week", every = 2, weekdays = RecurrenceSpec.mask(listOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)), end = "after_count", count = 3)
        assertEquals(listOf(d("2026-03-09"), d("2026-03-12"), d("2026-03-23")), dates(weekly, "2026-03-09", on = d("2026-03-09")))
    }

    @Test
    fun `AC-PLN-001-06 reminder options`() {
        assertEquals(listOf("none", "same_day", "one_day", "three_days", "one_week"), PlannedPayments.REMINDERS)
        assertEquals("BR-PLN-006", rule(PlannedPayments.check(insurance.copy(reminder = "two_weeks"), today)))
    }

    @Test
    fun `AC-PLN-001-07 name length`() {
        assertEquals("BR-PLN-001", rule(PlannedPayments.check(insurance.copy(name = "A".repeat(31)), today)))
        assertEquals("BR-PLN-001", rule(PlannedPayments.check(insurance.copy(name = "  "), today)))
        assertEquals("BR-PLN-001", rule(PlannedPayments.check(insurance.copy(description = "A".repeat(501)), today)))
        assertEquals("BR-TRX-001", rule(PlannedPayments.check(insurance.copy(amountMinor = 0), today)))
        assertEquals("BR-TRX-006", rule(PlannedPayments.check(insurance.copy(tagIds = listOf("a", "b", "c", "d")), today)))
    }

    @Test
    fun `AC-PLN-007-03 N bounds and weekly defaults`() {
        assertEquals("BR-PLN-004", rule(PlannedPayments.check(insurance.copy(recurrence = RecurrenceSpec("day", every = 100)), today)))
        ok(PlannedPayments.check(insurance.copy(recurrence = RecurrenceSpec("day", every = 99)), today))
        // Weekly without weekdays takes the payment date's weekday (Friday 2026-03-20).
        val weekly = ok(PlannedPayments.check(insurance.copy(recurrence = RecurrenceSpec("week")), today))
        assertEquals(setOf(DayOfWeek.FRIDAY), RecurrenceSpec.days(weekly.draft.recurrence!!.weekdays!!))
        assertEquals("BR-PLN-005", rule(PlannedPayments.check(insurance.copy(recurrence = RecurrenceSpec("day", end = "until_date", untilDate = today)), today)))
        assertEquals("BR-PLN-005", rule(PlannedPayments.check(insurance.copy(recurrence = RecurrenceSpec("day", end = "after_count")), today)))
    }

    @Test
    fun `ADR-0024 endless recurrences reach 12 months and at most 99 occurrences`() {
        val monthly = dates(RecurrenceSpec("month"), "2026-03-10")
        assertEquals(13, monthly.size)
        assertEquals(d("2027-03-10"), monthly.last())
        val daily = dates(RecurrenceSpec("day"), "2026-03-10")
        assertEquals(99, daily.size)
        // A count or an end date stops earlier; the horizon caps them too.
        assertEquals(5, dates(RecurrenceSpec("month", end = "after_count", count = 5), "2026-03-10").size)
        assertEquals(13, dates(RecurrenceSpec("month", end = "after_count", count = 40), "2026-03-10").size)
    }

    @Test
    fun `ADR-0024 completing the horizon twice adds nothing twice`() {
        val spec = RecurrenceSpec("week")
        val first = dates(spec, "2026-03-10")
        // A month later the horizon moves: only the new weeks are added, then nothing.
        val later = d("2026-04-10")
        val added = dates(spec, "2026-03-10", first, later)
        assertTrue(added.isNotEmpty() && added.all { it.isAfter(first.last()) })
        assertEquals(emptyList(), dates(spec, "2026-03-10", first + added, later))
    }

    @Test
    fun `AC-PLN-001-10 a payment saved before gets the months it lacked, from today on and never beyond its count`() {
        val monthly = RecurrenceSpec("month", monthlyMode = "by_day", monthDay = 31)
        val rule = ok(PlannedPayments.check(insurance.copy(paymentDate = d("2026-03-31"), recurrence = monthly), today)).recurrence
        val saved = listOf(d("2026-03-31"), d("2026-05-31"), d("2026-07-31"))
        assertEquals(listOf(d("2026-06-30"), d("2026-08-31")), Horizon.dueDates(rule, d("2026-03-31"), d("2026-06-10"), saved).take(2))
        val three = ok(PlannedPayments.check(insurance.copy(paymentDate = d("2026-03-31"), recurrence = monthly.copy(end = "after_count", count = 3)), today)).recurrence
        assertEquals(emptyList(), Horizon.dueDates(three, d("2026-03-31"), d("2026-04-10"), saved))
    }

    @Test
    fun `ADR-0024 regenerating takes the future dates of the new rule`() {
        val old = dates(RecurrenceSpec("month", monthDay = 10), "2026-01-10", on = d("2026-01-10"))
        // On 2026-03-12 the user moves it to day 15; January to March are kept.
        val kept = old.filter { it.isBefore(d("2026-03-12")) }
        val checked = ok(PlannedPayments.check(insurance.copy(paymentDate = d("2026-01-10"), recurrence = RecurrenceSpec("month", monthDay = 15)), d("2026-03-12"), paymentDateChanged = false))
        val regenerated = Horizon.dueDates(checked.recurrence, d("2026-01-10"), d("2026-03-12"), kept, regenerate = true)
        assertEquals(d("2026-03-15"), regenerated.first())
        assertTrue(regenerated.all { it.dayOfMonth == 15 })
    }

    @Test
    fun `ADR-0024 occurrence ids depend only on the planned payment and the date`() {
        val id = "7f5d1c9e-2c4b-4c1e-9d2a-3b6f0a8e1d42"
        // The same values are expected by the server and device tests.
        assertEquals("e52296e8-42a7-3dae-8570-6002f9bf15ad", OccurrenceIds.of(id, d("2026-03-20")))
        assertEquals("bb8ac384-8746-30ac-b310-545101aff586", OccurrenceIds.of(id, d("2026-04-20")))
        assertTrue(OccurrenceIds.of(id, d("2026-03-20")) != OccurrenceIds.of(id, d("2026-03-21")))
    }

    private val saving = insurance.copy(type = TransactionType.TRANSFER, name = "Savings", categoryType = null, paymentMethod = null, destinationType = AccountType.SAVINGS)

    @Test
    fun `AC-PLN-013-01 AC-PLN-013-02 a planned transfer goes from an account with own money to another one, without category`() {
        assertEquals(PaymentMethod.BANK_TRANSFER, ok(PlannedPayments.check(saving, today)).draft.paymentMethod)
        // From a wallet it moves cash; to a wallet it is a withdrawal.
        assertEquals(PaymentMethod.CASH, ok(PlannedPayments.check(saving.copy(accountType = AccountType.CASH), today)).draft.paymentMethod)
        assertEquals(PaymentMethod.CASH, ok(PlannedPayments.check(saving.copy(accountType = AccountType.SAVINGS, destinationType = AccountType.CASH), today)).draft.paymentMethod)
        // It can pay a credit card, never spend one.
        ok(PlannedPayments.check(saving.copy(destinationType = AccountType.CREDIT_CARD), today))
        assertEquals("BR-PLN-019", rule(PlannedPayments.check(saving.copy(accountType = AccountType.CREDIT_CARD), today)))
        assertEquals("BR-PLN-019", rule(PlannedPayments.check(saving.copy(inAccountCurrency = false), today)))
        assertEquals("BR-TRX-002", rule(PlannedPayments.check(saving.copy(destinationType = null), today)))
        assertEquals("BR-TRX-004", rule(PlannedPayments.check(saving.copy(sameAccount = true), today)))
        assertEquals("BR-TRX-024", rule(PlannedPayments.check(saving.copy(categoryType = TransactionType.EXPENSE), today)))
        assertEquals("FR-TRX-007", rule(PlannedPayments.check(saving.copy(hasCounterparty = true), today)))
    }

    @Test
    fun `BR-PLN-018 the chosen account pays as planned if it can, or else with its debit card or by bank transfer`() {
        fun method(type: AccountType, card: Boolean, planned: PaymentMethod?) = PlannedConfirmation.method(TransactionType.EXPENSE, type, card, planned)
        assertEquals(PaymentMethod.CASH, method(AccountType.SAVINGS, true, PaymentMethod.CASH))
        assertEquals(PaymentMethod.DEBIT_CARD, method(AccountType.SAVINGS, true, PaymentMethod.CREDIT_CARD))
        assertEquals(PaymentMethod.BANK_TRANSFER, method(AccountType.SAVINGS, false, PaymentMethod.DEBIT_CARD))
        assertEquals(PaymentMethod.CASH, method(AccountType.CASH, false, PaymentMethod.BANK_TRANSFER))
        assertEquals(PaymentMethod.CREDIT_CARD, method(AccountType.CREDIT_CARD, false, null))
        assertEquals("BR-PLN-018", rule(PlannedConfirmation.checkAccount(cardFee = true, transfer = false, AccountType.SAVINGS)))
        assertEquals("BR-PLN-019", rule(PlannedConfirmation.checkAccount(cardFee = false, transfer = true, AccountType.CREDIT_CARD)))
        assertTrue(PlannedConfirmation.checkAccount(cardFee = false, transfer = false, AccountType.CREDIT_CARD) is RuleResult.Ok)
    }
}
