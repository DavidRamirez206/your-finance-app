package com.yourfinanceapp.backend.accounts

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.statistics.CreditLimits
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** DEC-164: every limit of a credit card, from the time the user set it, reaches the card's owner and members. */
class CreditLimitHistoryIT : IntegrationTest() {
    private val start: Instant = Instant.now().minus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MILLIS)

    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    private fun limits(user: TestUser): List<JsonNode> =
        json(call(user, get("/v1/changes?since=0&limit=1000"))).path("changes").filter { it.path("table").asText() == "credit_limit_change" }.map { it.path("row") }

    private fun visa(id: UUID, limit: Long, name: String = "Visa") = mapOf(
        "id" to id, "name" to name, "description" to "Card", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32",
        "initialBalanceMinor" to 0, "creditLimitMinor" to limit, "interestRate" to "24.00", "rateType" to "namv",
    )

    private fun accepted(user: TestUser, type: String, payload: Map<String, Any?>, at: Instant, commandId: UUID = UUID.randomUUID()) {
        val answer = command(user, type, payload, commandId, at)
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    @Test
    fun `AC-STA-016-02 each limit is recorded from the time the user set it, once`() {
        val ana = registerUser()
        val card = UUID.randomUUID()
        accepted(ana, "CreateAccount", visa(card, 100_000_000), start)
        val raise = UUID.randomUUID()
        val later = start.plus(1, ChronoUnit.HOURS)
        accepted(ana, "UpdateAccount", visa(card, 200_000_000), later, raise)
        // The same command again (a retry), and a change that leaves the limit as it is: nothing new.
        command(ana, "UpdateAccount", visa(card, 200_000_000), raise, later)
        accepted(ana, "UpdateAccount", visa(card, 200_000_000, "Visa Gold"), later.plusSeconds(60))
        val rows = limits(ana).sortedBy { it.path("effective_at").asText() }
        assertEquals(listOf(100_000_000L, 200_000_000L), rows.map { it.path("limit_minor").asLong() })
        assertEquals(listOf(start, later).map { CreditLimits.changeId(card.toString(), it) }, rows.map { it.path("id").asText() })
        assertEquals(listOf(start, later), rows.map { java.time.OffsetDateTime.parse(it.path("effective_at").asText()).toInstant() })
    }

    @Test
    fun `DEC-164 a card's limits are seen and recorded only by its owner`() {
        // A credit card is never a joint account (BR-ACC-018): its owner is the only person who sees its limits.
        val ana = registerUser()
        val eva = registerUser()
        val card = UUID.randomUUID()
        accepted(ana, "CreateAccount", visa(card, 100_000_000), start)
        assertEquals(1, limits(ana).size)
        assertTrue(limits(eva).isEmpty())
        val forged = runCatching {
            asUser(eva) { it.sql("insert into app.credit_limit_change (id, user_id, account_id, limit_minor, effective_at) values (gen_random_uuid(), ?, ?, 1, now())").params(eva.id, card).update() }
        }
        assertTrue(forged.isFailure)
        assertEquals(1, limits(ana).size)
    }
}
