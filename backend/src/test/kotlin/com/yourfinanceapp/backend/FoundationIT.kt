package com.yourfinanceapp.backend

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.common.web.ServerTimeFilter
import com.yourfinanceapp.backend.support.IntegrationTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Health check, authentication, user context and command idempotency (ADR-0002, ADR-0004, ADR-0009, ADR-0022). */
class FoundationIT : IntegrationTest() {
    private fun accountPayload(id: UUID = UUID.randomUUID(), name: String = "Savings") = mapOf(
        "id" to id, "name" to name, "description" to "Emergency fund", "type" to "savings",
        "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0,
    )

    @Test
    fun `ADR-0009 health is open and touches no data`() {
        val response = mockMvc.perform(get("/health")).andReturn().response
        assertEquals(200, response.status)
        assertEquals("ok", mapper.readTree(response.contentAsString).path("status").asText())
    }

    @Test
    fun `ADR-0004 every response carries the server time`() {
        val header = mockMvc.perform(get("/health")).andReturn().response.getHeader(ServerTimeFilter.HEADER)
        val drift = Duration.between(Instant.parse(assertNotNull(header)), Instant.now()).abs()
        assertTrue(drift < Duration.ofSeconds(30))
        val refused = mockMvc.perform(post("/v1/commands")).andReturn().response
        assertNotNull(refused.getHeader(ServerTimeFilter.HEADER))
    }

    @Test
    fun `ADR-0010 a request without credentials is refused`() {
        val response = mockMvc.perform(post("/v1/commands").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().response
        assertEquals(401, response.status)
    }

    @Test
    fun `ADR-0010 a signed-in person without a profile is refused`() {
        val response = mockMvc.perform(
            post("/v1/commands").header(FakeTokenVerifier.HEADER, "uid-unknown").contentType(MediaType.APPLICATION_JSON).content("{}"),
        ).andReturn().response
        assertEquals(403, response.status)
        assertEquals("profile_required", mapper.readTree(response.contentAsString).path("error").asText())
    }

    @Test
    fun `ADR-0022 the signed-in user is resolved from the Firebase uid`() {
        val user = registerUser()
        assertEquals(user.id, userTransaction.resolveUserId(user.firebaseUid))
        assertNull(userTransaction.resolveUserId("uid-nobody"))
    }

    @Test
    fun `ADR-0022 a user sees only their own rows`() {
        val ana = registerUser()
        val luis = registerUser()
        val id = UUID.randomUUID()
        assertEquals("accepted", command(ana, "CreateAccount", accountPayload(id)).outcome)

        assertEquals(1L, asUser(ana) { it.sql("select count(*) from app.account").query(Long::class.java).single() })
        assertEquals(0L, asUser(luis) { it.sql("select count(*) from app.account").query(Long::class.java).single() })
        // Another user's account does not exist for Luis: he cannot change or delete it.
        val update = command(luis, "UpdateAccount", accountPayload(id, name = "Mine now"))
        assertEquals(422, update.status)
        assertEquals("BR-XCT-008", update.ruleId)
        assertEquals("rejected", command(luis, "DeleteAccount", mapOf("id" to id)).outcome)
        assertEquals("Savings", asUser(ana) { it.sql("select name from app.account where id = ?").param(id).query(String::class.java).single() })
        // And Luis cannot insert a row that belongs to Ana.
        val forged = runCatching {
            asUser(luis) {
                it.sql("insert into app.tag (id, user_id, name, color) values (?, ?, 'x', '#000000')").params(UUID.randomUUID(), ana.id).update()
            }
        }
        assertTrue(forged.isFailure)
    }

    @Test
    fun `ADR-0002 a repeated command is applied once and answered the same`() {
        val user = registerUser()
        val commandId = UUID.randomUUID()
        val payload = accountPayload()
        val first = command(user, "CreateAccount", payload, commandId)
        val second = command(user, "CreateAccount", payload, commandId)
        assertEquals(200, first.status)
        assertTrue(first.body.path("result").path("version").asLong() > 0)
        assertEquals(200, second.status)
        assertEquals("accepted", second.outcome)
        assertTrue(second.body.path("replayed").asBoolean())
        assertEquals(1L, asUser(user) { it.sql("select count(*) from app.account").query(Long::class.java).single() })
    }

    @Test
    fun `ADR-0002 a repeated rejected command gets the same rejection`() {
        val user = registerUser()
        val commandId = UUID.randomUUID()
        val payload = accountPayload(name = "x".repeat(31))
        val first = command(user, "CreateAccount", payload, commandId)
        val second = command(user, "CreateAccount", payload, commandId)
        assertEquals(422, first.status)
        assertEquals(422, second.status)
        assertEquals("BR-ACC-001", second.ruleId)
        assertEquals(first.body.path("messageKey").asText(), second.body.path("messageKey").asText())
        assertEquals(
            "rejected",
            asUser(user) { it.sql("select outcome from app.command_log where command_id = ?").param(commandId).query(String::class.java).single() },
        )
    }

    @Test
    fun `BR-XCT-007 a command recorded later than its receipt is rejected`() {
        val user = registerUser()
        val future = command(user, "CreateAccount", accountPayload(), recordedAt = Instant.now().plus(Duration.ofMinutes(10)))
        assertEquals(422, future.status)
        assertEquals("BR-XCT-007", future.ruleId)
        // Within the tolerance between the two clocks it is accepted.
        val near = command(user, "CreateAccount", accountPayload(), recordedAt = Instant.now().plus(Duration.ofSeconds(30)))
        assertEquals("accepted", near.outcome)
    }

    @Test
    fun `ADR-0002 an unknown or malformed command is a bad request`() {
        val user = registerUser()
        assertEquals(400, command(user, "MakeCoffee", emptyMap()).status)
        assertEquals(400, command(user, "CreateAccount", mapOf("name" to "No id")).status)
    }
}
