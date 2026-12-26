package com.yourfinanceapp.backend.accounts

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** DEC-235: the debit card of a savings or checking account (FR-ACC-022, BR-ACC-027) and the expenses paid with it (BR-TRX-028). */
class DebitCardIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")

    private fun send(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = clock.plusSeconds(60).also { clock = it })
    private fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun account(id: UUID, type: String, card: String?) = mapOf("id" to id, "name" to "Bank $type", "description" to "", "type" to type, "currency" to "COP",
        "color" to "#2E7D32", "initialBalanceMinor" to 500_000_00, "debitCard" to card)

    /** The account as another device downloads it. */
    private fun downloaded(user: TestUser, id: UUID): JsonNode {
        val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("changes").last { it.path("table").asText() == "account" && it.path("row").path("id").asText() == id.toString() }.path("row")
    }

    private fun expense(user: TestUser, account: UUID, method: String): Pair<UUID, CommandAnswer> {
        val category = asUser(user) { it.sql("select id from app.category where type = 'expense' and parent_id is not null limit 1").query(UUID::class.java).single() }
        val id = UUID.randomUUID()
        return id to send(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to 20_000_00, "accountId" to account, "categoryId" to category, "paymentMethod" to method))
    }

    @Test
    fun `AC-ACC-022-01 the debit card of an account reaches every device, and is changed and removed also with transactions`() {
        val ana = registerUser()
        val savings = UUID.randomUUID()
        ok(send(ana, "CreateAccount", account(savings, "savings", null)))
        assertTrue(downloaded(ana, savings).path("debit_card").isNull)
        ok(send(ana, "UpdateAccount", account(savings, "savings", " Visa debit ")))
        assertEquals("Visa debit", downloaded(ana, savings).path("debit_card").asText())
        val (paid, answer) = expense(ana, savings, "debit_card")
        ok(answer)
        ok(send(ana, "UpdateAccount", account(savings, "savings", "Mastercard debit")))
        assertEquals("Mastercard debit", downloaded(ana, savings).path("debit_card").asText())
        ok(send(ana, "UpdateAccount", account(savings, "savings", null)))
        assertTrue(downloaded(ana, savings).path("debit_card").isNull)
        // What was paid with it stays as it was recorded, and the purchase took the money of the account.
        assertEquals("debit_card", asUser(ana) { it.sql("select payment_method from app.transaction where id = ?").param(paid).query(String::class.java).single() })
        assertEquals(480_000_00, downloaded(ana, savings).path("balance_minor").asLong())
    }

    @Test
    fun `BR-ACC-027 a card needs a name, and an account of another type keeps none`() {
        val ana = registerUser()
        val refused = send(ana, "CreateAccount", account(UUID.randomUUID(), "checking", " "))
        assertEquals("BR-ACC-027", refused.ruleId)
        val general = UUID.randomUUID()
        ok(send(ana, "CreateAccount", account(general, "general", "Visa debit")))
        assertTrue(downloaded(ana, general).path("debit_card").isNull)
    }

    @Test
    fun `BR-TRX-028 only an expense of a savings or checking account is paid by debit card`() {
        val ana = registerUser()
        val accounts = listOf("savings", "checking", "general").associateWith { type -> UUID.randomUUID().also { ok(send(ana, "CreateAccount", account(it, type, "Visa debit"))) } }
        for (type in listOf("savings", "checking")) {
            val (id, answer) = expense(ana, accounts.getValue(type), "debit_card")
            ok(answer)
            assertEquals("debit_card", asUser(ana) { it.sql("select payment_method from app.transaction where id = ?").param(id).query(String::class.java).single() })
        }
        assertEquals("BR-TRX-028", expense(ana, accounts.getValue("general"), "debit_card").second.ruleId)
    }

    @Test
    fun `DEC-195 the debit card of a disabled account does not change`() {
        val ana = registerUser()
        val savings = UUID.randomUUID()
        val empty = account(savings, "savings", "Visa debit") + mapOf("initialBalanceMinor" to 0)
        ok(send(ana, "CreateAccount", empty))
        ok(send(ana, "DisableAccount", mapOf("id" to savings)))
        assertEquals("BR-ACC-026", send(ana, "UpdateAccount", empty + mapOf("debitCard" to "Mastercard debit")).ruleId)
        ok(send(ana, "UpdateAccount", empty + mapOf("name" to "Old bank")))
        assertEquals("Visa debit", downloaded(ana, savings).path("debit_card").asText())
    }
}
