package com.yourfinanceapp.rules.account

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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What another rate or other days of a credit card do to what it has in installments (FR-ACC-041, BR-ACC-015, BR-ACC-034). */
class CardFollowTest {
    private val two = rate("0.02")
    private val today = day("2026-12-14")
    private val afterCut = day("2026-12-20")
    private val visa = CardTerms(CardCharging(), purchases = two, advances = rate("0.025"), cycle = CardCycle(cutoffDay = 15, paymentDay = 5))
    private val laptop = visa.bought("2026-10-10", 528_767_06, 12, paid = 2)
    private val moved = CardCycle(cutoffDay = 25, paymentDay = 10)

    private fun day(text: String) = LocalDate.parse(text)
    private fun rate(text: String) = BigDecimal(text).setScale(12)
    private fun CardTerms.at(text: String) = copy(purchases = rate(text))

    private fun CardTerms.bought(on: String, amountMinor: Long, installments: Int, paid: Int = 0, use: CardUse? = CardUse.PURCHASE, terms: PlanTerms = PlanTerms(if (use == CardUse.ADVANCE) advances else purchases)): PlanInCourse {
        val all = Amortization.card(amountMinor, installments, terms, day(on), cycle)
        return PlanInCourse(terms, all.drop(paid).mapIndexed { i, left -> left.copy(number = i + 1) }, all.take(paid).map { it.dueDate }, use, usedOn = use?.let { day(on) })
    }

    private fun CardTerms.become(now: CardTerms, plan: PlanInCourse, on: LocalDate = today, pendingToo: Boolean = true) = CardPlans.follow(plan, this, now, pendingToo, on)
    private fun CardTerms.on(days: CardCycle?, plan: PlanInCourse, on: LocalDate = today) = become(copy(cycle = days), plan, on, pendingToo = false)
    private fun List<Installment>.amounts() = map { it.amountMinor }
    private fun List<Installment>.interest() = sumOf { it.interestMinor }
    private fun List<Installment>.owed() = sumOf { it.principalMinor }
    private fun List<Installment>.days() = map { "${it.dueDate}" }
    private fun monthly(from: String, count: Int) = (0L until count).map { "${day(from).plusMonths(it)}" }

    @Test
    fun `AC-ACC-041-01 also what is owed`() {
        val now = visa.become(visa.at("0.023"), laptop)
        assertEquals(List(9) { 50_788_03L } + 50_788_06, now.pending.amounts())
        assertEquals(7_880_33, now.pending.interest() - laptop.pending.interest())
        assertEquals(laptop.pending.map { it.number to it.dueDate }, now.pending.map { it.number to it.dueDate })
        assertEquals(449_129_25, now.pending.owed())
        assertEquals(PlanTerms(rate("0.023")), now.terms)
        val charge = CardCharge("laptop", 12, laptop.pending)
        val book = CardBook(-449_129_25, listOf(charge), cycle = visa.cycle, today = today)
        assertEquals(PaymentChange(day("2027-01-05"), 50_000_00, 50_788_03), book.changes(book.changed(charge.copy(pending = now.pending))).first { it.date == day("2027-01-05") })
        // The purchase of the plan: 600,000.00 in 6 with one paid, and with two.
        assertEquals(List(4) { 108_049_91L } + 108_049_89, visa.become(visa.at("0.023"), visa.bought("2026-11-10", 600_000_00, 6, paid = 1)).pending.amounts())
        val twoPaid = visa.become(visa.at("0.023"), visa.bought("2026-10-10", 600_000_00, 6, paid = 2)).pending
        assertEquals(List(3) { 107_896_41L } + 107_896_42 to 23_718_94L, twoPaid.amounts() to twoPaid.interest())
    }

    @Test
    fun `AC-ACC-041-02 only what is new`() {
        val now = visa.at("0.023")
        assertEquals(laptop, visa.become(now, laptop, pendingToo = false))
        assertEquals(List(3) { 26_453_84L } + 26_453_85, now.bought("2026-12-14", 100_000_00, 4).pending.amounts())
    }

    @Test
    fun `AC-ACC-041-03 what was charged stays`() {
        val now = visa.become(visa.at("0.023"), laptop, on = afterCut).pending
        assertEquals(laptop.pending.first(), now.first())
        assertEquals(List(8) { 50_718_52L } + 50_718_51, now.drop(1).amounts())
        assertEquals(6_466_67, now.interest() - laptop.pending.interest())
        // When all that is left was charged, there is nothing for the new rate.
        val last = visa.bought("2026-10-10", 600_000_00, 3, paid = 2)
        assertEquals(last, visa.become(visa.at("0.023"), last, on = afterCut))
    }

