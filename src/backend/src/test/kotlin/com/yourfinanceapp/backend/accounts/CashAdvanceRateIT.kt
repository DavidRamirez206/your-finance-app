package com.yourfinanceapp.backend.accounts

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** DEC-173: a cash advance in installments uses the card's cash advance rate. */
class CashAdvanceRateIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    @Test
    fun `DEC-173 the card keeps its cash advance rate and its advances use it`() {
        val ana = registerUser()
        val card = UUID.randomUUID()
        val cash = UUID.randomUUID()
        fun ok(type: String, payload: Map<String, Any?>) = command(ana, type, payload, recordedAt = tick()).also { assertEquals("accepted", it.outcome, it.body.toString()) }
        ok("CreateAccount", mapOf("id" to card, "name" to "Visa", "description" to "", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32",
            "initialBalanceMinor" to 0, "creditLimitMinor" to 1_000_000_00, "interestRate" to "24", "rateType" to "namv", "cashAdvanceRate" to "36"))
        ok("CreateAccount", mapOf("id" to cash, "name" to "Wallet", "description" to "", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0))
        assertEquals(0, BigDecimal("36").compareTo(asUser(ana) { it.sql("select cash_advance_rate from app.account where id = ?").param(card).query(BigDecimal::class.java).single() }))
        ok("RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 300_000_00, "sourceAccountId" to card, "destinationAccountId" to cash,
            "paymentMethod" to "bank_transfer", "installments" to 3))
        val monthly = asUser(ana) { it.sql("select monthly_rate from app.installment_plan where account_id = ?").param(card).query(BigDecimal::class.java).single() }
        assertEquals(0, Rates.monthly(BigDecimal("36"), RateType.NAMV).setScale(12, java.math.RoundingMode.HALF_UP).compareTo(monthly.setScale(12, java.math.RoundingMode.HALF_UP)))
    }
}
