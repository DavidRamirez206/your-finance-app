package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.interest.PrepayMode
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** What a card asks for comes from what is added up around its last cut: it has to be the same as following each charge and all the money that entered it. */
class CardFollowedTest {
    /** Something owed without installments that is paid until [due]; [bought], with a purchase. */
    private class Owed(val due: LocalDate, var amount: Long, val bought: Boolean = false)

    /** A purchase, of which [planned] is in the installments of [charge] and the rest in what is [owed]; [back] came back of it, and [aside] of that lowered no installment. */
    private class Purchase(val id: String, val on: LocalDate, val amount: Long, val owed: Owed) {
        var planned = 0L
        var charge: String? = null
        var back = 0L
        var aside = 0L
        val left get() = amount - back
        val without get() = Bought(on, max(0, amount - planned - aside))
    }

    private class Followed(private val cycle: CardCycle, private val since: LocalDate, opening: Long) {
        private var balance = -opening
        private var plans = emptyList<CardCharge>()
        val purchases = mutableListOf<Purchase>()

        /** All that was ever charged without installments, but for what was put in them later, and all that entered the card to pay it. What it owed at first is paid on its first payment day. */
        private val owed = mutableListOf(Owed(cycle.paymentFrom(since), opening))
        private var money = 0L
        var untouched = true
            private set

        /** What the card keeps of it, with its day. */
        private val movements = mutableListOf<CardMovement>()
        private val payments = mutableListOf<Pair<LocalDate, String>>()
        private val starts = mutableListOf<PlanStart>()

        private fun plan(id: String, on: LocalDate, amount: Long, installments: Int, terms: PlanTerms) {
            plans = plans + Amortization.card(amount, installments, terms, on, cycle).let { CardCharge(id, it.size, it, terms = terms) }
        }

        fun buy(on: LocalDate, amount: Long): Purchase {
            val until = cycle.paymentOf(cycle.cutOf(on)).let { if (it < since) cycle.paymentFrom(since) else it }
            movements += CardMovement("m${movements.size}", on, amount, entered = false)
            balance -= amount
            return Purchase(movements.last().id, on, amount, Owed(until, amount, bought = true).also { owed += it }).also { purchases += it }
        }

        fun enter(on: LocalDate, amount: Long) {
            movements += CardMovement("m${movements.size}", on, amount, entered = true)
            money += amount; balance += amount; untouched = false
        }

        /** What comes back lowers debts and, for the rest, is money like any other once the statement of the purchase closed. Before, it lowers the purchase. */
        fun comeBack(on: LocalDate, purchase: Purchase, amount: Long) {
            val refund = (CardRefunds.of(read(on), amount, purchase.charge, purchase.without) as RuleResult.Ok).value
            movements += CardMovement("m${movements.size}", on, amount, entered = true, purchase.id, refund.kept("card", plans.associate { it.id to 1L }))
            var entered = refund.asideMinor
            // What was put in installments later was not of one purchase in particular, but of what was bought until the same day.
            if (cycle.cutOf(purchase.on) >= on) for (it in listOf(purchase.owed) + owed.filter { it.bought && it.due == purchase.owed.due }) {
                val part = minOf(it.amount, entered, purchase.without.amountMinor - refund.asideMinor + entered)
                if (part > 0) { it.amount -= part; entered -= part }
            }
            if (entered > 0) { money += entered; untouched = false }
            purchase.back += amount; purchase.aside += refund.asideMinor
            balance += amount; plans = refund.after.charges
            // What was seen before it is what is read after it.
            assertEquals(refund.after.payments, read(on).payments)
        }

        /** All of it, or [amount]: what is left is still owed without them. */
        fun putInInstallments(id: String, on: LocalDate, purchase: Purchase, amount: Long, installments: Int, terms: PlanTerms) {
            plan(id, purchase.on, amount, installments, terms)
            starts += PlanStart(on, amount, of = purchase.id)
            purchase.owed.amount -= amount
            purchase.charge = id; purchase.planned = amount
        }

        /** [amount] is taken from the oldest that was charged without installments. */
        fun defer(id: String, on: LocalDate, amount: Long, installments: Int) {
            plan(id, on, amount, installments, PlanTerms(BigDecimal.ZERO))
            starts += PlanStart(on, amount)
            var left = amount
            for (it in owed.sortedBy { it.due }) { val part = min(it.amount, left); it.amount -= part; left -= part }
            assertEquals(0, left)
        }

        fun pay(on: LocalDate, said: CardPay) {
            val paid = (CardPayments.pay(read(on), said) as RuleResult.Ok).value
            balance = paid.after.balanceMinor
            plans = paid.after.charges
            money += paid.asideMinor; untouched = false
            paid.unpaid?.let { owed += Owed(it.on, it.amountMinor) }
            PrepaidPlan.encode(listOfNotNull(PrepaidPlan.aside("card", paid.asideMinor), paid.unpaid?.let { PrepaidPlan.unpaid("card", it.on, it.amountMinor) }))?.let { payments += on to it }
            // The next thing that is read of the card is what the payment said that would be.
            assertEquals(paid.after.payments, read(on).payments)
        }

