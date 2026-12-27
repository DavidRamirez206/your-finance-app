package com.yourfinanceapp.rules.planned

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.recurrence.End
import com.yourfinanceapp.rules.recurrence.Recurrence
import com.yourfinanceapp.rules.recurrence.Recurrences
import com.yourfinanceapp.rules.recurrence.Repeat
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Limits and refusals of recurrences and planned payments, each at its exact edge. */
class PlannedEdgesTest {
    private val today = LocalDate.of(2026, 3, 10) // a Tuesday

    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    private fun check(repeat: Repeat, end: End = End.Never) = Recurrences.check(Recurrence(repeat, end), today)

    @Test
    fun `BR-PLN-004 every is 1 to 99, at both ends and for every kind of repetition`() {
        for (repeat in listOf(Repeat.Daily(1), Repeat.Daily(99), Repeat.Yearly(1), Repeat.Weekly(99, setOf(DayOfWeek.MONDAY)), Repeat.MonthlyByWeekday(1, 1, DayOfWeek.FRIDAY), Repeat.MonthlyByWeekday(1, 4, DayOfWeek.FRIDAY))) {
            assertEquals(false, assertIs<RuleResult.Ok<Boolean>>(check(repeat)).value, repeat.toString())
        }
        for (repeat in listOf(Repeat.Daily(0), Repeat.Daily(100), Repeat.Yearly(-1), Repeat.MonthlyByDay(0, 5))) {
            assertEquals("BR-PLN-004" to "every must be 1–99", reason(check(repeat)), repeat.toString())
        }
        assertEquals("BR-PLN-004" to "choose at least one weekday", reason(check(Repeat.Weekly(1, emptySet()))))
        assertEquals("BR-PLN-004" to "day must be 1–31", reason(check(Repeat.MonthlyByDay(1, 0))))
        assertEquals("BR-PLN-004" to "day must be 1–31", reason(check(Repeat.MonthlyByDay(1, 32))))
        assertEquals("BR-PLN-004" to "first to fourth weekday", reason(check(Repeat.MonthlyByWeekday(1, 0, DayOfWeek.MONDAY))))
        assertEquals("BR-PLN-004" to "first to fourth weekday", reason(check(Repeat.MonthlyByWeekday(1, 5, DayOfWeek.MONDAY))))
        // The warning that some months lack the day starts at 29.
        assertEquals(false, assertIs<RuleResult.Ok<Boolean>>(check(Repeat.MonthlyByDay(1, 28))).value)
        assertEquals(true, assertIs<RuleResult.Ok<Boolean>>(check(Repeat.MonthlyByDay(1, 29))).value)
        assertEquals(true, assertIs<RuleResult.Ok<Boolean>>(check(Repeat.MonthlyByDay(1, 31))).value)
    }

    @Test
    fun `BR-PLN-005 the end is later than today, or 1 to 99 occurrences`() {
        assertEquals("BR-PLN-005" to "end date must be later than today", reason(check(Repeat.Daily(1), End.Until(today))))
        assertEquals("BR-PLN-005" to "end date must be later than today", reason(check(Repeat.Daily(1), End.Until(today.minusDays(1)))))
        assertIs<RuleResult.Ok<*>>(check(Repeat.Daily(1), End.Until(today.plusDays(1))))
        assertEquals("BR-PLN-005" to "count must be 1–99", reason(check(Repeat.Daily(1), End.AfterCount(0))))
        assertEquals("BR-PLN-005" to "count must be 1–99", reason(check(Repeat.Daily(1), End.AfterCount(100))))
        assertIs<RuleResult.Ok<*>>(check(Repeat.Daily(1), End.AfterCount(1)))
        assertIs<RuleResult.Ok<*>>(check(Repeat.Daily(1), End.AfterCount(99)))
    }

