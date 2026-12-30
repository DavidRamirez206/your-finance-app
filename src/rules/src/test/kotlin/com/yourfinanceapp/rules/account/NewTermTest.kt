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
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** All the debt of a credit card in a new term (FR-ACC-040, BR-ACC-043). */
class NewTermTest {
    private val two = BigDecimal("0.020000000000")
    private val today = day("2026-12-14")
    private val visa = CardTerms(CardCharging(), purchases = two, advances = BigDecimal("0.025000000000"), cycle = CardCycle(cutoffDay = 15, paymentDay = 5))
    private val free = PlanTerms(BigDecimal.ZERO)
    private val laptop = visa.used("2026-10-10", 528_767_06, 12, paid = 2)

    private fun day(text: String) = LocalDate.parse(text)

    /** What a purchase made [on] a day, or any other [use], has left after its first [paid] installments. */
    private fun CardTerms.used(on: String, amountMinor: Long, installments: Int, paid: Int = 0, use: CardUse = CardUse.PURCHASE, terms: PlanTerms = charging.terms(if (use == CardUse.ADVANCE) advances else purchases, use == CardUse.ADVANCE)): PlanInCourse {
        val all = Amortization.card(amountMinor, installments, terms, day(on), cycle)
        return PlanInCourse(terms, all.drop(paid).mapIndexed { i, left -> left.copy(number = i + 1) }, all.take(paid).map { it.dueDate }, use)
    }

    private fun CardTerms.term(plans: List<PlanInCourse>, installments: Int, rest: Long = 0, afterCut: Long = 0, rate: String? = null, on: LocalDate = today) =
        CardPlans.newTerm(plans, rest, afterCut, TermChange(installments, rate?.let(::BigDecimal)), this, on)
    private fun RuleResult<NewTerm>.ok() = (this as RuleResult.Ok).value
    private fun refusal(result: RuleResult<*>) = (result as RuleResult.Rejected).violation.let { it.ruleId to it.detail }
    private fun List<Installment>.amounts() = map { it.amountMinor }
    private fun List<Installment>.interest() = sumOf { it.interestMinor }
    private fun List<Installment>.owed() = sumOf { it.principalMinor }
    private fun months(from: String, count: Int) = (0L until count).map { day(from).plusMonths(it) }

    @Test
    fun `AC-ACC-040-01 one rate and one term for everything`() {
        val plans = listOf(visa.used("2026-12-14", 600_000_00, 6), visa.used("2026-12-14", 600_000_00, 6, terms = free), visa.used("2026-12-14", 400_000_00, 36, use = CardUse.ADVANCE))
        val term = visa.term(plans, 36).ok()
        assertEquals(BigDecimal("0.013750000000"), term.terms.monthlyRate)
        assertEquals(listOf(21_242_63L, 21_242_63, 14_161_75), term.plans.map { it.pending.first().amountMinor })
        assertEquals(List(3) { months("2027-01-05", 36) }, term.plans.map { plan -> plan.pending.map { it.dueDate } })
        assertEquals(439_292_41, term.plans.sumOf { it.pending.interest() })
        assertEquals(185_296_76, term.plans.sumOf { it.pending.interest() } - plans.sumOf { it.pending.interest() })
        assertNull(term.rest)

        val charges = plans.mapIndexed { i, plan -> CardCharge("$i", plan.pending.size, plan.pending) }
        val book = CardBook(-1_600_000_00, charges, cycle = visa.cycle, today = today)
        val after = charges.foldIndexed(book) { i, it, charge -> it.changed(charge.copy(pending = term.plans[i].pending)) }
        assertEquals(PaymentChange(day("2027-01-05"), 224_096_12, 56_647_01), book.changes(after).first { it.date == day("2027-01-05") })
        assertEquals(book.cost.owedMinor, after.cost.owedMinor)
    }

    @Test
    fun `AC-ACC-040-02 what had no installments is one more part`() {
        val advance = visa.used("2026-12-14", 100_000_00, 36, use = CardUse.ADVANCE)
        val term = visa.term(listOf(laptop, advance), 36, rest = 100_000_00).ok()
        assertEquals(BigDecimal("0.020770262625"), term.terms.monthlyRate)
        val parts = term.plans.map { it.pending } + listOf(term.rest!!.installments)
        assertEquals(listOf(17_839_33L, 3_971_98, 3_971_98), parts.map { it.first().amountMinor })
        assertEquals(279_069_15, parts.sumOf { it.interest() })
        assertEquals(List(3) { months("2027-01-05", 36) }, parts.map { rows -> rows.map { it.dueDate } })
        assertEquals(laptop.paid, term.plans.first().paid)
        // Only what has no installments can also be put in a term.
        val alone = visa.term(emptyList(), 12, rest = 100_000_00).ok()
        assertEquals(two to 100_000_00L, alone.terms.monthlyRate to alone.rest!!.installments.owed())
    }

