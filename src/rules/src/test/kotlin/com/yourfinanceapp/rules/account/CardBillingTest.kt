package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** What the bank charged instead of what was calculated (BR-ACC-046). */
class CardBillingTest {
    private val cycle = CardCycle(cutoffDay = 15, paymentDay = 5)
    private val today = LocalDate.of(2026, 12, 20)
    private val purchases = PlanTerms(BigDecimal("0.02"))
    private val advances = PlanTerms(BigDecimal("0.025"))
    private fun day(text: String) = LocalDate.parse(text)

    private fun charge(id: String, amount: Long, installments: Int, terms: PlanTerms, day: String, paid: Int = 0) =
        Amortization.card(amount, installments, terms, day(day), cycle).let { CardCharge(id, it.size, it.drop(paid), it.take(paid), terms = terms) }
    private fun card(on: LocalDate = today) = CardBook(0, today = on, cycle = cycle, monthlyRate = advances.monthlyRate)

    /** 12 installments of 50,000.00, of which 2 are paid: 449,129.25 are owed. */
    private val laptop = charge("laptop", 528_767_06, 12, purchases, "2026-10-10", paid = 2)
    private val advance = charge("advance", 100_000_00, 36, advances, "2026-12-14")
    private fun visa(on: LocalDate = today) = card(on) + laptop

    /** It pays [amount], which the bank asked for. */
    private fun CardBook.bank(amount: Long): CardPaid = (CardPayments.pay(this, CardPay(amount, billed = CardBilling.read(this, amount)!!.billed)) as RuleResult.Ok).value
    private fun CardBook.read(amount: Long) = CardBilling.read(this, amount)?.let { it.billed.totalMinor to (it.billed.interestOnly ?: if (it.everything) "everything" else "payment") }
    private fun refused(r: RuleResult<*>) = (r as RuleResult.Rejected).violation.let { it.ruleId to it.detail }
    private fun CardBook.next() = payments.first().let { it.amountMinor to it.date.toString() }
    private fun CardBook.of(id: String) = charges.single { it.id == id }
    private fun CardPaid.of(id: String) = charges.single { it.id == id }
    private fun CardPaid.parts() = listOf(transferMinor, interestMinor, lateInterestMinor, cardInterestMinor)

    @Test
    fun `AC-ACC-042-29 the bank charged more interest`() {
        val paid = visa().bank(52_000_00)
        assertEquals(listOf(41_017_41L, 10_982_59L, 0L, 0L), paid.parts())
        assertEquals(-408_111_84L to (50_000_00L to "2027-02-05"), paid.after.balanceMinor to paid.after.next())
        assertEquals(CardCost(408_111_84, 73_232_94, 31_344_78, 0, 450_000_00), paid.after.cost)
        // Only that payment changes.
        assertEquals(visa().payments.drop(1), paid.after.payments)
        assertEquals(0L to 0L, paid.missingMinor to paid.aheadMinor)
    }

    @Test
    fun `AC-ACC-042-30 the bank charged less interest`() {
        val paid = visa().bank(49_500_00)
        assertEquals(listOf(41_017_41L, 8_482_59L, 0L, 0L), paid.parts())
        assertEquals(0, paid.missingMinor)
        assertEquals(CardCost(408_111_84, 70_732_94, 28_844_78, 0, 450_000_00), paid.after.cost)
        // All of it, at most.
        val none = visa().bank(41_017_41)
        assertEquals(listOf(41_017_41L, 0L, 0L, 0L), none.parts())
        assertEquals(visa().payments.drop(1), none.after.payments)
    }

    @Test
    fun `AC-ACC-042-31 the bank charged only the interest`() {
        val paid = visa().bank(8_982_59)
        assertEquals(listOf(0L, 8_982_59L, 0L, 0L), paid.parts())
        assertEquals(-449_129_25, paid.after.balanceMinor)
        val left = paid.after.of("laptop").pending
        assertEquals(10 to listOf("2027-02-05", "2027-11-05"), left.size to listOf(left.first(), left.last()).map { it.dueDate.toString() })
        assertEquals(laptop.pending.map { it.principalMinor to it.interestMinor }, left.map { it.principalMinor to it.interestMinor })
        assertEquals(List(10) { 50_000_00L }, paid.after.payments.map { it.amountMinor })
        assertEquals(CardCost(449_129_25, 80_215_53, 29_344_78, 0, 500_000_00), paid.after.cost)
        // With another interest than the one calculated.
        assertEquals(1_017_41L to "laptop", visa().read(10_000_00))
        assertEquals(listOf(0L, 10_000_00L, 0L, 0L), visa().bank(10_000_00).parts())
    }

