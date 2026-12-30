package com.yourfinanceapp.backend.installments

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.account.CardPaymentIds
import com.yourfinanceapp.rules.interest.PlanIds
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** What a credit card asks for on each of its dates, from what happened around its last cuts (BR-ACC-034, BR-ACC-038, DEC-305). */
class CardDatesIT : PaidCards() {
    private fun refund(user: TestUser, expense: UUID, amount: Long): UUID = UUID.randomUUID().also { ok(run(user, "RefundExpense", mapOf("id" to it, "expenseId" to expense, "amountMinor" to amount))) }
    private fun put(user: TestUser, card: UUID, amount: Long, vararg what: Pair<String, Any?>): CommandAnswer =
        ok(run(user, "PutInInstallments", mapOf("id" to UUID.randomUUID(), "accountId" to card, "amountMinor" to amount) + what))
    private fun since(user: TestUser, card: UUID) = one(user, "select cycle_since::text from app.account where id = ?", card)
    private fun change(user: TestUser, card: UUID, balance: Long, vararg now: Pair<String, Any?>): CommandAnswer = ok(
        run(user, "UpdateAccount", mapOf("id" to card, "name" to "Visa", "description" to "", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance, "pendingToo" to false) + terms + now),
    )

    @Test
    fun `AC-ACC-035-12 in favor, and something bought after the cut`() {
        for (day in listOf("2026-12-14", "2026-12-18")) with(Visa()) {
            on(day)
            move(user, from, card, 100_000_00)
            on("2026-12-20")
            // That of March: the money covers those of January and February.
            asksFor(50_000_00)
            assertEquals("2027-03-05", left()[2].due)
            buy(user, card, 80_000_00)
            asksFor(80_000_00)
            // With what was in favor, the 80,000.00 pay the purchase and both installments: 17,144.83 of interest.
            assertEquals(listOf("transfer Checking 6285517", "expense Checking 1714483"), recorded(pay(80_000_00, 80_000_00)))
            assertEquals("2027-03-05" to -366_274_08L, left().first().due to balance(user, card))
            asksFor(50_000_00)
        }
    }

    @Test
    fun `AC-ACC-035-13 paid with a transfer`() {
        with(Visa(paid = 1)) {
            // Instead of confirming the installment of December.
            on("2026-11-28")
            move(user, from, card, 50_000_00)
            on("2026-12-20")
            asksFor(50_000_00)
            buy(user, card, 80_000_00)
            asksFor(50_000_00)
            pay(50_000_00, 50_000_00)
            asksFor(130_000_00)
        }
    }

    @Test
    fun `AC-ACC-035-14 AC-ACC-042-41 overdue without installments`() {
        with(Visa(paid = 1)) {
            on("2026-11-14")
            buy(user, card, 100_000_00)
            on("2026-12-20")
            asksFor(200_000_00)
            val some = pay(120_000_00, 200_000_00)
            assertEquals(listOf("confirmed", "pending"), rows(user, laptop).drop(1).take(2).map { it.state })
            assertEquals("$card|7000000|", one(user, "select prepaid_plan from app.transaction where id = ?::uuid", CardPaymentIds.transfer(some.toString())))
            asksFor(80_000_00)
            ok(delete(CardPaymentIds.transfer(some.toString())))
            asksFor(200_000_00)
        }
        with(Visa(paid = 1)) {
            for (day in listOf("2026-11-14" to 100_000_00L, "2026-12-10" to 30_000_00L)) { on(day.first); buy(user, card, day.second) }
            on("2026-12-20")
            asksFor(230_000_00)
            move(user, from, card, 160_000_00)
            asksFor(70_000_00)
        }
    }

    @Test
    fun `AC-ACC-042-42 what is missing of something overdue`() {
        with(Visa(paid = 1)) {
            on("2026-12-20")
            asksFor(100_000_00)
            val overdue = pay(30_000_00, 100_000_00)
            fun kept(payment: UUID) = one(user, "select prepaid_plan from app.transaction where origin_ref = ? and prepaid_plan is not null", payment)
            assertEquals("$card|2000000|2026-12-05:2000000:0|unpaid", kept(overdue))
            assertEquals("confirmed", rows(user, laptop)[1].state)
            asksFor(70_000_00)
            val transfer = move(user, from, card, 5_000_00)
            asksFor(65_000_00)
            val next = pay(25_000_00, 65_000_00)
            assertEquals("$card|1500000|\n$card|4000000|2027-01-05:4000000:0|unpaid", kept(next))
            asksFor(40_000_00)
            // Without them it asks for the same as before each one.
            for ((movement, asked) in listOf(CardPaymentIds.transfer(next.toString()) to 65_000_00L, "$transfer" to 70_000_00L, CardPaymentIds.transfer(overdue.toString()) to 100_000_00L)) { ok(delete(movement)); asksFor(asked) }
        }
    }

    @Test
    fun `AC-ACC-035-16 BR-TRX-031 what came back`() {
        with(Visa()) {
            val table = buy(user, card, 100_000_00)
            on("2026-12-18")
            val chair = buy(user, card, 60_000_00)
            on("2026-12-20")
            refund(user, table, 40_000_00)
            refund(user, chair, 10_000_00)
            asksFor(110_000_00)
            // What is left of the first one, in installments: what came back of it is no longer money.
            put(user, card, 60_000_00, "transactionId" to table, "installments" to 3, "ratePercent" to "0")
            asksFor(70_000_00)
            pay(70_000_00, 70_000_00)
            asksFor(120_000_00)
        }
        with(Visa()) {
            // All of the laptop, with two installments paid: what they paid is in favor.
            on("2026-12-20")
            refund(user, laptop, 528_767_06)
            assertEquals(emptyList<Row>() to 79_637_81L, left() to balance(user, card))
            buy(user, card, 100_000_00)
            asksFor(20_362_19)
        }
    }

