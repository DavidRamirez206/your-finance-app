package com.yourfinanceapp.backend.installments

import com.yourfinanceapp.rules.account.CardPaymentIds
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** How the bank of a credit card charges, as the amount that the user pays showed it (FR-ACC-044, BR-ACC-048): the same commands, in the order in which the device uploads them. */
class LearnedChargingIT : PaidCards() {
    private fun Visa.learn(vararg charging: Pair<String, Any?>) = ok(run(user, "SetCardCharging", mapOf("id" to card, "firstInterestFree" to false, "pendingToo" to true) + charging))
    private fun Visa.charges() = one(user, "select concat_ws(' ', installment_method, first_interest_free) from app.account where id = ?", card)

    @Test
    fun `AC-ACC-044-01 AC-ACC-044-12 AC-ACC-044-14 the installments go down, and still do without the payment`() {
        with(Visa()) {
            on("2026-12-20")
            learn("method" to "constant_principal")
            val id = pay(53_895_52, 53_895_52)
            assertEquals(listOf("transfer Checking 4491293", "expense Checking 898259"), recorded(id))
            assertEquals(Triple(9, 52_997_26L, 45_811_14L), left().let { Triple(it.size, it.first().amount, it.last().amount) })
            asksFor(52_997_26)
            ok(delete(CardPaymentIds.interest(id.toString())))
            assertEquals(1_000_000_00L to -449_129_25L, balances())
            asksFor(53_895_52)
            assertEquals("constant_principal f", charges())
        }
    }

    @Test
    fun `AC-ACC-044-03 the first payment of a purchase has no interest`() {
        with(Visa()) {
            val phone = buy(user, card, 600_000_00, 6, happened = "2026-12-10")
            on("2026-12-20")
            asksFor(157_115_49)
            learn("firstInterestFree" to true)
            val id = pay(145_115_49, 145_115_49)
            assertEquals(listOf("transfer Checking 13613290", "expense Checking 898259"), recorded(id))
            assertEquals(Row("2027-01-05", 95_115_49, 0, "confirmed") to Row("2027-02-05", 97_017_80, 22_097_69, "pending"), rows(user, phone).take(2).let { it[0] to it[1] })
            asksFor(169_115_49)
        }
    }

    @Test
    fun `AC-ACC-044-04 AC-ACC-044-11 nothing is left of what was said of the statement`() {
        with(Visa()) {
            on("2026-12-20")
            ok(run(user, "SayCardStatement", mapOf("id" to card, "askedMinor" to 50_000_00L, "moreInterestMinor" to 2_000_00L)))
            asksFor(52_000_00)
            learn("method" to "constant_principal")
            // What was said was more than what was calculated then, so it is taken back.
            asksFor(55_895_52)
            ok(run(user, "SayCardStatement", mapOf("id" to card, "askedMinor" to 0L)))
            asksFor(53_895_52)
            assertEquals(1_000_000_00L to -449_129_25L, balances())
            val id: UUID = pay(53_900_00, 53_895_52, "moreInterestMinor" to 4_48L)
            assertEquals(listOf("transfer Checking 4491293", "expense Checking 898707"), recorded(id))
            asksFor(52_997_26)
        }
    }
}
