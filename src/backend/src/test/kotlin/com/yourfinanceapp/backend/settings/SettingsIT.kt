package com.yourfinanceapp.backend.settings

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.settings.infrastructure.FakeIdentityAccounts
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Preferences in the profile (FR-SET-001 to FR-SET-005, FR-SET-008) and deletions (FR-SET-009, FR-SET-010). */
class SettingsIT : IntegrationTest() {
    @Autowired private lateinit var identities: FakeIdentityAccounts

    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun preferences(user: TestUser, vararg values: Pair<String, Any?>) = command(user, "UpdatePreferences", mapOf(*values))

    private fun profileRow(user: TestUser): JsonNode {
        val response = mockMvc.perform(get("/v1/changes").param("limit", "1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("changes").last { it.path("table").asText() == "app_user" }.path("row")
    }

    private fun delete(user: TestUser, scope: String, signedInAt: Instant? = Instant.now().minusSeconds(60)): Int {
        val request = post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, user.firebaseUid)
            .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"$scope"}""")
        signedInAt?.let { request.header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, it.toString()) }
        return mockMvc.perform(request).andReturn().response.status
    }

    private fun count(user: TestUser, sql: String): Long = asUser(user) { it.sql(sql).query(Long::class.java).single() }

    private fun category(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    /** Ana's data: an account, an expense with a tag, an own category and a counterparty. */
    private fun data(user: TestUser) {
        val wallet = UUID.randomUUID()
        command(user, "CreateAccount", mapOf("id" to wallet, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 50_000_000))
        val tag = UUID.randomUUID()
        command(user, "CreateTag", mapOf("id" to tag, "name" to "Trip", "color" to "#1565C0"))
        val tolls = UUID.randomUUID()
        command(user, "CreateCategory", mapOf("id" to tolls, "parentId" to category(user, "transportation"), "name" to "Tolls", "icon" to "cat_transport_taxi"))
        command(user, "CreateCounterparty", mapOf("id" to UUID.randomUUID(), "firstName" to "Luis", "lastName" to "Gómez"))
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 1_000_000, "accountId" to wallet, "categoryId" to tolls, "paymentMethod" to "cash", "tagIds" to listOf(tag)),
            recordedAt = tick(),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    @Test
    fun `AC-SET-001-03 and AC-SET-002-01 defaults of a new user`() {
        val row = profileRow(registerUser())
        assertEquals(listOf("automatic", "neutral", "false", "1"), listOf("appearance_mode", "theme", "hide_amounts", "month_start_day").map { row.path(it).asText() })
    }

    @Test
    fun `AC-SET-001-02 restored`() {
        val user = registerUser()
        assertEquals("accepted", preferences(user, "appearanceMode" to "dark", "theme" to "feminine").outcome)
        // Another device of the user downloads the profile with its preferences.
        val row = profileRow(user)
        assertEquals("dark" to "feminine", row.path("appearance_mode").asText() to row.path("theme").asText())
    }

    @Test
    fun `AC-SET-003-03 restored`() {
        val user = registerUser()
        assertEquals("accepted", preferences(user, "hideAmounts" to true).outcome)
        assertEquals(true, profileRow(user).path("hide_amounts").asBoolean())
    }

    @Test
    fun `DEC-160 white text and sounds are kept in the profile, sounds on by default`() {
        val user = registerUser()
        assertEquals(false to true, profileRow(user).let { it.path("white_text").asBoolean() to it.path("sounds_enabled").asBoolean() })
        assertEquals("accepted", preferences(user, "whiteText" to true, "soundsEnabled" to false).outcome)
        assertEquals(true to false, profileRow(user).let { it.path("white_text").asBoolean() to it.path("sounds_enabled").asBoolean() })
    }

    @Test
    fun `DEC-161 dark icon colors start on orchid and lavender, are kept and validated`() {
        val user = registerUser()
        assertEquals("orchid_lavender", profileRow(user).path("dark_icon_colors").asText())
        assertEquals("accepted", preferences(user, "darkIconColors" to "rose_honey").outcome)
        assertEquals("rose_honey", profileRow(user).path("dark_icon_colors").asText())
        assertEquals("DEC-161", preferences(user, "darkIconColors" to "coral").ruleId)
    }

    @Test
    fun `AC-STA-026-04 the limit of small expenses is kept in the profile and goes back to the suggested one`() {
        val user = registerUser()
        fun limit() = profileRow(user).let { it.path("small_expense_minor") to it.path("small_expense_currency") }
        assertEquals(true, limit().first.isNull)
        assertEquals("accepted", preferences(user, "smallExpenseMinor" to 1_000_000, "smallExpenseCurrency" to "COP").outcome)
        assertEquals(1_000_000L to "COP", limit().let { it.first.asLong() to it.second.asText() })
        // Another preference changed alone leaves it as it was.
        assertEquals("accepted", preferences(user, "hideAmounts" to true).outcome)
        assertEquals(1_000_000L, limit().first.asLong())
        assertEquals("BR-STA-017", preferences(user, "smallExpenseMinor" to -1, "smallExpenseCurrency" to "COP").ruleId)
        assertEquals("BR-STA-017", preferences(user, "smallExpenseMinor" to 100_000_000_000L, "smallExpenseCurrency" to "COP").ruleId)
        assertEquals("BR-STA-017", preferences(user, "smallExpenseMinor" to 500, "smallExpenseCurrency" to "ZZZ").ruleId)
        assertEquals("BR-STA-017", preferences(user, "smallExpenseMinor" to 500).ruleId)
        assertEquals("accepted", preferences(user, "smallExpenseMinor" to 0).outcome)
        assertEquals(true to true, limit().let { it.first.isNull to it.second.isNull })
    }

    @Test
    fun `FR-SET-004 FR-SET-005 FR-SET-008 stored and validated`() {
        val user = registerUser()
        assertEquals("accepted", preferences(user, "numberFormat" to "comma_dot", "monthStartDay" to 25, "emailOptOut" to true).outcome)
        val row = profileRow(user)
        assertEquals(listOf("comma_dot", "25", "true"), listOf("number_format", "month_start_day", "email_opt_out").map { row.path(it).asText() })
        assertEquals("BR-SET-004", preferences(user, "monthStartDay" to 32).ruleId)
        assertEquals("BR-SET-003", preferences(user, "numberFormat" to "space_comma").ruleId)
        assertEquals("BR-SET-009", preferences(user, "appearanceMode" to "sepia").ruleId)
        assertEquals("BR-SET-010", preferences(user, "theme" to "blue").ruleId)
        // A field left out keeps its value.
        assertEquals("accepted", preferences(user, "hideAmounts" to true).outcome)
        assertEquals("25", profileRow(user).path("month_start_day").asText())
    }

    @Test
    fun `AC-SET-009-01 data removed, profile kept`() {
        val ana = registerUser()
        data(ana)
        preferences(ana, "appearanceMode" to "dark")
        val defaults = count(ana, "select count(*) from app.default_category")
        assertEquals(204, delete(ana, "data"))
        assertEquals(listOf(0L, 0L, 0L, 0L), listOf("account", "transaction", "tag", "counterparty").map { count(ana, "select count(*) from app.$it") })
        assertEquals(defaults, count(ana, "select count(*) from app.category where default_key is not null"))
        assertEquals(0L, count(ana, "select count(*) from app.category where default_key is null"))
        assertEquals("dark", profileRow(ana).path("appearance_mode").asText())
        // Devices remove the deleted rows through the change feed.
        assertTrue(count(ana, "select count(*) from app.tombstone where table_name = 'transaction'") > 0)
        // Data can be recorded again.
        data(ana)
    }

    @Test
    fun `AC-SET-009-02 wrong password`() {
        val ana = registerUser()
        data(ana)
        // The password was not entered again: the last sign-in is older than 5 minutes, or unknown.
        assertEquals(403, delete(ana, "data", signedInAt = Instant.now().minusSeconds(301)))
        assertEquals(403, delete(ana, "profile", signedInAt = null))
        assertEquals(1L, count(ana, "select count(*) from app.transaction"))
        assertEquals(1L, count(ana, "select count(*) from app.app_user"))
    }

    @Test
    fun `AC-SET-010-01 everything removed`() {
        val ana = registerUser()
        data(ana)
        val email = asUser(ana) { it.sql("select email from app.app_user where id = ?").param(ana.id).query(String::class.java).single() }
        assertEquals(204, delete(ana, "profile"))
        assertTrue(ana.firebaseUid in identities.deleted)
        assertEquals(0L, count(ana, "select count(*) from app.app_user where id = '${ana.id}'"))
        // The same email can register again.
        val again = TestUser(UUID.randomUUID(), "uid-" + UUID.randomUUID())
        userTransaction.run(again.id) { db ->
            db.sql(
                "insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format) values (?, ?, 'Ana', 'Pérez', ?, ?, 'CO', 'COP', 'dot_comma')",
            ).params(again.id, again.firebaseUid, email, "ana" + again.id.toString().take(8)).update()
        }
    }

    @Test
    fun `AC-SET-010-02 all devices signed out`() {
        val ana = registerUser()
        assertEquals(204, delete(ana, "profile"))
        // The other phone still holds a token of the deleted user: nothing is served to it.
        val other = mockMvc.perform(get("/v1/changes").header(FakeTokenVerifier.HEADER, ana.firebaseUid)).andReturn().response
        assertEquals(403, other.status)
    }

    @Test
    fun `FR-SET-010 counterparties of other users lose the link`() {
        val ana = registerUser()
        val luis = registerUser()
        val counterparty = UUID.randomUUID()
        asUser(luis) { it.sql("insert into app.counterparty (id, user_id, first_name, last_name, linked_user_id) values (?, ?, 'Ana', 'Pérez', ?)").params(counterparty, luis.id, ana.id).update() }
        val before = asUser(luis) { it.sql("select version from app.counterparty where id = ?").param(counterparty).query(Long::class.java).single() }
        assertEquals(204, delete(ana, "profile"))
        val (linked, version) = asUser(luis) {
            it.sql("select linked_user_id is not null, version from app.counterparty where id = ?").param(counterparty).query { rs, _ -> rs.getBoolean(1) to rs.getLong(2) }.single()
        }
        assertEquals(false, linked)
        assertTrue(version > before)
    }
}