    @Test
    fun `AC-ACC-040-03 only one purchase`() {
        val plan = visa.term(listOf(laptop), 36).ok().plans.single()
        assertEquals(List(35) { 17_620_62L } + 17_620_69, plan.pending.amounts())
        assertEquals(134_342_39, plan.pending.interest() - laptop.pending.interest())
        assertEquals(449_129_25, plan.pending.owed())
        assertEquals(two, plan.terms.monthlyRate)
    }

    @Test
    fun `AC-ACC-040-04 what was charged and is overdue enters, with its interest in the first one`() {
        val late = visa.used("2026-10-10", 528_767_06, 12, paid = 1)
        val plan = visa.term(listOf(late), 24, on = day("2026-12-20")).ok().plans.single()
        assertEquals(months("2027-01-05", 24), plan.pending.map { it.dueDate })
        assertEquals(listOf(35_658_92L, 25_872_07), plan.pending.amounts().take(2))
        assertEquals(489_342_40L to 141_374_14L, plan.pending.owed() to plan.pending.interest())
        assertEquals((1..24).toList(), plan.pending.map { it.number })
        // Everything overdue: from the first payment day on.
        val last = visa.used("2026-08-10", 100_000_00, 3, paid = 2)
        assertEquals(listOf(day("2026-11-05")), last.pending.map { it.dueDate })
        val again = visa.term(listOf(last), 2, on = day("2026-12-20")).ok().plans.single()
        assertEquals(months("2027-01-05", 2), again.pending.map { it.dueDate })
        assertEquals(last.pending.interest(), again.pending.first().interestMinor - Amortization.interest(last.pending.owed(), two))
        assertEquals(listOf(day("2026-12-05"), day("2027-01-05")), visa.term(listOf(last), 2, on = day("2026-12-05")).ok().plans.single().pending.map { it.dueDate }, "today is not past")
    }

    @Test
    fun `AC-ACC-040-05 AC-ACC-040-06 another rate, or none`() {
        val cheaper = visa.term(listOf(laptop), 24, rate = "1.2").ok()
        assertEquals(List(23) { 21_648_96L } + 21_648_90, cheaper.plans.single().pending.amounts())
        assertEquals(70_445_73, cheaper.plans.single().pending.interest())
        assertEquals(List(23) { 18_713_72L } + 18_713_69, visa.term(listOf(laptop), 24, rate = "0").ok().plans.single().pending.amounts())
        val nothing = visa.term(listOf(visa.used("2026-12-14", 600_000_00, 6, terms = free)), 12).ok()
        assertEquals(0, nothing.terms.monthlyRate.signum())
        assertEquals(List(12) { 50_000_00L } to 0L, nothing.plans.single().pending.let { it.amounts() to it.interest() })
        assertEquals(free, nothing.plans.single().terms)
    }

    @Test
    fun `AC-ACC-040-07 bought after the last cut`() {
        val on = day("2026-12-20")
        fun paid(rest: Long, afterCut: Long) = visa.term(listOf(laptop), 12, rest, afterCut, on = on).ok().let { term -> (term.plans.single().pending + term.rest!!.installments).groupBy { it.dueDate }.toSortedMap().map { (date, rows) -> date.toString() to rows.sumOf { it.amountMinor } } }
        val payments = paid(120_000_00, afterCut = 120_000_00)
        assertEquals(listOf("2027-01-05" to 42_469_48L, "2027-02-05" to 53_816_63L), payments.take(2))
        assertEquals("2028-01-05" to 11_347_18L, payments.last())
        assertEquals(13, payments.size)
        // With something of before the cut, all of it starts with the statement that is being paid.
        assertEquals("2027-01-05" to 53_816_63L, paid(120_000_00, afterCut = 20_000_00).first())
        // A plan bought then starts when it did, and one with that payment already made, with the next one.
        val table = visa.used("2026-12-18", 90_000_00, 3)
        val made = visa.used("2026-10-10", 528_767_06, 12, paid = 3)
        assertEquals(List(2) { months("2027-02-05", 12) }, visa.term(listOf(table, made), 12, on = on).ok().plans.map { plan -> plan.pending.map { it.dueDate } })
    }

