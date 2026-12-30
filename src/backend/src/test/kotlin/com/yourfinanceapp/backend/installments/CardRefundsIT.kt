package com.yourfinanceapp.backend.installments

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** What comes back to a credit card of one of its purchases lowers first that purchase, and then its other debts (FR-TRX-031, BR-TRX-031, DEC-307). */
class CardRefundsIT : PaidCards() {
    /** A card with a purchase of 600,000.00 in 6, of which 407,866.71 are left, and with a cash advance of 400,000.00 in 36 when it is asked for, 2 of each one paid. */
    private inner class Card(withAdvance: Boolean) {
        val user = registerUser()
        val card = account(user, "Visa", "credit_card", 0, *terms.toList().toTypedArray())
        val from = account(user, "Checking", "checking", 1_000_000_00)
        val phone: UUID
        val advance: UUID?

        init {
            on("2026-10-10")
            phone = buy(user, card, 600_000_00, 6)
            advance = if (withAdvance) move(user, card, account(user, "Savings", "savings", 0), 400_000_00, 36) else null
            for (day in listOf("2026-11-05", "2026-12-05")) { on(day); listOfNotNull(phone, advance).forEach { installment(user, from, it) } }
            on("2026-12-20")
        }
    }

    private fun refund(user: TestUser, purchase: UUID, amount: Long, id: UUID = UUID.randomUUID()): UUID = id.also { ok(run(user, "RefundExpense", mapOf("id" to it, "expenseId" to purchase, "amountMinor" to amount))) }
    private fun delete(user: TestUser, id: UUID): CommandAnswer = run(user, "DeleteTransaction", mapOf("id" to id))

    @Test
    fun `AC-TRX-031-10 what is left over lowers the others, and it is all given back`() = with(Card(withAdvance = true)) {
        val before = Triple(rows(user, phone), rows(user, advance!!), balance(user, card))
        val id = refund(user, phone, 600_000_00)
        assertEquals(emptyList<Row>() to "completed", left(user, phone) to status(user, phone))
        assertEquals(List(33) { 8_525_47L } + 8_525_41L, left(user, advance).map { it.amount })
        assertEquals(before.second.map { it.due }, rows(user, advance).map { it.due })
        assertEquals(-193_730_93L, balance(user, card))
        asksFor(user, card, from, 8_525_47)
        ok(delete(user, id))
        assertEquals(before, Triple(rows(user, phone), rows(user, advance), balance(user, card)))
        assertEquals("active", status(user, phone))
        asksFor(user, card, from, 124_096_12)
    }

    @Test
    fun `AC-TRX-031-11 of a purchase already paid`() = with(Visa()) {
        val shoes = buy(user, card, 100_000_00)
        move(user, from, card, 100_000_00)
        on("2026-12-20")
        val before = left() to balances()
        // In two parts: what the first one lowered does not count for the second.
        val first = refund(user, shoes, 60_000_00)
        val second = refund(user, shoes, 40_000_00)
        assertEquals(List(9) { 38_867_35L } to 38_867_33L, left().map { it.amount }.let { it.dropLast(1) to it.last() })
        asksFor(38_867_35)
        for (id in listOf(second, first)) ok(delete(user, id))
        assertEquals(before, left() to balances())
    }

    @Test
    fun `BR-ACC-037 a purchase that came back whole follows the card, and returns as it charges now`() = with(Visa()) {
        val desk = buy(user, card, 120_000_00, 4)
        val id = refund(user, desk, 120_000_00)
        assertEquals(emptyList<Row>() to "completed", rows(user, desk) to status(user, desk))
        val since = one(user, "select version::text from app.planned_payment where id = ?::uuid", payment(desk))!!.toLong()
        ok(run(user, "SetCardCharging", mapOf("id" to card, "method" to "constant_principal", "pendingToo" to true)))
        // The other devices of the user learn how it is charged, although nothing of it is pending.
        val told = mapper.readTree(mockMvc.perform(get("/v1/changes?since=$since&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)
            .path("changes").map { it.path("row") }.single { it.path("id").asText() == payment(desk) }
        assertEquals("constant_principal", told.path("plan_method").asText())
        ok(delete(user, id))
        assertEquals(List(4) { 30_000_00L }, left(user, desk).map { it.principal })
        assertEquals("4", one(user, "select installments::text from app.installment_plan where id = ?", planOf(desk)))
    }

    @Test
    fun `BR-ACC-041 what a deleted refund kept stays as it was when its debt has no installments any more`() = with(Visa()) {
        val desk = buy(user, card, 120_000_00, 12)
        val deleted = refund(user, desk, 20_000_00)
        ok(delete(user, deleted))
        val id = refund(user, desk, 30_000_00)
        fun kept(id: UUID) = one(user, "select prepaid_plan from app.transaction where id = ?", id)
        val before = kept(deleted)
        ok(run(user, "TakeBackInstallments", mapOf("id" to planOf(desk))))
        assertEquals(before to null, kept(deleted) to kept(id))
    }

    @Test
    fun `AC-TRX-031-12 with nothing else owed it stays in favor of the user`() = with(Card(withAdvance = false)) {
        val id = refund(user, phone, 600_000_00)
        assertEquals(emptyList<Row>() to 192_133_29L, left(user, phone) to balance(user, card))
        assertEquals("br_acc_044.changed", reason(send(user, card, from, 1, 1)))
        // Something bought then is paid first with it.
        on("2026-12-21")
        val table = buy(user, card, 300_000_00)
        asksFor(user, card, from, 107_866_71)
        ok(delete(user, table)); ok(delete(user, id))
        assertEquals(4, left(user, phone).size)
    }

    @Test
    fun `AC-TRX-031-13 what has no installments goes before what is free of interest`() = with(Card(withAdvance = false)) {
        val (table, lamp) = buy(user, card, 400_000_00, 4, happened = "2026-12-14", free = true) to buy(user, card, 100_000_00, happened = "2026-12-14")
        asksFor(user, card, from, 307_115_49)
        val id = refund(user, phone, 600_000_00)
        assertEquals(List(3) { 76_966_68L } + 76_966_67L, left(user, table).map { it.amount })
        assertEquals("$card|10000000|", one(user, "select prepaid_plan from app.transaction where id = ?", id)!!.lines().last())
        asksFor(user, card, from, 76_966_68)
        // The lamp was already paid with it, so what comes back of the lamp lowers the table.
        refund(user, lamp, 100_000_00)
        assertEquals(List(3) { 51_966_68L } + 51_966_67L, left(user, table).map { it.amount })
    }
}
