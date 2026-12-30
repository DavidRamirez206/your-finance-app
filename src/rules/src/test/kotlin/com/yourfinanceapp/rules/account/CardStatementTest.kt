package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** What the user says that a statement asks for, before paying it (BR-ACC-047). */
class CardStatementTest {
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

    /** What is kept when the user says that the statement asks for [amount]. */
    private fun CardBook.statement(amount: Long): CardStatement? = (say(CardBilling.readStatement(this, amount)) as RuleResult.Ok).value
    private fun CardBook.say(billed: Billed?, paid: Billed = Billed(), asked: Long = CardStatement.calculatedMinor(this)) = CardStatement.say(this, billed, asked, paid)
    private fun CardBook.asks(amount: Long): CardBook = CardStatement.into(this, statement(amount))
    private fun CardBook.pay(amount: Long, billed: Billed? = null): CardPaid = (CardPayments.pay(this, CardPay(amount, billed = billed)) as RuleResult.Ok).value
    private fun CardBook.next(n: Int = 0) = payments[n].let { it.amountMinor to it.date.toString() }
    private fun CardPaid.parts() = listOf(transferMinor, interestMinor, lateInterestMinor)
    private fun refused(r: RuleResult<*>) = (r as RuleResult.Rejected).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-ACC-043-01 what the statement asks for is the minimum payment`() {
        val book = visa().asks(52_000_00)
        assertEquals(52_000_00L to "2027-01-05", book.next())
        assertEquals(visa().payments.drop(1), book.payments.drop(1))
        assertEquals(CardCost(449_129_25, 73_232_94, 20_362_19, 0, 502_000_00), book.cost)
        // Less interest than what was calculated, too.
        assertEquals(49_500_00L to 70_732_94L, visa().asks(49_500_00).let { it.next().first to it.cost.expectedInterestMinor })
        // How the payments change with something new is told from it.
        assertEquals(listOf(52_000_00L to 52_000_00L, 50_000_00L to 150_000_00L), book.changes(book.charged(100_000_00, today)).map { it.beforeMinor to it.afterMinor })
    }

    @Test
    fun `AC-ACC-043-02 paying it is paying what the bank charged`() {
        val paid = visa().asks(52_000_00).pay(52_000_00)
        assertEquals(listOf(41_017_41L, 10_982_59L, 0L), paid.parts())
        assertEquals(0L to 0L, paid.missingMinor to paid.aheadMinor)
        // As saying it when it is paid, and nothing of it is left.
        val then = visa().pay(52_000_00, Billed(2_000_00))
        assertEquals(then.charges to then.after, paid.charges to paid.after)
        assertEquals(Billed(2_000_00) to null, paid.said to paid.after.said)
    }

    @Test
    fun `AC-ACC-043-03 a part of it`() {
        val paid = visa().asks(52_000_00).pay(30_000_00)
        assertEquals(listOf(19_017_41L, 10_982_59L, 0L), paid.parts())
        assertEquals(22_000_00L to listOf(22_000_00L to "2027-01-05", 50_000_00L to "2027-02-05"), paid.missingMinor to listOf(paid.after.next(), paid.after.next(1)))
        assertEquals(-430_111_84, paid.after.balanceMinor)
        // The rest leaves the card as paying it at once.
        assertEquals(visa().asks(52_000_00).pay(52_000_00).after.let { it.balanceMinor to it.payments }, paid.after.pay(22_000_00).after.let { it.balanceMinor to it.payments })
    }

    @Test
    fun `AC-ACC-043-04 more than it lowers the debt`() {
        val paid = visa().asks(52_000_00).pay(152_000_00)
        assertEquals(listOf(100_000_00L, 17_790_50L, 0L), listOf(paid.aheadMinor, paid.savedInterestMinor, paid.missingMinor))
        val left = paid.after.charges.single().pending
        assertEquals(7 to 32_209_50L, left.size to left.last().amountMinor)
        assertEquals(visa().pay(150_000_00).after.charges.single().pending, left)
        assertEquals(10_982_59, paid.interestMinor)
    }

    @Test
    fun `AC-ACC-043-05 not even its interest`() {
        val paid = visa().asks(52_000_00).pay(5_000_00)
        assertEquals(listOf(5_000_00L, 0L, 0L), paid.parts())
        assertEquals(47_000_00L to "2027-01-05", paid.after.next())
        assertEquals(Billed() to Billed(2_000_00), paid.said to paid.after.said)
        val later = paid.after.pay(20_000_00)
        assertEquals(listOf(9_017_41L, 10_982_59L, 0L), later.parts())
        assertEquals(27_000_00L to "2027-01-05", later.after.next())
    }

    @Test
    fun `AC-ACC-043-06 only the interest of the month`() {
        val book = visa().asks(8_982_59)
        assertEquals(Billed(0, "laptop"), book.said)
        assertEquals(listOf(8_982_59L to "2027-01-05", 50_000_00L to "2027-02-05"), listOf(book.next(), book.next(1)))
        assertEquals("2027-11-05" to 80_215_53L, book.payments.last().date.toString() to book.cost.expectedInterestMinor)
        val paid = book.pay(8_982_59)
        assertEquals(listOf(0L, 8_982_59L, 0L) to visa().pay(8_982_59, Billed(0, "laptop")).after.charges, paid.parts() to paid.after.charges)
        // A part of it below the interest pays no installment, and what is left is asked for.
        assertEquals(3_982_59L to "2027-01-05", book.pay(5_000_00).after.next())
        // Of every debt, when all of them were charged only that.
        val both = (visa() + advance).asks(11_482_59)
        assertEquals(Billed(0, CardBilling.ALL) to 54_245_16L, both.said to both.next(1).first)
        assertEquals(both.payments.drop(1), both.pay(11_482_59).after.payments)
    }

    @Test
    fun `AC-ACC-043-07 late interest`() {
        val book = visa(day("2027-01-20")).asks(100_410_17)
        assertEquals(Billed(lateInterestMinor = 410_17) to (100_410_17L to "2027-02-05"), book.said to book.next())
        assertEquals(71_232_94L to 500_410_17L, book.cost.let { it.expectedInterestMinor to it.totalMinor })
        // It is paid first, and what is left of it is still asked for.
        val paid = book.pay(200_00)
        assertEquals(listOf(0L, 0L, 200_00L) to 100_210_17L, paid.parts() to paid.missingMinor)
        assertEquals(100_210_17L to Billed(lateInterestMinor = 210_17), paid.after.next().first to paid.after.said)
        val rest = paid.after.pay(100_210_17)
        assertEquals(listOf(82_855_17L, 17_144_83L, 210_17L), rest.parts())
        assertEquals(50_000_00L to null, rest.after.next().first to rest.after.said)
    }

    @Test
    fun `AC-ACC-043-08 what was said before it was overdue is not late interest`() {
        val statement = visa().statement(52_000_00)
        val book = CardStatement.into(visa(day("2027-01-08")), statement)
        assertEquals(52_000_00L to 52_000_00L, book.payments.first().let { it.amountMinor to it.lateMinor })
        val read = CardBilling.read(book, 52_300_00)!!
        assertEquals(BilledAs(Billed(2_000_00, lateInterestMinor = 300_00), Billed(lateInterestMinor = 300_00), everything = false, proposed = true), read)
        assertEquals(listOf(41_017_41L, 10_982_59L, 300_00L), book.pay(52_300_00, read.billed).parts())
        // The same when the user says it again before paying.
        assertEquals(Billed(2_000_00, lateInterestMinor = 300_00), book.statement(52_300_00)!!.billed)
        // Less than what was said is less interest, not late interest.
        assertEquals(Billed(500_00) to Billed(-1_500_00), CardBilling.read(book, 50_500_00)!!.let { it.billed to it.now })
    }

    @Test
    fun `AC-ACC-043-09 everything that is owed`() {
        val book = visa().asks(52_000_00)
        assertEquals(460_111_84, CardPayments.everythingMinor(book))
        val paid = book.pay(460_111_84)
        assertEquals(listOf(449_129_25L, 10_982_59L, 0L), paid.parts())
        assertEquals(0L to emptyList(), paid.after.balanceMinor to paid.after.payments)
        // What the bank asks for besides, to pay it all.
        val more = CardBilling.read(book, 461_000_00)!!
        assertEquals(Triple(Billed(2_888_16), Billed(888_16), true), Triple(more.billed, more.now, more.everything))
    }

    @Test
    fun `AC-ACC-043-10 the next statement`() {
        val statement = visa().statement(52_000_00)
        assertEquals(LocalDate.of(2027, 1, 5), statement!!.on)
        // The day of the cut is still in the statement before it.
        assertEquals(52_000_00L to "2027-01-05", CardStatement.into(visa(day("2027-01-15")), statement).next())
        val next = CardStatement.into(visa(day("2027-01-16")), statement)
        assertEquals(null to (100_000_00L to "2027-02-05"), next.said to next.next())
        // Other days of the card are other statements.
        assertNull(CardStatement.into(visa().copy(cycle = CardCycle(20, 8)), statement).said)
        assertNull(CardStatement.into(visa().copy(cycle = null), statement).said)
    }

    @Test
    fun `AC-ACC-043-11 back to what was calculated`() {
        val book = visa().asks(52_000_00)
        assertEquals(Billed(), CardBilling.readStatement(book, 50_000_00))
        assertNull(book.statement(50_000_00))
        assertNull((book.say(null, asked = 0) as RuleResult.Ok).value)
        assertEquals(visa(), CardStatement.into(visa(), null))
        assertEquals(visa(), book.asCalculated)
    }

    @Test
    fun `AC-ACC-043-12 what a payment keeps of it, to give it back`() {
        val statement = visa(day("2027-01-20")).statement(100_410_17)!!
        fun again(book: CardBook, vararg kept: String?) = CardStatement.into(book.copy(said = null), statement, CardStatement.paidIn(kept.toList(), "visa", CardStatement.dueOn(cycle, book.today)))
        val book = visa(day("2027-01-20")).asks(100_410_17)
        val paid = book.pay(200_00)
        val kept = PrepaidPlan.encode(listOfNotNull(PrepaidPlan.aside("visa", 1), PrepaidPlan.said("visa", statement.on, paid.said.moreInterestMinor, paid.said.lateInterestMinor)))
        assertEquals("visa|1|\nvisa|20000|2027-02-05:0:20000|said", kept)
        // With what it paid, the card is as after paying; without it, as before.
        assertEquals(paid.after, again(paid.after, kept))
        assertEquals(book, again(book, null))
        assertEquals(210_17 - 200_00L, again(book, kept, kept).said!!.lateInterestMinor)
        assertEquals(Billed(), CardStatement.paidIn(listOf(kept), "other", statement.on) + CardStatement.paidIn(listOf(kept), "visa", null))
        // It is of its statement alone, and lowers no plan.
        assertEquals(1L to (0L to 0L), PrepaidPlan.asideIn(kept, "visa") to PrepaidPlan.saidIn(kept, "visa", statement.on.plusMonths(1)))
        assertEquals(emptyList(), PrepaidPlan.lowered(kept))
        assertNull(PrepaidPlan.said("visa", statement.on, 0, 0))
        assertNull(PrepaidPlan.said("visa", null, 1, 0))
        // Said again after a payment, what that payment used comes back with it.
        val part = visa().asks(52_000_00).pay(30_000_00)
        val second = (part.after.say(CardBilling.readStatement(part.after, 22_500_00), part.said) as RuleResult.Ok).value!!
        assertEquals(Billed(2_500_00), second.billed)
        assertEquals(22_500_00L to 52_500_00L, CardStatement.into(part.after, second, part.said).next().first to CardStatement.into(visa(), second).next().first)
    }

    @Test
    fun `AC-ACC-043-13 interest that is of no installment`() {
        val book = card().charged(100_000_00, day("2026-12-14")).asks(102_000_00)
        assertEquals(102_000_00L to 0L, book.next().first to book.cost.expectedInterestMinor)
        val paid = book.pay(1_000_00)
        assertEquals(listOf(0L, 1_000_00L, 0L) to 101_000_00L, paid.parts() to paid.missingMinor)
        assertEquals(101_000_00L to -100_000_00L, paid.after.next().first to paid.after.balanceMinor)
        val rest = paid.after.pay(101_000_00)
        assertEquals(listOf(100_000_00L, 1_000_00L, 0L) to emptyList(), rest.parts() to rest.after.payments)
        // When its installment was paid apart, what the bank charged besides is still asked for.
        val alone = visa().copy(balanceMinor = -408_111_84, charges = listOf(laptop.copy(pending = laptop.pending.drop(1))))
        val left = CardStatement.into(alone, visa().statement(52_000_00))
        assertEquals(listOf(2_000_00L to "2027-01-05", 50_000_00L to "2027-02-05"), listOf(left.next(), left.next(1)))
        assertEquals(listOf(0L, 2_000_00L, 0L) to 50_000_00L, left.pay(2_000_00).let { it.parts() to it.after.next().first })
        assertEquals(Billed(2_000_00), left.saidLeft)
        // Less interest of an installment that is no longer there is nothing, and neither is only its interest.
        for (amount in listOf(49_500_00L, 8_982_59L)) CardStatement.into(alone, visa().statement(amount)).let { assertEquals(null to alone.payments, it.saidLeft to it.payments) }
        // Also when nothing else is owed.
        val nothing = CardStatement.into(card(), CardStatement(day("2027-01-05"), Billed(2_000_00)))
        assertEquals(500_00L to 1_500_00L, nothing.pay(500_00).let { it.interestMinor to it.after.next().first })
        assertEquals(emptyList(), nothing.pay(2_000_00).after.payments)
        // Of what was calculated nothing is left to pay, and the interest that the bank charged can still be said to be another.
        assertEquals(listOf(0L, 0L), listOf(left, nothing).map { CardStatement.calculatedMinor(it) })
        assertEquals(3_000_00L to "2027-01-05", CardStatement.into(left, left.statement(3_000_00)).next())
    }

    @Test
    fun `AC-ACC-043-14 another amount of the bank when it is paid`() {
        val book = visa().asks(52_000_00)
        val read = CardBilling.read(book, 52_500_00)!!
        assertEquals(Billed(2_500_00) to Billed(500_00), read.billed to read.now)
        val more = book.pay(52_500_00, read.billed)
        assertEquals(listOf(41_017_41L, 11_482_59L, 0L) to null, more.parts() to more.after.said)
        // As it was calculated, after all.
        val same = CardBilling.read(book, 50_000_00)!!
        assertEquals(Billed() to Billed(-2_000_00), same.billed to same.now)
        val paid = book.pay(50_000_00, same.billed)
        assertEquals(listOf(41_017_41L, 8_982_59L, 0L) to visa().payments.drop(1), paid.parts() to paid.after.payments)
        // Said to be only the interest, and it was the whole installment.
        val only = visa().asks(8_982_59)
        assertEquals(Billed() to Billed(), CardBilling.read(only, 50_000_00)!!.let { it.billed to it.now })
        assertEquals(visa().payments.drop(1), only.pay(50_000_00, Billed()).after.payments)
        assertEquals(Billed(100_00, "laptop") to Billed(100_00), CardBilling.read(only, 9_082_59)!!.let { it.billed to it.now })
        assertEquals(Billed(0, "laptop") to Billed(0, "laptop"), CardBilling.read(book, 8_982_59)!!.let { it.billed to it.now })
    }

    @Test
    fun `AC-ACC-043-15 what cannot be said`() {
        assertNull(CardBilling.readStatement(visa(), 150_000_00))
        // Everything that is owed is another payment, not what the statement asks for.
        assertNull(CardBilling.readStatement(visa(), 459_000_00))
        assertEquals("BR-ACC-046" to "not_interest", refused(visa().say(Billed(100_000_00))))
        assertEquals("BR-ACC-046" to "not_interest", refused(visa().say(Billed(-8_982_60))))
        assertEquals("BR-ACC-046" to "interest_only", refused(visa().say(Billed(0, "other"))))
        // Late interest needs something overdue.
        assertEquals("BR-ACC-046" to "not_interest", refused(visa().say(Billed(lateInterestMinor = 1_00))))
        assertEquals("BR-ACC-046" to "not_interest", refused(visa(day("2027-01-20")).say(Billed(500_00, lateInterestMinor = -1_00))))
        assertEquals("BR-ACC-047" to "nothing", refused(visa().pay(50_000_00).after.say(Billed(1_00))))
        // What was calculated is not what the user saw, also when they say that it is what the statement asks for.
        for (billed in listOf(Billed(2_000_00), Billed())) assertEquals("BR-ACC-047" to "changed", refused(visa().say(billed, asked = 60_000_00)))
        assertEquals("BR-ACC-047" to "days", refused(visa().copy(cycle = null).say(Billed(1_00))))
    }

    /** Any card and any amount of its statement: it is what the card asks for and, paid in any parts, it adds up to the same. */
    @Test
    fun `BR-ACC-047 whatever the statement asks for, it adds up in any parts`() {
        val random = Random(11)
        val rates = listOf(PlanTerms(BigDecimal.ZERO), purchases, advances, purchases.copy(firstInterestFree = true), PlanTerms(BigDecimal("0.0312"), PlanMethod.CONSTANT_PRINCIPAL))
        val seen = mutableMapOf<String, Int>()
        repeat(4_000) { round ->
            val cycle = CardCycle(random.nextInt(1, 32), random.nextInt(1, 32))
            val today = LocalDate.of(2026, random.nextInt(1, 13), random.nextInt(1, 29))
            var book = CardBook(0, today = today, cycle = cycle, monthlyRate = BigDecimal("0.03"))
            repeat(random.nextInt(1, 4)) { i ->
                val terms = rates.random(random)
                val rows = Amortization.card(random.nextLong(100_00, 900_000_00), random.nextInt(1, 37), terms, today.minusDays(random.nextLong(0, 200)), cycle)
                val due = random.nextInt(0, rows.size)
                book += CardCharge("c$i", rows.size, rows.drop(due), rows.take(due), terms = terms)
            }
            repeat(random.nextInt(0, 2)) { book = book.charged(random.nextLong(1, 200_000_00), today.minusDays(random.nextLong(0, 60))) }
            if (!CardBilling.asks(book)) return@repeat
            val asked = book.asked.first { it.leftMinor > 0 }
            val calculated = book.payments.first().amountMinor
            val amount = when (random.nextInt(3)) {
                0 -> asked.installments.sumOf { it.second.interestMinor }
                1 -> calculated - (asked.installments.randomOrNull(random)?.second?.principalMinor ?: 0)
                else -> calculated + random.nextLong(-30_000_00, 30_000_00)
            }
            if (amount <= 0) return@repeat
            val billed = CardBilling.readStatement(book, amount) ?: return@repeat
            val statement = (book.say(billed) as RuleResult.Ok).value ?: return@repeat
            val said = CardStatement.into(book, statement)
            val case = "$round $book $billed $amount"
            seen.merge(if (billed.interestOnly != null) "interest only" else if (billed.lateInterestMinor > 0) "late" else if (billed.moreInterestMinor > 0) "more" else "less", 1, Int::plus)
            assertEquals(amount, said.payments.first().amountMinor, case)
            assertEquals(book, said.asCalculated, case)
            val whole = said.pay(amount)
            // At once, in parts, and with more than it: the same is recorded of interest and nothing of the statement is left.
            var now = said
            var left = amount
            var interest = 0L
            var late = 0L
            val used = mutableListOf<Billed>()
            while (left > 0) {
                val part = if (used.size > 6) left else random.nextLong(1, left + 1)
                val paid = now.pay(part)
                assertEquals(part, paid.transferMinor + paid.interestMinor + paid.lateInterestMinor, case)
                left -= part
                assertEquals(left, paid.missingMinor, "$part of $case")
                interest += paid.interestMinor + paid.cardInterestMinor
                late += paid.lateInterestMinor
                used += paid.said
                now = paid.after
                // What each payment keeps says the same as what is left.
                assertEquals(now, CardStatement.into(now.copy(said = null), statement, used.reduce(Billed::plus)), case)
                assertEquals(left, if (left > 0) now.payments.first().amountMinor else 0, "$part of $case")
            }
            assertEquals(whole.interestMinor + whole.cardInterestMinor to whole.lateInterestMinor, interest to late, case)
            assertEquals(whole.after.balanceMinor to whole.after.payments, now.balanceMinor to now.payments, case)
            assertEquals(said.payments.drop(1).filter { it.amountMinor > 0 }.map { it.date to it.amountMinor }, now.payments.filter { it.amountMinor > 0 }.map { it.date to it.amountMinor }, case)
            assertTrue(now.said == null || now.said == Billed(0, billed.interestOnly), case)
        }
        assertTrue(seen.size == 4 && seen.values.all { it > 50 }, "$seen")
    }

}
