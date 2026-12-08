package com.yourfinanceapp.backend.tags

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tags on the server (FR-TAG-001 to FR-TAG-005). */
class TagsIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun create(user: TestUser, name: String, color: String? = "#1565C0", id: UUID = UUID.randomUUID()) =
        command(user, "CreateTag", mapOf("id" to id, "name" to name, "color" to color))

    private fun tag(user: TestUser, name: String): UUID = UUID.randomUUID().also { assertEquals("accepted", create(user, name, id = it).outcome) }

    private fun names(user: TestUser): List<String> =
        asUser(user) { it.sql("select name || ' ' || color from app.tag order by name").query(String::class.java).list() }

    private fun category(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun wallet(user: TestUser): UUID = UUID.randomUUID().also { id ->
        command(user, "CreateAccount", mapOf("id" to id, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 50_000_000))
    }

    private fun expense(user: TestUser, account: UUID, tags: List<UUID>): UUID = UUID.randomUUID().also { id ->
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to id, "type" to "expense", "amountMinor" to 1_000, "accountId" to account, "categoryId" to category(user, "food_drinks_groceries"), "paymentMethod" to "cash", "tagIds" to tags),
            recordedAt = tick(),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    @Test
    fun `AC-TAG-001-01 create`() {
        val user = registerUser()
        assertEquals("accepted", create(user, " Trip ", "#1565c0").outcome)
        assertEquals(listOf("Trip #1565C0"), names(user))
    }

    @Test
    fun `AC-TAG-001-02 duplicate`() {
        val user = registerUser()
        tag(user, "Trip")
        assertEquals("BR-TAG-001", create(user, "trip").ruleId)
        assertEquals("BR-TAG-001", create(user, "TRÍP").ruleId)
        // Another user's tags do not count.
        assertEquals("accepted", create(registerUser(), "Trip").outcome)
    }

    @Test
    fun `AC-TAG-001-03 color required`() {
        val user = registerUser()
        assertEquals("BR-TAG-001", create(user, "Work", color = null).ruleId)
        assertEquals(emptyList(), names(user))
    }

    @Test
    fun `AC-TAG-003-01 rename`() {
        val user = registerUser()
        val trip = tag(user, "Trip")
        val wallet = wallet(user)
        val expenses = (1..4).map { expense(user, wallet, listOf(trip)) }
        assertEquals("accepted", command(user, "UpdateTag", mapOf("id" to trip, "name" to "Travel", "color" to "#2E7D32")).outcome)
        val shown = asUser(user) {
            it.sql("select t.name from app.transaction_tag tt join app.tag t on t.id = tt.tag_id where tt.transaction_id = any(?) ")
                .param(expenses.toTypedArray()).query(String::class.java).list()
        }
        assertEquals(List(4) { "Travel" }, shown)
        // Renaming to the name of another tag is refused.
        tag(user, "Work")
        assertEquals("BR-TAG-001", command(user, "UpdateTag", mapOf("id" to trip, "name" to "work", "color" to "#2E7D32")).ruleId)
        // Keeping its own name is not a duplicate.
        assertEquals("accepted", command(user, "UpdateTag", mapOf("id" to trip, "name" to "travel", "color" to "#2E7D32")).outcome)
    }

    @Test
    fun `AC-TAG-004-01 delete unused`() {
        val user = registerUser()
        val work = tag(user, "Work")
        assertEquals("accepted", command(user, "DeleteTag", mapOf("id" to work)).outcome)
        assertEquals(emptyList(), names(user))
        val gone = asUser(user) { it.sql("select count(*) from app.tombstone where table_name = 'tag' and row_id = ?").param(work).query(Long::class.java).single() }
        assertEquals(1L, gone)
    }

    @Test
    fun `AC-TAG-004-02 in use by a budget`() {
        val user = registerUser()
        val trip = tag(user, "Trip")
        val budget = UUID.randomUUID()
        asUser(user) { db ->
            db.sql("insert into app.budget (id, user_id, name, period, amount_minor, currency) values (?, ?, 'Holidays', 'monthly', 100000, 'COP')").params(budget, user.id).update()
            db.sql("insert into app.budget_tag (user_id, budget_id, tag_id) values (?, ?, ?)").params(user.id, budget, trip).update()
        }
        val refused = command(user, "DeleteTag", mapOf("id" to trip))
        assertEquals("BR-TAG-002", refused.ruleId)
        assertEquals("Holidays", refused.body.path("details").path("budgets").path(0).asText(), refused.body.toString())
        assertEquals(listOf("Trip #1565C0"), names(user))
    }

    @Test
    fun `BR-TAG-002 a transaction that is not deleted keeps the tag in use`() {
        val user = registerUser()
        val trip = tag(user, "Trip")
        expense(user, wallet(user), listOf(trip))
        val refused = command(user, "DeleteTag", mapOf("id" to trip))
        assertEquals("BR-TAG-002", refused.ruleId)
        assertEquals(1, refused.body.path("details").path("transactions").asInt(), refused.body.toString())
    }

    @Test
    fun `AC-TAG-004-04 only deleted transactions`() {
        val user = registerUser()
        val trip = tag(user, "Trip")
        val expense = expense(user, wallet(user), listOf(trip))
        assertEquals("accepted", command(user, "DeleteTransaction", mapOf("id" to expense), recordedAt = tick()).outcome)
        fun version() = asUser(user) { it.sql("select version from app.transaction where id = ?").param(expense).query(Long::class.java).single() }
        val before = version()
        assertEquals("accepted", command(user, "DeleteTag", mapOf("id" to trip)).outcome)
        assertEquals(emptyList(), names(user))
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.transaction_tag where transaction_id = ?").param(expense).query(Long::class.java).single() })
        // The deleted expense changed: devices download it again without the tag.
        assertTrue(version() > before)
    }

    @Test
    fun `AC-TAG-005-02 detach confirmed`() {
        val user = registerUser()
        val trip = tag(user, "Trip")
        val expense = expense(user, wallet(user), listOf(trip))
        val answer = command(user, "ReclassifyTransaction", mapOf("id" to expense, "categoryId" to category(user, "food_drinks_groceries"), "tagIds" to emptyList<UUID>()), recordedAt = tick())
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.transaction_tag where transaction_id = ?").param(expense).query(Long::class.java).single() })
    }
}