    @Test
    fun `AC-ACC-042-32 late interest`() {
        val book = visa(day("2027-01-20"))
        val paid = book.bank(100_410_17)
        assertEquals(listOf(82_855_17L, 17_144_83L, 410_17L, 0L), paid.parts())
        assertEquals(-366_274_08L to (50_000_00L to "2027-03-05"), paid.after.balanceMinor to paid.after.next())
        assertEquals(71_232_94, paid.after.cost.expectedInterestMinor)
        assertEquals(book.of("laptop").pending.take(2) to emptyList(), paid.of("laptop").pays to paid.of("laptop").calculated)
        // It is about that much.
        assertEquals(410_17, book.lateInterestEstimateMinor)
        assertEquals(0, visa().lateInterestEstimateMinor)
        // What is below is less interest of the payment.
        assertEquals(-500_00L to "payment", book.read(99_500_00))
    }

    @Test
    fun `AC-ACC-042-33 more interest of several debts`() {
        val paid = (visa() + advance).bank(55_245_16)
        assertEquals(listOf(9_764_87L, 2_717_72L), listOf("laptop", "advance").map { paid.of(it).interestMinor })
        assertEquals(42_762_57L to 12_482_59L, paid.transferMinor to paid.interestMinor)
        // Free of interest, it is shared by their principal.
        val free = card() + charge("a", 300_000_00, 3, PlanTerms(BigDecimal.ZERO), "2026-12-10") + charge("b", 100_000_00, 2, PlanTerms(BigDecimal.ZERO), "2026-12-12")
        assertEquals(listOf(2_000_00L, 1_000_00L), free.bank(153_000_00).charges.map { it.interestMinor })
    }

    @Test
    fun `AC-ACC-042-34 only the interest of one debt`() {
        val book = visa() + advance
        assertEquals(0L to "advance", book.read(52_500_00))
        val paid = book.bank(52_500_00)
        assertEquals(listOf(41_017_41L, 11_482_59L, 0L, 0L), paid.parts())
        val left = paid.after.of("advance").pending
        assertEquals(Triple(36, 100_000_00L, "2030-01-05"), Triple(left.size, left.sumOf { it.principalMinor }, left.last().dueDate.toString()))
        assertEquals(9, paid.after.of("laptop").pending.size)
        // Or of all of them.
        assertEquals(0L to CardBilling.ALL, book.read(11_482_59))
        assertEquals(listOf(0L, 11_482_59L, 0L, 0L), book.bank(11_482_59).parts())
        assertEquals(book.balanceMinor, book.bank(11_482_59).after.balanceMinor)
    }

    @Test
    fun `AC-ACC-042-35 everything, for what the bank says`() {
        for ((amount, interest) in listOf(459_000_00L to 9_870_75L, 457_500_00L to 8_370_75L)) {
            val paid = visa().bank(amount)
            assertEquals(listOf(449_129_25L, interest, 0L, 0L), paid.parts())
            assertEquals(0L to emptyList(), paid.after.balanceMinor to paid.after.payments)
        }
        // Once the payment of the month was made, the interest until today is of no installment.
        val early = (CardPayments.pay(visa(), CardPay(50_000_00)) as RuleResult.Ok).value.after
        assertEquals(888_16L to "everything", early.read(409_000_00))
        assertEquals(listOf(408_111_84L, 888_16L, 0L, 0L), early.bank(409_000_00).parts())
        // The statement did not ask for anything yet, so nothing else can be another amount of the bank.
        assertNull(early.read(50_500_00))
    }

    @Test
    fun `AC-ACC-042-36 interest of what has no installments`() {
        val book = card().charged(100_000_00, day("2026-12-14"))
        val paid = book.bank(102_000_00)
        assertEquals(listOf(100_000_00L, 2_000_00L, 0L, 0L), paid.parts())
        assertEquals(CardCost(0, 0, 0, 0, 0), paid.after.cost)
        assertEquals(0L to emptyList(), paid.after.balanceMinor to paid.after.payments)
        // Two months of it at the rate of the card, at most; and never less than what was bought.
        assertEquals(5_000_00L to "payment", book.read(105_000_00))
        assertNull(book.read(105_000_01))
        assertNull(book.read(99_000_00))
    }

