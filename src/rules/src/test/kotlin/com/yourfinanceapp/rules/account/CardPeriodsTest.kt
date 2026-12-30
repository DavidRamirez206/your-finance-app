package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PrepaidPlan
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** What happened around the last cut of a card (BR-ACC-038). On 2026-12-20 its last closed statement has from 2026-11-16 to 2026-12-15. */
class CardPeriodsTest {
    private val cycle = CardCycle(cutoffDay = 15, paymentDay = 5)
    private val today = LocalDate.of(2026, 12, 20)
    private fun day(text: String) = LocalDate.parse(text)

    private fun bought(id: String, on: String, amount: Long) = CardMovement(id, day(on), amount, entered = false)
    private fun entered(on: String, amount: Long, of: String? = null, kept: String? = null) = CardMovement("$on-$amount", day(on), amount, entered = true, of, kept)
    private fun periods(vararg movements: CardMovement, plans: List<PlanStart> = emptyList(), payments: List<Pair<LocalDate, String>> = emptyList()) =
        CardPeriods.of("card", cycle, today, movements.toList(), payments, plans)

    @Test
    fun `BR-ACC-034 each thing is in the statement of its day`() {
        assertEquals(day("2026-11-16"), CardPeriods.since(cycle, today))
        val days = listOf("2026-11-15", "2026-11-16", "2026-12-15", "2026-12-16", "2026-12-20").mapIndexed { i, on -> bought("$i", on, 1L shl i) }.toTypedArray()
        assertEquals(CardPeriod(0b00110) to CardPeriod(0b11000), periods(*days))
        assertEquals(CardPeriod(enteredMinor = 7) to CardPeriod(enteredMinor = 5), periods(entered("2026-12-15", 7), entered("2026-12-16", 5)))
        // Without its days there is nothing to tell apart.
        assertNull(CardPeriods.since(null, today))
        assertEquals(CardPeriod() to CardPeriod(), CardPeriods.of("card", null, today, days.toList(), emptyList(), emptyList()))
    }

    @Test
    fun `AC-ACC-035-16 what came back`() {
        val (table, chair) = bought("table", "2026-12-14", 100_000_00) to bought("chair", "2026-12-18", 60_000_00)
        assertEquals(
            CardPeriod(chargedMinor = 100_000_00) to CardPeriod(chargedMinor = 50_000_00, enteredMinor = 40_000_00),
            periods(table, chair, entered("2026-12-17", 40_000_00, of = "table"), entered("2026-12-19", 10_000_00, of = "chair")),
        )
        // Before its statement closes it lowers the purchase, all of it if need be; what it is of may also be older than all this.
        assertEquals(CardPeriod(chargedMinor = 60_000_00) to CardPeriod(), periods(table, entered("2026-12-15", 40_000_00, of = "table")))
        assertEquals(CardPeriod() to CardPeriod(), periods(chair, entered("2026-12-18", 40_000_00, of = "chair"), entered("2026-12-20", 20_000_00, of = "chair")))
        assertEquals(CardPeriod(enteredMinor = 5) to CardPeriod(), periods(entered("2026-12-01", 5, of = "older")))
    }

    @Test
    fun `BR-ACC-038 what is in installments is not in what was charged without them`() {
        val table = bought("table", "2026-12-14", 100_000_00)
        val whole = PlanStart(day("2026-12-14"), 100_000_00, of = "table")
        assertEquals(CardPeriod() to CardPeriod(), periods(table, plans = listOf(whole)))
        // What came back of it lowered its installments, all of it or as far as there were any.
        fun lowered(principal: Long) = PrepaidPlan("plan", 1, listOf(Installment(1, day("2027-01-05"), principal, 0))).encode()
        assertEquals(CardPeriod() to CardPeriod(), periods(table, entered("2026-12-15", 30_000_00, "table", lowered(30_000_00)), entered("2026-12-18", 20_000_00, "table", lowered(20_000_00)), plans = listOf(whole)))
        assertEquals(CardPeriod() to CardPeriod(enteredMinor = 5_000_00), periods(table, entered("2026-12-18", 20_000_00, "table", lowered(15_000_00)), plans = listOf(whole)))
        // Only a part of it was put in them, or what was left after some of it came back.
        val part = PlanStart(day("2026-12-18"), 60_000_00, of = "table")
        assertEquals(CardPeriod(chargedMinor = 40_000_00) to CardPeriod(), periods(table, plans = listOf(part)))
        assertEquals(CardPeriod() to CardPeriod(), periods(table, entered("2026-12-15", 40_000_00, of = "table"), plans = listOf(part)))
    }

    @Test
    fun `BR-ACC-041 what was put in installments without being one purchase`() {
        val plans = listOf(PlanStart(day("2026-11-10"), 1), PlanStart(day("2026-12-01"), 2), PlanStart(day("2026-12-18"), 4), PlanStart(day("2026-12-20"), 8), PlanStart(day("2026-12-20"), 16, of = "older"))
        assertEquals(CardPeriod(deferredMinor = 2) to CardPeriod(deferredMinor = 12), periods(plans = plans))
    }

    @Test
    fun `BR-ACC-044 what the payments of the whole card put in it and left missing`() {
        fun kept(aside: Long, missing: Long = 0, card: String = "card") =
            PrepaidPlan.encode(listOfNotNull(PrepaidPlan.aside(card, aside), missing.takeIf { it > 0 }?.let { PrepaidPlan.unpaid(card, day("2027-01-05"), it) }))!!
        assertEquals(
            CardPeriod(enteredMinor = 1_000_00) to CardPeriod(enteredMinor = -500_00, unpaid = listOf(Unpaid(day("2027-01-05"), 300_00), Unpaid(day("2027-01-05"), 40_00))),
            periods(payments = listOf(day("2026-12-05") to kept(1_000_00), day("2026-12-18") to kept(-700_00, 300_00), day("2026-12-19") to kept(200_00, 40_00), day("2026-12-19") to kept(9, 9, card = "other"))),
        )
    }
}
