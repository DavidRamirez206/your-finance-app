package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.interest.Prepayment
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Other installments for what a credit card has in them (FR-ACC-039, BR-ACC-042). */
class CardPlansTest {
    private val two = BigDecimal("0.020000000000")
    private val today = day("2026-12-14")
    private val visa = CardTerms(CardCharging(), purchases = two, advances = BigDecimal("0.025000000000"), cycle = CardCycle(cutoffDay = 15, paymentDay = 5))
    private val laptop = visa.bought("2026-10-10", 528_767_06, 12, paid = 2)

    private fun day(text: String) = LocalDate.parse(text)
    private fun percent(text: String) = BigDecimal(text)

    /** What a purchase made [on] a day has left after its first [paid] installments. */
    private fun CardTerms.bought(on: String, amountMinor: Long, installments: Int, paid: Int = 0, terms: PlanTerms = charging.terms(purchases, advance = false)): PlanInCourse {
        val all = Amortization.card(amountMinor, installments, terms, day(on), cycle)
        return PlanInCourse(terms, all.drop(paid).mapIndexed { i, left -> left.copy(number = i + 1) }, all.take(paid).map { it.dueDate }, CardUse.PURCHASE)
    }

    /** With the interest it has, without it when [rate] is 0, or with another rate. */
    private fun CardTerms.change(plan: PlanInCourse, installments: Int, rate: String? = null, on: LocalDate = today) =
        CardPlans.change(plan, InstallmentsChange(installments, rate?.let { it != "0" } ?: (plan.terms.monthlyRate.signum() > 0), rate?.takeIf { it != "0" }?.let(::percent)), this, on)
    private fun RuleResult<PlanChange>.ok() = (this as RuleResult.Ok).value
    private fun RuleResult<PlanChange>.left() = ok().plan.pending
    private fun refusal(result: RuleResult<*>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }
    private fun List<Installment>.amounts() = map { it.amountMinor }
    private fun List<Installment>.interest() = sumOf { it.interestMinor }
    private fun List<Installment>.owed() = sumOf { it.principalMinor }

    @Test
    fun `AC-ACC-039-01 more installments`() {
        val left = visa.change(laptop, 20).left()
        assertEquals(List(19) { 27_467_27L } + 27_467_29, left.amounts())
        assertEquals((0L..19L).map { day("2027-01-05").plusMonths(it) }, left.map { it.dueDate })
        assertEquals(100_216_17, left.interest())
        assertEquals(49_345_42, left.interest() - laptop.pending.interest())
        assertEquals(449_129_25, left.owed())
        val charge = CardCharge("laptop", 12, laptop.pending)
        val book = CardBook(-449_129_25, listOf(charge), cycle = visa.cycle, today = today)
        assertEquals(PaymentChange(day("2027-01-05"), 50_000_00, 27_467_27), book.changes(book.changed(charge.copy(pending = left))).first { it.date == day("2027-01-05") })
        // Another charge of the card is not touched.
        val other = CardCharge("other", 1, listOf(Installment(1, day("2027-01-05"), 10_00, 0)))
        assertEquals(listOf(left, other.pending), book.plus(other).changed(charge.copy(pending = left)).charges.map { it.pending })
    }

    @Test
    fun `AC-ACC-039-02 fewer installments`() {
        val five = visa.change(laptop, 5).left()
        assertEquals(List(4) { 95_286_54L } + 95_286_55, five.amounts())
        assertEquals(27_303_46, five.interest())
        assertEquals(-23_567_29, five.interest() - laptop.pending.interest())
        assertEquals(laptop.pending.take(5).map { it.number to it.dueDate }, five.map { it.number to it.dueDate })
        val one = visa.change(laptop, 1).left()
        assertEquals(listOf(Installment(1, day("2027-01-05"), 449_129_25, 8_982_59)), one)
        assertEquals(458_111_84, one.single().amountMinor)
    }

    @Test
    fun `AC-ACC-039-03 what was already charged stays`() {
        val change = visa.change(laptop, 20, on = day("2026-12-20")).ok()
        val left = change.plan.pending
        assertEquals(laptop.pending.first(), left.first())
        assertEquals(List(19) { 24_958_78L } + 24_958_80, left.drop(1).amounts())
        assertEquals(day("2027-02-05"), left[1].dueDate)
        assertEquals((1..21).toList(), left.map { it.number })
        assertFalse(change.whole)
        val paid = Amortization.card(528_767_06, 12, laptop.terms, day("2026-10-10"), visa.cycle).take(2)
        assertEquals(120_408_56, CardCharge("laptop", 12, left, paid).cost.expectedInterestMinor)
        // The day of the cut its statement is still open, and the day of the payment that one is still charged.
        assertEquals(20, visa.change(laptop, 20, on = day("2026-12-15")).left().size)
        assertEquals(21, visa.change(laptop, 20, on = day("2026-12-16")).left().size)
        assertEquals(21, visa.change(laptop, 20, on = day("2027-01-05")).left().size)
    }