    @Test
    fun `AC-ACC-040-08 what a payment ahead replaced is in the new term too`() {
        val before = visa.used("2026-09-10", 528_767_06, 12, paid = 3)
        val lower = Prepayment.apply(before.pending, 100_000_00, PrepayMode.LOWER, before.terms).installments
        val plan = visa.term(listOf(before.copy(pending = lower, replaced = listOf(before.pending))), 24).ok().plans.single()
        assertEquals(List(23) { 16_290_21L } + 16_290_25, plan.pending.amounts())
        assertEquals(List(23) { 21_577_32L } + 21_577_36, plan.replaced.single().amounts())
        // One paid after that payment returns as it was.
        val later = before.copy(pending = lower.drop(1), paid = before.paid + lower.first().dueDate, replaced = listOf(before.pending))
        val kept = visa.term(listOf(later), 24, on = day("2027-01-02")).ok().plans.single()
        assertEquals(before.pending.first().copy(number = 1), kept.replaced.single().first())
        assertEquals(25, kept.replaced.single().size)
        assertEquals("2027-02-05", kept.pending.first().dueDate.toString())
        assertEquals(before.pending.owed(), kept.replaced.single().owed())
    }

    @Test
    fun `AC-ACC-040-09 interest that was waiting, and installments that go down`() {
        val waits = visa.copy(charging = CardCharging(firstInterestFree = true))
        val tv = waits.used("2026-10-20", 600_000_00, 6, paid = 1)
        val plan = waits.term(listOf(tv), 12).ok().plans.single()
        assertEquals(listOf(59_741_68L, 47_741_68, 47_741_68), plan.pending.amounts().take(3))
        assertEquals(false, plan.terms.firstInterestFree)
        // With none paid, the first one has its interest like the others.
        val whole = waits.term(listOf(waits.used("2026-12-14", 600_000_00, 6)), 12).ok().plans.single()
        assertEquals(1, whole.pending.dropLast(1).amounts().distinct().size)
        // The first one is overdue and had none: it is owed.
        val late = waits.used("2026-10-20", 600_000_00, 6)
        val now = waits.term(listOf(late), 12, on = day("2026-12-20")).ok().plans.single()
        assertEquals(24_000_00L, now.pending.first().interestMinor)

        val down = visa.copy(charging = CardCharging(PlanMethod.CONSTANT_PRINCIPAL))
        assertEquals((0L..9L).map { 60_000_00 - it * 1_000_00 }, down.term(listOf(down.used("2026-10-20", 600_000_00, 6, paid = 1)), 10).ok().plans.single().pending.amounts())
    }

    @Test
    fun `AC-ACC-040-10 a card without its days`() {
        val plain = visa.copy(cycle = null)
        val term = plain.term(listOf(plain.used("2026-11-30", 300_000_00, 3, terms = free)), 6, rest = 60_000_00, rate = "0").ok()
        assertEquals(listOf("2026-12-30", "2027-01-30", "2027-02-28", "2027-03-30", "2027-04-30", "2027-05-30").map { it to 50_000_00L }, term.plans.single().pending.map { it.dueDate.toString() to it.amountMinor })
        assertEquals(months("2027-01-14", 6).map { it to 10_000_00L }, term.rest!!.installments.map { it.dueDate to it.amountMinor })
        // Everything overdue: on the first day of the plan that is not past.
        val old = plain.used("2026-10-30", 90_000_00, 1, terms = free)
        assertEquals("2026-12-30", plain.term(listOf(old), 2).ok().plans.single().pending.first().dueDate.toString())
        assertEquals("2027-01-30", plain.term(listOf(old), 2, on = day("2026-12-31")).ok().plans.single().pending.first().dueDate.toString())
    }

    @Test
    fun `AC-ACC-040-11 nothing owed or out of range`() {
        for (count in listOf(0, 1, 61)) assertEquals("BR-ACC-043" to "installments", refusal(visa.term(listOf(laptop), count)))
        for (rate in listOf("100.5", "-1", "1.23456")) assertEquals("BR-ACC-043" to "rate", refusal(visa.term(listOf(laptop), 12, rate = rate)))
        assertEquals("BR-ACC-043" to "nothing", refusal(visa.term(emptyList(), 12)))
        // Only interest is left of something that was paid ahead: it stays while the rest changes.
        val interest = laptop.copy(pending = listOf(Installment(1, day("2027-01-05"), 0, 5_000_00)))
        assertEquals("BR-ACC-043" to "nothing", refusal(visa.term(listOf(interest), 12)))
        assertEquals(interest.pending, visa.term(listOf(interest, laptop), 12).ok().plans.first().pending)
    }

