package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.time.Period
import com.yourfinanceapp.rules.time.PeriodCalculator
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DebtToIncomeTest {
    private fun d(text: String) = LocalDate.parse(text)

    private fun income(date: String, amount: Long, gross: Long? = null) =
        StatTransaction("i-$date", TransactionType.INCOME, TransactionOrigin.MANUAL, deleted = false, accountExcluded = false, date = d(date), amountMinor = amount, grossAmountMinor = gross)

    private val payments = listOf(
        DebtPayment("loan", d("2026-02-05"), 1_000_000, recurring = true),
        DebtPayment("card", d("2026-03-05"), 2_000_000, recurring = true),
    )

    @Test
    fun `AC-STA-022-07 the last complete month by the month start day`() {
        val ratio = DebtToIncome.of(payments, listOf(income("2026-02-10", 4_000_000, gross = 5_000_000), income("2026-03-02", 9_000_000)), d("2026-03-10"), PeriodCalculator(), d("2026-01-01"))
        assertEquals(Period(d("2026-02-01"), d("2026-02-28")), ratio.period)
        assertEquals(1_000_000, ratio.paymentsMinor)
        // Gross where recorded (BR-STA-006): 1,000,000 of 5,000,000 is 20 %.
        assertEquals(0, BigDecimal(20).compareTo(ratio.percent))
        assertTrue(ratio.income.usedGross)
        // With the month starting on the 15th the last complete month is 15 January to 14 February.
        assertEquals(Period(d("2026-01-15"), d("2026-02-14")), DebtToIncome.period(d("2026-03-10"), PeriodCalculator(15), d("2026-01-01")))
    }

    @Test
    fun `AC-STA-022-08 without a complete month the current one`() {
        val ratio = DebtToIncome.of(payments, listOf(income("2026-03-02", 10_000_000)), d("2026-03-10"), PeriodCalculator(), d("2026-03-01"))
        assertEquals(Period(d("2026-03-01"), d("2026-03-31")), ratio.period)
        assertEquals(0, BigDecimal(20).compareTo(ratio.percent))
    }

    @Test
    fun `AC-STA-022-09 a month without income has no percentage`() {
        val ratio = DebtToIncome.of(payments, emptyList(), d("2026-03-10"), PeriodCalculator(), d("2026-01-01"))
        assertTrue(ratio.noIncome)
        assertNull(ratio.percent)
        assertEquals(false, Gauges.payables(ratio.percent).available)
    }
}
