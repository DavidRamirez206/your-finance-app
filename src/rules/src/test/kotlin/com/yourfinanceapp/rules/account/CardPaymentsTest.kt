package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.card.FeeCharge
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.interest.PrepayMode
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class CardPaymentsTest {
    private val cycle = CardCycle(cutoffDay = 15, paymentDay = 5)
    private val today = LocalDate.of(2026, 12, 20)
    private val purchases = PlanTerms(BigDecimal("0.02"))
    private val advances = PlanTerms(BigDecimal("0.025"))
    private val free = PlanTerms(BigDecimal.ZERO)
    private fun day(text: String) = LocalDate.parse(text)

    private fun charge(id: String, amount: Long, installments: Int, terms: PlanTerms, day: String, paid: Int = 0, cycle: CardCycle? = this.cycle) =
        Amortization.card(amount, installments, terms, day(day), cycle).let { CardCharge(id, it.size, it.drop(paid), it.take(paid), terms = terms) }

    /** 12 installments of 50,000.00, of which 2 are paid: 449,129.25 are owed. */
    private fun laptop(paid: Int = 2) = charge("laptop", 528_767_06, 12, purchases, "2026-10-10", paid)
    private fun advance(paid: Int = 0) = charge("advance", 100_000_00, 36, advances, "2026-12-14", paid)
    private fun card(on: LocalDate = today, cycle: CardCycle? = this.cycle) = CardBook(0, today = on, cycle = cycle)
    private fun visa(on: LocalDate = today, paid: Int = 2) = card(on) + laptop(paid)

    private fun CardBook.pay(amount: Long, mode: PrepayMode = PrepayMode.FEWER, first: String? = null): CardPaid =
        (CardPayments.pay(this, CardPay(amount, mode, first)) as RuleResult.Ok).value.also { sound(it, amount, mode) }
    private fun CardBook.refused(amount: Long, first: String? = null) = (CardPayments.pay(this, CardPay(amount, first = first)) as RuleResult.Rejected).violation.let { it.ruleId to it.detail }
    private fun CardBook.minimum() = payments.first().amountMinor
    private fun CardBook.next() = payments.first().let { it.amountMinor to it.date.toString() }
    private fun CardPaid.of(id: String) = charges.single { it.id == id }
    private fun CardBook.of(id: String) = charges.single { it.id == id }
    /** What leaves the account for the card, for the interest, and the interest that the card pays. */
    private fun CardPaid.parts() = Triple(transferMinor, interestMinor, cardInterestMinor)

    /** Whatever is paid, no money appears or is lost: what was left to pay goes down by what was paid and what was saved. */
    private fun CardBook.sound(paid: CardPaid, amount: Long, mode: PrepayMode) {
        fun CardBook.left() = charges.sumOf { it.leftInterestMinor } - balanceMinor
        assertEquals(amount, paid.transferMinor + paid.interestMinor)
        assertEquals(left() - amount - paid.savedInterestMinor, paid.after.left(), "$this")
        assertEquals(balanceMinor + paid.transferMinor - paid.cardInterestMinor, paid.after.balanceMinor)
        assertEquals(paid.interestMinor + paid.cardInterestMinor, paid.charges.sumOf { it.interestMinor })
        // Paying less each month can cost more than it saves, when the last installment was a small one.
        assertTrue((paid.savedInterestMinor >= 0 || mode == PrepayMode.LOWER) && paid.aheadMinor in 0..amount && minOf(paid.transferMinor, paid.interestMinor, paid.cardInterestMinor) >= 0)
        for (before in charges) {
            val change = paid.charges.firstOrNull { it.id == before.id } ?: continue
            val dates = before.pending.map { it.dueDate }
            assertTrue((change.pays + change.left).all { it.dueDate in dates && it.principalMinor >= 0 && it.interestMinor >= 0 })
            assertEquals((change.pays + change.left).size, (change.pays + change.left).map { it.dueDate }.toSet().size)
            // What it did not pay nor lower stays, and what comes back when it is deleted is what was pending.
            if (change.replaced == null) assertEquals(before.pending, (change.pays + change.left).sortedBy { it.dueDate })
            else assertEquals(before.pending, (change.pays.filter { it.dueDate !in change.replaced!!.map { row -> row.dueDate } } + change.replaced!!).sortedBy { it.dueDate })
        }
    }

    @Test
    fun `AC-ACC-042-01 what it asks for`() {
        val book = visa().charged(100_000_00, day("2026-12-14"))
        val paid = book.pay(book.minimum())
        assertEquals(Triple(141_017_41L, 8_982_59L, 0L), paid.parts())
        assertEquals(PaidCharge("laptop", laptop().pending.take(1), laptop().pending.drop(1)), paid.charges.single())
        assertEquals(-408_111_84, paid.after.balanceMinor)
        assertEquals(50_000_00L to "2027-02-05", paid.after.next())
        assertEquals(listOf(0L, 0L) to emptyList(), listOf(paid.aheadMinor, paid.savedInterestMinor) to paid.order)
        // The payments after it are those that there were.
        assertEquals(book.payments.drop(1), paid.after.payments)
        assertEquals(71_232_94, paid.after.cost.expectedInterestMinor)
    }

    @Test
    fun `AC-ACC-042-02 several debts in one payment`() {
        val book = visa().charged(100_000_00, day("2026-12-14")) + advance()
        assertEquals(154_245_16, book.minimum())
        val paid = book.pay(154_245_16)
        assertEquals(Triple(142_762_57L, 11_482_59L, 0L), paid.parts())
        assertEquals(listOf("advance" to "2027-01-05", "laptop" to "2027-01-05"), paid.charges.map { it.id to it.pays.single().dueDate.toString() })
        assertEquals(listOf(35, 9), paid.charges.map { it.left.size })
    }

    @Test
    fun `AC-ACC-042-03 everything today`() {
        val book = visa().charged(30_000_00, day("2026-12-16"))
        assertEquals(488_111_84, CardPayments.everythingMinor(book))
        val paid = book.pay(488_111_84)
        assertEquals(41_888_16, paid.savedInterestMinor)
        // What it paid of the purchase made after the cut.
        assertEquals(CardBook(0, emptyList(), CardPeriod(chargedMinor = 30_000_00, enteredMinor = 30_000_00), cycle = cycle, today = today), paid.after)
        assertEquals(emptyList(), paid.after.payments)
        assertEquals(CardCost(0, 0, 0, 0, 0), paid.after.cost)
        assertEquals(laptop().pending.drop(1), paid.of("laptop").replaced)
        // On the last day of the payment it is the same, and once the next statement is cut it has its interest too.
        assertEquals(488_111_84, CardPayments.everythingMinor(book.copy(today = day("2027-01-05"))))
        assertEquals(488_111_84 + 8_162_24, CardPayments.everythingMinor(book.copy(today = day("2027-01-16"))))
    }

    @Test
    fun `AC-ACC-042-04 more, to finish sooner`() {
        val paid = visa().pay(150_000_00)
        assertEquals(100_000_00, paid.aheadMinor)
        assertEquals(17_790_50, paid.savedInterestMinor)
        assertEquals(listOf("laptop"), paid.order, "a single debt can go down")
        assertEquals(List(6) { 50_000_00L } + 32_209_50L, paid.of("laptop").left.map { it.amountMinor })
        assertEquals(50_000_00L to "2027-02-05", paid.after.next())
        // As in FR-ACC-035, the interest expected stays and what is left to pay goes down.
        assertEquals(CardCost(308_111_84, 71_232_94, 29_344_78, 17_790_50, 332_209_50), paid.after.cost)
        assertEquals(Triple(141_017_41L, 8_982_59L, 0L), paid.parts())
    }

    @Test
    fun `AC-ACC-042-05 more, to pay less each month`() {
        val paid = visa().pay(150_000_00, PrepayMode.LOWER)
        assertEquals(10_263_88, paid.savedInterestMinor)
        assertEquals(List(8) { 37_748_46L } + 37_748_44L, paid.of("laptop").left.map { it.amountMinor })
        assertEquals(37_748_46L to "2027-02-05", paid.after.next())
    }

    @Test
    fun `AC-ACC-042-06 the highest rate first`() {
        val paid = (visa() + advance()).pay(204_245_16)
        assertEquals(150_000_00, paid.aheadMinor)
        assertEquals(60_188_53, paid.savedInterestMinor)
        assertEquals(emptyList(), paid.of("advance").left)
        assertEquals(98_254_84, paid.of("advance").replaced!!.sumOf { it.principalMinor })
        assertEquals(List(7) { 50_000_00L } + 38_391_90L, paid.of("laptop").left.map { it.amountMinor })
        assertEquals(listOf("laptop"), paid.after.charges.map { it.id })
        assertEquals(listOf("advance", "laptop"), paid.order)
    }

    @Test
    fun `AC-ACC-042-07 the debt the user says`() {
        val book = visa() + advance()
        val paid = book.pay(204_245_16, first = "laptop")
        assertEquals(24_730_19, paid.savedInterestMinor)
        assertEquals(List(5) { 50_000_00L } + 25_269_81L, paid.of("laptop").left.map { it.amountMinor })
        assertEquals(35, paid.of("advance").left.size)
        assertNull(paid.of("advance").replaced)
        assertEquals(listOf("laptop", "advance"), paid.order)
        // What the first one does not need goes to the next one.
        val both = book.pay(54_245_16L + 408_111_84 + 50_000_00, first = "laptop")
        assertEquals(emptyList(), both.of("laptop").left)
        assertEquals(48_254_84, both.of("advance").left.sumOf { it.principalMinor })
        assertEquals(CardPayments.RULE to "debt", book.refused(204_245_16, first = "other"))
    }

    @Test
    fun `AC-ACC-042-08 equal rates`() {
        val book = visa() + charge("a phone", 100_000_00, 3, purchases, "2026-12-14")
        assertEquals(84_675_47, book.minimum())
        val paid = book.pay(134_675_47)
        assertEquals(9_563_35, paid.savedInterestMinor)
        assertEquals(List(7) { 50_000_00L } + 40_436_65L, paid.of("laptop").left.map { it.amountMinor })
        assertEquals(1_679_91, book.pay(134_675_47, first = "a phone").savedInterestMinor)
        // Two that end together: always the same one, whatever order they are in.
        val twins = listOf(charge("b", 100_000_00, 3, purchases, "2026-12-14"), charge("a", 100_000_00, 3, purchases, "2026-12-14"))
        for (order in listOf(twins, twins.reversed())) assertEquals("a", order.fold(card()) { book, it -> book + it }.pay(80_000_00).charges.single { it.replaced != null }.id)
    }

    @Test
    fun `AC-ACC-042-09 what has no installments`() {
        val book = visa().charged(100_000_00, day("2026-12-16"))
        assertEquals(150_000_00L to "2027-02-05", book.pay(150_000_00).after.next())
        val chosen = book.pay(150_000_00, first = CardPayments.REST)
        assertEquals(50_000_00L to "2027-02-05", chosen.after.next())
        assertEquals(0, chosen.savedInterestMinor)
        assertNull(chosen.of("laptop").replaced)
        assertEquals(listOf(CardPayments.REST, "laptop"), chosen.order)
        // It goes before what is free of interest, and after what has it.
        val mixed = card().charged(100_000_00, day("2026-12-16")) + charge("desk", 120_000_00, 12, free, "2026-12-14")
        val paid = mixed.pay(60_000_00)
        assertEquals(50_000_00, paid.after.withoutInstallmentsMinor)
        assertEquals(110_000_00, paid.after.of("desk").owedMinor)
        assertEquals(60_000_00, mixed.pay(60_000_00, first = "desk").after.of("desk").owedMinor)
        // What has no installments and was asked for cannot go down any more.
        assertEquals(listOf("desk"), (card().charged(100_000_00, day("2026-12-14")) + charge("desk", 120_000_00, 12, free, "2026-12-14")).pay(140_000_00).order)
    }

    @Test
    fun `AC-ACC-042-10 the first payment without interest`() {
        val grace = purchases.copy(firstInterestFree = true)
        fun book(paid: Int) = card() + charge("desk", 600_000_00, 6, grace, "2026-12-14", paid)
        assertEquals(600_000_00, CardPayments.everythingMinor(book(0)))
        assertEquals(Triple(600_000_00L, 0L, 0L), book(0).pay(600_000_00).parts())
        assertEquals(516_884_51, CardPayments.everythingMinor(book(1)))
        val after = book(1).pay(516_884_51)
        assertEquals(Triple(504_884_51L, 12_000_00L, 0L), after.parts())
        assertEquals(emptyList(), after.after.charges)
        // It is the only thing of the next installment that is paid; the rest of it comes back with what was replaced.
        assertEquals(Installment(2, day("2027-02-05"), 0, 12_000_00), after.of("desk").pays.single())
        // Lowering only part of it, in the first payment or later, leaves the interest that was waiting where it was.
        for (paid in 0..1) {
            val book = book(paid); val asked = if (paid == 0) 95_115_49L else 0
            val left = book.pay(asked + 200_000_00).of("desk").left
            assertEquals(304_884_51, left.sumOf { it.principalMinor })
            assertEquals(12_000_00 + 6_097_69, left.first().interestMinor)
        }
        // All the principal without that interest: it is still owed, and what does not cover it whole stays in favor.
        val short = book(1).pay(510_884_51)
        assertEquals(listOf(Installment(2, day("2027-02-05"), 0, 12_000_00)), short.of("desk").left)
        assertEquals(listOf(6_000_00L, 6_000_00L), listOf(short.after.inFavorMinor, short.after.minimum()))
    }

    @Test
    fun `AC-ACC-042-11 something overdue`() {
        val book = visa(on = day("2027-01-20"))
        val paid = book.pay(100_000_00)
        assertEquals(Triple(82_855_17L, 17_144_83L, 0L), paid.parts())
        assertEquals(listOf("2027-01-05", "2027-02-05"), paid.of("laptop").pays.map { it.dueDate.toString() })
        assertEquals(366_274_08, paid.after.cost.owedMinor)
        assertEquals(50_000_00L to "2027-03-05", paid.after.next())
        // It is covered before anything is paid ahead.
        assertEquals(20_000_00, book.pay(120_000_00).aheadMinor)
    }

    @Test
    fun `AC-ACC-042-12 the statement was already paid`() {
        val book = visa(paid = 3)
        assertEquals(50_000_00L to "2027-02-05", book.next())
        val early = book.pay(50_000_00)
        assertEquals(Triple(41_837_76L, 8_162_24L, 0L), early.parts())
        assertEquals(50_000_00L to "2027-03-05", early.after.next())
        val lower = book.pay(100_000_00)
        assertEquals(Triple(100_000_00L, 0L, 0L), lower.parts())
        assertEquals(308_111_84, lower.after.cost.owedMinor)
        assertEquals(50_000_00L to "2027-02-05", lower.after.next())
        assertEquals(17_790_50, lower.savedInterestMinor)
        // Less than the next payment lowers the debt too, and everything today has no interest.
        assertEquals(30_000_00, book.pay(30_000_00).aheadMinor)
        assertEquals(408_111_84, CardPayments.everythingMinor(book))
        assertEquals(Triple(408_111_84L, 0L, 0L), book.pay(408_111_84).parts())
    }

    @Test
    fun `AC-ACC-042-13 money in favor`() {
        fun book(favor: Long) = visa().let { it.copy(balanceMinor = it.balanceMinor + favor) }
        val some = book(30_000_00).pay(20_000_00)
        assertEquals(Triple(11_017_41L, 8_982_59L, 0L), some.parts())
        val more = book(45_000_00).pay(5_000_00)
        assertEquals(Triple(0L, 5_000_00L, 3_982_59L), more.parts())
        for (paid in listOf(some, more)) {
            assertEquals(-408_111_84, paid.after.balanceMinor)
            assertEquals(50_000_00L to "2027-02-05", paid.after.next())
        }
        // What covers a whole payment is used with the next one, or with what is paid ahead.
        val whole = book(60_000_00)
        assertEquals(40_000_00L to "2027-02-05", whole.next())
        assertEquals(2, whole.pay(40_000_00).of("laptop").pays.size)
        val ahead = whole.pay(100_000_00)
        assertEquals(listOf("2027-01-05"), ahead.of("laptop").pays.map { it.dueDate.toString() })
        assertEquals(listOf(10_000_00L, 308_111_84L), listOf(ahead.after.inFavorMinor, ahead.after.of("laptop").owedMinor))
        // Everything uses it all.
        assertEquals(398_111_84, CardPayments.everythingMinor(whole))
        assertEquals(CardCost(0, 0, 0, 0, 0), whole.pay(398_111_84).after.cost)
    }

    @Test
    fun `AC-ACC-042-14 the handling fee`() {
        val fee = FeeCharge("f", day("2026-12-12"), 20_000_00)
        val book = visa().copy(fees = listOf(fee))
        val paid = book.pay(book.minimum())
        assertEquals(Triple(61_017_41L, 8_982_59L, 0L), paid.parts())
        assertEquals(50_000_00L to "2027-02-05", paid.after.next())
        assertEquals(20_000_00, paid.after.inFavorMinor)
        // It is recorded later, on the card.
        val recorded = paid.after.copy(balanceMinor = paid.after.balanceMinor - fee.amountMinor, fees = emptyList())
        assertEquals(50_000_00L to "2027-02-05", recorded.next())
        assertEquals(408_111_84, recorded.cost.owedMinor)
        // Only the fee, of a card that owes nothing else.
        val only = card().copy(fees = listOf(fee)).pay(20_000_00)
        assertEquals(Triple(20_000_00L, 0L, 0L), only.parts())
        assertEquals(20_000_00, only.after.balanceMinor)
        assertEquals(CardPayments.RULE to "nothing", only.after.refused(1))
        // What is kept for it is not used to pay everything.
        assertEquals(478_111_84, CardPayments.everythingMinor(book))
        assertEquals(20_000_00, book.pay(478_111_84).after.balanceMinor)
    }

    @Test
    fun `AC-ACC-042-16 more than everything`() {
        val paid = visa().pay(500_000_00)
        assertEquals(emptyList(), paid.after.charges)
        assertEquals(41_888_16, paid.after.balanceMinor)
        assertEquals(408_111_84, paid.aheadMinor)
        assertEquals(emptyList(), paid.after.payments)
    }

    @Test
    fun `AC-ACC-042-18 what is not recorded`() {
        assertEquals("BR-TRX-001", visa().refused(0).first)
        assertEquals("BR-TRX-001", visa().refused(1_000_000_000_00).first)
        assertEquals(CardPayments.RULE to "nothing", card().refused(1))
        assertEquals(CardPayments.RULE to "nothing", card().copy(balanceMinor = 10_000_00).refused(1))
        // A plan whose way of charging the device does not know can be paid, but not lowered.
        val unknown = card() + laptop().copy(terms = null)
        assertEquals(1, unknown.pay(50_000_00).charges.size)
        assertEquals(CardPayments.RULE to "terms", unknown.refused(60_000_00))
    }

    @Test
    fun `BR-ACC-044 a card without its days`() {
        val book = card(cycle = null) + charge("a", 120_000_00, 12, free, "2026-11-28", cycle = null) + charge("b", 60_000_00, 6, purchases, "2026-12-10", cycle = null)
        val asked = book.charged(5_000_00, today)
        // Its first payment has what is due in the month that starts with its first installment.
        assertEquals(10_000_00 + 10_711_55 + 5_000_00, asked.minimum())
        val paid = asked.pay(asked.minimum())
        assertEquals(listOf("2026-12-28", "2027-01-10"), paid.charges.map { it.pays.single().dueDate.toString() })
        assertEquals(1, asked.pay(asked.minimum() - 1).run { assertEquals(paid.charges, charges); after.withoutInstallmentsMinor })
        // And beyond it, it is paid ahead: always first the one that has interest.
        assertEquals("b", asked.pay(asked.minimum() + 1_000_00).charges.single { it.replaced != null }.id)
    }

    @Test
    fun `BR-ACC-044 two payments charged by closed statements`() {
        // Cut on 15 and paid on 5 until 2026-12-28, when the card was changed to be cut on 25 and paid on 10.
        val moved = CardCycle(cutoffDay = 25, paymentDay = 10)
        val old = laptop().let { it.copy(pending = it.pending.take(1) + it.pending.drop(1).map { row -> row.copy(dueDate = CardCycle.on(java.time.YearMonth.from(row.dueDate), 10)) }) }
        val book = CardBook(-30_000_00, today = day("2026-12-28"), cycle = moved) + old
        assertEquals(listOf(80_000_00L to "2027-01-05"), book.payments.take(1).map { it.amountMinor to it.date.toString() })
        val later = CardBook(-30_000_00, today = day("2027-01-26"), cycle = moved) + old.copy(pending = old.pending.drop(1), paid = old.paid + old.pending.first())
        assertEquals(80_000_00L to "2027-02-10", later.next())
        assertEquals(30_000_00, later.pay(50_000_00).missingMinor)
        assertEquals(20_000_00, later.pay(100_000_00).aheadMinor)
    }

    @Test
    fun `BR-ACC-044 two payments ahead are the same as one of both`() {
        val book = visa(paid = 3) + advance(paid = 1)
        for (mode in PrepayMode.entries) {
            val once = book.pay(200_000_00, mode)
            val twice = book.pay(120_000_00, mode).after.pay(80_000_00, mode)
            assertEquals(once.after.charges.map { it.pending }, twice.after.charges.map { it.pending })
            assertEquals(once.after.cost, twice.after.cost)
        }
        // Everything, also after a payment ahead.
        val after = book.pay(120_000_00).after
        assertEquals(CardPayments.everythingMinor(book) - 120_000_00, CardPayments.everythingMinor(after))
    }

    @Test
    fun `BR-ACC-045 a payment says what it paid in the same order wherever it is recorded`() {
        val book = visa() + advance(); val turned = book.copy(charges = book.charges.reversed())
        for (amount in listOf(book.minimum(), book.minimum() + 60_000_00, 30_000_00, CardPayments.everythingMinor(book))) {
            assertEquals(book.pay(amount).charges, turned.pay(amount).charges)
            assertEquals(listOf("advance", "laptop"), turned.pay(amount).charges.map { it.id })
        }
    }

    @Test
    fun `BR-ACC-045 what several plans had is kept together`() {
        val plans = listOf(PrepaidPlan("p", 50_000_00, laptop().pending.mapIndexed { i, it -> it.copy(number = i + 1) }), PrepaidPlan("q", 1, listOf(Installment(1, today, 0, 12_000_00, 5))))
        assertEquals(plans, PrepaidPlan.decode(PrepaidPlan.encode(plans)))
        assertEquals(plans.take(1), PrepaidPlan.decode(plans.first().encode()))
        assertNull(PrepaidPlan.encode(emptyList()))
        assertEquals(emptyList(), PrepaidPlan.decode(plans.first().encode() + "\nother"))
        // What it put in the card aside from them, which can be less than nothing, and what was missing of the last ones.
        val aside = plans + listOfNotNull(PrepaidPlan.aside("card", -20_000_00), PrepaidPlan.aside("card", 0), PrepaidPlan.unpaid("card", today, 7_000_00))
        assertEquals(aside, PrepaidPlan.decode(PrepaidPlan.encode(aside)))
        assertEquals(listOf(listOf(today to 7_000_00L), emptyList(), emptyList()), listOf(PrepaidPlan.unpaidIn(PrepaidPlan.encode(aside), "card"), PrepaidPlan.unpaidIn(PrepaidPlan.encode(aside), "p"), PrepaidPlan.unpaidIn(null, "card")))
        assertEquals(plans.map { it.paymentId }, PrepaidPlan.lowered(PrepaidPlan.encode(aside)).map { it.paymentId })
        assertEquals(listOf(-20_000_00L, 0L, 0L), listOf(PrepaidPlan.asideIn(PrepaidPlan.encode(aside), "card"), PrepaidPlan.asideIn(PrepaidPlan.encode(plans), "card"), PrepaidPlan.asideIn(null, "card")))
        assertEquals(4, listOf(CardPaymentIds.transfer("p"), CardPaymentIds.interest("p"), CardPaymentIds.cardInterest("p"), CardPaymentIds.interest("q")).toSet().size)
        assertEquals(CardPaymentIds.transfer("p"), CardPaymentIds.transfer("p"))
    }

    @Test
    fun `AC-ACC-042-21 less than what it asks for`() {
        val paid = visa().pay(30_000_00)
        assertEquals(Triple(21_017_41L, 8_982_59L, 0L), paid.parts())
        assertEquals(PaidCharge("laptop", laptop().pending.take(1), laptop().pending.drop(1)), paid.charges.single())
        assertEquals(listOf(20_000_00L, 0L) to emptyList(), listOf(paid.missingMinor, paid.aheadMinor) to paid.order)
        assertEquals(listOf(20_000_00L to "2027-01-05", 50_000_00L to "2027-02-05"), paid.after.payments.take(2).map { it.amountMinor to it.date.toString() })
        assertEquals(-428_111_84, paid.after.balanceMinor)
        assertEquals(20_000_00, paid.after.withoutInstallmentsMinor)
        assertEquals(listOf(71_232_94L, 29_344_78L, 0L), paid.after.cost.run { listOf(expectedInterestMinor, paidInterestMinor, savedInterestMinor) })
    }

    @Test
    fun `AC-ACC-042-22 what is missing goes with the next payment`() {
        val later = visa().pay(30_000_00).after.copy(today = day("2027-01-20"))
        assertEquals(70_000_00L to "2027-02-05", later.next())
        val paid = later.pay(70_000_00)
        assertEquals(Triple(61_837_76L, 8_162_24L, 0L), paid.parts())
        assertEquals(-366_274_08, paid.after.balanceMinor)
        assertEquals(50_000_00L to "2027-03-05", paid.after.next())
    }

    @Test
    fun `AC-ACC-042-23 not even the interest`() {
        val little = visa().pay(5_000_00)
        assertEquals(Triple(5_000_00L, 0L, 0L), little.parts())
        assertEquals(emptyList(), little.charges)
        assertEquals(45_000_00L to "2027-01-05", little.after.next())
        assertEquals(20_362_19, little.after.cost.paidInterestMinor)
        val more = little.after.pay(10_000_00)
        assertEquals(Triple(1_017_41L, 8_982_59L, 0L), more.parts())
        assertEquals(1, more.charges.single().pays.size)
        assertEquals(35_000_00L to "2027-01-05", more.after.next())
    }

    @Test
    fun `AC-ACC-042-24 several debts and the handling fee`() {
        val book = (card() + charge("a", 600_000_00, 6, purchases, "2026-12-10") + charge("b", 400_000_00, 36, advances, "2026-12-14"))
            .charged(300_000_00, day("2026-12-12")).copy(fees = listOf(FeeCharge("fee", day("2026-12-12"), 25_000_00)))
        assertEquals(449_096_12L to "2027-01-05", book.next())
        val paid = book.pay(200_000_00)
        assertEquals(Triple(178_000_00L, 22_000_00L, 0L), paid.parts())
        assertEquals(listOf("a" to 1, "b" to 1), paid.charges.map { it.id to it.pays.size })
        assertEquals(249_096_12, paid.missingMinor)
        assertEquals(249_096_12L to "2027-01-05", paid.after.next())
        assertEquals(373_192_24L to "2027-02-05", paid.after.copy(today = day("2027-01-20")).next())
        // Once the fee is recorded, it asks for the same.
        val recorded = paid.after.charged(25_000_00, day("2026-12-12")).copy(fees = emptyList())
        assertEquals(paid.after.payments.map { it.amountMinor }, recorded.payments.map { it.amountMinor })
    }

    @Test
    fun `AC-ACC-042-25 less than what is overdue and what was charged later`() {
        val book = visa(day("2027-01-20"))
        val january = book.pay(50_000_00)
        assertEquals(Triple(41_017_41L, 8_982_59L, 0L), january.parts())
        assertEquals(laptop().pending.take(1), january.of("laptop").pays)
        assertEquals(50_000_00L to "2027-02-05", january.after.next())
        assertEquals(0, january.after.withoutInstallmentsMinor)
        val both = book.pay(60_000_00)
        assertEquals(Triple(42_855_17L, 17_144_83L, 0L), both.parts())
        assertEquals(laptop().pending.take(2), both.of("laptop").pays)
        assertEquals(40_000_00L to "2027-02-05", both.after.next())
    }

    @Test
    fun `AC-ACC-042-41 less than what is overdue without installments`() {
        val book = visa(day("2027-01-20")).charged(100_000_00, day("2026-12-14"))
        assertEquals(CardPayment(day("2027-02-05"), 200_000_00, lateMinor = 150_000_00), book.payments.first())
        val paid = book.pay(120_000_00)
        assertEquals(laptop().pending.take(1), paid.of("laptop").pays)
        assertEquals(CardPayment(day("2027-02-05"), 80_000_00, lateMinor = 30_000_00), paid.after.payments.first())
        assertEquals(listOf(80_000_00L, 70_000_00L), listOf(paid.missingMinor, paid.asideMinor))
        assertNull(paid.unpaid)
        // With the rest of what was overdue, the installment of February is next, and what is missing of it is not late.
        val more = book.pay(160_000_00)
        assertEquals(laptop().pending.take(2), more.of("laptop").pays)
        assertEquals(CardPayment(day("2027-02-05"), 40_000_00), more.after.payments.first())
        assertEquals(Unpaid(day("2027-02-05"), 40_000_00) to 100_000_00L, more.unpaid to more.asideMinor)
        // In two parts, the same.
        assertEquals(more.after, paid.after.pay(40_000_00).after)
    }

    @Test
    fun `AC-ACC-042-42 what is missing of something overdue`() {
        val book = visa(day("2027-01-20"))
        val paid = book.pay(30_000_00)
        assertEquals(laptop().pending.take(1), paid.of("laptop").pays)
        assertEquals(Unpaid(day("2027-01-05"), 20_000_00) to 0L, paid.unpaid to paid.asideMinor)
        assertEquals(CardPayment(day("2027-02-05"), 70_000_00, lateMinor = 20_000_00), paid.after.payments.first())
        val transfer = paid.after.run { copy(balanceMinor = balanceMinor + 5_000_00, afterCut = afterCut.copy(enteredMinor = afterCut.enteredMinor + 5_000_00)) }
        assertEquals(CardPayment(day("2027-02-05"), 65_000_00, lateMinor = 15_000_00), transfer.payments.first())
        // What is paid next covers it before the installment of February.
        val next = transfer.pay(25_000_00)
        assertEquals(laptop().pending.drop(1).take(1), next.of("laptop").pays)
        assertEquals(CardPayment(day("2027-02-05"), 40_000_00), next.after.payments.first())
        assertEquals(listOf(Unpaid(day("2027-01-05"), 20_000_00), Unpaid(day("2027-02-05"), 40_000_00)), next.after.afterCut.unpaid)
        // Once another statement closes, what was missing keeps its date.
        val closed = next.after.copy(today = day("2027-02-20"), statement = next.after.afterCut, afterCut = CardPeriod())
        assertEquals(CardPayment(day("2027-03-05"), 90_000_00, lateMinor = 40_000_00), closed.payments.first())
    }

    @Test
    fun `AC-ACC-042-28 something bought after the cut keeps its own payment`() {
        val book = visa().charged(100_000_00, day("2026-12-16")).copy(fees = listOf(FeeCharge("fee", day("2026-12-12"), 20_000_00)))
        val whole = book.pay(70_000_00)
        assertEquals(20_000_00, whole.asideMinor)
        assertEquals(150_000_00L to "2027-02-05", whole.after.next())
        // Recorded later, the fee was already paid: with the date it had, or with that day.
        val recorded = whole.after.copy(fees = emptyList())
        for (on in listOf("2026-12-12", "2026-12-20")) assertEquals(150_000_00L to "2027-02-05", recorded.charged(20_000_00, day(on)).next())
        val little = book.pay(5_000_00)
        assertEquals(listOf(65_000_00L to "2027-01-05", 150_000_00L to "2027-02-05"), little.after.payments.take(2).map { it.amountMinor to it.date.toString() })
        // Once the next statement closes, it is all in it: what is missing, the installment and what was bought.
        assertEquals(215_000_00L to "2027-02-05", little.after.copy(today = day("2027-01-20"), statement = little.after.afterCut, afterCut = CardPeriod(), fees = listOf(FeeCharge("fee", day("2026-12-12"), 20_000_00))).next())
        // What was paid for it and could not be for anything else is not offered as a debt again.
        val dinner = visa(paid = 3).charged(100_000_00, day("2026-12-16")).pay(100_000_00, first = CardPayments.REST).after
        assertEquals(50_000_00L to "2027-02-05", dinner.next())
        assertEquals(listOf("laptop"), dinner.pay(150_000_00).order)
    }

    @Test
    fun `BR-ACC-044 less than what it asks for, with money in favor`() {
        // 30,000.00 of the 50,000.00 were there already: with 10,000.00 more, 10,000.00 are missing.
        val paid = visa().copy(balanceMinor = -419_129_25).pay(10_000_00)
        assertEquals(Triple(1_017_41L, 8_982_59L, 0L), paid.parts())
        assertEquals(10_000_00L to "2027-01-05", paid.after.next())
        // And when what is paid does not reach the interest that both of them do, the rest of it is an expense on the card.
        val less = visa().copy(balanceMinor = -419_129_25).pay(1_000_00)
        assertEquals(Triple(0L, 1_000_00L, 7_982_59L), less.parts())
        assertEquals(19_000_00L to "2027-01-05", less.after.next())
    }

    @Test
    fun `BR-ACC-044 what has no installments is covered last`() {
        val book = visa().charged(100_000_00, day("2026-12-14"))
        val paid = book.pay(80_000_00)
        assertEquals(Triple(71_017_41L, 8_982_59L, 0L), paid.parts())
        assertEquals(70_000_00L to 70_000_00L, paid.missingMinor to paid.after.withoutInstallmentsMinor)
        // Without any installment, it is only a transfer.
        val single = card().charged(100_000_00, day("2026-12-14")).pay(40_000_00)
        assertEquals(Triple(40_000_00L, 0L, 0L), single.parts())
        assertEquals(60_000_00L to "2027-01-05", single.after.next())
    }

    /** Any card, on any day, and any amount: [sound] checks each payment. */
    @Test
    fun `BR-ACC-044 whatever is owed and paid, it adds up`() {
        val random = Random(42)
        val rates = listOf(free, purchases, advances, purchases.copy(firstInterestFree = true), PlanTerms(BigDecimal("0.0312"), com.yourfinanceapp.rules.interest.PlanMethod.CONSTANT_PRINCIPAL))
        var paidWhole = 0
        var paidInPart = 0
        repeat(3_000) { round ->
            val cycle = if (random.nextInt(4) == 0) null else CardCycle(random.nextInt(1, 32), random.nextInt(1, 32))
            val today = LocalDate.of(2026, random.nextInt(1, 13), random.nextInt(1, 29))
            var book = CardBook(0, today = today, cycle = cycle)
            repeat(random.nextInt(0, 5)) { i ->
                val bought = today.minusDays(random.nextLong(0, 200))
                val plan = Amortization.card(random.nextLong(1_00, 900_000_00), random.nextInt(1, 37), rates.random(random), bought, cycle)
                val terms = rates.random(random)
                val rows = Amortization.card(plan.sumOf { it.principalMinor }, plan.size, terms, bought, cycle)
                val due = random.nextInt(0, rows.size)
                book += CardCharge("c$i", rows.size, rows.drop(due), rows.take(due), terms = terms)
            }
            repeat(random.nextInt(0, 3)) { book = book.charged(random.nextLong(1, 200_000_00), today.minusDays(random.nextLong(0, 60))) }
            if (random.nextInt(4) == 0) random.nextLong(1, 300_000_00).let { entered ->
                val on = random.nextInt(3)
                fun CardPeriod.with(day: Int) = if (on == day) copy(enteredMinor = enteredMinor + entered) else this
                book = book.copy(balanceMinor = book.balanceMinor + entered, afterCut = book.afterCut.with(0), statement = book.statement.with(1))
            }
            if (random.nextInt(4) == 0 && book.withoutInstallmentsMinor > 0) {
                val rows = Amortization.card(random.nextLong(1, book.withoutInstallmentsMinor + 1), random.nextInt(1, 20), free, today, cycle)
                book = book.deferred(CardCharge("rest", rows.size, rows, terms = free))
            }
            if (random.nextInt(4) == 0) book = book.copy(cycleSince = today.minusDays(random.nextLong(0, 60)))
            if (random.nextInt(4) == 0) book = book.copy(fees = listOf(FeeCharge("f", today.minusDays(random.nextLong(-20, 60)), random.nextLong(1, 50_000_00))))
            var steps = 0
            while (book.payments.isNotEmpty() && steps++ < 6) {
                val minimum = book.minimum(); val everything = CardPayments.everythingMinor(book)
                val amount = when (random.nextInt(5)) {
                    0 -> minimum; 1 -> everything; 2 -> minimum + random.nextLong(1, 100_000_00); 3 -> random.nextLong(1, minimum + 1); else -> everything + random.nextLong(1, 10_000_00)
                }
                if (amount <= 0) break
                val said = CardPay(amount, PrepayMode.entries.random(random), (book.charges.map { it.id } + CardPayments.REST + null).random(random))
                val paid = (CardPayments.pay(book, said) as RuleResult.Ok).value
                book.sound(paid, amount, said.mode)
                val charged = cycle == null || book.asked.any { it.month <= 0 && it.leftMinor > 0 }
                if (charged && amount < minimum) {
                    paidInPart++
                    // It lowers nothing ahead, and what is missing is still asked for.
                    assertEquals(minimum - amount to 0L, paid.missingMinor to paid.aheadMinor, "$round $book $said")
                    assertTrue(paid.charges.all { it.replaced == null })
                    if (cycle != null) {
                        assertEquals(minimum - amount, paid.after.minimum())
                        // In parts it is as at once.
                        val (whole, rest) = book.pay(minimum).after to paid.after.pay(minimum - amount).after
                        assertEquals(whole.balanceMinor to whole.charges, rest.balanceMinor to rest.charges)
                        assertEquals(whole.payments, rest.payments)
                    }
                } else assertEquals(0, paid.missingMinor)
                // What comes after the payment of the closed statement is as it was; a card that owes nothing has none (BR-ACC-038).
                if (charged && amount == minimum && cycle != null && paid.after.cost.totalMinor > 0) assertEquals(book.payments.drop(1).filter { it.amountMinor > 0 }, paid.after.payments.filter { it.amountMinor > 0 }, "$round $book $said")
                if (amount >= everything && amount != minimum) {
                    paidWhole++
                    assertEquals(emptyList(), paid.after.charges, "$round $book $said")
                    assertEquals(0, paid.after.withoutInstallmentsMinor)
                }
                book = paid.after
            }
        }
        assertTrue(paidWhole > 500 && paidInPart > 500)
    }
}
