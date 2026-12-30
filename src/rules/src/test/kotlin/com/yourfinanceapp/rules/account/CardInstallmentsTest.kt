package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a credit card owes without installments, put in installments (FR-ACC-038, BR-ACC-040, BR-ACC-041). */
class CardInstallmentsTest {
    private val today = LocalDate.of(2026, 12, 20)
    private val visa = CardTerms(CardCharging(), purchases = BigDecimal("0.020000000000"), advances = BigDecimal("0.025000000000"), cycle = CardCycle(cutoffDay = 15, paymentDay = 5))
    private val goingDown = visa.copy(charging = CardCharging(PlanMethod.CONSTANT_PRINCIPAL))
    private val free = visa.copy(purchases = BigDecimal.ZERO)
    private fun day(text: String) = LocalDate.parse(text)

    private fun CardTerms.put(part: CardPart, owedMinor: Long = part.amountMinor, on: LocalDate = today) = CardInstallments.put(part, owedMinor, this, on)
    private fun RuleResult<ChargedPlan>.plan() = (this as RuleResult.Ok).value.installments
    private fun refusal(result: RuleResult<*>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }
    private fun List<Installment>.amounts() = map { it.amountMinor }
    private fun List<Installment>.interest() = sumOf { it.interestMinor }

    @Test
    fun `AC-ACC-038-01 from the last payment`() {
        val left = visa.put(CardPart(449_129_25, paidMinor = 50_000_00)).plan()
        assertEquals(List(10) { 50_000_00L }, left.amounts())
        assertEquals((0L..9L).map { day("2027-01-05").plusMonths(it) }, left.map { it.dueDate })
        assertEquals((1..10).toList(), left.map { it.number })
        assertEquals(50_870_75, left.interest())
        assertEquals(449_129_25, left.sumOf { it.principalMinor })
    }

    @Test
    fun `AC-ACC-038-02 said another day it has the same installments`() {
        val first = visa.put(CardPart(449_129_25, paidMinor = 50_000_00)).plan()
        assertEquals(first, visa.put(CardPart(449_129_25, paidMinor = 50_000_00), on = day("2026-12-31")).plan())
        // The day of the payment still counts, and so does that of the cut, whose statement is open.
        assertEquals(first, visa.put(CardPart(449_129_25, paidMinor = 50_000_00), on = day("2027-01-05")).plan())
        assertEquals(day("2027-02-05"), visa.put(CardPart(449_129_25, paidMinor = 50_000_00), on = day("2027-01-06")).plan().first().dueDate)
        assertEquals(day("2027-02-05"), visa.put(CardPart(449_129_25, paidMinor = 50_000_00), on = day("2027-01-15")).plan().first().dueDate)
    }

    @Test
    fun `AC-ACC-038-03 the last one takes what is left`() {
        val left = visa.put(CardPart(549_129_25, paidMinor = 54_245_16)).plan()
        assertEquals(List(11) { 54_245_16L } + 23_132_88, left.amounts())
        assertEquals(70_700_39, left.interest())
    }

    @Test
    fun `AC-ACC-038-04 less than a tenth of an installment goes with the last one`() {
        assertEquals(List(9) { 49_800_00L } + 51_989_95, visa.put(CardPart(449_129_25, paidMinor = 49_800_00)).plan().amounts())
        // With more than a tenth left there is one more.
        assertEquals(List(10) { 49_000_00L } + 11_168_71, visa.put(CardPart(449_129_25, paidMinor = 49_000_00)).plan().amounts())
    }

    @Test
    fun `AC-ACC-038-05 this month was already paid`() {
        val left = visa.put(CardPart(449_129_25, paidMinor = 50_000_00, monthPaid = true)).plan()
        assertEquals((0L..9L).map { day("2027-02-05").plusMonths(it) }, left.map { it.dueDate })
        // Without the days of the card nothing is asked about this month.
        val noDays = visa.copy(cycle = null).put(CardPart(449_129_25, installments = 3, monthPaid = true)).plan()
        assertEquals(listOf("2027-01-20", "2027-02-20", "2027-03-20").map(::day), noDays.map { it.dueDate })
    }

    @Test
    fun `AC-ACC-038-06 a payment that is not enough`() {
        assertEquals("BR-ACC-040" to "only_interest", refusal(visa.put(CardPart(1_000_000_00, paidMinor = 20_000_00))))
        assertEquals("BR-ACC-040" to "too_many", refusal(visa.put(CardPart(1_000_000_00, paidMinor = 24_000_00))))
        assertEquals(60, visa.put(CardPart(1_000_000_00, paidMinor = 28_800_00)).plan().size)
        assertEquals("BR-ACC-040" to "only_interest", refusal(goingDown.put(CardPart(1_000_000_00, paidMinor = 20_000_00))))
    }

    @Test
    fun `AC-ACC-038-07 paid whole in the next payment`() {
        assertEquals("BR-ACC-040" to "one_payment", refusal(visa.put(CardPart(100_000_00, paidMinor = 300_000_00))))
        // What is said to be one installment is one, with its interest.
        assertEquals(listOf(102_000_00L), visa.put(CardPart(100_000_00, installments = 1)).plan().amounts())
        assertEquals("BR-ACC-040" to "one_payment", refusal(free.put(CardPart(100_000_00, installments = 1))))
    }

