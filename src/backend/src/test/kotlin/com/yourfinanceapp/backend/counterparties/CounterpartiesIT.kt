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

    private fun link(user: TestUser, id: UUID, friend: TestUser?): Pair<Int, JsonNode> {
        val response = mockMvc.perform(
            put("/v1/counterparties/$id/link").header(FakeTokenVerifier.HEADER, user.firebaseUid)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(mapOf("userId" to friend?.id))),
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
    fun `AC-CPT-001-02 a person without a last name`() {
        val user = registerUser()
        val (id, answer) = create(user, "Ana", " ")
        assertEquals("accepted", answer.outcome)
        assertEquals("person" to "", feedRow(user, id).let { it.path("kind").asText() to it.path("last_name").asText() })
        // One that has it can lose it.
        val luis = counterparty(user, "Luis", "Gómez")
        assertEquals("accepted", command(user, "UpdateCounterparty", mapOf("id" to luis, "firstName" to "Luis")).outcome)
        assertEquals("", feedRow(user, luis).path("last_name").asText())
        assertEquals("BR-CPT-001", create(user, " ", "").second.ruleId)
        assertEquals("BR-CPT-001", create(user, "A".repeat(51), "Pérez").second.ruleId)
    }

    @Test
    fun `AC-CPT-001-05 AC-CPT-003-04 a company has only a name, pays and is paid, and a person can become one`() {
        val user = registerUser()
        val store = UUID.randomUUID()
        assertEquals("accepted", command(user, "CreateCounterparty", mapOf("id" to store, "firstName" to "Éxito", "kind" to "company")).outcome)
        record(user, "expense", wallet(user), store, "food_drinks_groceries")
        assertEquals("company", feedRow(user, store).path("kind").asText())
        assertEquals("BR-CPT-001", command(user, "CreateCounterparty", mapOf("id" to UUID.randomUUID(), "firstName" to " ", "kind" to "company")).ruleId)
        assertEquals("BR-CPT-001", command(user, "CreateCounterparty", mapOf("id" to UUID.randomUUID(), "firstName" to "Éxito", "kind" to "shop")).ruleId)
        val netflix = counterparty(user, "Netflix", "Colombia")
        assertEquals("accepted", command(user, "UpdateCounterparty", mapOf("id" to netflix, "firstName" to "Netflix", "kind" to "company")).outcome)
        assertEquals("company" to "", feedRow(user, netflix).let { it.path("kind").asText() to it.path("last_name").asText() })
        // An edit that does not say what it is keeps it.
        assertEquals("accepted", command(user, "UpdateCounterparty", mapOf("id" to netflix, "firstName" to "Netflix Inc")).outcome)
        assertEquals("company", feedRow(user, netflix).path("kind").asText())
        // A friend is a person: a company takes no link, and whoever has one becomes no company.
        val other = registerUser()
        befriend(user, other)
        assertEquals("BR-CPT-003", link(user, netflix, other).second.path("ruleId").asText())
        val ana = counterparty(user, "Ana", "Pérez")
        link(user, ana, other)
        assertEquals("BR-CPT-001", command(user, "UpdateCounterparty", mapOf("id" to ana, "firstName" to "Ana", "kind" to "company")).ruleId)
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
        befriend(user, other)
        assertEquals(200, link(user, ana, other).first)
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
        befriend(user, other)
        assertEquals(200, link(user, ana, other).first)
        val before = feedRow(user, ana).path("version").asLong()
        val renamed = "renamed_" + username(other).takeLast(6)
        asUser(other) { it.sql("update app.app_user set username = ? where id = ?").params(renamed, other.id).update() }
        val row = feedRow(user, ana)
        assertEquals(renamed, row.path("linked_username").asText())
        assertTrue(row.path("version").asLong() > before)
    }

    @Test
    fun `AC-CPT-005-03 only friends`() {
        val user = registerUser()
        val friend = registerUser()
        val stranger = registerUser()
        befriend(user, friend)
        val ana = counterparty(user, "Luis", "G.")
        // A stranger, the user and nobody get the same answer.
        val refused = link(user, ana, stranger)
        assertEquals(422, refused.first)
        assertEquals("error.br_cpt_003.not_friend", refused.second.path("messageKey").asText())
        assertEquals(refused.second, link(user, ana, user).second)
        assertEquals(refused.second, link(user, ana, null).second)
        assertNull(asUser(user) { it.sql("select linked_user_id from app.counterparty where id = ?").param(ana).query(UUID::class.java).list().firstOrNull() })
        assertEquals(200, link(user, ana, friend).first)
    }

    @Test
    fun `AC-CPT-005-02 nothing revealed`() {
        val user = registerUser()
        val other = registerUser()
        val ana = counterparty(user, "Ana", "Pérez")
        befriend(user, other)
        val (status, body) = link(user, ana, other)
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
}
