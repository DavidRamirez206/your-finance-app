package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.ledger.Refunds
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** What comes back to a credit card of one of its expenses (BR-TRX-031). */
class CardRefundsTest {
    private val cycle = CardCycle(cutoffDay = 15, paymentDay = 5)
    private val today = LocalDate.of(2026, 12, 20)
    private val purchases = PlanTerms(BigDecimal("0.02"))
    private val advances = PlanTerms(BigDecimal("0.025"))
    private val free = PlanTerms(BigDecimal.ZERO)
    private fun day(text: String) = LocalDate.parse(text)

    private fun charge(id: String, amount: Long, installments: Int, terms: PlanTerms, day: String, paid: Int = 0) =
        Amortization.card(amount, installments, terms, day(day), cycle).let { rows ->
            CardCharge(id, rows.size, rows.drop(paid).mapIndexed { i, row -> row.copy(number = i + 1) }, rows.take(paid), terms = terms)
        }

    /** 12 installments of 50,000.00, of which 2 are paid. */
    private val laptop = charge("laptop", 528_767_06, 12, purchases, "2026-10-10", paid = 2)
    /** 407,866.71 are left of it. */
    private val phone = charge("phone", 600_000_00, 6, purchases, "2026-10-10", paid = 2)
    private val advance = charge("advance", 400_000_00, 36, advances, "2026-10-10", paid = 2)
    private fun card(vararg charges: CardCharge) = charges.fold(CardBook(0, today = today, cycle = cycle)) { book, charge -> book + charge }

    private fun CardBook.back(amount: Long, id: String?, on: String = "2026-10-10", without: Long = 0) = (CardRefunds.of(this, amount, id, Bought(day(on), without)) as RuleResult.Ok).value.also { refund ->
        // Whatever comes back is in the debts it lowers or in the card, and its movement says so and gives them back.
        assertEquals(amount, refund.asideMinor + refund.charges.sumOf { charge -> charge.before.sumOf { it.principalMinor } - charge.left.sumOf { it.principalMinor } })
        assertEquals(balanceMinor + amount, refund.after.balanceMinor)
        val kept = refund.kept("card", charges.associate { it.id to it.pending.first().amountMinor })
        assertEquals(refund.asideMinor, Refunds.besideInstallments(amount, kept))
        assertEquals(refund.charges.map { it.id to it.before }, PrepaidPlan.lowered(kept).map { it.paymentId to it.installments })
        for (charge in refund.charges) assertEquals(charge.before.map { it.dueDate }.takeIf { charge.left.isNotEmpty() }.orEmpty(), charge.left.map { it.dueDate })
    }
    private fun CardBook.asked() = payments.take(2).map { it.amountMinor }

    @Test
    fun `AC-TRX-031-10 what is left over lowers the others`() {
        val refund = card(phone, advance).back(600_000_00, "phone")
        assertEquals(listOf("phone" to 0, "advance" to 34), refund.charges.map { it.id to it.left.size })
        assertEquals(List(33) { 8_525_47L } + 8_525_41L, refund.charges.last().left.map { it.amountMinor })
        assertEquals(0L to -193_730_93L, refund.asideMinor to refund.after.balanceMinor)
        assertEquals(listOf(8_525_47L, 8_525_47L), refund.after.asked())
        // Only a part of it: the others do not change.
        assertEquals(listOf("phone"), card(phone, advance).back(407_866_71, "phone").charges.map { it.id })
        assertEquals(listOf("phone", "advance"), card(phone, advance).back(407_866_72, "phone").charges.map { it.id })
        // A refund is not something that was paid ahead: less interest is expected, and none was saved.
        assertEquals(listOf(LoweredPlan(advance.pending, ahead = false)), refund.after.charges.single().lowered)
        assertEquals(0, refund.after.cost.savedInterestMinor)
    }

    @Test
    fun `AC-TRX-031-11 of a purchase already paid`() {
        val refund = card(laptop).back(100_000_00, null, "2026-12-14", without = 100_000_00)
        assertEquals(List(9) { 38_867_35L } + 38_867_33L, refund.charges.single().left.map { it.amountMinor })
        assertEquals(listOf(38_867_35L, 38_867_35L), refund.after.asked())
        // Also one in installments, once all of them were paid.
        assertEquals(refund.charges, card(laptop).back(100_000_00, "paid").charges)
    }

