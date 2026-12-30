package com.yourfinanceapp.backend.installments

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.rules.account.CardPaymentIds
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** What the user says that the statement of a credit card asks for, before paying it (FR-ACC-043, BR-ACC-047, DEC-304). */
class CardStatementIT : PaidCards() {
    private fun Visa.say(asked: Long, vararg billed: Pair<String, Any?>, card: UUID = this.card): CommandAnswer = run(user, "SayCardStatement", mapOf("id" to card, "askedMinor" to asked) + billed)
    /** What is kept of it: when its payment is due, the interest, the late interest and the debt with only its interest. */
    private fun Visa.kept() = one(user, "select concat_ws(' ', statement_on, statement_more_minor, statement_late_minor, statement_only) from app.account where id = ?", card)
    private fun Visa.said(payment: UUID) = one(user, "select prepaid_plan from app.transaction where origin_ref = ? and prepaid_plan is not null", payment)?.lines()?.singleOrNull { it.endsWith("|said") }

    @Test
    fun `AC-ACC-043-01 AC-ACC-043-02 AC-ACC-043-12 it is the minimum payment until it is paid, and again without the payment`() {
        with(Visa()) {
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            ok(say(50_000_00, "moreInterestMinor" to 2_000_00))
            assertEquals("2027-01-05 200000 0", kept())
            assertEquals(before, rows(user, laptop) to balances())
            asksFor(52_000_00)
            val id = pay(52_000_00, 52_000_00)
            assertEquals(listOf("transfer Checking 4101741", "expense Checking 1098259"), recorded(id))
            assertEquals(Row("2027-01-05", 41_017_41, 10_982_59, "confirmed"), rows(user, laptop)[2])
            assertEquals("$card|200000|2027-01-05:200000:0|said", said(id))
            asksFor(50_000_00)
            // The payment changes nothing of what was said, so without it the card asks for it again.
            assertEquals("2027-01-05 200000 0", kept())
            ok(delete(CardPaymentIds.interest(id.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            asksFor(52_000_00)
        }
    }

    @Test
    fun `AC-ACC-043-03 AC-ACC-043-05 in parts, and back again`() {
        with(Visa()) {
            on("2026-12-20")
            ok(say(50_000_00, "moreInterestMinor" to 2_000_00))
            val little = pay(5_000_00, 52_000_00)
            assertEquals(listOf("transfer Checking 500000") to null, recorded(little) to said(little))
            asksFor(47_000_00)
            val more = pay(20_000_00, 47_000_00)
            assertEquals(listOf("transfer Checking 901741", "expense Checking 1098259"), recorded(more))
            asksFor(27_000_00)
            // Said again after a part: what was already paid of it is still of the statement.
            ok(say(27_000_00, "moreInterestMinor" to 500_00))
            assertEquals("2027-01-05 250000 0", kept())
            asksFor(27_500_00)
            val rest = pay(27_500_00, 27_500_00)
            assertEquals(listOf("transfer Checking 2700000", "expense Checking 50000"), recorded(rest))
            asksFor(50_000_00)
            for ((payment, asked) in listOf(rest to 27_500_00L, more to 47_500_00L, little to 52_500_00L)) { ok(delete(one(user, "select id::text from app.transaction where origin_ref = ? order by type limit 1", payment)!!)); asksFor(asked) }
        }
    }

    @Test
    fun `AC-ACC-043-04 AC-ACC-043-09 more than it, and everything`() {
        with(Visa()) {
            on("2026-12-20")
            ok(say(50_000_00, "moreInterestMinor" to 2_000_00))
            val before = rows(user, laptop) to balances()
            val ahead = pay(152_000_00, 52_000_00)
            assertEquals(List(6) { 50_000_00L } + 32_209_50L, left().map { it.amount })
            assertEquals("2027-01-05 200000 0", kept())
            ok(delete(CardPaymentIds.transfer(ahead.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            val all = pay(460_111_84, 52_000_00)
            assertEquals(listOf("transfer Checking 44912925", "expense Checking 1098259"), recorded(all))
            assertEquals(emptyList<Row>() to 0L, left() to balance(user, card))
            ok(delete(CardPaymentIds.transfer(all.toString())))
            asksFor(52_000_00)
        }
    }

    @Test
    fun `AC-ACC-043-06 only the interest of a debt`() {
        with(Visa()) {
            val advance = advance()
            on("2026-12-20")
            val before = listOf(rows(user, laptop), rows(user, advance))
            ok(say(54_245_16, "interestOnly" to payment(advance)))
            assertEquals("2027-01-05 0 0 ${payment(advance)}", kept())
            asksFor(52_500_00)
            // Nothing of the plan changes until it is paid.
            assertEquals(before, listOf(rows(user, laptop), rows(user, advance)))
            val id = pay(52_500_00, 52_500_00)
            assertEquals(listOf("transfer Checking 4101741", "expense Checking 1148259"), recorded(id))
            assertEquals(Row("2027-01-05", 0, 2_500_00, "confirmed") to "2030-01-05", rows(user, advance).let { it.first() to it.last().due })
            asksFor(54_245_16)
            ok(delete(CardPaymentIds.interest(id.toString())))
            assertEquals(before, listOf(rows(user, laptop), rows(user, advance)))
            ok(say(54_245_16, "interestOnly" to "all"))
            asksFor(11_482_59)
        }
    }

    @Test
    fun `AC-ACC-043-07 AC-ACC-043-12 late interest goes first`() {
        with(Visa(paid = 1)) {
            on("2026-12-20")
            ok(say(100_000_00, "lateInterestMinor" to 402_13))
            assertEquals("2027-01-05 0 40213", kept())
            asksFor(100_402_13)
            val some = pay(200_00, 100_402_13)
            assertEquals(listOf("expense Checking 20000") to "$card|20000|2027-01-05:0:20000|said", recorded(some) to said(some))
            asksFor(100_202_13)
            val rest = pay(100_202_13, 100_202_13)
            assertEquals(setOf("transfer Checking 8123056", "expense Checking 1876944", "expense Checking 20213"), recorded(rest).toSet())
            asksFor(50_000_00)
            ok(delete(CardPaymentIds.lateInterest(rest.toString())))
            asksFor(100_202_13)
            ok(delete(CardPaymentIds.lateInterest(some.toString())))
            asksFor(100_402_13)
        }
    }

    @Test
    fun `AC-ACC-043-10 BR-ACC-047 it is of that statement alone`() {
        with(Visa(paid = 0)) {
            on("2026-11-20")
            val book = 100_000_00L
            ok(say(book, "lateInterestMinor" to 1_000_00))
            assertEquals("2026-12-05 0 100000", kept())
            on("2026-12-15")
            asksFor(101_000_00)
            on("2026-12-16")
            asksFor(150_000_00)
            // Other days are another statement too.
            ok(say(150_000_00, "lateInterestMinor" to 1_000_00))
            asksFor(151_000_00)
            val account = mapOf("id" to card, "name" to "Visa", "description" to "", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0)
            ok(run(user, "UpdateAccount", account + terms + mapOf("paymentDay" to 8, "pendingToo" to false)))
            asksFor(150_000_00)
        }
    }

    @Test
    fun `AC-ACC-043-11 back to what was calculated`() {
        with(Visa()) {
            on("2026-12-20")
            ok(say(50_000_00, "moreInterestMinor" to -500_00))
            asksFor(49_500_00)
            ok(say(50_000_00))
            assertEquals("", kept())
            asksFor(50_000_00)
            ok(say(50_000_00, "moreInterestMinor" to 2_000_00))
            ok(say(50_000_00, "moreInterestMinor" to 0, "lateInterestMinor" to 0))
            assertEquals("", kept())
        }
    }

    @Test
    fun `AC-ACC-043-13 interest of what has no installments`() {
        with(Visa(paid = 0)) {
            ok(delete(laptop.toString()))
            on("2026-12-14")
            buy(user, card, 100_000_00)
            on("2026-12-20")
            ok(say(100_000_00, "moreInterestMinor" to 2_000_00))
            asksFor(102_000_00)
            val some = pay(1_000_00, 102_000_00)
            assertEquals(listOf("expense Checking 100000") to -100_000_00L, recorded(some) to balance(user, card))
            asksFor(101_000_00)
            assertEquals(listOf("transfer Checking 10000000", "expense Checking 100000"), recorded(pay(101_000_00, 101_000_00)))
            assertEquals("br_acc_044.changed", reason(send(1, 1)), "there is nothing to pay")
        }
    }

    @Test
    fun `AC-ACC-043-14 the bank asked for another amount in the end`() {
        with(Visa()) {
            on("2026-12-20")
            ok(say(50_000_00, "moreInterestMinor" to 2_000_00))
            val before = rows(user, laptop) to balances()
            for ((more, interest) in listOf(2_500_00L to 11_482_59L, 0L to 8_982_59L)) {
                val id = pay(50_000_00 + more, 52_000_00, "moreInterestMinor" to more)
                assertEquals(listOf("transfer Checking 4101741", "expense Checking $interest"), recorded(id))
                assertEquals("$card|200000|2027-01-05:200000:0|said", said(id))
                asksFor(50_000_00)
                ok(delete(CardPaymentIds.interest(id.toString())))
                assertEquals(before, rows(user, laptop) to balances())
                asksFor(52_000_00)
            }
        }
    }

    @Test
    fun `AC-ACC-043-15 AC-ACC-043-16 what is refused`() {
        with(Visa()) {
            on("2026-12-20")
            ok(say(50_000_00, "moreInterestMinor" to 2_000_00))
            for (more in listOf(100_000_00L, 13_473_88L, -8_982_60L)) assertEquals("br_acc_046.not_interest", reason(say(50_000_00, "moreInterestMinor" to more)))
            assertEquals("br_acc_046.not_interest", reason(say(50_000_00, "lateInterestMinor" to 1_00)), "nothing is overdue")
            assertEquals("br_acc_046.interest_only", reason(say(50_000_00, "interestOnly" to "other")))
            val other = account(user, "Other", "credit_card", 0, *(terms - "cutoffDay" - "paymentDay").toList().toTypedArray())
            buy(user, other, 100_000_00)
            assertEquals("br_acc_047.days", reason(say(100_000_00, "moreInterestMinor" to 2_000_00, card = other)))
            assertEquals("br_acc_047.credit_card_only", reason(say(0, "moreInterestMinor" to 2_000_00, card = from)))
            assertEquals("br_xct_008.not_found", reason(say(50_000_00, "moreInterestMinor" to 2_000_00, card = Visa().card)), "someone else's card")
            on("2026-12-21")
            assertEquals(400, run(user, "SayCardStatement", mapOf("id" to "x")).status)
            // Another device bought something before the cut, or paid the installment.
            val lunch = buy(user, card, 10_000_00, happened = "2026-12-14")
            assertEquals("br_acc_047.changed", reason(say(50_000_00, "moreInterestMinor" to 1_000_00)))
            // What was said before is still a difference with what is calculated now.
            assertEquals("2027-01-05 200000 0", kept())
            asksFor(62_000_00)
            ok(delete(lunch.toString()))
            // With its installment paid apart, the interest that the bank charged besides is still asked for, and nothing else.
            installment(laptop)
            asksFor(2_000_00)
            assertEquals(listOf("expense Checking 200000"), recorded(pay(2_000_00, 2_000_00)))
            asksFor(50_000_00)
            assertEquals("br_acc_047.nothing", reason(say(50_000_00, "moreInterestMinor" to 1_000_00)))
        }
    }

    @Test
    fun `BR-ACC-047 the phones receive it, and it goes with the card`() {
        with(Visa()) {
            on("2026-12-20")
            ok(say(50_000_00, "moreInterestMinor" to 2_000_00))
            val changes = mapper.readTree(mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)["changes"]
            val row: JsonNode = changes.filter { it["table"].asText() == "account" }.map { it["row"] }.last { it["id"].asText() == card.toString() }
            assertEquals(listOf("2027-01-05", "200000", "0", "null"), listOf("statement_on", "statement_more_minor", "statement_late_minor", "statement_only").map { row[it].asText() })
            // An account that is no longer a credit card has no statement.
            val other = account(user, "Other", "credit_card", -100_000_00, *terms.toList().toTypedArray())
            ok(say(100_000_00, "moreInterestMinor" to 1_000_00, card = other))
            ok(run(user, "UpdateAccount", mapOf("id" to other, "name" to "Other", "description" to "", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0)))
            assertNull(one(user, "select concat(statement_on, statement_more_minor, statement_late_minor) from app.account where id = ?", other)?.ifEmpty { null })
        }
    }
}
