package com.yourfinanceapp.backend.transactions

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Transfers and records whose accounts are missing, repeated or of another shape (BR-TRX-003, BR-XCT-008). */
class TransferEdgesIT : IntegrationTest() {
    private fun account(user: TestUser, currency: String = "COP", balance: Long = 1_000_000): UUID = UUID.randomUUID().also { id ->
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to "A$id".take(20), "description" to "Account", "type" to "savings", "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun transfer(user: TestUser, fields: Map<String, Any?>) = command(
        user, "RecordTransaction",
        mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 10_000, "paymentMethod" to "bank_transfer") + fields,
    )

    private fun balance(user: TestUser, id: UUID): Long =
        asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(id).query(Long::class.java).single() }

    @Test
    fun `BR-TRX-003 a transfer needs two different accounts, and an account of an expense is ignored`() {
        val user = registerUser()
        val a = account(user)
        val b = account(user)
        for (fields in listOf(
            mapOf("sourceAccountId" to a),
            mapOf("destinationAccountId" to b),
            mapOf("sourceAccountId" to a, "destinationAccountId" to a),
            mapOf("accountId" to a),
        )) {
            val answer = transfer(user, fields)
            assertEquals("rejected", answer.outcome, fields.toString())
            assertTrue(answer.ruleId!!.startsWith("BR-"), answer.ruleId)
        }
        assertEquals(1_000_000L to 1_000_000L, balance(user, a) to balance(user, b))
        // An account id sent with a transfer does not take part in it.
        val c = account(user)
        assertEquals("accepted", transfer(user, mapOf("sourceAccountId" to a, "destinationAccountId" to b, "accountId" to c)).outcome)
        assertEquals(listOf(990_000L, 1_010_000L, 1_000_000L), listOf(balance(user, a), balance(user, b), balance(user, c)))
    }

    @Test
    fun `BR-TRX-003 a transfer in one currency needs no arriving amount, and an expense needs its own account`() {
        val user = registerUser()
        val cop = account(user)
        val other = account(user)
        assertEquals("accepted", transfer(user, mapOf("sourceAccountId" to cop, "destinationAccountId" to other)).outcome)
        val expense = command(
            user, "RecordTransaction",
            mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 10_000, "paymentMethod" to "cash", "sourceAccountId" to cop),
        )
        assertEquals("rejected", expense.outcome)
    }
}