    @Test
    fun `AC-ACC-042-37 what cannot be interest`() {
        val book = visa()
        assertNull(book.read(150_000_00))
        assertEquals("BR-ACC-046" to "not_interest", refused(CardPayments.pay(book, CardPay(150_000_00, billed = Billed(100_000_00)))))
        assertEquals(13_473_87L to "payment", book.read(63_473_87))
        assertNull(book.read(63_473_88))
        assertEquals("BR-ACC-046" to "not_interest", refused(CardBilling.apply(book, Billed(-8_982_60))))
        assertNull(book.read(25_000_00))
        // With something overdue, up to all of it.
        val late = visa(day("2027-01-20"))
        assertEquals(50_000_00L to "payment", late.read(150_000_00))
        assertNull(late.read(150_000_01))
        // Only the interest of a debt with one installment in the payment.
        for ((which, only) in listOf(late to "laptop", late to CardBilling.ALL, book to "other", card().charged(1_00, day("2026-12-14")) to CardBilling.ALL))
            assertEquals("BR-ACC-046" to "interest_only", refused(CardBilling.apply(which, Billed(0, only))))
    }

    @Test
    fun `AC-ACC-042-38 what comes back when it is deleted`() {
        val book = visa() + advance
        // Another interest: what was calculated of the installments it paid.
        val more = book.bank(55_245_16)
        for (id in listOf("laptop", "advance")) assertEquals(book.of(id).pending.take(1) to null, more.of(id).calculated to more.of(id).replaced)
        // Only the interest: the rest of them too, with their dates.
        val only = book.bank(52_500_00)
        assertEquals(advance.pending.take(1) to advance.pending.drop(1), only.of("advance").calculated to only.of("advance").replaced)
        assertEquals(emptyList<Installment>() to null, only.of("laptop").calculated to only.of("laptop").replaced)
        assertEquals(41_017_41L to 0L, only.charges.sumOf { it.principalMinor } to only.asideMinor)
        // How a movement keeps them.
        val kept = listOf(PrepaidPlan("p", 4_245_16, only.of("advance").replaced!!), PrepaidPlan("p", 4_245_16, advance.pending.take(1), PrepaidPlan.Kind.BILLED), PrepaidPlan.aside("card", 1)!!)
            .map { it.copy(installments = it.installments.mapIndexed { i, row -> row.copy(number = i + 1) }) }
        assertEquals(kept, PrepaidPlan.decode(PrepaidPlan.encode(kept)))
        assertEquals(kept.take(1), PrepaidPlan.lowered(PrepaidPlan.encode(kept)))
        assertEquals(emptyList(), PrepaidPlan.decode("p|1|2027-01-05:1:1|other"))
    }

    @Test
    fun `AC-ACC-042-39 what leaves another account for late interest`() {
        val paid = visa(day("2027-01-20")).bank(100_410_17)
        assertEquals(10, paid.lateOf(4_39))
        assertEquals(410_17, paid.lateOf(17_555_00))
        // At least 0.01 of each, when there is enough.
        assertEquals(listOf(0L, 1L, 1L), listOf(paid.lateOf(1), paid.lateOf(2), paid.lateOf(30)))
        assertEquals(0, visa().bank(52_000_00).lateOf(2_75))
        assertEquals(3, paid.copy(interestMinor = 0).lateOf(3))
    }

    @Test
    fun `AC-ACC-042-40 what each amount is taken for`() {
        assertEquals(
            listOf(200_00L to "payment", 2_000_00L to "payment", -100_00L to "payment", null, 0L to "laptop", null),
            listOf(50_200_00L, 52_000_00L, 49_900_00L, 30_000_00L, 8_982_59L, 150_000_00L).map { visa().read(it) },
        )
        fun CardBook.proposed(vararg amounts: Long) = amounts.map { CardBilling.read(this, it)?.proposed }
        assertEquals(listOf(true, false, true, null, false, null), visa().proposed(50_200_00, 52_000_00, 49_900_00, 30_000_00, 8_982_59, 150_000_00))
        // At most 0.5 % of what was calculated, which can also be everything.
        assertEquals(listOf(true, false, true, false), visa().proposed(50_250_00, 50_250_01, 49_750_00, 49_749_99))
        assertEquals(listOf(true, true, false), visa().proposed(459_000_00, 457_500_00, 470_000_00))
        // With something overdue, any above it.
        assertEquals(listOf(true, false, true), visa(day("2027-01-20")).proposed(110_000_00, 95_000_00, 99_600_00))
        assertEquals(listOf(true, false), listOf(visa(), visa().bank(50_000_00).after).map(CardBilling::asks))
        // Already taken for another one, it starts again from what was calculated.
        val before = (CardBilling.apply(visa(), Billed(0, "laptop")) as RuleResult.Ok).value
        assertEquals(8_982_59L to 2_000_00L, before.next().first to before.read(52_000_00)!!.first)
        assertEquals(CardBilling.apply(visa(), Billed(2_000_00)), CardBilling.apply(before, Billed(2_000_00)))
    }