    @Test
    fun `AC-TRX-031-12 with nothing else owed it stays in favor of the user`() {
        val refund = card(phone).back(600_000_00, "phone")
        assertEquals(192_133_29L to 192_133_29L, refund.asideMinor to refund.after.inFavorMinor)
        assertEquals(emptyList<CardCharge>() to emptyList(), refund.after.charges to refund.after.payments)
        // Its movement keeps the same as always, which the apps from before can read.
        assertEquals(PrepaidPlan("phone", 5, phone.pending).encode(), refund.kept("card", mapOf("phone" to 5L)))
        assertNull(card().back(10_000_00, null, without = 10_000_00).kept("card", emptyMap()))
    }

    @Test
    fun `AC-TRX-031-13 what has no installments goes before what is free of interest`() {
        val table = charge("table", 400_000_00, 4, free, "2026-12-14")
        val book = (card(phone) + table).charged(100_000_00, day("2026-12-14"))
        assertEquals(listOf(307_115_49L, 207_115_49L), book.asked())
        val refund = book.back(600_000_00, "phone")
        assertEquals(100_000_00L to listOf("phone", "table"), refund.asideMinor to refund.charges.map { it.id })
        assertEquals(List(3) { 76_966_68L } + 76_966_67L, refund.charges.last().left.map { it.amountMinor })
        assertEquals(listOf(76_966_68L, 76_966_68L), refund.after.asked())
        assertEquals("card|10000000|", refund.kept("card", mapOf("phone" to 1L, "table" to 2L))!!.lines().last())
        // The highest rate goes first, as in a payment ahead.
        assertEquals(listOf("phone", "advance", "laptop"), card(laptop, phone, advance, table).back(1_000_000_00, "phone").charges.map { it.id })
    }

    @Test
    fun `AC-ACC-035-16 first what is owed of it without installments`() {
        val book = card(laptop).charged(100_000_00, day("2026-12-14")).charged(60_000_00, day("2026-12-18"))
        val table = book.back(40_000_00, null, "2026-12-14", without = 100_000_00)
        assertEquals(emptyList<LoweredCharge>() to listOf(110_000_00L, 110_000_00L), table.charges to table.after.asked())
        val chair = table.after.back(10_000_00, null, "2026-12-18", without = 60_000_00)
        assertEquals(emptyList<LoweredCharge>() to listOf(110_000_00L, 100_000_00L), chair.charges to chair.after.asked())
        // Of something partly in installments: them, the rest of it, and only then the laptop.
        val sofa = charge("sofa", 200_000_00, 4, free, "2026-12-14")
        val partly = book.deferred(sofa, Bought(day("2026-12-14"), 0)).charged(200_000_00, day("2026-12-14"))
        assertEquals(listOf("sofa"), partly.back(300_000_00, "sofa", "2026-12-14", without = 100_000_00).also { assertEquals(100_000_00, it.asideMinor) }.charges.map { it.id })
        assertEquals(listOf("sofa", "laptop"), partly.back(300_000_00, "sofa", "2026-12-14", without = 99_999_99).charges.map { it.id })
    }

    @Test
    fun `BR-TRX-031 a debt that the device does not know how it is charged is not lowered`() {
        val unknown = card(phone, advance.copy(terms = null))
        assertEquals("not_downloaded", (CardRefunds.of(unknown, 600_000_00, "phone", Bought(today, 0)) as RuleResult.Rejected).violation.detail)
        assertEquals(1, unknown.back(407_866_71, "phone").charges.size)
        assertEquals("not_downloaded", (CardRefunds.of(card(phone.copy(terms = null)), 1, "phone", Bought(today, 0)) as RuleResult.Rejected).violation.detail)
    }

    @Test
    fun `AC-ACC-037-06 AC-ACC-037-07 how the next payments change`() {
        val visa = card(laptop)
        fun changes(after: CardBook) = visa.changes(after).map { it.beforeMinor to it.afterMinor }
        assertEquals(List(2) { 50_000_00L to 38_867_35L }, changes(visa.back(100_000_00, "laptop").after))
        assertEquals(listOf(50_000_00L to 30_000_00L, 50_000_00L to 50_000_00L), changes(visa.received(20_000_00)))
        assertEquals(30_000_00, card(laptop).copy(cycle = null).received(20_000_00).payments.first().amountMinor)
    }
}
