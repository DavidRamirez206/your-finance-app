package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** How a bank charges, seen in what it asks for (FR-ACC-044, BR-ACC-048). */
class ShownChargingTest {
    private val cycle = CardCycle(cutoffDay = 15, paymentDay = 5)
    private val today = LocalDate.of(2026, 12, 20)
    private val purchases = PlanTerms(BigDecimal("0.02"))
    private val advances = PlanTerms(BigDecimal("0.025"))
    private val down = CardCharging(PlanMethod.CONSTANT_PRINCIPAL)

    /** A card with its plans, as the app reads it. */
    private inner class Card(val book: CardBook, val charging: CardCharging, val plans: Map<String, PlanInCourse>) {
        fun shows(amount: Long) = ShownCharging.of(amount, book, charging, plans)
        /** It once the user accepted what it was shown. */
        fun accepting(shown: ShownCharging) = Card(shown.book, shown.charging, plans.mapValues { it.value.charged(shown.charging) })
        fun next() = book.payments.first().let { it.amountMinor to it.date.toString() }
    }

    private fun card(charging: CardCharging = CardCharging(), vararg used: Triple<String, CardUse, List<Any>>, on: LocalDate = today): Card {
        var book = CardBook(0, today = on, cycle = cycle, monthlyRate = advances.monthlyRate)
        val plans = used.associate { (id, use, values) ->
            val (amount, installments, day, paid) = values
            val terms = charging.terms((if (use == CardUse.ADVANCE) advances else purchases).monthlyRate, use == CardUse.ADVANCE)
            val rows = Amortization.card(amount as Long, installments as Int, terms, LocalDate.parse(day as String), cycle)
            book += CardCharge(id, rows.size, rows.drop(paid as Int), rows.take(paid), terms = terms)
            id to PlanInCourse(terms, rows.drop(paid), rows.take(paid).map { it.dueDate }, use, usedOn = LocalDate.parse(day))
        }
        return Card(book, charging, plans)
    }

    /** 12 installments of 50,000.00, of which 2 are paid: 449,129.25 are owed. */
    private val laptop = Triple("laptop", CardUse.PURCHASE, listOf<Any>(528_767_06L, 12, "2026-10-10", 2))
    private val phone = Triple("phone", CardUse.PURCHASE, listOf<Any>(600_000_00L, 6, "2026-12-10", 0))
    private val advance = Triple("advance", CardUse.ADVANCE, listOf<Any>(100_000_00L, 36, "2026-12-14", 0))
    private val visa = card(CardCharging(), laptop)

    /** The payment of [amount] with the way it shows. */
    private fun ShownCharging.pay(amount: Long): CardPaid = (CardPayments.pay(book, CardPay(amount, billed = billed(amount))) as RuleResult.Ok).value
    private fun CardPaid.parts() = interestMinor to transferMinor
    private fun CardPaid.next() = after.payments.map { it.amountMinor }

    @Test
    fun `AC-ACC-044-01 the installments go down`() {
        val shown = visa.shows(53_895_52)!!
        assertEquals(ChargingWay.DOWN to down, shown.way to shown.charging)
        val paid = shown.pay(53_895_52)
        assertEquals(8_982_59L to 44_912_93L, paid.parts())
        assertEquals(listOf(52_997_26L, 52_099_00L) to 45_811_14L, paid.next().let { it.take(2) to it.last() })
        assertEquals(9 to 0L, paid.next().size to paid.missingMinor + paid.aheadMinor)
    }

    @Test
    fun `AC-ACC-044-03 the first payment without interest`() {
        val card = card(CardCharging(), laptop, phone)
        assertEquals(157_115_49, card.next().first)
        val shown = card.shows(145_115_49)!!
        assertEquals(ChargingWay.FIRST_FREE to CardCharging(firstInterestFree = true), shown.way to shown.charging)
        val paid = shown.pay(145_115_49)
        assertEquals(8_982_59L to 136_132_90L, paid.parts())
        assertEquals(listOf(169_115_49L, 157_115_49L), paid.next().take(2))
        // And the other way round: the card says that it has none, and its bank charges it.
        val free = card(CardCharging(firstInterestFree = true), laptop, phone)
        assertEquals(145_115_49, free.next().first)
        assertEquals(ChargingWay.FIRST_CHARGED to CardCharging(), free.shows(157_115_49)!!.let { it.way to it.charging })
        assertEquals(card.book.payments, free.shows(157_115_49)!!.book.payments)
    }