    @Test
    fun `AC-ACC-039-04 a purchase free of interest that gets it`() {
        val change = visa.change(visa.bought("2026-12-14", 400_000_00, 4, terms = PlanTerms(BigDecimal.ZERO)), 12, "2").ok()
        assertEquals(List(11) { 37_823_84L } + 37_823_82, change.plan.pending.amounts())
        assertEquals(53_886_06, change.plan.pending.interest())
        assertEquals(PlanTerms(two), change.plan.terms)
        assertTrue(change.whole)
        assertFalse(change.none)
    }

    @Test
    fun `AC-ACC-039-05 the bank starts to charge interest`() {
        val bought = visa.bought("2026-12-14", 400_000_00, 4, terms = PlanTerms(BigDecimal.ZERO))
        val left = visa.change(bought, 4, "2").left()
        assertEquals(List(4) { 105_049_50L }, left.amounts())
        assertEquals(20_198_00, left.interest())
        assertEquals(bought.pending.map { it.dueDate }, left.map { it.dueDate })
        // Without another rate it is that of the card, exact and for its use.
        fun turnedOn(plan: PlanInCourse) = CardPlans.change(plan, InstallmentsChange(4, interest = true), visa.copy(purchases = BigDecimal("0.021594123456")), today).ok().plan.terms.monthlyRate
        assertEquals(BigDecimal("0.021594123456"), turnedOn(bought))
        assertEquals(BigDecimal("0.021594123456"), turnedOn(bought.copy(use = null)))
        assertEquals(visa.advances, turnedOn(bought.copy(use = CardUse.ADVANCE)))
        // It is charged as the card does: with what was waiting only when nothing of the purchase was charged.
        val free = visa.copy(charging = CardCharging(PlanMethod.CONSTANT_PRINCIPAL, firstInterestFree = true))
        assertEquals(listOf(100_000_00L, 114_000_00, 104_000_00, 102_000_00), free.change(bought, 4, "2").left().amounts())
        assertEquals(PlanTerms(two, PlanMethod.CONSTANT_PRINCIPAL), free.change(bought.copy(paid = listOf(day("2026-12-05"))), 4, "2").ok().plan.terms)
        assertEquals(PlanTerms(two, PlanMethod.CONSTANT_PRINCIPAL), free.change(bought.copy(use = null), 4, "2").ok().plan.terms)
        // One whose interest was taken away and comes back, on a card that charges it from the first payment again.
        val taken = free.change(bought, 4, "2").ok().plan.let { free.change(it, 4, "0").ok().plan }
        assertEquals(List(4) { 105_049_50L }, visa.change(taken, 4, "2").left().amounts())
    }

    @Test
    fun `AC-ACC-039-06 another rate, or none`() {
        val lower = visa.change(laptop, 10, "1.2").ok().plan
        assertEquals(List(9) { 47_930_20L } + 47_930_24, lower.pending.amounts())
        assertEquals(30_172_79, lower.pending.interest())
        assertEquals(PlanTerms(BigDecimal("0.012000000000")), lower.terms)
        val none = visa.change(laptop, 10, "0").left()
        assertEquals(List(9) { 44_912_93L } + 44_912_88, none.amounts())
        assertEquals(0, none.interest())
        // The same number and rate leave it as it is, also when its last installment is lower.
        assertEquals(laptop, visa.change(laptop, 10).ok().plan)
        assertEquals(laptop, visa.change(laptop, 10, "2").ok().plan)
        val ahead = laptop.copy(pending = Prepayment.apply(laptop.pending, 100_000_00, PrepayMode.FEWER, laptop.terms).installments)
        assertEquals(ahead, visa.change(ahead, ahead.pending.size, "2.0000").ok().plan)
    }