    @Test
    fun `AC-ACC-038-08 several debts, each one apart`() {
        val laptop = visa.put(CardPart(449_129_25, paidMinor = 50_000_00), owedMinor = 649_129_25).plan()
        val advance = visa.put(CardPart(100_000_00, installments = 36, advance = true), owedMinor = 200_000_00).plan()
        assertEquals(4_245_16, advance.first().amountMinor)
        val charges = listOf(laptop, advance).mapIndexed { i, plan -> CardCharge("$i", plan.size, plan) }
        val book = CardBook(-649_129_25, charges, cycle = visa.cycle, today = today)
        assertEquals(listOf(154_245_16L, 54_245_16L), book.payments.take(2).map { it.amountMinor })
        assertEquals(100_000_00, book.withoutInstallmentsMinor)
        assertEquals(103_696_34, book.cost.expectedInterestMinor)
        assertEquals(0, book.cost.paidInterestMinor)
    }

    @Test
    fun `AC-ACC-038-09 more than what has no installments, and numbers out of range`() {
        assertEquals("BR-ACC-041" to "above_owed", refusal(visa.put(CardPart(100_000_01, installments = 4), owedMinor = 100_000_00)))
        assertEquals("BR-TRX-001", refusal(visa.put(CardPart(0, installments = 4), owedMinor = 100_000_00)).first)
        for (count in listOf(0, 61)) assertEquals("BR-ACC-041" to "installments", refusal(visa.put(CardPart(100_000_00, installments = count))))
        assertEquals(60, visa.put(CardPart(100_000_00, installments = 60)).plan().size)
        // One of both says how many are left.
        assertEquals("BR-ACC-041" to "installments", refusal(visa.put(CardPart(100_000_00))))
        assertEquals("BR-ACC-041" to "installments", refusal(visa.put(CardPart(100_000_00, paidMinor = 50_000_00, installments = 4))))
    }

    @Test
    fun `AC-ACC-038-10 a card whose installments go down`() {
        val left = goingDown.put(CardPart(900_000_00, paidMinor = 120_000_00)).plan()
        assertEquals((0..8).map { 118_000_00L - it * 2_000_00L }, left.amounts())
        assertTrue(left.all { it.principalMinor == 100_000_00L })
        assertEquals(90_000_00, left.interest())
    }

    @Test
    fun `AC-ACC-038-11 a purchase recorded in one installment`() {
        val purchase = CardPart(100_000_00, installments = 4, purchasedOn = day("2026-12-14"))
        assertEquals(List(4) { 26_262_38L }.dropLast(1) + 26_262_36, visa.put(purchase).plan().amounts())
        assertEquals(day("2027-01-05"), visa.put(purchase).plan().first().dueDate)
        // One of the statement that is still open starts with its payment.
        assertEquals(day("2027-02-05"), visa.put(purchase.copy(purchasedOn = day("2026-12-16"))).plan().first().dueDate)
        // Only a purchase can have the first payment without interest (BR-ACC-013).
        val late = visa.copy(charging = CardCharging(firstInterestFree = true))
        assertEquals(listOf(0L, 2_000_00L + 1_514_75L), late.put(purchase).plan().take(2).map { it.interestMinor })
        assertEquals(2_000_00, late.put(purchase.copy(purchasedOn = null)).plan().first().interestMinor)
    }

    @Test
    fun `AC-ACC-038-14 another rate`() {
        val special = CardPart(800_000_00, installments = 24, ratePercent = BigDecimal("1.2"))
        val left = visa.put(special).plan()
        assertEquals(List(23) { 38_561_65L } + 38_561_70, left.amounts())
        assertEquals(125_479_65, left.interest())
        assertEquals(PlanTerms(BigDecimal("0.012000000000")), (visa.put(special) as RuleResult.Ok).value.terms)
        for (rate in listOf("-0.1", "100.1", "1.23456")) assertEquals("BR-ACC-041" to "rate", refusal(visa.put(special.copy(ratePercent = BigDecimal(rate)))))
    }

    @Test
    fun `BR-ACC-041 without interest`() {
        for (left in listOf(visa.put(CardPart(300_000_00, paidMinor = 75_000_00, ratePercent = BigDecimal.ZERO)), free.put(CardPart(300_000_00, paidMinor = 75_000_00)))) {
            assertEquals(List(4) { 75_000_00L }, left.plan().amounts())
            assertEquals(0, left.plan().interest())
        }
    }

    @Test
    fun `BR-ACC-040 whatever was paid, the installments repay the debt and nothing is left over`() {
        val random = Random(38)
        var planned = 0
        repeat(5_000) {
            val card = listOf(visa, goingDown, free).random(random).copy(cycle = CardCycle(random.nextInt(1, 32), random.nextInt(1, 32)))
            val part = CardPart(random.nextLong(1, 20_000_000_00), paidMinor = random.nextLong(1, 5_000_000_00), advance = random.nextBoolean(), monthPaid = random.nextBoolean())
            val on = today.plusDays(random.nextLong(0, 400))
            val result = card.put(part, on = on)
            if (result is RuleResult.Rejected) return@repeat assertTrue(result.violation.detail in listOf("only_interest", "too_many", "one_payment"), "$part")
            val left = result.plan().also { planned++ }
            assertEquals(part.amountMinor, left.sumOf { it.principalMinor }, "$part")
            assertTrue(left.size in 2..60 && left.all { it.principalMinor > 0 && it.interestMinor >= 0 }, "$part")
            assertTrue(left.first().dueDate >= on && left.zipWithNext().all { (a, b) -> a.dueDate < b.dueDate && a.dueDate.month != b.dueDate.month }, "$card $on")
            // Every one but the last is what was paid, or a little less each month when they go down.
            val paid = part.paidMinor!!
            if (card !== goingDown && card.charging.method == null) assertTrue(left.dropLast(1).all { it.amountMinor == paid } && left.last().amountMinor < paid + paid / 9, "$part ${left.last()}")
            else assertTrue(left.zipWithNext().dropLast(1).all { (a, b) -> a.amountMinor >= b.amountMinor } && left.first().amountMinor <= paid, "$part")
        }
        assertTrue(planned > 1_000, "$planned")
    }
}
