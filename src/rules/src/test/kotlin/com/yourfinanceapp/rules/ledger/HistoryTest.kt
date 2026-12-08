package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.time.CalendarUnit
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class HistoryTest {
    private fun d(text: String) = LocalDate.parse(text)

    @Test
    fun `AC-TRX-017-01 last 7 days`() {
        val period = History.period(HistoryPeriod.Rolling(RollingPreset.DAYS_7), d("2026-03-10"), PeriodCalculator())!!
        assertEquals(true, d("2026-03-04") in period)
        assertEquals(false, d("2026-03-03") in period)
    }

    @Test
    fun `AC-TRX-017-02 not affected by the month start day`() {
        val period = History.period(HistoryPeriod.Rolling(RollingPreset.DAYS_30), d("2026-03-10"), PeriodCalculator(monthStartDay = 15))!!
        assertEquals(Period(d("2026-02-09"), d("2026-03-10")), period)
    }

    @Test
    fun `AC-TRX-019-01 both dates included`() {
        val period = assertIs<RuleResult.Ok<Period>>(History.checkRange(d("2026-03-01"), d("2026-03-05"))).value
        assertEquals(true, d("2026-03-01") in period && d("2026-03-05") in period)
    }

    @Test
    fun `AC-TRX-019-02 invalid range`() {
        assertEquals("BR-TRX-019", assertIs<RuleResult.Rejected>(History.checkRange(d("2026-03-06"), d("2026-03-05"))).violation.ruleId)
        assertNull(History.period(HistoryPeriod.Custom(d("2026-03-06"), d("2026-03-05")), d("2026-03-10"), PeriodCalculator()))
    }

    @Test
    fun `AC-TRX-019-03 single day`() {
        assertEquals(Period(d("2026-03-05"), d("2026-03-05")), History.period(HistoryPeriod.Custom(d("2026-03-05"), d("2026-03-05")), d("2026-03-10"), PeriodCalculator()))
    }

    @Test
    fun `BR-TRX-020 calendar periods move by their unit`() {
        val calculator = PeriodCalculator()
        assertEquals(Period(d("2026-02-01"), d("2026-02-28")), History.period(HistoryPeriod.Calendar(CalendarUnit.MONTH, -1), d("2026-03-10"), calculator))
        assertEquals(Period(d("2026-04-01"), d("2026-04-30")), History.period(HistoryPeriod.Calendar(CalendarUnit.MONTH, 1), d("2026-03-10"), calculator))
        assertNull(History.period(HistoryPeriod.All, d("2026-03-10"), calculator))
    }

    @Test
    fun `AC-TRX-021-01 no transfers`() {
        assertEquals(
            listOf(true, true, false),
            listOf(TransactionType.INCOME, TransactionType.EXPENSE, TransactionType.TRANSFER).map { History.kindMatches(KindFilter.NO_TRANSFERS, it, TransactionOrigin.MANUAL) },
        )
    }

    @Test
    fun `AC-TRX-021-02 from planned payments`() {
        assertEquals(false, History.kindMatches(KindFilter.FROM_PLANNED_PAYMENTS, TransactionType.EXPENSE, TransactionOrigin.MANUAL))
        assertEquals(true, History.kindMatches(KindFilter.FROM_PLANNED_PAYMENTS, TransactionType.EXPENSE, TransactionOrigin.PLANNED_PAYMENT))
    }

    @Test
    fun `AC-TRX-021-03 unknown does not exist`() {
        assertEquals(listOf(KindFilter.NONE, KindFilter.NO_TRANSFERS, KindFilter.FROM_PLANNED_PAYMENTS), KindFilter.entries)
    }

    @Test
    fun `AC-TRX-015-02 transfer without account filter`() {
        assertEquals("checking", History.balanceAccount(null, "checking", "savings", emptySet()))
    }

    @Test
    fun `AC-TRX-015-03 transfer filtered by destination`() {
        assertEquals("savings", History.balanceAccount(null, "checking", "savings", setOf("savings")))
        assertEquals("wallet", History.balanceAccount("wallet", null, null, setOf("savings")))
    }

    @Test
    fun `AC-TRX-024-01 latest transaction offers everything`() {
        assertEquals(TransactionActions(fullEdit = true, reclassify = true, delete = true), History.actions(latest = true, deleted = false))
    }

    @Test
    fun `AC-TRX-024-02 older transaction limited`() {
        assertEquals(TransactionActions(fullEdit = false, reclassify = true, delete = false), History.actions(latest = false, deleted = false))
    }
}