    @Test
    fun `AC-ACC-039-07 interest that was waiting is still owed`() {
        val free = visa.copy(charging = CardCharging(firstInterestFree = true))
        val whole = free.change(free.bought("2026-11-20", 600_000_00, 6), 12).left()
        assertEquals(listOf(44_735_76L, 68_735_76) + List(9) { 56_735_76L } + 56_735_74, whole.amounts())
        assertEquals(12_000_00L + whole[1].let { it.interestMinor - 12_000_00 }, whole[1].interestMinor)
        val started = free.bought("2026-10-20", 600_000_00, 6, paid = 1)
        assertEquals(504_884_51, started.pending.owed())
        val left = free.change(started, 12).left()
        assertEquals(listOf(59_741_68L) + List(10) { 47_741_68L } + 47_741_62, left.amounts())
        // It stays when the rest has no interest any more, and also when it has it again.
        val without = free.change(started, 12, "0").ok().plan
        assertEquals(12_000_00, without.pending.interest())
        assertEquals(left, free.change(without, 12, "2").left())
        // In a single payment there is no other one to wait for.
        assertEquals(12_000_00, free.change(free.bought("2026-11-20", 600_000_00, 6), 1).left().single().interestMinor)
    }

    @Test
    fun `AC-ACC-039-08 installments that go down`() {
        val down = visa.copy(charging = CardCharging(PlanMethod.CONSTANT_PRINCIPAL))
        val left = down.change(down.bought("2026-10-20", 600_000_00, 6, paid = 1), 10).left()
        assertEquals((0L..9L).map { 60_000_00 - it * 1_000_00 }, left.amounts())
        assertEquals(55_000_00, left.interest())
    }

    @Test
    fun `AC-ACC-039-09 after a payment ahead`() {
        val bought = visa.bought("2026-09-10", 528_767_06, 12, paid = 3)
        val ahead = Prepayment.apply(bought.pending, 100_000_00, PrepayMode.LOWER, bought.terms).installments
        assertEquals(37_748_46, ahead.first().amountMinor)
        val changed = visa.change(bought.copy(pending = ahead, replaced = listOf(bought.pending)), 20).ok().plan
        assertEquals(List(20) { 18_843_11L }, changed.pending.amounts())
        assertEquals(68_750_36, changed.pending.interest())
        val back = changed.replaced.single()
        assertEquals(List(19) { 24_958_78L } + 24_958_80, back.amounts())
        assertEquals(changed.pending.map { it.dueDate }, back.map { it.dueDate })
        assertEquals(22_313_42, LoweredPlan.savedInterest(listOf(LoweredPlan(back, ahead = true)), emptyList(), changed.pending))
    }

    @Test
    fun `AC-ACC-039-09 what was charged or paid after a payment ahead returns as it was`() {
        val bought = visa.bought("2026-09-10", 528_767_06, 12, paid = 2)
        val ahead = Prepayment.apply(bought.pending, 100_000_00, PrepayMode.FEWER, bought.terms).installments
        // December was paid after it, and January is in the statement.
        val now = bought.copy(pending = ahead.drop(1), paid = bought.paid + ahead.first().dueDate, replaced = listOf(bought.pending))
        val changed = visa.change(now, 20, on = day("2026-12-20")).ok().plan
        assertEquals(bought.pending.take(2), changed.replaced.single().take(2))
        assertEquals(bought.pending.owed(), changed.replaced.single().owed())
        assertEquals(changed.pending.drop(1).map { it.dueDate }, changed.replaced.single().drop(2).map { it.dueDate })
    }

    @Test
    fun `AC-ACC-039-10 something overdue`() {
        val late = visa.bought("2026-10-10", 528_767_06, 12, paid = 1)
        val left = visa.change(late, 20).left()
        assertEquals(late.pending.first(), left.first())
        assertEquals(day("2026-12-05"), left.first().dueDate)
        assertEquals(visa.change(laptop, 20).left().amounts(), left.drop(1).amounts())
        // One with a date that is not of the card, from before it had its days.
        val other = PlanInCourse(PlanTerms(BigDecimal.ZERO), listOf(Installment(1, day("2026-12-10"), 10_00, 0), Installment(2, day("2027-01-10"), 10_00, 0)))
        assertEquals(listOf("2026-12-10", "2027-01-10", "2027-02-05").map(::day), visa.change(other, 2).left().map { it.dueDate })
    }

