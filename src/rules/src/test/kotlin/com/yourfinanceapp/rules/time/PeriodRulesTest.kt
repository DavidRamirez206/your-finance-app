package com.yourfinanceapp.rules.time

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class PeriodRulesTest {
    private fun d(text: String) = LocalDate.parse(text)

    @Test
    fun `AC-TRX-018-01 week starts Monday`() {
        assertEquals(Period(d("2026-03-09"), d("2026-03-15")), PeriodCalculator().current(CalendarUnit.WEEK, d("2026-03-11")))
    }

    @Test
    fun `AC-TRX-018-02 month with start day`() {
        assertEquals(Period(d("2026-02-15"), d("2026-03-14")), PeriodCalculator(15).current(CalendarUnit.MONTH, d("2026-03-10")))
    }

    @Test
    fun `AC-TRX-018-03 start day missing in the month`() {
        val calc = PeriodCalculator(31)
        val month = calc.current(CalendarUnit.MONTH, d("2026-02-20"))
        assertEquals(Period(d("2026-01-31"), d("2026-02-27")), month)
        assertEquals(Period(d("2026-02-28"), d("2026-03-30")), calc.next(CalendarUnit.MONTH, month))
    }

    @Test
    fun `AC-TRX-018-04 previous year`() {
        val calc = PeriodCalculator()
        val year = calc.current(CalendarUnit.YEAR, d("2026-03-10"))
        assertEquals(Period(d("2025-01-01"), d("2025-12-31")), calc.previous(CalendarUnit.YEAR, year))
    }

    @Test
    fun `AC-SET-005-01 period boundaries`() {
        assertEquals(Period(d("2026-02-25"), d("2026-03-24")), PeriodCalculator(25).current(CalendarUnit.MONTH, d("2026-03-10")))
    }

    @Test
    fun `AC-SET-005-02 missing day`() {
        assertEquals(Period(d("2026-02-28"), d("2026-03-29")), PeriodCalculator(30).current(CalendarUnit.MONTH, d("2026-02-28")))
    }

    @Test
    fun `BR-HOM-002 rolling periods end today`() {
        val calc = PeriodCalculator()
        assertEquals(Period(d("2026-03-04"), d("2026-03-10")), calc.lastDays(7, d("2026-03-10")))
        assertEquals(Period(d("2025-03-11"), d("2026-03-10")), calc.lastYears(1, d("2026-03-10")))
    }
}
