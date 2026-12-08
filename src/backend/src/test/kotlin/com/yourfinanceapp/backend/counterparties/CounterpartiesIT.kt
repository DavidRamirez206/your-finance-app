package com.yourfinanceapp.backend.counterparties

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Counterparties (FR-CPT-001 to FR-CPT-005): commands, the online link and what the feed shows. */
class CounterpartiesIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun create(user: TestUser, first: String?, last: String?, id: UUID = UUID.randomUUID()) =
        id to command(user, "CreateCounterparty", mapOf("id" to id, "firstName" to first, "lastName" to last))

    private fun counterparty(user: TestUser, first: String, last: String): UUID {
        val (id, answer) = create(user, first, last)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    private fun username(user: TestUser): String =
        asUser(user) { it.sql("select username from app.app_user where id = ?").param(user.id).query(String::class.java).single() }

    private fun link(user: TestUser, id: UUID, username: String?): Pair<Int, JsonNode> {
        val response = mockMvc.perform(
            put("/v1/counterparties/$id/link").header(FakeTokenVerifier.HEADER, user.firebaseUid)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(mapOf("username" to username))),
        ).andReturn().response
        return response.status to mapper.readTree(response.contentAsString.ifEmpty { "{}" })
    }

    private fun feedRow(user: TestUser, id: UUID): JsonNode {
        val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("changes")
            .first { it.path("table").asText() == "counterparty" && it.path("row").path("id").asText() == id.toString() }.path("row")
    }

    private fun wallet(user: TestUser, balance: Long = 50_000_000): UUID {
        val id = UUID.randomUUID()
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    private fun category(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun record(user: TestUser, type: String, account: UUID, counterparty: UUID, key: String, method: String = "cash"): UUID {
        val id = UUID.randomUUID()
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to id, "type" to type, "amountMinor" to 1_000_000, "accountId" to account, "categoryId" to category(user, key), "paymentMethod" to method, "counterpartyId" to counterparty),
            recordedAt = tick(),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    @Test
    fun `AC-CPT-001-01 register`() {
        val user = registerUser()
        val ana = counterparty(user, " Ana ", "Pérez")
        val expense = record(user, "expense", wallet(user), ana, "food_drinks_groceries")
        val payee = asUser(user) {
            it.sql("select c.first_name || ' ' || c.last_name from app.transaction t join app.counterparty c on c.id = t.counterparty_id where t.id = ?")
                .param(expense).query(String::class.java).single()
        }
        assertEquals("Ana Pérez", payee)
    }

    @Test
    fun `AC-CPT-001-02 last name required`() {
        val user = registerUser()
        val (id, answer) = create(user, "Ana", " ")
        assertEquals("BR-CPT-001", answer.ruleId)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.counterparty where id = ?").param(id).query(Long::class.java).single() })
        assertEquals("BR-CPT-001", create(user, "A".repeat(51), "Pérez").second.ruleId)
    }

    @Test
    fun `AC-CPT-001-03 unknown username`() {
        val user = registerUser()
        val other = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        val unknown = link(user, ana, "ana.p")
        assertEquals(422, unknown.first)
        assertEquals("BR-CPT-003", unknown.second.path("ruleId").asText())
        assertEquals("error.br_cpt_003.no_match", unknown.second.path("messageKey").asText())
        // The user's own username and a text that cannot be one get the very same answer.
        assertEquals(unknown.second, link(user, ana, username(user)).second)
        assertEquals(unknown.second, link(user, ana, "Ana P!").second)
        // An existing user is linked.
        assertEquals(200, link(user, ana, username(other).uppercase()).first)
    }

    @Test
    fun `AC-CPT-002-01 same registry for both roles`() {
        val user = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        val account = wallet(user)
        record(user, "expense", account, ana, "food_drinks_groceries")
        record(user, "income", account, ana, "income_salary", "bank_transfer")
    }

    @Test
    fun `AC-CPT-003-01 rename`() {
        val user = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        val account = wallet(user)
        repeat(3) { record(user, "expense", account, ana, "food_drinks_groceries") }
        assertEquals("accepted", command(user, "UpdateCounterparty", mapOf("id" to ana, "firstName" to "Ana María", "lastName" to "Pérez")).outcome)
        val names = asUser(user) {
            it.sql("select distinct c.first_name || ' ' || c.last_name from app.transaction t join app.counterparty c on c.id = t.counterparty_id")
                .query(String::class.java).list()
        }
        assertEquals(listOf("Ana María Pérez"), names)
        assertEquals("BR-CPT-001", command(user, "UpdateCounterparty", mapOf("id" to ana, "firstName" to "", "lastName" to "Pérez")).ruleId)
    }

    @Test
    fun `AC-CPT-003-02 remove link`() {
        val user = registerUser()
        val other = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        assertEquals(200, link(user, ana, username(other)).first)
        assertEquals(username(other), feedRow(user, ana).path("linked_username").asText())
        assertEquals("accepted", command(user, "UnlinkCounterparty", mapOf("id" to ana)).outcome)
        assertTrue(feedRow(user, ana).path("linked_username").isNull)
    }

    @Test
    fun `AC-CPT-004-01 delete unused`() {
        val user = registerUser()
        val luis = counterparty(user, "Luis", "Gómez")
        assertEquals("accepted", command(user, "DeleteCounterparty", mapOf("id" to luis)).outcome)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.counterparty where id = ?").param(luis).query(Long::class.java).single() })
    }

    @Test
    fun `AC-CPT-004-02 debt party`() {
        val user = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        val account = wallet(user)
        asUser(user) {
            it.sql(
                """
                insert into app.debt (id, user_id, kind, source, counterparty_id, account_id, currency, principal_minor, outstanding_minor, due_date, status)
                values (?, ?, 'lent', 'person', ?, ?, 'COP', 100000, 0, date '2026-04-30', 'closed')
                """,
            ).params(UUID.randomUUID(), user.id, ana, account).update()
        }
        val answer = command(user, "DeleteCounterparty", mapOf("id" to ana))
        assertEquals("BR-CPT-004", answer.ruleId)
        assertEquals(1, answer.body.path("details").path("debts").asInt())
    }

    @Test
    fun `AC-CPT-004-04 only deleted transactions`() {
        val user = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        val account = wallet(user)
        val expense = record(user, "expense", account, ana, "food_drinks_groceries")
        // While the expense is not deleted, it keeps her in use.
        assertEquals("BR-CPT-004", command(user, "DeleteCounterparty", mapOf("id" to ana)).ruleId)
        assertEquals("accepted", command(user, "DeleteTransaction", mapOf("id" to expense), recordedAt = tick()).outcome)
        val before = asUser(user) { it.sql("select version from app.transaction where id = ?").param(expense).query(Long::class.java).single() }
        assertEquals("accepted", command(user, "DeleteCounterparty", mapOf("id" to ana)).outcome)
        val (counterparty, version) = asUser(user) {
            it.sql("select counterparty_id, version from app.transaction where id = ?").param(expense)
                .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getLong(2) }.single()
        }
        assertEquals(null, counterparty)
        // Devices download the expense again, now without a counterparty.
        assertTrue(version > before)
    }

    @Test
    fun `FR-CPT-005 a changed username reaches the owners of linked counterparties`() {
        val user = registerUser()
        val other = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        assertEquals(200, link(user, ana, username(other)).first)
        val before = feedRow(user, ana).path("version").asLong()
        val renamed = "renamed_" + username(other).takeLast(6)
        asUser(other) { it.sql("update app.app_user set username = ? where id = ?").params(renamed, other.id).update() }
        val row = feedRow(user, ana)
        assertEquals(renamed, row.path("linked_username").asText())
        assertTrue(row.path("version").asLong() > before)
    }

    @Test
    fun `AC-CPT-005-01 no suggestions`() {
        val user = registerUser()
        val other = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        // Only the exact username links: a beginning of it does not.
        assertEquals("error.br_cpt_003.no_match", link(user, ana, username(other).take(5)).second.path("messageKey").asText())
        // No endpoint lists or suggests users.
        val search = mockMvc.perform(get("/v1/users?query=" + username(other).take(5)).header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        assertEquals(404, search.status)
    }

    @Test
    fun `AC-CPT-005-02 nothing revealed`() {
        val user = registerUser()
        val other = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        val (status, body) = link(user, ana, username(other))
        assertEquals(200, status)
        assertEquals(setOf("username", "version"), body.fieldNames().asSequence().toSet())
        val row = feedRow(user, ana)
        assertEquals("Ana", row.path("first_name").asText())
        assertEquals(username(other), row.path("linked_username").asText())
        assertFalse(row.has("linked_user_id"))
        // The other user is not told: nothing of this counterparty reaches their feed.
        val theirs = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, other.firebaseUid)).andReturn().response
        assertFalse(theirs.contentAsString.contains(ana.toString()))
    }

    @Test
    fun `NFR-PRIV-002 at most 30 username lookups per hour`() {
        val user = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        repeat(30) { assertEquals("error.br_cpt_003.no_match", link(user, ana, "nobody.$it").second.path("messageKey").asText()) }
        assertEquals("error.br_cpt_003.too_many_attempts", link(user, ana, "nobody.31").second.path("messageKey").asText())
        assertNull(asUser(user) { it.sql("select linked_user_id from app.counterparty where id = ?").param(ana).query(UUID::class.java).list().firstOrNull() })
    }
}