    @Test
    fun `AC-ACC-041-04 each one by its rate`() {
        val special = visa.bought("2026-12-14", 100_000_00, 6, terms = PlanTerms(rate("0.012")))
        val free = visa.bought("2026-12-14", 100_000_00, 6, terms = PlanTerms(BigDecimal.ZERO))
        val advance = visa.bought("2026-12-14", 100_000_00, 36, use = CardUse.ADVANCE)
        val owed = listOf(laptop, special, free, advance)
        val purchases = visa.at("0.023")
        assertEquals(listOf(true, false, false, false), owed.map { visa.become(purchases, it) != it })
        val advances = purchases.copy(advances = rate("0.028"))
        assertEquals(listOf(false, false, false, true), owed.map { purchases.become(advances, it) != it })
        assertEquals(4_245_16L to 4_444_72L, advance.pending.first().amountMinor to purchases.become(advances, advance).pending.first().amountMinor)
        // Another part of the debt had the rate of one of the two uses.
        val part = visa.bought("2026-12-14", 100_000_00, 36, use = null)
        assertEquals(rate("0.023"), visa.become(purchases, part).terms.monthlyRate)
        assertEquals(rate("0.028"), purchases.become(advances, part.copy(terms = PlanTerms(rate("0.025")))).terms.monthlyRate)
        // While both were the same, it is that of purchases.
        val same = visa.copy(advances = two)
        assertNull(CardPlans.newRate(part, same, same.copy(advances = rate("0.028"))))
        assertEquals(rate("0.028"), CardPlans.newRate(advance.copy(terms = PlanTerms(two)), same, same.copy(advances = rate("0.028"))))
        // Free of interest from now on, for a card that no longer charges it.
        assertEquals(0, visa.become(visa.at("0"), laptop).pending.interest())
    }

    @Test
    fun `AC-ACC-041-05 after a payment ahead`() {
        val left = Prepayment.apply(laptop.pending, 100_000_00, PrepayMode.FEWER, laptop.terms).installments
        assertEquals(8, left.size)
        val ahead = laptop.copy(pending = left, replaced = listOf(laptop.pending))
        val now = visa.become(visa.at("0.023"), ahead)
        assertEquals(List(7) { 48_277_78L } + 48_277_75, now.pending.amounts())
        assertEquals(List(9) { 50_788_03L } + 50_788_06, now.replaced.single().amounts())
        // One that paid all that was left gives it back with the new rate and the new days too.
        val whole = laptop.copy(pending = emptyList(), replaced = listOf(laptop.pending))
        val back = visa.become(visa.at("0.023").copy(cycle = moved), whole)
        assertEquals(emptyList(), back.pending)
        assertEquals(now.replaced.single().amounts() to monthly("2027-01-10", 10), back.replaced.single().let { it.amounts() to it.days() })
    }

    @Test
    fun `AC-ACC-041-06 other days`() {
        val now = visa.on(moved, laptop, afterCut)
        assertEquals(listOf("2027-01-05") + monthly("2027-02-10", 9), now.pending.days())
        assertEquals("2027-10-10", now.pending.days().last())
        assertEquals(laptop.pending.map { Triple(it.number, it.principalMinor, it.interestMinor) }, now.pending.map { Triple(it.number, it.principalMinor, it.interestMinor) })
        assertEquals(monthly("2027-01-10", 10), visa.on(moved, laptop).pending.days())
        // From a payment at the end of the month to one at its beginning no month is left without one.
        val late = visa.copy(cycle = CardCycle(cutoffDay = 5, paymentDay = 25))
        assertEquals(monthly("2027-01-05", 9), late.on(CardCycle(20, 5), late.bought("2026-09-10", 600_000_00, 12, paid = 3), day("2026-12-22")).pending.days())
        assertEquals(laptop, visa.on(visa.cycle, laptop, afterCut))
    }

    @Test
    fun `AC-ACC-041-07 a purchase not charged yet`() {
        val phone = visa.bought("2026-12-18", 600_000_00, 6)
        assertEquals("2027-02-05", phone.pending.days().first())
        assertEquals(monthly("2027-01-10", 6), visa.on(moved, phone, afterCut).pending.days())
        // Another part of the debt was not bought any day, so it stays in its month: that of January may have been paid (BR-ACC-041).
        assertEquals(monthly("2027-02-10", 6), visa.on(moved, phone.copy(use = null, usedOn = null), afterCut).pending.days())
        // And so does an older purchase that was put in installments when that of January was paid.
        assertEquals(monthly("2027-02-10", 6), visa.on(moved, phone.copy(usedOn = day("2026-11-10")), afterCut).pending.days())
        // The cut alone.
        assertEquals(monthly("2027-01-05", 6), visa.on(CardCycle(20, 5), phone, day("2026-12-19")).pending.days())
        assertEquals(laptop, visa.on(CardCycle(20, 5), laptop))
    }