        /** What both sides read of it. */
        fun read(today: LocalDate): CardBook {
            // They keep only what matters.
            val from = CardPeriods.since(cycle, today)!!
            val (statement, afterCut) = CardPeriods.of("card", cycle, today, movements.filter { it.on >= from }, payments.filter { it.first >= from }, starts)
            return CardBook(balance, plans, afterCut, cycle = cycle, today = today, statement = statement, cycleSince = since)
        }

        /** What all that money, the oldest first, leaves of each payment. */
        fun asks(today: LocalDate): List<CardPayment> {
            val first = YearMonth.from(cycle.dueDate(cycle.lastCut(today), 1))
            var covered = money
            val left = (plans.flatMap { it.pending }.map { it.dueDate to it.principalMinor + it.interestMinor } + owed.map { it.due to it.amount }).sortedBy { it.first }
                .map { (due, amount) -> val part = min(covered, amount); covered -= part; due to amount - part }.filter { it.second > 0 }
            return left.groupBy { (due, _) -> if (due < today) 0 else ChronoUnit.MONTHS.between(first, YearMonth.from(due)).toInt() }.toSortedMap().map { (month, asked) ->
                CardPayment(cycle.dueDate(cycle.lastCut(today), month + 1), asked.sumOf { it.second }, lateMinor = asked.filter { it.first < today }.sumOf { it.second })
            }
        }
    }

    @Test
    fun `BR-ACC-038 what is added up around the last cut asks for the same as following each charge`() {
        val random = Random(5)
        val rates = listOf(PlanTerms(BigDecimal.ZERO), PlanTerms(BigDecimal("0.02")), PlanTerms(BigDecimal("0.025"), firstInterestFree = true))
        val seen = mutableMapOf<String, Int>()
        repeat(1_500) { round ->
            val cycle = CardCycle(random.nextInt(1, 32), random.nextInt(1, 32))
            var on = LocalDate.of(2026, random.nextInt(1, 13), random.nextInt(1, 29))
            val opening = if (random.nextBoolean()) random.nextLong(1, 500_000_00) else 0
            val card = Followed(cycle, since = on, opening)
            var done = "$round $cycle $on $opening"
            repeat(25) { step ->
                on = on.plusDays(random.nextLong(0, 12))
                val book = card.read(on)
                val amount = random.nextLong(1, 200_000_00)
                // One that is not partly in installments with other things.
                val purchase = card.purchases.filter { it.left > 0 && it.back == 0L && it.owed.amount == it.amount }.randomOrNull(random)
                val any = card.purchases.filter { it.left > 0 }.randomOrNull(random)
                val what = when (random.nextInt(8)) {
                    0, 1 -> { card.buy(on, amount); "buy" }
                    2 -> { card.putInInstallments("p$step", on, card.buy(on, amount), amount, random.nextInt(2, 13), rates.random(random)); "in installments" }
                    3 -> { card.enter(on, amount); "enter" }
                    4 -> if (any == null) "" else { card.comeBack(on, any, if (random.nextBoolean()) any.left else random.nextLong(1, any.left + 1)); "back" }
                    5 -> if (purchase == null || purchase.amount > book.withoutInstallmentsMinor) "" else { card.putInInstallments("p$step", on, purchase, if (random.nextBoolean()) purchase.amount else random.nextLong(1, purchase.amount + 1), random.nextInt(2, 13), rates.random(random)); "put" }
                    // Before anything enters the card: when money entered before, nobody knows which of the oldest it paid.
                    6 -> if (book.withoutInstallmentsMinor == 0L || !card.untouched) "" else { card.defer("p$step", on, random.nextLong(1, book.withoutInstallmentsMinor + 1), random.nextInt(1, 13)); "defer" }
                    else -> if (book.payments.none { it.amountMinor > 0 }) "" else {
                        val minimum = book.payments.first { it.amountMinor > 0 }.amountMinor
                        val said = CardPay(listOf(minimum, random.nextLong(1, minimum + 1), minimum + amount).random(random), PrepayMode.entries.random(random))
                        card.pay(on, said); "pay ${said.amountMinor}"
                    }
                }
                seen.merge(what.substringBefore(" 1").substringBefore(" 2").ifEmpty { "nothing" }.takeWhile { !it.isDigit() }.trim(), 1, Int::plus)
                done += "\n$on $what $amount"
                for (day in listOf(on, on.plusDays(random.nextLong(0, 70)))) {
                    val payments = card.read(day).payments.filter { it.amountMinor > 0 }
                    // Paid on day 30, the statements that close in February and March are paid on the same day: of what is older, nobody knows what is of February.
                    val known = cycle.paymentOf(cycle.lastCut(cycle.lastCut(day))) < day
                    fun List<CardPayment>.compared() = if (known) this else map { it.copy(lateMinor = 0) }
                    assertEquals(card.asks(day).compared(), payments.compared(), "$done\non $day ${card.read(day)}")
                }
            }
        }
        assertTrue(listOf("buy", "in installments", "enter", "back", "put", "defer", "pay").all { (seen[it] ?: 0) > 500 }, "$seen")
    }
}