    @Test
    fun `AC-ACC-039-11 nothing left to change`() {
        val last = visa.bought("2026-10-20", 100_000_00, 2, paid = 1)
        assertEquals("BR-ACC-042" to "nothing_left", refusal(visa.change(last, 6, on = day("2026-12-20"))))
        assertEquals(6, visa.change(last, 6).left().size)
        // Only the interest of the first month is left of one whose debt was paid ahead.
        val interest = PlanInCourse(PlanTerms(two, firstInterestFree = true), listOf(Installment(1, day("2027-01-05"), 0, 12_000_00)), listOf(day("2026-12-05")), CardUse.PURCHASE)
        assertEquals("BR-ACC-042" to "nothing_left", refusal(visa.change(interest, 6)))
    }

    @Test
    fun `AC-ACC-039-12 out of range`() {
        for (count in listOf(0, 61, -1)) assertEquals("BR-ACC-042" to "installments", refusal(visa.change(laptop, count)))
        assertEquals(60, visa.change(laptop, 60).left().size)
        for (rate in listOf("100.5", "-1", "2.15941")) assertEquals("BR-ACC-042" to "rate", refusal(visa.change(laptop, 10, rate)))
    }

    @Test
    fun `AC-ACC-039-13 a single installment without interest is none, when nothing was charged or paid`() {
        val bought = visa.bought("2026-12-14", 400_000_00, 4, terms = PlanTerms(BigDecimal.ZERO))
        assertTrue(visa.change(bought, 1).ok().none)
        assertTrue(visa.change(laptop.copy(paid = emptyList()), 1, "0").ok().none)
        assertFalse(visa.change(laptop.copy(paid = emptyList()), 1).ok().none)
        assertFalse(visa.change(laptop, 1, "0").ok().none)
        assertFalse(visa.change(bought, 2).ok().none)
        assertFalse(visa.change(bought, 1, on = day("2026-12-20")).ok().none)
        // The whole of it is then in the next payment, or in the one after it when it was bought after the last cut.
        val charge = CardCharge("table", 4, bought.pending)
        fun payments(on: String, afterCut: Boolean) = CardBook(-450_000_00, listOf(charge), cycle = visa.cycle, today = day(on)).takenBack(charge, afterCut).payments.map { it.date.toString() to it.amountMinor }
        assertEquals(listOf("2026-12-05" to 50_000_00L, "2027-01-05" to 400_000_00L), payments("2026-12-14", afterCut = true))
        assertEquals(listOf("2027-01-05" to 450_000_00L), payments("2026-12-20", afterCut = false))
    }

    @Test
    fun `AC-ACC-039-14 a card without its days`() {
        val noDays = visa.copy(cycle = null)
        val bought = noDays.bought("2026-11-30", 300_000_00, 3, terms = PlanTerms(BigDecimal.ZERO))
        assertEquals(listOf("2026-12-30", "2027-01-30", "2027-02-28").map(::day), bought.pending.map { it.dueDate })
        val left = noDays.change(bought, 5).left()
        assertEquals(List(5) { 60_000_00L }, left.amounts())
        assertEquals(listOf("2026-12-30", "2027-01-30", "2027-02-28", "2027-03-30", "2027-04-30").map(::day), left.map { it.dueDate })
        // What is due today can still change; from the day after, it is overdue.
        assertEquals(5, noDays.change(bought, 5, on = day("2026-12-30")).left().size)
        assertEquals(6, noDays.change(bought, 5, on = day("2026-12-31")).left().size)
        // One that was already paid says the day of the plan when those left are of a shorter month.
        val short = bought.copy(pending = bought.pending.drop(2), paid = bought.paid + bought.pending.take(2).map { it.dueDate })
        assertEquals(listOf("2027-02-28", "2027-03-30").map(::day), noDays.change(short, 2, on = day("2027-02-01")).left().map { it.dueDate })
    }

    @Test
    fun `AC-ACC-039-15 a cash advance, or another part of the debt`() {
        val part = CardInstallments.put(CardPart(449_129_25, paidMinor = 50_000_00), 449_129_25, visa, today).let { (it as RuleResult.Ok).value }
        assertEquals(visa.change(laptop, 20).left(), visa.change(PlanInCourse(part.terms, part.installments), 20).left())
        val advance = PlanInCourse(PlanTerms(visa.advances), Amortization.card(100_000_00, 36, PlanTerms(visa.advances), today, visa.cycle))
        assertEquals(52_825_59, advance.pending.interest())
        val left = visa.change(advance, 12).left()
        assertEquals(List(11) { 9_748_71L } + 9_748_73, left.amounts())
        assertEquals(16_984_54, left.interest())
    }