    @Test
    fun `AC-ACC-041-08 a new day that is already past`() {
        val card = visa.copy(cycle = CardCycle(cutoffDay = 5, paymentDay = 25))
        val bought = card.bought("2026-10-10", 600_000_00, 12, paid = 1)
        assertEquals("2026-12-25", bought.pending.days().first())
        assertEquals(monthly("2027-01-02", 11), card.on(CardCycle(15, 2), bought, day("2026-12-04")).pending.days())
        // One overdue stays, and the rest never shares its month.
        assertEquals(listOf("2026-12-25") + monthly("2027-01-28", 10), card.on(CardCycle(8, 28), bought, day("2026-12-28")).pending.days())
    }

    @Test
    fun `AC-ACC-041-09 a card that had no days`() {
        val card = visa.copy(cycle = null)
        val after = card.bought("2026-10-18", 600_000_00, 12, paid = 1)
        assertEquals("2026-12-18", after.pending.days().first())
        assertEquals(monthly("2027-01-05", 11), card.on(visa.cycle, after, afterCut).pending.days())
        val before = card.bought("2026-10-10", 600_000_00, 12, paid = 1)
        assertEquals(listOf("2026-12-10") + monthly("2027-01-05", 10), card.on(visa.cycle, before, afterCut).pending.days())
        // One that the bank already asked for, but was not overdue here, stays as well.
        assertEquals(listOf("2026-12-10") + monthly("2027-01-05", 10), card.on(visa.cycle, before, day("2026-12-07")).pending.days())
        // Bought on the last day of a month: the short ones do not change the statement it is in.
        assertEquals(listOf("2027-03-14", "2027-04-14", "2027-05-14"), card.on(CardCycle(29, 14), card.bought("2027-01-31", 600_000_00, 3), day("2027-02-10")).pending.days())
    }

    @Test
    fun `AC-ACC-041-10 without its days`() {
        assertEquals(laptop, visa.on(null, laptop))
        assertEquals(laptop, visa.on(null, laptop, afterCut))
        assertEquals(laptop.pending.days(), visa.become(visa.at("0.023").copy(cycle = null), laptop).pending.days())
    }

    @Test
    fun `AC-ACC-041-11 the rate and the days at once`() {
        val now = visa.become(visa.at("0.023").copy(cycle = moved), laptop, on = afterCut).pending
        assertEquals(listOf(50_000_00L) + List(8) { 50_718_52L } + 50_718_51, now.amounts())
        assertEquals(listOf("2027-01-05") + monthly("2027-02-10", 9), now.days())
    }

    @Test
    fun `BR-ACC-015 interest that was waiting is still owed, and installments that go down still do`() {
        val free = PlanTerms(two, firstInterestFree = true)
        val whole = visa.become(visa.at("0.023"), visa.bought("2026-12-14", 600_000_00, 6, terms = free)).pending
        assertEquals(Amortization.card(600_000_00, 6, free.copy(monthlyRate = rate("0.023")), today, visa.cycle), whole)
        val started = visa.become(visa.at("0.023"), visa.bought("2026-11-10", 600_000_00, 6, paid = 1, terms = free)).pending
        assertEquals(listOf(120_049_91L) + List(3) { 108_049_91L } + 108_049_89, started.amounts())
        val down = visa.become(visa.at("0.023"), visa.bought("2026-11-10", 600_000_00, 6, paid = 1, terms = PlanTerms(two, PlanMethod.CONSTANT_PRINCIPAL))).pending
        assertEquals(listOf(111_500_00L, 109_200_00, 106_900_00, 104_600_00, 102_300_00), down.amounts())
    }

    @Test
    fun `BR-ACC-034 what was charged before a change of days is still so after it`() {
        val once = visa.on(moved, laptop, afterCut)
        val card = visa.copy(cycle = moved)
        // The next statement closes on the 25th: until then only the installment of January was charged.
        assertEquals(listOf(day("2027-01-05")), once.split(moved, afterCut).first.map { it.dueDate })
        assertEquals(List(1) { 50_000_00L } + List(8) { 50_718_52L } + 50_718_51, card.become(card.at("0.023"), once, on = afterCut).pending.amounts())
        assertEquals(laptop, card.on(visa.cycle, once, day("2026-12-21")), "changed by mistake, and back")
        assertEquals(listOf("2027-01-05") + monthly("2027-02-28", 9).map { "${CardCycle.on(YearMonth.from(day(it)), 28)}" }, card.on(CardCycle(20, 28), once, day("2026-12-21")).pending.days())
        // One a month earlier, from the 10th to the 5th: the statement of the 25th is still paid on the 10th.
        val late = visa.on(moved, laptop).let { card.on(visa.cycle, it, day("2026-12-28")) }
        assertEquals(listOf("2027-01-10") + monthly("2027-02-05", 9), late.pending.days())
        assertEquals(listOf(day("2027-01-10")), late.split(visa.cycle, day("2026-12-28")).first.map { it.dueDate })
    }