    @Test
    fun `AC-ACC-044-04 in what the statement asks for`() {
        val shown = visa.shows(53_895_52)!!
        assertNull(shown.billed(53_895_52), "it asks for nothing besides what is calculated")
        assertEquals(listOf(53_895_52L, 52_997_26L), shown.book.payments.take(2).map { it.amountMinor })
        assertEquals(CardCost(449_129_25, 69_766_41, 20_362_19, 0, 498_533_47), shown.book.cost)
    }

    @Test
    fun `AC-ACC-044-05 almost the same amount`() {
        val shown = visa.shows(53_900_00)!!
        assertEquals(ChargingWay.DOWN to Billed(4_48), shown.way to shown.billed(53_900_00))
        val paid = shown.pay(53_900_00)
        assertEquals(8_987_07L to 44_912_93L, paid.parts())
        assertEquals(52_997_26, paid.next().first())
    }

    @Test
    fun `AC-ACC-044-06 how close it has to be`() {
        for (amount in listOf(53_710_01L, 54_100_55L, 50_000_00L, 50_000_01L, 60_000_00L, 100_000_00L, 1L)) assertNull(visa.shows(amount), "$amount")
        for (amount in listOf(53_710_02L, 54_100_54L)) assertEquals(ChargingWay.DOWN, visa.shows(amount)?.way, "$amount")
    }

    @Test
    fun `AC-ACC-044-07 the same every month again`() {
        val card = visa.accepting(visa.shows(53_895_52)!!)
        assertEquals(53_895_52L to "2027-01-05", card.next())
        val shown = card.shows(50_000_00)!!
        assertEquals(ChargingWay.SAME to CardCharging(PlanMethod.FIXED_INSTALLMENT), shown.way to shown.charging)
        assertEquals(visa.book.payments, shown.book.payments)
        assertEquals(8_982_59L to 41_017_41L, shown.pay(50_000_00).parts())
    }

    @Test
    fun `AC-ACC-044-08 several debts`() {
        val card = card(CardCharging(), laptop, advance)
        assertEquals(54_245_16, card.next().first)
        val shown = card.shows(59_173_30)!!
        assertEquals(ChargingWay.DOWN, shown.way)
        val paid = shown.pay(59_173_30)
        assertEquals(11_482_59L to 47_690_71L, paid.parts())
        assertEquals(58_205_60, paid.next().first())
    }

    @Test
    fun `AC-ACC-044-09 two things at once`() {
        val card = card(CardCharging(), phone)
        assertEquals(107_115_49, card.next().first)
        assertNull(card.shows(100_000_00))
        assertEquals(ChargingWay.DOWN, card.shows(112_000_00)?.way)
        assertEquals(ChargingWay.FIRST_FREE, card.shows(95_115_49)?.way)
        // Nor when the card already says one of the two and this purchase does not have it.
        val said = Card(card.book, CardCharging(firstInterestFree = true), card.plans)
        assertNull(said.shows(100_000_00))
        assertEquals(ChargingWay.FIRST_FREE to CardCharging(firstInterestFree = true), said.shows(95_115_49)?.let { it.way to it.charging })
    }

    @Test
    fun `AC-ACC-044-10 a card that nobody said how it charges`() {
        // Its installments go down since before anybody could say it.
        val card = card(down, phone).let { Card(it.book, CardCharging(), it.plans) }
        assertEquals(112_000_00, card.next().first)
        assertTrue(card.charging.asks(card.plans.values.map { CardPlan(it.terms, it.pending.size) }))
        val shown = card.shows(107_115_49)!!
        assertEquals(ChargingWay.SAME to CardCharging(PlanMethod.FIXED_INSTALLMENT), shown.way to shown.charging)
        val now = card.accepting(shown)
        assertEquals(false, now.charging.asks(now.plans.values.map { CardPlan(it.terms, it.pending.size) }))
        assertEquals(List(4) { 107_115_49L } + 107_115_46L, shown.pay(107_115_49).next())
    }

    @Test
    fun `AC-ACC-044-11 after saying another amount`() {
        val said = Card(visa.book.copy(said = Billed(2_000_00)), visa.charging, visa.plans)
        assertEquals(52_000_00, said.next().first)
        assertEquals(visa.shows(53_895_52), said.shows(53_895_52))
        assertNull(said.shows(52_000_00))
    }