    @Test
    fun `AC-ACC-038-16 more than what the last statement has`() {
        with(Visa()) {
            buy(user, card, 100_000_00)
            on("2026-12-18")
            buy(user, card, 80_000_00)
            on("2026-12-20")
            put(user, card, 120_000_00, "installments" to 4, "ratePercent" to "0")
            asksFor(80_000_00)
            pay(80_000_00, 80_000_00)
            asksFor(140_000_00)
        }
    }

    @Test
    fun `AC-ACC-038-17 AC-ACC-035-15 a new card that already owed something`() {
        val user = registerUser()
        on("2026-12-20")
        val from = account(user, "Savings", "savings", 1_000_000_00)
        val card = account(user, "Visa", "credit_card", -500_000_00, *terms.toList().toTypedArray())
        fun asksFor(amount: Long) = asksFor(user, card, from, amount)
        assertEquals("2026-12-20", since(user, card))
        asksFor(500_000_00)
        put(user, card, 500_000_00, "installments" to 10, "ratePercent" to "0")
        asksFor(50_000_00)
        on("2026-12-21")
        buy(user, card, 80_000_00)
        asksFor(50_000_00)
        on("2026-12-28")
        move(user, from, card, 50_000_00)
        asksFor(130_000_00)
        // A card without its days, and any other account, have no day either.
        assertEquals(null to null, since(user, account(user, "Other", "credit_card", 0, *(terms - "cutoffDay" - "paymentDay").toList().toTypedArray())) to since(user, account(user, "Cash", "cash", 0)))
    }

    @Test
    fun `AC-ACC-041-14 since when it has its days`() {
        with(Visa()) {
            assertEquals("2026-10-10", since(user, card))
            buy(user, card, 100_000_00, happened = "2026-11-20")
            on("2026-12-20")
            asksFor(150_000_00)
            change(user, card, 0, "name" to "Other name")
            assertEquals("2026-10-10", since(user, card))
            change(user, card, 0, "cutoffDay" to 25, "paymentDay" to 10)
            assertEquals("2026-12-20", since(user, card))
            asksFor(150_000_00)
            on("2026-12-21")
            change(user, card, 0, "cutoffDay" to null, "paymentDay" to null)
            assertEquals(null, since(user, card))
            change(user, card, 0)
            assertEquals("2026-12-21", since(user, card))
        }
        // What it owed at first is what it owes today when it is said again.
        val user = registerUser()
        on("2026-11-20")
        val (from, card) = account(user, "Savings", "savings", 0) to account(user, "Visa", "credit_card", -300_000_00, *terms.toList().toTypedArray())
        on("2026-12-20")
        change(user, card, -300_000_00)
        assertEquals("2026-11-20", since(user, card))
        change(user, card, -400_000_00)
        assertEquals("2026-12-20", since(user, card))
        asksFor(user, card, from, 400_000_00)
    }

    @Test
    fun `BR-ACC-034 BR-ACC-038 the day is that of the user, and the money that of the card`() {
        with(Visa()) {
            // Before midnight of the day of the cut, which is already the next day in UTC, and after it.
            fun buyAt(instant: String, amount: Long) = ok(command(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category(user, "food_drinks_restaurant"), "paymentMethod" to "credit_card"), recordedAt = Instant.parse(instant)))
            buyAt("2026-12-16T04:59:00Z", 10_000_00)
            buyAt("2026-12-16T05:00:00Z", 1_000_00)
            on("2026-12-20")
            asksFor(60_000_00)
            asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD') on conflict do nothing").param(user.id).update() }
            val dollars = account(user, "Dollars", "savings", 100_00, "currency" to "USD")
            ok(run(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 10_00, "sourceAccountId" to dollars, "destinationAccountId" to card, "destinationAmountMinor" to 40_000_00, "paymentMethod" to "bank_transfer")))
            asksFor(20_000_00)
        }
    }

    @Test
    fun `BR-ACC-038 the phones receive what they need to ask for the same`() {
        with(Visa()) {
            on("2026-12-18")
            buy(user, card, 90_000_00)
            on("2026-12-20")
            val part = UUID.randomUUID()
            ok(run(user, "PutInInstallments", mapOf("id" to part, "accountId" to card, "amountMinor" to 90_000_00, "installments" to 3, "ratePercent" to "0")))
            val changes = mapper.readTree(mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)["changes"]
            fun row(table: String, id: String): JsonNode = changes.filter { it["table"].asText() == table }.map { it["row"] }.last { it["id"].asText() == id }
            assertEquals("2026-10-10", row("account", card.toString())["cycle_since"].asText())
            assertEquals("2026-12-20" to 90_000_00L, row("planned_payment", PlanIds.payment(part.toString())).let { it["plan_start_on"].asText() to it["plan_principal_minor"].asLong() })
            assertEquals("2026-10-10" to 528_767_06L, row("planned_payment", payment(laptop)).let { it["plan_start_on"].asText() to it["plan_principal_minor"].asLong() })
        }
    }
}