    @Test
    fun `BR-ACC-034 a month that was paid out of order gets no other installment`() {
        val skipped = laptop.copy(paid = laptop.paid + day("2027-03-05"), pending = laptop.pending.filter { it.dueDate != day("2027-03-05") })
        assertEquals(listOf("2027-01-10", "2027-02-10") + monthly("2027-04-10", 7), visa.on(moved, skipped).pending.days())
    }

    /** Whatever changes, nothing owed is lost, what was charged or paid stays and there is one installment a month from today on. */
    private fun sound(seed: Int) {
        val random = Random(seed)
        fun days() = CardCycle(random.nextInt(1, 32), random.nextInt(1, 32))
        repeat(2_500) {
            val before = CardTerms(CardCharging(), two, rate("0.025"), if (random.nextInt(4) == 0) null else days())
            val now = CardTerms(CardCharging(), rate(listOf("0.02", "0.023", "0.019", "0").random(random)), rate(listOf("0.025", "0.028").random(random)), if (random.nextInt(8) == 0) null else days())
            val use = listOf(CardUse.PURCHASE, CardUse.ADVANCE, null).random(random)
            val terms = PlanTerms(listOf(two, rate("0.025"), rate("0.012"), BigDecimal.ZERO).random(random), PlanMethod.entries.random(random), random.nextBoolean())
            val bought = day("2026-10-01").plusDays(random.nextLong(90))
            val on = bought.plusDays(random.nextLong(200))
            var plan = before.bought("$bought", random.nextLong(100_00, 90_000_000), random.nextInt(1, 40), use = use, terms = terms)
            repeat(random.nextInt(4)) { if (plan.pending.size > 1) { val i = if (random.nextInt(6) == 0) 1 else 0; plan = plan.copy(pending = plan.pending.filterIndexed { n, _ -> n != i }.mapIndexed { n, it -> it.copy(number = n + 1) }, paid = plan.paid + plan.pending[i].dueDate) } }
            if (random.nextBoolean() && plan.pending.size > 1) {
                plan = plan.copy(pending = Prepayment.apply(plan.pending, plan.pending.owed() / 3, PrepayMode.entries.random(random), plan.terms).installments, replaced = listOf(plan.pending))
            }
            val pendingToo = random.nextBoolean()
            val after = before.become(now, plan, on, pendingToo)
            val what = "$bought $on ${before.cycle} ${now.cycle} $plan $after"
            assertEquals(listOf(plan.paid, plan.usedOn, plan.use), listOf(after.paid, after.usedOn, after.use), what)
            for ((had, has) in (listOf(plan.pending) + plan.replaced).zip(listOf(after.pending) + after.replaced)) {
                assertEquals(had.size to had.owed(), has.size to has.owed(), what)
                assertEquals(has.map { it.dueDate }.sorted().distinct(), has.map { it.dueDate }, what)
                assertTrue(has.none { it.dueDate in plan.paid && had.none { one -> one.dueDate == it.dueDate } }, what)
                val kept = had.filter { if (before.cycle == null) false else CardPlans.isCharged(it.dueDate, before.cycle, on) }
                assertTrue(has.containsAll(kept), what)
                if (!pendingToo) assertEquals(had.map { it.amountMinor }.sorted(), has.map { it.amountMinor }.sorted(), what)
                if (now.cycle == null || now.cycle == before.cycle) { assertEquals(had.map { it.dueDate }, has.map { it.dueDate }, what); continue }
                val dates = has.map { it.dueDate } - had.map { it.dueDate }.toSet()
                assertTrue(dates.all { it >= on && it == CardCycle.on(YearMonth.from(it), now.cycle.paymentDay) }, what)
                if (before.cycle != null) (has.map { it.dueDate } + plan.paid).distinct().map(YearMonth::from).let { assertEquals(it.distinct(), it, what) }
            }
            // Once it follows the card, the same change does nothing more.
            assertEquals(after, now.become(now, after, on, pendingToo), what)
        }
    }

    @Test fun `BR-ACC-015 BR-ACC-034 whatever changes nothing is lost - 1`() = sound(41)
    @Test fun `BR-ACC-015 BR-ACC-034 whatever changes nothing is lost - 2`() = sound(42)
}