    @Test
    fun `BR-ACC-048 only while a closed statement asks for something, and never by what does not change`() {
        // The installments of January are paid: the next ones are of a statement that has not closed.
        val paid = card(CardCharging(), Triple("laptop", CardUse.PURCHASE, listOf<Any>(528_767_06L, 12, "2026-10-10", 3)))
        assertEquals(50_000_00L to "2027-02-05", paid.next())
        val asked = paid.plans.getValue("laptop").charged(down).pending.first().amountMinor
        assertNull(paid.shows(asked))
        // The first payment of a purchase that already has one paid stays as it was.
        assertNull(visa.shows(41_017_41))
        // Nothing without interest changes, nor does what is not in the plans.
        val free = Card(visa.book, visa.charging, visa.plans.mapValues { it.value.copy(terms = PlanTerms(BigDecimal.ZERO)) })
        assertNull(free.shows(53_895_52))
        assertNull(Card(visa.book, visa.charging, emptyMap()).shows(53_895_52))
        // A purchase in one installment with interest has no second payment for it.
        assertNull(card(CardCharging(interestInOne = true), Triple("bread", CardUse.PURCHASE, listOf<Any>(300_000_00L, 1, "2026-12-10", 0))).shows(300_000_00))
    }

    @Test
    fun `BR-ACC-048 what it covers is not lost, and what a payment ahead replaced is charged in the same way`() {
        val rows = visa.plans.getValue("laptop").pending
        val before = LoweredPlan(rows, ahead = true)
        val plans = visa.plans.mapValues { it.value.copy(replaced = listOf(rows)) }
        val shown = ShownCharging.of(53_895_52, visa.book.copy(charges = visa.book.charges.map { it.copy(lowered = listOf(before)) }), visa.charging, plans)!!
        val charge = shown.book.charges.single()
        assertEquals(listOf(LoweredPlan(charge.pending, ahead = true)), charge.lowered)
        assertEquals(down.terms(purchases.monthlyRate, advance = false), charge.terms)
        // 20,000.00 in favor cover the first payment in the same way.
        val favor = Card(visa.book.copy(balanceMinor = visa.book.balanceMinor + 20_000_00), visa.charging, visa.plans)
        assertEquals(30_000_00, favor.next().first)
        assertEquals(33_895_52L to 52_997_26L, favor.shows(33_895_52)!!.book.payments.let { it[0].amountMinor to it[1].amountMinor })
    }

    /** Whatever the card has, the exact amount of another way shows it, and paying it leaves the next payments as that way calculates them. */
    @Test
    fun `BR-ACC-048 for any card, the amount of another way shows it`() {
        val random = Random(44)
        var seen = 0
        repeat(3_000) { round ->
            val charging = CardCharging(if (random.nextBoolean()) PlanMethod.CONSTANT_PRINCIPAL else PlanMethod.FIXED_INSTALLMENT, random.nextInt(4) == 0)
            val used = List(random.nextInt(1, 4)) { i ->
                val installments = random.nextInt(2, 37)
                val day = today.minusDays(random.nextLong(5, 200))
                val due = Amortization.card(1, 1, PlanTerms(BigDecimal.ZERO), day, cycle).first().dueDate
                val paid = (0 until installments - 1).count { due.plusMonths(it.toLong()) < today }
                Triple("d$i", if (random.nextInt(3) == 0) CardUse.ADVANCE else CardUse.PURCHASE, listOf<Any>(random.nextLong(50_000_00, 3_000_000_00), installments, day.toString(), paid))
            }
            val card = card(charging, *used.toTypedArray())
            for (way in ChargingWay.entries) {
                val now = way.of(charging)
                val book = card.book.inPlans(card.plans.mapValues { it.value.charged(now) })
                if (!CardBilling.asks(card.book) || book.payments.first() == card.book.payments.first()) continue
                val amount = book.payments.first().amountMinor
                val shown = card.shows(amount)
                val at = "round $round, $way of $charging, ${card.book.payments.first().amountMinor} and $amount"
                assertEquals(way to book, shown?.let { it.way to it.book }, at)
                val paid = shown!!.pay(amount)
                assertEquals(book.payments.drop(1), paid.after.payments, at)
                assertEquals(0L to 0L, paid.missingMinor to paid.aheadMinor, at)
                assertNull(card.accepting(shown).shows(amount), at)
                seen++
            }
            assertNull(card.shows(card.book.payments.first().amountMinor))
        }
        assertTrue(seen > 3_000, "$seen")
    }
}