    @Test
    fun `BR-ACC-046 a card without its days`() {
        val rows = Amortization.card(100_000_00, 4, purchases, day("2026-11-30"), null)
        val book = CardBook(0, today = today, monthlyRate = purchases.monthlyRate) + CardCharge("a", 4, rows, terms = purchases)
        assertEquals("2026-12-30", book.payments.first().date.toString())
        val paid = book.bank(2_000_00)
        assertEquals(0L to 2_000_00L, paid.transferMinor to paid.interestMinor)
        // On the day of the others, also after a short month.
        assertEquals(listOf("2027-01-30", "2027-02-28", "2027-03-30", "2027-04-30"), paid.after.of("a").pending.map { it.dueDate.toString() })
    }

    @Test
    fun `BR-ACC-046 part of what the bank asked for`() {
        fun CardBook.part(amount: Long, billed: Billed) = (CardPayments.pay(this, CardPay(amount, billed = billed)) as RuleResult.Ok).value
        val more = visa().part(30_000_00, Billed(2_000_00))
        assertEquals(listOf(19_017_41L, 10_982_59L, 0L, 0L) to 22_000_00L, more.parts() to more.missingMinor)
        assertEquals(22_000_00L to "2027-01-05", more.after.next())
        // What does not reach its interest leaves the installment as it was calculated.
        val little = visa().part(5_000_00, Billed(2_000_00))
        assertEquals(listOf(5_000_00L, 0L, 0L, 0L), little.parts())
        assertEquals(laptop, little.after.of("laptop"))
        // Late interest goes first, up to what is paid.
        val late = visa(day("2027-01-20"))
        assertEquals(listOf(42_855_17L, 17_144_83L, 2_000_00L, 0L), late.part(62_000_00, Billed(lateInterestMinor = 2_000_00)).parts())
        val none = late.part(300_00, Billed(lateInterestMinor = 410_17))
        assertEquals(listOf(0L, 0L, 300_00L, 0L) to 100_000_00L, none.parts() to none.missingMinor)
        assertEquals(late.payments, none.after.payments)
    }

    @Test
    fun `BR-ACC-046 the card with what the bank asks for`() {
        // More interest is of the installment; late interest is only of the payment.
        val more = (CardBilling.apply(visa(), Billed(2_000_00)) as RuleResult.Ok).value
        assertEquals(52_000_00L to "2027-01-05", more.next())
        assertEquals(CardCost(449_129_25, 73_232_94, 20_362_19, 0, 502_000_00), more.cost)
        assertEquals(460_111_84, CardPayments.everythingMinor(more))
        val late = (CardBilling.apply(visa(day("2027-01-20")), Billed(lateInterestMinor = 410_17)) as RuleResult.Ok).value
        assertEquals(100_410_17L to "2027-02-05", late.next())
        assertEquals(71_232_94L to 500_410_17L, late.cost.let { it.expectedInterestMinor to it.totalMinor })
        // Paying it then is the same as saying it when it is paid.
        assertEquals(visa().bank(52_000_00), (CardPayments.pay(more, CardPay(52_000_00)) as RuleResult.Ok).value)
        assertEquals(visa(day("2027-01-20")).bank(100_410_17), (CardPayments.pay(late, CardPay(100_410_17)) as RuleResult.Ok).value)
    }