    @Test
    fun `BR-PLN-004 dates never fall before the payment date, and months or years without the day use their last day`() {
        // Weekly on Monday and Friday, starting on a Wednesday: the Monday of that week is left out.
        val wednesday = LocalDate.of(2026, 3, 11)
        assertEquals(
            listOf(LocalDate.of(2026, 3, 13), LocalDate.of(2026, 3, 23), LocalDate.of(2026, 3, 27)),
            Recurrences.occurrences(Recurrence(Repeat.Weekly(2, setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY)), End.Never), wednesday, 3),
        )
        // Monthly on day 5, starting on the 10th: this month's 5th already passed.
        assertEquals(listOf(LocalDate.of(2026, 4, 5), LocalDate.of(2026, 5, 5)), Recurrences.occurrences(Recurrence(Repeat.MonthlyByDay(1, 5), End.Never), today, 2))
        // Day 31: the last day of the months without it.
        assertEquals(
            listOf(LocalDate.of(2026, 3, 31), LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 31)),
            Recurrences.occurrences(Recurrence(Repeat.MonthlyByDay(1, 31), End.Never), today, 3),
        )
        // First Monday, starting after this month's first Monday.
        assertEquals(listOf(LocalDate.of(2026, 4, 6), LocalDate.of(2026, 5, 4)), Recurrences.occurrences(Recurrence(Repeat.MonthlyByWeekday(1, 1, DayOfWeek.MONDAY), End.Never), today, 2))
        // Yearly on February 29: the 28th in the other years.
        val leapDay = LocalDate.of(2028, 2, 29)
        assertEquals(listOf(leapDay, LocalDate.of(2029, 2, 28)), Recurrences.occurrences(Recurrence(Repeat.Yearly(1), End.Never), leapDay, 2))
        // The end conditions.
        assertEquals(3, Recurrences.occurrences(Recurrence(Repeat.Daily(1), End.AfterCount(3)), today).size)
        assertEquals(listOf(today, today.plusDays(2)), Recurrences.occurrences(Recurrence(Repeat.Daily(2), End.Until(today.plusDays(3))), today))
        assertEquals(7, Recurrences.daysBetween(today, today.plusWeeks(1)))
        assertEquals(-1, Recurrences.daysBetween(today, today.minusDays(1)))
    }

    @Test
    fun `BR-PLN-004 a stored recurrence - every unit and mode, and each missing or unknown part`() {
        fun built(spec: RecurrenceSpec) = assertIs<RuleResult.Ok<Recurrence>>(PlannedPayments.build(spec)).value
        assertEquals(Recurrence(Repeat.Daily(3), End.Never), built(RecurrenceSpec("day", 3)))
        assertEquals(Recurrence(Repeat.Yearly(2), End.AfterCount(5)), built(RecurrenceSpec("year", 2, end = "after_count", count = 5)))
        assertEquals(Repeat.Weekly(1, emptySet()), built(RecurrenceSpec("week")).repeat)
        assertEquals(Repeat.Weekly(1, setOf(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)), built(RecurrenceSpec("week", weekdays = 0b1000001)).repeat)
        assertEquals(Repeat.MonthlyByDay(1, 15), built(RecurrenceSpec("month", monthlyMode = "by_day", monthDay = 15)).repeat)
        assertEquals(
            Repeat.MonthlyByWeekday(1, 2, DayOfWeek.SUNDAY),
            built(RecurrenceSpec("month", monthlyMode = "by_ordinal_weekday", ordinal = 2, weekday = 0)).repeat,
        )
        assertEquals(DayOfWeek.SATURDAY, (built(RecurrenceSpec("month", monthlyMode = "by_ordinal_weekday", ordinal = 1, weekday = 6)).repeat as Repeat.MonthlyByWeekday).weekday)
        val until = LocalDate.of(2027, 1, 1)
        assertEquals(End.Until(until), built(RecurrenceSpec("day", end = "until_date", untilDate = until)).end)

        assertEquals("BR-PLN-004" to "day, week, month or year", reason(PlannedPayments.build(RecurrenceSpec("fortnight"))))
        assertEquals("BR-PLN-004" to "monthly by day or by weekday", reason(PlannedPayments.build(RecurrenceSpec("month"))))
        assertEquals("BR-PLN-004" to "monthly by day or by weekday", reason(PlannedPayments.build(RecurrenceSpec("month", monthlyMode = "last_day"))))
        assertEquals("BR-PLN-004" to "day D is required", reason(PlannedPayments.build(RecurrenceSpec("month", monthlyMode = "by_day"))))
        assertEquals("BR-PLN-004" to "first to fourth is required", reason(PlannedPayments.build(RecurrenceSpec("month", monthlyMode = "by_ordinal_weekday", weekday = 1))))
        for (weekday in listOf(null, -1, 7)) {
            assertEquals(
                "BR-PLN-004" to "the weekday is required",
                reason(PlannedPayments.build(RecurrenceSpec("month", monthlyMode = "by_ordinal_weekday", ordinal = 1, weekday = weekday))),
            )
        }
        assertEquals("BR-PLN-005" to "the end date is required", reason(PlannedPayments.build(RecurrenceSpec("day", end = "until_date"))))
        assertEquals("BR-PLN-005" to "the number of occurrences is required", reason(PlannedPayments.build(RecurrenceSpec("day", end = "after_count"))))
        assertEquals("BR-PLN-005" to "never, until a date or after a number of occurrences", reason(PlannedPayments.build(RecurrenceSpec("day", end = "someday"))))
    }

    @Test
    fun `BR-PLN-004 defaults come from the payment date only where nothing was chosen`() {
        val tuesday = RecurrenceSpec.mask(listOf(DayOfWeek.TUESDAY))
        assertEquals(tuesday, PlannedPayments.complete(RecurrenceSpec("week"), today).weekdays)
        assertEquals(tuesday, PlannedPayments.complete(RecurrenceSpec("week", weekdays = 0), today).weekdays)
        assertEquals(0b100000, PlannedPayments.complete(RecurrenceSpec("week", weekdays = 0b100000), today).weekdays)
        assertEquals("by_day" to 10, PlannedPayments.complete(RecurrenceSpec("month"), today).let { it.monthlyMode to it.monthDay })
        assertEquals(20, PlannedPayments.complete(RecurrenceSpec("month", monthlyMode = "by_day", monthDay = 20), today).monthDay)
        assertEquals(null, PlannedPayments.complete(RecurrenceSpec("month", monthlyMode = "by_ordinal_weekday", ordinal = 1, weekday = 2), today).monthDay)
        assertEquals(RecurrenceSpec("day"), PlannedPayments.complete(RecurrenceSpec("day"), today))
        assertEquals(RecurrenceSpec("year", 2), PlannedPayments.complete(RecurrenceSpec("year", 2), today))
        // Weekday codes: 0 is Sunday, 6 is Saturday.
        assertEquals(0, RecurrenceSpec.code(DayOfWeek.SUNDAY))
        assertEquals(DayOfWeek.MONDAY, RecurrenceSpec.day(1))
        assertEquals(DayOfWeek.entries.toSet(), RecurrenceSpec.days(0b1111111))
    }

    @Test
    fun `BR-PLN-011 the planned payment of an installment plan - each refusal`() {
        fun edit(name: String = "Visa · TV", description: String? = null, type: TransactionType? = TransactionType.EXPENSE, reminder: String = "none", tags: List<String> = emptyList()) =
            PlannedPayments.checkInstallmentEdit(name, description, type, reminder, tags)
        assertEquals("Visa · TV" to "Twelve of them", assertIs<RuleResult.Ok<Pair<String, String?>>>(edit(description = " Twelve of them ")).value)
        assertEquals("BR-PLN-001" to "required", reason(edit(name = " ")))
        assertEquals("BR-PLN-001" to "at most 500 characters", reason(edit(description = "x".repeat(501))))
        assertEquals("BR-CAT-008" to "an installment is an expense", reason(edit(type = TransactionType.INCOME)))
        assertEquals("BR-CAT-008" to "an installment is an expense", reason(edit(type = null)))
        assertEquals("BR-PLN-006" to "unknown reminder", reason(edit(reminder = "two_days")))
        assertEquals("BR-TRX-006", reason(edit(tags = listOf("a", "b", "c", "d"))).first)
        for (reminder in PlannedPayments.REMINDERS) assertIs<RuleResult.Ok<*>>(edit(reminder = reminder))
    }

    @Test
    fun `ADR-0024 the horizon - one-time, taken dates, past dates and the 99 ahead`() {
        assertEquals(listOf(today), Horizon.dueDates(null, today, today, emptyList()))
        assertEquals(emptyList(), Horizon.dueDates(null, today, today, listOf(today)))
        val daily = Recurrence(Repeat.Daily(1), End.Never)
        // 99 ahead at most, even though twelve months of days are more.
        assertEquals(99, Horizon.dueDates(daily, today, today, emptyList()).size)
        // Dates before today do not count towards the 99.
        val fromLastWeek = Horizon.dueDates(daily, today.minusDays(7), today, emptyList())
        assertEquals(7 + 99, fromLastWeek.size)
        // Completing continues after the last existing date; 98 are already ahead, so one more fits.
        val existing = (0L until 98).map { today.plusDays(it) }
        assertEquals(listOf(today.plusDays(98)), Horizon.dueDates(daily, today, today, existing))
        assertEquals(emptyList(), Horizon.dueDates(daily, today, today, existing + today.plusDays(98)))
        // Regenerating takes every free date from today on, skipping the ones that stayed.
        val kept = listOf(today.plusDays(1))
        val regenerated = Horizon.dueDates(Recurrence(Repeat.Daily(1), End.AfterCount(4)), today.minusDays(1), today, kept, regenerate = true)
        assertEquals(listOf(today, today.plusDays(2)), regenerated)
        // Nothing beyond twelve months.
        val yearly = Horizon.dueDates(Recurrence(Repeat.Yearly(1), End.Never), today, today, emptyList())
        assertEquals(listOf(today, today.plusYears(1)), yearly)
    }

    @Test
    fun `BR-PLN-007 BR-PLN-010 the confirmed amount, in the planned currency and in another`() {
        assertEquals(ConfirmedAmount(5_000, null), assertIs<RuleResult.Ok<ConfirmedAmount>>(PlannedConfirmation.amount(true, 5_000, null)).value)
        assertEquals(ConfirmedAmount(4_000, null), assertIs<RuleResult.Ok<ConfirmedAmount>>(PlannedConfirmation.amount(true, 5_000, 4_000)).value)
        assertIs<RuleResult.Rejected>(PlannedConfirmation.amount(true, 5_000, 0))
        assertEquals("BR-PLN-010" to "the converted amount is required", reason(PlannedConfirmation.amount(false, 5_000, null)))
        assertIs<RuleResult.Rejected>(PlannedConfirmation.amount(false, 5_000, -1))
        assertIs<RuleResult.Rejected>(PlannedConfirmation.amount(false, 0, 5_000))
        val converted = assertIs<RuleResult.Ok<ConfirmedAmount>>(PlannedConfirmation.amount(false, 10_000, 40_000_00)).value
        assertEquals(40_000_00, converted.paidMinor)
        assertEquals(0, converted.effectiveRate!!.compareTo(java.math.BigDecimal("0.0025")))
        assertEquals("Rent", PlannedConfirmation.note("Rent", null))
        assertEquals("Rent", PlannedConfirmation.note("Rent", "  "))
        assertEquals("Rent", PlannedConfirmation.note("Rent", ""))
        assertEquals("March", PlannedConfirmation.note("Rent", "March"))
    }
}
