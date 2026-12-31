package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.card.FeeCharge
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.interest.Prepayment
import com.yourfinanceapp.rules.ledger.Refunds
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class CardBookTest {
    private val cycle = CardCycle(cutoffDay = 15, paymentDay = 5)
    private val today = LocalDate.of(2026, 12, 20)
    private val purchases = PlanTerms(BigDecimal("0.02"))
    private val advances = PlanTerms(BigDecimal("0.025"))
    private val free = PlanTerms(BigDecimal.ZERO)
    private fun day(text: String) = LocalDate.parse(text)

    private fun plan(amount: Long, installments: Int, terms: PlanTerms, day: String) = Amortization.card(amount, installments, terms, day(day), cycle)
    private fun charge(id: String, plan: List<Installment>, paid: Int = 0) = CardCharge(id, plan.size, plan.drop(paid), plan.take(paid))

    /** 12 installments of 50,000.00, of which 2 are paid. */
    private val laptop = plan(528_767_06, 12, purchases, "2026-10-10")
    private fun visa(on: LocalDate = today, paid: Int = 2) = CardBook(0, today = on, cycle = cycle) + charge("laptop", laptop, paid)

    private fun CardBook.due() = payments.map { it.amountMinor }
    private fun CardCost.all() = listOf(owedMinor, expectedInterestMinor, paidInterestMinor, savedInterestMinor, totalMinor)

    /** Whatever was done, the payments add up to what is left to pay and the charges of the fee. */
    private fun CardBook.sound() {
        val nothing = balanceMinor >= 0 && charges.isEmpty() && fees.none { it.dueDate <= today }
        if (nothing) assertEquals(emptyList(), payments) else if (-balanceMinor + charges.sumOf { it.leftInterestMinor } + fees.sumOf { it.amountMinor } >= 0) {
            assertEquals(charges.sumOf { it.leftInterestMinor } - balanceMinor + fees.sumOf { it.amountMinor }, payments.sumOf { it.amountMinor }, "$this")
        }
        assertTrue(payments.all { it.amountMinor >= 0 && it.lateMinor in 0..it.amountMinor && it.feesMinor in 0..it.amountMinor })
        assertTrue(cost.paidInterestMinor + cost.savedInterestMinor <= cost.expectedInterestMinor)
    }

    @Test
    fun `AC-ACC-035-01 nothing owed`() {
        for (book in listOf(CardBook(0, today = today, cycle = cycle), CardBook(0, today = today))) {
            assertEquals(emptyList(), book.payments)
            assertEquals(CardCost(0, 0, 0, 0, 0), book.cost)
            // A charge of the fee that is still to come is not owed yet.
            assertEquals(emptyList(), book.copy(fees = listOf(FeeCharge("f", today.plusDays(1), 20_000_00))).payments)
            assertEquals(listOf(20_000_00L), book.copy(fees = listOf(FeeCharge("f", today, 20_000_00))).payments.map { it.amountMinor })
        }
    }

    @Test
    fun `AC-STA-027-11 what a card asks for until a day`() {
        val on = day("2026-01-15")
        val visa = CardBook(0, today = on, cycle = CardCycle(cutoffDay = 25, paymentDay = 10)).charged(600_000_00, day("2026-01-10"))
        assertEquals(listOf(0L, 600_000_00L, 600_000_00L), listOf("2026-02-09", "2026-02-10", "2026-03-31").map { visa.asksUntil(day(it)) })
        // Without the days of the card nobody knows when it is paid, so it is counted.
        assertEquals(600_000_00L, CardBook(-600_000_00, today = on).asksUntil(on))
        assertEquals(0L, CardBook(50_000_00, today = on, cycle = cycle).asksUntil(day("2026-12-31")))
    }

    @Test
    fun `AC-ACC-035-02 installments and a purchase in one`() {
        assertEquals(List(10) { 50_000_00L }, laptop.drop(2).map { it.amountMinor })
        val book = visa().charged(100_000_00, day("2026-12-14"))
        assertEquals(listOf(CardPayment(day("2027-01-05"), 150_000_00), CardPayment(day("2027-02-05"), 50_000_00)), book.payments.take(2))
        assertEquals(CardCost(549_129_25, 71_232_94, 20_362_19, 0, 600_000_00), book.cost)
        assertEquals(100_000_00, book.withoutInstallmentsMinor)
        book.sound()
    }

    @Test
    fun `AC-ACC-035-03 bought after the cut`() {
        assertEquals(listOf(50_000_00L, 150_000_00, 50_000_00), visa().charged(100_000_00, day("2026-12-16")).due().take(3))
        // The day of the cut is still in the statement.
        assertEquals(listOf(150_000_00L, 50_000_00), visa().charged(100_000_00, day("2026-12-15")).due().take(2))
    }

    @Test
    fun `AC-ACC-035-04 what raises the interest expected`() {
        val book = visa() + charge("phone", plan(100_000_00, 1, purchases, "2026-12-14")) + charge("desk", plan(100_000_00, 4, free, "2026-12-14"))
        assertEquals(CardCost(649_129_25, 71_232_94, 20_362_19, 0, 702_000_00), book.cost)
        assertEquals(50_000_00L + 102_000_00 + 25_000_00, book.due().first())
        assertEquals(124_058_53, (book + charge("cash", plan(100_000_00, 36, advances, "2026-12-14"))).cost.expectedInterestMinor)
    }

    @Test
    fun `AC-ACC-035-05 paying ahead`() {
        val paid = laptop.take(3); val before = laptop.drop(3)
        for ((mode, next, left, saved) in listOf(Ahead(PrepayMode.FEWER, 50_000_00, 7, 17_790_50), Ahead(PrepayMode.LOWER, 37_748_46, 9, 10_263_88))) {
            val after = Prepayment.apply(before, 100_000_00, mode, purchases)
            assertEquals(left, after.installments.size)
            val charge = CardCharge("laptop", 12, after.installments, paid, listOf(LoweredPlan(before, ahead = true)))
            val book = CardBook(0, today = today, cycle = cycle) + charge
            assertEquals(next, book.due().first())
            assertEquals(listOf(308_111_84, 71_232_94, saved), book.cost.run { listOf(owedMinor, expectedInterestMinor, savedInterestMinor) })
            assertEquals(308_111_84 + 41_888_16 - saved, book.cost.totalMinor)
        }
    }

    private data class Ahead(val mode: PrepayMode, val nextMinor: Long, val left: Int, val savedMinor: Long)

    @Test
    fun `BR-ACC-039 several payments ahead, a refund and installments paid in between`() {
        var pending = laptop
        val paid = mutableListOf<Installment>(); val lowered = mutableListOf<LoweredPlan>(); var saved = 0L
        fun pay() { paid += pending.first(); pending = pending.drop(1) }
        fun ahead(amount: Long, mode: PrepayMode) {
            lowered += LoweredPlan(pending, ahead = true)
            Prepayment.apply(pending, amount, mode, purchases).let { saved += it.savedInterestMinor; pending = it.installments }
            assertEquals(saved, LoweredPlan.savedInterest(lowered, paid, pending))
        }
        pay(); ahead(50_000_00, PrepayMode.LOWER); pay(); pay(); ahead(60_000_00, PrepayMode.FEWER)
        lowered += LoweredPlan(pending, ahead = false); pending = Refunds.pendingAfter(pending, 40_000_00, purchases)
        // A refund saves nothing, and does not change what was saved before it.
        assertEquals(saved, LoweredPlan.savedInterest(lowered, paid, pending))
        pay(); ahead(10_000_00, PrepayMode.LOWER); pay()
        assertEquals(saved, LoweredPlan.savedInterest(lowered, paid, pending))
        ahead(pending.sumOf { it.principalMinor }, PrepayMode.FEWER)
        assertEquals(emptyList(), pending)
        assertTrue(saved > 0)
        assertEquals(0, LoweredPlan.savedInterest(emptyList(), paid, pending))
    }

    @Test
    fun `AC-ACC-035-06 something overdue`() {
        val late = visa(on = day("2027-01-08"))
        assertEquals(CardPayment(day("2027-01-05"), 50_000_00, lateMinor = 50_000_00), late.payments.first())
        val later = visa(on = day("2027-01-20"))
        assertEquals(listOf(CardPayment(day("2027-02-05"), 100_000_00, lateMinor = 50_000_00), CardPayment(day("2027-03-05"), 50_000_00)), later.payments.take(2))
        assertEquals(visa().cost, later.cost)
        // What has no installments is late with its statement too.
        assertEquals(CardPayment(day("2027-01-05"), 80_000_00, lateMinor = 80_000_00), CardBook(-80_000_00, today = day("2027-01-08"), cycle = cycle).payments.single())
        // Once it is paid, the minimum is that of the month after.
        assertEquals(CardPayment(day("2027-02-05"), 50_000_00), visa(on = day("2027-01-08"), paid = 3).payments.first())
    }

    @Test
    fun `AC-ACC-035-07 charges of the handling fee`() {
        val book = visa().copy(fees = listOf(FeeCharge("f", day("2026-12-12"), 20_000_00)))
        assertEquals(listOf(CardPayment(day("2027-01-05"), 70_000_00, feesMinor = 20_000_00), CardPayment(day("2027-02-05"), 50_000_00)), book.payments.take(2))
        assertEquals(visa().cost, book.cost)
        // One of after the cut goes with the next payment, and one of months ago with the first.
        assertEquals(listOf(70_000_00L, 70_000_00), visa().copy(fees = listOf(FeeCharge("f", day("2026-12-28"), 20_000_00), FeeCharge("e", day("2026-08-12"), 20_000_00))).due().take(2))
        book.sound()
    }

    @Test
    fun `AC-ACC-035-08 a card without its days`() {
        val on = day("2027-01-05")
        fun monthly(from: String) = CardCharge(from, 6, Amortization.card(600_00, 6, free, day(from).minusMonths(1)))
        val book = (CardBook(-30_000_00, today = on) + monthly("2027-01-10") + monthly("2027-01-28"))
        assertEquals(listOf(CardPayment(day("2027-01-10"), 30_200_00), CardPayment(day("2027-02-10"), 200_00)), book.payments.take(2))
        assertEquals(6, book.payments.size)
        // Everything late is in the first one, however long ago it was due.
        val late = CardBook(0, today = day("2027-03-20")) + monthly("2027-01-10")
        assertEquals(listOf(CardPayment(day("2027-01-10"), 300_00, lateMinor = 300_00), CardPayment(day("2027-04-10"), 100_00)), late.payments.take(2))
        // Without installments nothing has a date.
        assertEquals(listOf(CardPayment(null, 30_000_00)), CardBook(-30_000_00, today = on).payments)
        book.sound(); late.sound()
    }

    @Test
    fun `AC-ACC-035-09 more paid than what has no installments`() {
        val book = visa().let { it.copy(balanceMinor = it.balanceMinor + 30_000_00) }
        assertEquals(listOf(20_000_00L, 50_000_00), book.due().take(2))
        assertEquals(CardCost(419_129_25, 71_232_94, 20_362_19, 0, 470_000_00), book.cost)
        book.sound()
        // In favor of the user, it covers everything.
        val favor = visa().copy(balanceMinor = 90_000_00)
        assertEquals(emptyList(), favor.payments)
        assertEquals(listOf(0L, 0L), listOf(favor.cost.owedMinor, favor.cost.totalMinor))
    }

    /** It with [amount] more, which lowers no installment, that entered after its last cut or, without [since], before it. */
    private fun CardBook.entered(amount: Long, since: Boolean = true) = copy(balanceMinor = balanceMinor + amount, afterCut = afterCut.copy(enteredMinor = afterCut.enteredMinor + if (since) amount else 0))
    private fun CardBook.dated() = payments.take(2).map { it.amountMinor to it.date.toString() }
    private fun CardBook.late() = payments.firstOrNull()?.lateMinor ?: 0

    @Test
    fun `AC-ACC-035-12 in favor, and something bought after the cut`() {
        for (since in listOf(true, false)) {
            val favor = visa().entered(100_000_00, since)
            assertEquals(listOf(50_000_00L to "2027-03-05", 50_000_00L to "2027-04-05"), favor.dated())
            val bought = favor.charged(80_000_00, today)
            assertEquals(listOf(80_000_00L to "2027-02-05", 50_000_00L to "2027-03-05"), bought.dated())
            // The purchase changes nothing before its own payment.
            assertEquals(listOf(day("2027-02-05") to (0L to 80_000_00L), day("2027-03-05") to (50_000_00L to 50_000_00L)), favor.changes(bought).map { it.date to (it.beforeMinor to it.afterMinor) })
            favor.sound(); bought.sound()
        }
        // When the purchase uses up what was in favor, the same.
        val more = visa().entered(100_000_00).charged(130_000_00, today)
        assertEquals(listOf(130_000_00L to "2027-02-05", 50_000_00L to "2027-03-05"), more.dated())
        assertEquals(30_000_00, more.withoutInstallmentsMinor)
    }

    @Test
    fun `AC-ACC-035-13 paid with a transfer`() {
        // On 2027-01-20 the transfer of 2026-12-28 is of before the last cut: it is only in the balance.
        val paid = visa(on = day("2027-01-20")).entered(50_000_00, since = false)
        assertEquals(listOf(50_000_00L to "2027-02-05", 50_000_00L to "2027-03-05"), paid.dated())
        assertEquals(0, paid.late())
        val bought = paid.charged(80_000_00, day("2027-01-20"))
        assertEquals(listOf(50_000_00L to "2027-02-05", 130_000_00L to "2027-03-05"), bought.dated())
        assertEquals(0, bought.late())
        // In the first days of January, before the cut, nothing was left to pay of that month.
        assertEquals(50_000_00L to "2027-02-05", visa(on = day("2027-01-08")).entered(50_000_00).dated().first())
        paid.sound(); bought.sound()
    }

    @Test
    fun `AC-ACC-035-14 overdue without installments`() {
        val on = day("2027-01-20")
        val book = visa(on).charged(100_000_00, day("2026-12-14")).charged(30_000_00, day("2027-01-10"))
        assertEquals(CardPayment(day("2027-02-05"), 230_000_00, lateMinor = 150_000_00), book.payments.first())
        assertEquals(CardPayment(day("2027-02-05"), 70_000_00), book.entered(160_000_00).payments.first())
        // Money covers the oldest first, whatever it is of.
        assertEquals(listOf(100_000_00L, 1L, 0L), listOf(50_000_00L, 149_999_99, 150_000_00).map { book.entered(it).late() })
        // 15 days of interest at 2 % a month, or at the highest rate of the card: only of the principal that no money covered.
        val rated = book.copy(monthlyRate = BigDecimal("0.025"))
        assertEquals(410_17L + 1_250_00, rated.copy(charges = rated.charges.map { it.copy(terms = purchases) }).lateInterestEstimateMinor)
        assertEquals(625_00, rated.entered(100_000_00).lateInterestEstimateMinor)
        book.sound()
    }

    @Test
    fun `AC-ACC-035-15 a new card that already owed something`() {
        val new = CardBook(-300_000_00, today = today, cycle = CardCycle(25, 10), cycleSince = today)
        assertEquals(listOf(CardPayment(day("2027-01-10"), 300_000_00)), new.payments)
        assertEquals(listOf(CardPayment(day("2027-01-10"), 300_000_00, lateMinor = 300_000_00)), new.copy(today = day("2027-01-12")).payments)
        // With what is bought that day, in the same payment: no other one was ever asked for.
        assertEquals(listOf(380_000_00L to "2027-01-10"), new.charged(80_000_00, today).dated())
        // The statement that is still to be paid is already its own.
        val open = CardBook(-300_000_00, today = today, cycle = cycle, cycleSince = today)
        assertEquals(listOf(CardPayment(day("2027-01-05"), 300_000_00)), open.payments)
        assertEquals(listOf(CardPayment(day("2027-02-05"), 300_000_00, lateMinor = 300_000_00)), open.copy(today = day("2027-01-20")).payments)
        // Nor is a charge of the handling fee of before that day.
        val fee = CardBook(0, today = today, cycle = CardCycle(25, 10), fees = listOf(FeeCharge("f", day("2026-11-20"), 20_000_00)))
        assertEquals(listOf(20_000_00L to "2026-12-10", 20_000_00L to "2027-01-10"), listOf(fee, fee.copy(cycleSince = today)).map { it.dated().first() })
    }

    @Test
    fun `AC-ACC-035-16 what came back`() {
        // 40,000.00 of the first purchase entered the card; 10,000.00 of the second one lower it, because its statement is not closed.
        val book = visa().charged(100_000_00, day("2026-12-14")).entered(40_000_00).charged(60_000_00, day("2026-12-18")).charged(-10_000_00, day("2026-12-18"))
        assertEquals(listOf(110_000_00L to "2027-01-05", 100_000_00L to "2027-02-05"), book.dated())
        book.sound()
    }

    @Test
    fun `AC-ACC-041-14 bought in one installment before the change`() {
        val book = moved(CardCycle(25, 10), "2026-12-20").charged(100_000_00, day("2026-11-20"))
        assertEquals(CardPayment(day("2026-12-10"), 100_000_00, lateMinor = 100_000_00), book.copy(charges = emptyList(), balanceMinor = -100_000_00).payments.single())
        val since = book.copy(cycleSince = today)
        assertEquals(listOf(CardPayment(day("2027-01-05"), 150_000_00), CardPayment(day("2027-02-10"), 50_000_00)), since.payments.take(2))
        assertEquals(listOf(CardPayment(day("2027-01-10"), 100_000_00)), since.copy(charges = emptyList(), balanceMinor = -100_000_00).payments)
        since.sound()
    }

    @Test
    fun `BR-ACC-038 what is known of the card may not add up, and its payments still do`() {
        // A payment used 10,000.00 in favor that are no longer there.
        val book = CardBook(-50_000_00, statement = CardPeriod(chargedMinor = 40_000_00), afterCut = CardPeriod(enteredMinor = -10_000_00), today = today, cycle = cycle)
        assertEquals(listOf(50_000_00L to "2027-01-05"), book.dated())
        // More was put in installments than what is known to be owed without them.
        val more = visa().copy(afterCut = CardPeriod(chargedMinor = 20_000_00, deferredMinor = 70_000_00))
        assertEquals(listOf(50_000_00L to "2027-01-05", 50_000_00L to "2027-02-05"), more.dated())
        book.sound(); more.sound()
    }

    @Test
    fun `AC-ACC-036-01 each one apart and AC-ACC-036-02 they add up to the card`() {
        val book = (visa() + charge("cash", plan(100_000_00, 36, advances, "2026-12-14"))).charged(30_000_00, day("2026-12-14"))
        val (first, second) = book.charges
        assertEquals(CardCost(449_129_25, 71_232_94, 20_362_19, 0, 500_000_00), first.cost)
        assertEquals(Triple(10, 50_000_00L, day("2027-10-05")), Triple(first.pending.size, first.pending.first().amountMinor, first.pending.last().dueDate))
        assertEquals(CardCost(100_000_00, 52_825_59, 0, 0, 152_825_59), second.cost)
        assertEquals(36 to 4_245_16L, second.pending.size to second.pending.first().amountMinor)
        val sum = book.charges.map { it.cost.all() }.reduce { a, b -> a.zip(b, Long::plus) }
        assertEquals(listOf(sum[0] + 30_000_00, sum[1], sum[2], sum[3], sum[4] + 30_000_00), book.cost.all())
    }

    @Test
    fun `AC-ACC-036-03 a refund`() {
        val before = laptop.drop(2); val after = Refunds.pendingAfter(before, 100_000_00, purchases); val paid = laptop.take(2)
        val charge = CardCharge("laptop", 12, after, paid, listOf(LoweredPlan(before, ahead = false)))
        assertEquals(38_867_35, charge.pending.first().amountMinor)
        assertEquals(listOf(71_232_94 - 11_326_52, 0L), listOf(charge.cost.expectedInterestMinor, charge.cost.savedInterestMinor))
    }

    @Test
    fun `AC-ACC-037-01 in one installment, AC-ACC-037-02 after the cut and AC-ACC-037-03 in several`() {
        fun changes(after: CardBook) = visa().changes(after).map { Triple(it.date.toString(), it.beforeMinor, it.afterMinor) }
        assertEquals(listOf(Triple("2027-01-05", 50_000_00L, 150_000_00L), Triple("2027-02-05", 50_000_00L, 50_000_00L)), changes(visa().charged(100_000_00, day("2026-12-14"))))
        assertEquals(listOf(Triple("2027-01-05", 50_000_00L, 50_000_00L), Triple("2027-02-05", 50_000_00L, 150_000_00L)), changes(visa().charged(100_000_00, today)))
        for ((terms, amount) in listOf(purchases to 76_262_38L, free to 75_000_00L)) {
            assertEquals(listOf(50_000_00L to amount, 50_000_00L to amount), visa().changes(visa() + charge("desk", plan(100_000_00, 4, terms, "2026-12-14"))).map { it.beforeMinor to it.afterMinor })
        }
    }

    @Test
    fun `AC-ACC-037-04 a card with nothing to pay`() {
        val empty = CardBook(0, today = today, cycle = cycle)
        assertEquals(listOf(PaymentChange(day("2027-01-05"), 0, 100_000_00), PaymentChange(day("2027-02-05"), 0, 0)), empty.changes(empty.charged(100_000_00, day("2026-12-14"))))
        // After the cut, its first payment is that of the next statement.
        assertEquals(listOf(PaymentChange(day("2027-02-05"), 0, 100_000_00), PaymentChange(day("2027-03-05"), 0, 0)), empty.changes(empty.charged(100_000_00, today)))
        assertEquals(emptyList(), empty.changes(empty))
        assertEquals(listOf(PaymentChange(null, 0, 100_000_00), PaymentChange(null, 0, 0)), CardBook(0, today = today).run { changes(charged(100_000_00, today)) })
    }

    private val terms = CardTerms(CardCharging(), purchases = BigDecimal("0.02"), advances = BigDecimal("0.025"), cycle = cycle)
    private fun CardBook.put(id: String, part: CardPart): CardBook =
        deferred(charge(id, (CardInstallments.put(part, withoutInstallmentsMinor, terms, today) as RuleResult.Ok).value.installments), part.purchasedOn?.let { Bought(it, part.amountMinor) })

    @Test
    fun `AC-ACC-038-01 AC-ACC-038-08 what the card already owed becomes its payments`() {
        val whole = CardBook(-449_129_25, today = today, cycle = cycle)
        assertEquals(listOf(449_129_25L), whole.due())
        val book = whole.put("old", CardPart(449_129_25, paidMinor = 50_000_00))
        assertEquals(List(10) { 50_000_00L }, book.due())
        assertEquals(CardCost(449_129_25, 50_870_75, 0, 0, 500_000_00), book.cost)
        val several = CardBook(-649_129_25, today = today, cycle = cycle).put("old", CardPart(449_129_25, paidMinor = 50_000_00)).put("advance", CardPart(100_000_00, installments = 36, advance = true))
        assertEquals(listOf(154_245_16L, 54_245_16), several.due().take(2))
        assertEquals(100_000_00, several.withoutInstallmentsMinor)
        assertEquals(103_696_34, several.cost.expectedInterestMinor)
        several.sound()
    }

    @Test
    fun `AC-ACC-038-11 a purchase put in installments leaves the payment it was in`() {
        val before = visa().charged(100_000_00, day("2026-12-14"))
        val after = before.put("desk", CardPart(100_000_00, installments = 4, purchasedOn = day("2026-12-14")))
        assertEquals(listOf(PaymentChange(day("2027-01-05"), 150_000_00, 76_262_38), PaymentChange(day("2027-02-05"), 50_000_00, 76_262_38)), before.changes(after))
        assertEquals(before.cost.owedMinor, after.cost.owedMinor)
        assertEquals(100_000_00L to 0L, before.statement.chargedMinor to after.statement.chargedMinor)
        after.sound()
        // Bought after the cut, it was in the statement that is still open.
        val late = visa().charged(100_000_00, today).charged(30_000_00, today)
        val put = late.put("desk", CardPart(100_000_00, installments = 4, purchasedOn = today))
        assertEquals(listOf(50_000_00L, 180_000_00) to listOf(50_000_00L, 106_262_38), late.due().take(2) to put.due().take(2))
        assertEquals(30_000_00, put.afterCut.chargedMinor)
        put.sound()
    }

    @Test
    fun `AC-ACC-038-16 more than what the last statement has`() {
        val before = visa().charged(100_000_00, day("2026-12-14")).charged(80_000_00, day("2026-12-18"))
        assertEquals(listOf(150_000_00L to "2027-01-05", 130_000_00L to "2027-02-05"), before.dated())
        val after = before.put("rest", CardPart(120_000_00, installments = 4, ratePercent = BigDecimal.ZERO))
        assertEquals(listOf(80_000_00L to "2027-01-05", 140_000_00L to "2027-02-05"), after.dated())
        assertEquals(60_000_00, after.withoutInstallmentsMinor)
        // With 50,000.00 transferred to it, which paid the installment of January: of all that was left, 50,000.00 of the last purchase go on.
        val whole = before.entered(50_000_00).let { it.put("rest", CardPart(it.withoutInstallmentsMinor, installments = 13, ratePercent = BigDecimal.ZERO)) }
        assertEquals(listOf(10_000_00L to "2027-01-05", 110_000_00L to "2027-02-05"), whole.dated())
        // Taken back, everything is as it was.
        val rest = after.charges.single { it.id == "rest" }
        assertEquals(before, after.takenBack(rest, putOn = today))
        // Put in them long ago, it was already to be paid the month before.
        assertEquals(CardPayment(day("2027-01-05"), 170_000_00, lateMinor = 120_000_00), (visa() + rest).takenBack(rest, putOn = day("2026-11-10")).payments.first())
        // What was overdue goes first.
        val late = visa(on = day("2027-01-20")).charged(100_000_00, day("2026-12-14")).charged(30_000_00, day("2027-01-10"))
        assertEquals(listOf(150_000_00L, 110_000_00), listOf(late, late.deferred(charge("rest", plan(40_000_00, 1, free, "2027-01-20")))).map { it.late() })
        after.sound(); whole.sound()
    }

    @Test
    fun `AC-ACC-038-17 a new card, used the same month`() {
        val put = CardBook(-500_000_00, today = today, cycle = cycle, cycleSince = today).put("debt", CardPart(500_000_00, installments = 10, ratePercent = BigDecimal.ZERO))
        assertEquals(listOf(50_000_00L to "2027-01-05", 50_000_00L to "2027-02-05"), put.dated())
        val bought = put.charged(80_000_00, day("2026-12-21"))
        assertEquals(listOf(50_000_00L to "2027-01-05", 130_000_00L to "2027-02-05"), bought.dated())
        val paid = bought.entered(50_000_00)
        assertEquals(listOf(130_000_00L to "2027-02-05", 50_000_00L to "2027-03-05"), paid.dated())
        // Whatever comes first, it asks for the same.
        assertEquals(paid, put.entered(50_000_00).charged(80_000_00, day("2026-12-21")))
        paid.sound()
    }

    /** The laptop after its card changed its days: what a statement had charged [on] that day stays where it was. */
    private fun moved(days: CardCycle, on: String, from: CardCycle = cycle, bought: String = "2026-10-10", paid: Int = 2): CardBook {
        val all = Amortization.card(528_767_06, 12, purchases, day(bought), from)
        val plan = PlanInCourse(purchases, all.drop(paid), all.take(paid).map { it.dueDate }, CardUse.PURCHASE, usedOn = day(bought))
        val terms = CardTerms(CardCharging(), purchases.monthlyRate, cycle = from)
        val now = CardPlans.follow(plan, terms, terms.copy(cycle = days), pendingToo = false, today = day(on))
        return CardBook(0, today = day(on), cycle = days) + CardCharge("laptop", 12, now.pending, all.take(paid))
    }

    @Test
    fun `AC-ACC-035-11 something charged with other days`() {
        val book = moved(CardCycle(25, 10), "2026-12-20")
        assertEquals(listOf(CardPayment(day("2027-01-05"), 50_000_00), CardPayment(day("2027-02-10"), 50_000_00)), book.payments.take(2))
        assertEquals(10, book.payments.size)
        book.sound()
        // What was bought in one after the last cut of the new days is paid with the next one.
        assertEquals(listOf(130_000_00L, 50_000_00), book.charged(80_000_00, day("2026-12-18")).due().take(2))
    }

    @Test
    fun `BR-ACC-038 what was charged with other days is due before the first payment of the new ones`() {
        // Charged on the 10th and due on the 30th of January; with the new days, the statement of the 20th is due on the 2nd of February.
        val book = moved(CardCycle(20, 2), "2027-01-28", from = CardCycle(10, 30), bought = "2026-10-05", paid = 3)
        assertEquals(listOf(CardPayment(day("2027-01-30"), 50_000_00), CardPayment(day("2027-02-02"), 50_000_00), CardPayment(day("2027-03-02"), 50_000_00)), book.payments.take(3))
        assertEquals(listOf(50_000_00L, 130_000_00, 50_000_00), book.charged(80_000_00, day("2027-01-15")).due().take(3))
        // The changes of a purchase are told by month, also when only one of the two has that payment.
        val phone = CardCharge("phone", 1, listOf(Installment(1, day("2027-02-02"), 30_000_00, 0)))
        assertEquals(listOf(PaymentChange(day("2027-01-30"), 50_000_00, 50_000_00), PaymentChange(day("2027-02-02"), 50_000_00, 80_000_00)), book.changes(book + phone))
        val without = CardBook(0, today = book.today, cycle = book.cycle) + phone
        assertEquals(PaymentChange(day("2027-02-02"), 30_000_00, 80_000_00), without.changes(without + book.charges.single()).last())
        // Overdue, it is part of the first one.
        val late = book.copy(today = day("2027-02-01"))
        assertEquals(CardPayment(day("2027-02-02"), 100_000_00, lateMinor = 50_000_00), late.payments.first())
        book.sound(); late.sound()
    }

    @Test
    fun `BR-ACC-038 whatever the days of the card and what is owed, the payments add up to all of it, one a month`() {
        val random = Random(38)
        repeat(3_000) {
            val cycle = CardCycle(random.nextInt(1, 32), random.nextInt(1, 32)).takeIf { random.nextInt(4) > 0 }
            val on = today.plusDays(random.nextLong(0, 800))
            var book = CardBook(random.nextLong(-900_000_00, 200_000_00), today = on, cycle = cycle)
            repeat(random.nextInt(0, 5)) { i ->
                val installments = random.nextInt(1, 25)
                val all = Amortization.card(random.nextLong(1, 900_000_00), installments, listOf(purchases, advances, free, purchases.copy(firstInterestFree = true)).random(random), on.minusDays(random.nextLong(0, 200)), cycle)
                book += charge("$i", all, random.nextInt(0, installments))
            }
            repeat(random.nextInt(0, 4)) { book = book.charged(random.nextLong(1, 300_000_00), on.minusDays(random.nextLong(0, 60))) }
            if (random.nextInt(3) == 0) book = book.entered(random.nextLong(1, 500_000_00), since = random.nextBoolean())
            if (random.nextInt(3) == 0) book = book.copy(cycleSince = on.minusDays(random.nextLong(0, 60)))
            if (random.nextInt(3) == 0 && book.withoutInstallmentsMinor > 0) book = book.deferred(charge("rest", Amortization.card(random.nextLong(1, book.withoutInstallmentsMinor + 1), random.nextInt(1, 20), free, on, cycle)))
            repeat(random.nextInt(0, 3)) { i -> book = book.copy(fees = book.fees + FeeCharge("f$i", on.plusDays(random.nextLong(-90, 90)), 15_000_00)) }
            book.sound()
            val dates = book.payments.mapNotNull { it.date }
            assertEquals(dates.sorted().distinct(), dates)
            if (cycle != null) assertTrue(book.payments.zipWithNext { a, b -> java.time.YearMonth.from(a.date).plusMonths(1) == java.time.YearMonth.from(b.date) }.all { it })
        }
    }
}
