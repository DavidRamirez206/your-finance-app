package com.yourfinanceapp.backend.support

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import java.time.Instant
import java.util.UUID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** A registered user of a test. */
data class TestUser(val id: UUID, val firebaseUid: String)

/** Answer of `POST /v1/commands`. */
data class CommandAnswer(val status: Int, val body: JsonNode) {
    val outcome: String get() = body.path("outcome").asText()
    val ruleId: String? get() = body.path("ruleId").takeIf { !it.isMissingNode }?.asText()
}

/** Base of the integration tests: the real application against PostgreSQL with `data.sql`, as `yfa_backend`. */
@SpringBootTest
@AutoConfigureMockMvc
// Fake authentication needs the profile `local`; `test` overrides it where they differ.
@ActiveProfiles("local", "test")
abstract class IntegrationTest {
    @Autowired protected lateinit var mockMvc: MockMvc
    @Autowired protected lateinit var mapper: ObjectMapper
    @Autowired protected lateinit var userTransaction: UserTransaction

    /** Registers a user the way registration does: own id as `app.user_id`, profile row, default data. */
    protected fun registerUser(localCurrency: String = "COP"): TestUser {
        val user = TestUser(UUID.randomUUID(), "uid-" + UUID.randomUUID())
        val handle = "u" + user.id.toString().replace("-", "").take(20)
        userTransaction.run(user.id) { db ->
            db.sql(
                """
                insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format)
                values (?, ?, 'Ana', 'Pérez', ?, ?, 'CO', ?, 'dot_comma')
                """,
            ).params(user.id, user.firebaseUid, "$handle@example.test", handle, localCurrency).update()
            db.sql("select app.seed_user_defaults(?)").param(user.id).query { _, _ -> 0 }.list()
        }
        return user
    }

    protected fun command(
        user: TestUser,
        type: String,
        payload: Map<String, Any?>,
        commandId: UUID = UUID.randomUUID(),
        recordedAt: Instant = Instant.now(),
    ): CommandAnswer {
        val body = mapOf(
            "commandId" to commandId, "type" to type, "recordedAt" to recordedAt.toString(),
            "recordedZone" to "America/Bogota", "payload" to payload,
        )
        val result = mockMvc.perform(
            post("/v1/commands").header(FakeTokenVerifier.HEADER, user.firebaseUid)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)),
        ).andReturn().response
        return CommandAnswer(result.status, mapper.readTree(result.contentAsString))
    }

    /** BR-ACC-037: a card whose installments go down, as every one did before DEC-295. */
    protected fun goesDown(user: TestUser, card: UUID) {
        val answer = command(user, "SetCardCharging", mapOf("id" to card, "method" to "constant_principal"))
        check(answer.outcome == "accepted") { answer.body.toString() }
    }

    /** Makes two users friends the way the app does: a request and its acceptance (FR-SOC-003, FR-SOC-004). */
    protected fun befriend(a: TestUser, b: TestUser) {
        val sent = mockMvc.perform(
            post("/v1/friend-requests").header(FakeTokenVerifier.HEADER, a.firebaseUid)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(mapOf("userId" to b.id))),
        ).andReturn().response
        check(sent.status == 201) { sent.contentAsString }
        val id = mapper.readTree(sent.contentAsString).path("id").asText()
        val answered = mockMvc.perform(
            post("/v1/friend-requests/$id/answer").header(FakeTokenVerifier.HEADER, b.firebaseUid)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(mapOf("accept" to true))),
        ).andReturn().response
        check(answered.status == 204) { answered.contentAsString }
    }

    /** Reads as the given user, through row level security. */
    protected fun <T> asUser(user: TestUser, block: (JdbcClient) -> T): T = userTransaction.run(user.id, block = block)

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun database(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { TestDatabase.container.jdbcUrl }
            registry.add("spring.datasource.username") { "yfa_backend" }
            registry.add("spring.datasource.password") { TestDatabase.BACKEND_PASSWORD }
            registry.add("yfa.system-db.password") { TestDatabase.SYSTEM_PASSWORD }
        }
    }
}