    /** Any card, and any amount that its bank can ask for: nothing appears nor is lost, only that payment changes and all returns. */
    @Test
    fun `BR-ACC-046 whatever the bank asks for, it adds up`() {
        val random = Random(7)
        val rates = listOf(PlanTerms(BigDecimal.ZERO), purchases, advances, purchases.copy(firstInterestFree = true), PlanTerms(BigDecimal("0.0312"), PlanMethod.CONSTANT_PRINCIPAL))
        val seen = mutableMapOf<String, Int>()
        repeat(4_000) { round ->
            val cycle = if (random.nextInt(4) == 0) null else CardCycle(random.nextInt(1, 32), random.nextInt(1, 32))
            val today = LocalDate.of(2026, random.nextInt(1, 13), random.nextInt(1, 29))
            var book = CardBook(0, today = today, cycle = cycle, monthlyRate = BigDecimal("0.03"))
            repeat(random.nextInt(1, 5)) { i ->
                val terms = rates.random(random)
                val rows = Amortization.card(random.nextLong(100_00, 900_000_00), random.nextInt(1, 37), terms, today.minusDays(random.nextLong(0, 200)), cycle)
                val due = random.nextInt(0, rows.size)
                book += CardCharge("c$i", rows.size, rows.drop(due), rows.take(due), terms = terms)
            }
            repeat(random.nextInt(0, 2)) { book = book.charged(random.nextLong(1, 200_000_00), today.minusDays(random.nextLong(0, 60))) }
            val minimum = book.payments.first().amountMinor
            val asked = book.asked.first { it.leftMinor > 0 }
            val amount = when (random.nextInt(4)) {
                0 -> asked.installments.sumOf { it.second.interestMinor }
                1 -> minimum - (asked.installments.randomOrNull(random)?.second?.principalMinor ?: 0)
                2 -> CardPayments.everythingMinor(book) + random.nextLong(-10_000_00, 10_000_00)
                else -> minimum + random.nextLong(-30_000_00, 30_000_00)
            }
            if (amount <= 0 || amount == minimum || amount == CardPayments.everythingMinor(book)) return@repeat
            val read = CardBilling.read(book, amount) ?: return@repeat
            val billed = (CardBilling.apply(book, read.billed) as RuleResult.Ok).value
            val paid = (CardPayments.pay(book, CardPay(amount, billed = read.billed)) as RuleResult.Ok).value
            val case = "$round $book ${read.billed} $amount"
            val kind = if (read.everything) "everything" else if (read.billed.interestOnly != null) "interest only" else if (paid.lateInterestMinor > 0) "late" else if (read.billed.totalMinor > 0) "more" else "less"
            seen.merge(kind, 1, Int::plus)
            // What it asks for is what the bank said, and paying it leaves nothing of it.
            if (read.everything) assertEquals(0L to emptyList(), paid.after.balanceMinor to paid.after.charges, case)
            else {
                assertEquals(amount, billed.payments.first().amountMinor, case)
                assertEquals(0L to 0L, paid.missingMinor to paid.aheadMinor, case)
            }
            assertEquals(amount, paid.transferMinor + paid.interestMinor + paid.lateInterestMinor, case)
            assertEquals(billed.cost.totalMinor - amount - paid.savedInterestMinor, paid.after.cost.totalMinor - maxOf(0, paid.after.balanceMinor), case)
            // The interest changes in what the bank charged besides, plus that of a month for each debt that lasts one more.
            fun CardBook.interest() = charges.sumOf { it.leftInterestMinor } + lateInterestMinor + otherInterestMinor
            val longer = billed.charges.filter { it.calculated != null && it.pending.size > it.calculated!!.size }
            assertEquals(book.interest() + read.billed.totalMinor + longer.sumOf { it.calculated!!.first().interestMinor }, billed.interest(), case)
            assertEquals(longer.isNotEmpty(), read.billed.interestOnly != null, case)
            for (before in book.charges) {
                val now = billed.of(before.id)
                assertTrue(now.pending.all { it.principalMinor >= 0 && it.interestMinor >= 0 }, case)
                assertEquals(before.owedMinor, now.owedMinor, case)
                assertEquals(now.pending.size, now.pending.map { YearMonth.from(it.dueDate) to it.dueDate }.toSet().size, case)
                assertEquals(now.pending.sortedBy { it.dueDate }, now.pending, case)
                // All that was calculated returns when the payment is deleted.
                val change = paid.charges.firstOrNull { it.id == before.id } ?: continue
                val pays = change.pays.map { row -> change.calculated.firstOrNull { it.dueDate == row.dueDate } ?: row }
                val rest = change.replaced ?: change.left
                val dates = rest.map { it.dueDate }
                assertEquals(before.pending, (pays.filter { it.dueDate !in dates } + rest).sortedBy { it.dueDate }, case)
            }
            assertEquals(book, billed.asCalculated, case)
        }
        assertTrue(seen.size == 5 && seen.values.all { it > 50 }, "$seen")
    }
}