    @Test
    fun `BR-ACC-043 a month that was already paid gets no other installment`() {
        val all = visa.used("2026-10-10", 528_767_06, 12)
        // The one of January was paid, and those of November and December were not.
        val skipping = all.copy(pending = all.pending.take(2), paid = listOf(day("2027-01-05")))
        assertEquals(months("2027-02-05", 3), visa.term(listOf(skipping), 3, on = day("2026-12-20")).ok().plans.single().pending.map { it.dueDate })
        // With others after it, those stay on their dates.
        val between = all.copy(pending = all.pending.take(2) + all.pending.drop(3), paid = listOf(day("2027-01-05")))
        assertEquals(months("2027-02-05", 12), visa.term(listOf(between), 12, on = day("2026-12-20")).ok().plans.single().pending.map { it.dueDate })
    }

    @Test
    fun `BR-ACC-043 a plan that owes nothing stays as it is`() {
        val paidAhead = laptop.copy(pending = emptyList(), replaced = listOf(laptop.pending))
        val never = PlanInCourse(free, emptyList(), use = CardUse.PURCHASE)
        val term = visa.term(listOf(paidAhead, laptop, never), 36).ok()
        assertEquals(listOf(paidAhead, never), listOf(term.plans[0], term.plans[2]))
        assertEquals(two, term.terms.monthlyRate)
        // All that a payment ahead replaced was paid later: there is nothing of it to calculate again.
        val settled = laptop.copy(replaced = listOf(laptop.paid.mapIndexed { i, date -> Installment(i + 1, date, 40_000_00, 10_000_00) }))
        assertEquals(settled.replaced, visa.term(listOf(settled), 36).ok().plans.single().replaced)
    }

    @Test
    fun `BR-ACC-043 the parts add up to a single debt at that rate and nothing is lost`() {
        val random = Random(43)
        repeat(3_000) {
            val cycle = CardCycle(random.nextInt(1, 32), random.nextInt(1, 32)).takeIf { random.nextInt(4) > 0 }
            val card = CardTerms(CardCharging(PlanMethod.entries.random(random), firstInterestFree = random.nextBoolean()), BigDecimal(random.nextInt(1, 400)).movePointLeft(4), BigDecimal(random.nextInt(1, 400)).movePointLeft(4), cycle)
            val now = day("2026-12-01").plusDays(random.nextLong(60))
            val plans = List(random.nextInt(4)) {
                val installments = random.nextInt(1, 40)
                val use = CardUse.entries.random(random)
                val plan = card.used(now.minusDays(random.nextLong(300)).toString(), random.nextLong(1_000_00, 5_000_000_00), installments, random.nextInt(installments), use, if (random.nextInt(4) == 0) free else card.charging.terms(card.purchases, use == CardUse.ADVANCE))
                // Any of them can be paid before the ones it follows.
                val early = plan.pending.drop(1).filter { random.nextInt(6) == 0 }
                plan.copy(pending = plan.pending - early.toSet(), paid = plan.paid + early.map { it.dueDate })
            }
            val rest = if (random.nextBoolean()) random.nextLong(1_000_00, 900_000_00) else 0
            if (plans.isEmpty() && rest == 0L) return@repeat
            val count = random.nextInt(2, 61)
            val term = card.term(plans, count, rest, random.nextLong(rest + 1), on = now).ok()
            val parts = term.plans.map { it.pending } + listOfNotNull(term.rest?.installments)
            assertEquals(plans.sumOf { it.pending.owed() } + rest, parts.sumOf { it.owed() })
            assertTrue(parts.all { it.size == count && it.first().dueDate >= now })
            for ((plan, new) in plans.zip(term.plans)) {
                assertTrue(new.pending.none { YearMonth.from(it.dueDate) in plan.paid.map(YearMonth::from) }, "a month that was paid")
                assertEquals(count, new.pending.map { YearMonth.from(it.dueDate) }.distinct().size, "one a month")
                assertEquals(plan.paid to plan.use, new.paid to new.use)
                // What was charged and not paid is never lost.
                val late = plan.pending.filter { it.dueDate < new.pending.first().dueDate }.sumOf { it.interestMinor }
                assertTrue(new.pending.first().interestMinor >= late + Amortization.interest(plan.pending.owed(), term.terms.monthlyRate))
            }
            // The installment after the first one, which may have more, against that of the sum.
            val terms = card.charging.terms(term.terms.monthlyRate, advance = true).takeIf { term.terms.monthlyRate.signum() > 0 } ?: free
            val single = Amortization.card(parts.sumOf { it.owed() }, count, terms, now)
            assertTrue(abs(single[1].amountMinor - parts.sumOf { it[1].amountMinor }) <= 2L * parts.size + 1, "${single[1].amountMinor} and ${parts.sumOf { it[1].amountMinor }}")
        }
    }
}