    @Test
    fun `BR-ACC-042 a month that was already paid gets no other installment`() {
        // The last one was paid before the others.
        val all = visa.bought("2026-10-10", 300_000_00, 4, terms = PlanTerms(BigDecimal.ZERO))
        val plan = all.copy(pending = all.pending.drop(1).take(2), paid = listOf(all.pending.first().dueDate, all.pending.last().dueDate))
        assertEquals(listOf("2026-12-05", "2027-01-05", "2027-02-05"), all.pending.drop(1).map { it.dueDate.toString() })
        assertEquals(listOf("2026-12-05", "2027-01-05", "2027-03-05", "2027-04-05"), visa.change(plan, 4, on = day("2026-12-05").minusDays(20)).left().map { it.dueDate.toString() })
    }

    @Test
    fun `BR-ACC-042 any change keeps what is owed, one installment a month and what a movement gives back`() {
        val random = Random(42)
        val rates = listOf("0", "0.5", "2", "2.1594", "5")
        repeat(4_000) {
            val cycle = if (random.nextInt(4) == 0) null else CardCycle(random.nextInt(1, 32), random.nextInt(1, 32))
            val charging = CardCharging(PlanMethod.entries.random(random).takeIf { random.nextBoolean() }, firstInterestFree = random.nextBoolean())
            val card = CardTerms(charging, two, two, cycle)
            val on = day("2026-10-01").plusDays(random.nextLong(60))
            val terms = if (random.nextInt(4) == 0) PlanTerms(BigDecimal.ZERO) else charging.terms(two, advance = random.nextBoolean())
            var plan = PlanInCourse(terms, Amortization.card(random.nextLong(1_000, 90_000_000), random.nextInt(1, 40), terms, on, cycle), use = listOf(CardUse.PURCHASE, CardUse.ADVANCE, null).random(random))
            repeat(random.nextInt(4)) { if (plan.pending.size > 1) plan = plan.copy(pending = plan.pending.drop(1), paid = plan.paid + plan.pending.first().dueDate) }
            if (random.nextBoolean() && plan.pending.size > 1) {
                val lowered = Prepayment.apply(plan.pending, plan.pending.owed() / 3, PrepayMode.entries.random(random), plan.terms).installments
                plan = plan.copy(pending = lowered, replaced = listOf(plan.pending))
            }
            val now = on.plusDays(random.nextLong(200))
            val before = plan
            val (stays, left) = before.split(cycle, now)
            repeat(2) {
                val count = random.nextInt(1, 61)
                val change = card.change(plan, count, rates.random(random).takeIf { random.nextBoolean() }, on = now)
                if (left.owed() == 0L) return@repeat assertEquals("BR-ACC-042" to "nothing_left", refusal(change))
                plan = change.ok().plan
                assertEquals(before.pending.owed(), plan.pending.owed())
                assertEquals(before.replaced.map { it.owed() }, plan.replaced.map { it.owed() })
                assertEquals(stays, plan.pending.take(stays.size))
                assertTrue(plan.pending.size <= stays.size + count)
                assertTrue(plan.pending.all { it.principalMinor > 0 && it.interestMinor >= 0 })
                val months = plan.pending.map { YearMonth.from(it.dueDate) }
                assertEquals(months.distinct(), months)
                assertEquals(plan.pending.map { it.dueDate }.sorted(), plan.pending.map { it.dueDate })
                assertTrue(plan.pending.none { it.dueDate in plan.paid })
            }
            assertEquals(before.paid, plan.paid)
        }
    }

    @Test
    fun `AC-ACC-033-07 a plan is charged again with what a payment ahead replaced`() {
        val down = PlanTerms(two, PlanMethod.CONSTANT_PRINCIPAL)
        val bought = visa.bought("2026-10-10", 600_000_00, 6, paid = 1, terms = down)
        val ahead = bought.copy(pending = Prepayment.apply(bought.pending, 100_000_00, PrepayMode.LOWER, down).installments, replaced = listOf(bought.pending))
        val now = ahead.charged(CardCharging(PlanMethod.FIXED_INSTALLMENT))
        assertEquals(PlanTerms(two), now.terms)
        assertEquals(400_000_00, now.pending.owed())
        assertEquals(500_000_00, now.replaced.single().owed())
        assertEquals(1, now.pending.amounts().dropLast(1).distinct().size)
        assertEquals(now, now.charged(CardCharging(PlanMethod.FIXED_INSTALLMENT)))
        val free = bought.copy(terms = PlanTerms(BigDecimal.ZERO))
        assertEquals(free, free.charged(CardCharging(PlanMethod.CONSTANT_PRINCIPAL)))
    }
}
