package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanTerms
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** The cut-off and payment days of a credit card (BR-ACC-034). */
class CardCycleTest {
    private fun day(text: String) = LocalDate.parse(text)
    private fun rule(result: RuleResult<*>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }
    private val card = CardCycle(15, 5)

    @Test
    fun `AC-ACC-030-01 what is bought until the cut is paid in its statement, and the next day in the next one`() {
        assertEquals(listOf("2026-02-05", "2026-03-05"), listOf("2026-01-15", "2026-01-16").map { "${card.dueDate(day(it), 1)}" })
        assertEquals(listOf("2026-02-05", "2026-03-05", "2026-04-05"), Amortization.card(120_000_000, 3, PlanTerms(BigDecimal("0.02")), day("2026-01-10"), card).map { "${it.dueDate}" })
        // Without the days, one month after the purchase, as before.
        assertEquals("2026-02-10", "${Amortization.card(120_000_000, 3, PlanTerms(BigDecimal("0.02")), day("2026-01-10")).first().dueDate}")
        // The payment can be in the same month as the cut.
        assertEquals("2026-01-25", "${CardCycle(5, 25).dueDate(day("2026-01-03"), 1)}")
    }

    @Test
    fun `AC-ACC-030-02 a month without the day uses its last one, and the others keep the day`() {
        val late = CardCycle(31, 30)
        assertEquals(listOf("2026-02-28", "2026-03-30", "2026-04-30"), (1..3).map { "${CardCycle(10, 30).dueDate(day("2026-02-01"), it)}" })
        assertEquals("2026-02-28", "${late.cutOf(day("2026-02-20"))}")
        assertEquals("2026-03-30", "${late.paymentOf(day("2026-02-28"))}")
        assertEquals("2028-02-29", "${late.cutOf(day("2028-02-20"))}")
    }

    @Test
    fun `AC-ACC-030-03 the last statement keeps what was not spent after its cut, and a payment covers it first`() {
        fun asked(owed: Long, afterCut: Long) = CardBook(-owed, afterCut = CardPeriod(afterCut), cycle = card, today = day("2026-01-20")).payments.map { "${it.date}" to it.amountMinor }
        assertEquals(listOf("2026-02-05" to 60_000_000L, "2026-03-05" to 40_000_000L), asked(100_000_000, 40_000_000))
        assertEquals("2026-02-15", "${card.cutOf(day("2026-01-20"))}")
        assertEquals(listOf("2026-03-05" to 30_000_000L), asked(30_000_000, 40_000_000))
        assertEquals(listOf("2026-02-05" to 30_000_000L), asked(30_000_000, -5))
        // On the day of the cut its statement is still open.
        assertEquals(listOf("2025-12-15", "2026-01-15"), listOf("2026-01-15", "2026-01-16").map { "${card.lastCut(day(it))}" })
        assertEquals("2026-01-15", "${card.cutOf(day("2026-01-15"))}")
    }

    @Test
    fun `AC-ACC-030-04 both days or none, from 1 to 31`() {
        assertEquals(RuleResult.ok(null), CardCycle.check(null, null))
        assertEquals(RuleResult.ok(CardCycle(1, 31)), CardCycle.check(1, 31))
        assertEquals("BR-ACC-034" to "both", rule(CardCycle.check(15, null)))
        assertEquals("BR-ACC-034" to "both", rule(CardCycle.check(null, 15)))
        assertEquals("BR-ACC-034" to "day", rule(CardCycle.check(0, 15)))
        assertEquals("BR-ACC-034" to "day", rule(CardCycle.check(15, 32)))
    }

    @Test
    fun `AC-ACC-035-15 AC-ACC-041-14 since when a card has its days`() {
        val (before, now) = CardCycle(15, 5) to CardCycle(25, 10)
        val (created, today) = day("2026-10-01") to day("2026-12-20")
        assertEquals(today, CardCycle.since(null, now, null, sameDebt = true, today))
        assertEquals(today, CardCycle.since(before, now, created, sameDebt = true, today))
        assertEquals(created, CardCycle.since(now, now, created, sameDebt = true, today))
        // What it owed at first is what it owes today when it is said again.
        assertEquals(today, CardCycle.since(now, now, created, sameDebt = false, today))
        assertNull(CardCycle.since(before, null, created, sameDebt = true, today))
    }
}
