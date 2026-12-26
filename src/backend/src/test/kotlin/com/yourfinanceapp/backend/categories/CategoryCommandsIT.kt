package com.yourfinanceapp.backend.categories

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.springframework.dao.DataAccessException

/** `UpdateCategory` (FR-CAT-004) and what the database itself refuses on default categories (BR-CAT-007). */
class CategoryCommandsIT : IntegrationTest() {
    private class Row(val name: String?, val nature: String, val icon: String)

    private fun defaultId(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun row(user: TestUser, id: UUID): Row =
        asUser(user) { it.sql("select name, nature, icon from app.category where id = ?").param(id).query { rs, _ -> Row(rs.getString(1), rs.getString(2), rs.getString(3)) }.single() }

    /** A subcategory of "Transportation" created by the user. */
    private fun own(user: TestUser, name: String): UUID = UUID.randomUUID().also { id ->
        asUser(user) { db ->
            db.sql("insert into app.category (id, user_id, parent_id, type, name, nature, icon) values (?, ?, ?, 'expense', ?, 'none', 'cat_transport_taxi')")
                .params(id, user.id, defaultId(user, "transportation"), name).update()
        }
    }

    private fun update(user: TestUser, id: UUID, name: String?, nature: String, icon: String) =
        command(user, "UpdateCategory", mapOf("id" to id, "name" to name, "nature" to nature, "icon" to icon))

    @Test
    fun `AC-CAT-004-01 rename an own category`() {
        val user = registerUser()
        val rides = own(user, "Rides")
        val answer = update(user, rides, "Ride apps", "want", "cat_transport_bus")
        assertEquals("accepted", answer.outcome, answer.body.toString())
        val saved = row(user, rides)
        assertEquals(listOf("Ride apps", "want", "cat_transport_bus"), listOf(saved.name, saved.nature, saved.icon))
        assertEquals("BR-CAT-010", update(user, rides, "Ride apps", "want", "not_an_icon").ruleId)
    }

    @Test
    fun `AC-CAT-004-02 rename to a sibling's name`() {
        val user = registerUser()
        val rides = own(user, "Rides")
        // A default sibling counts by the name the user sees.
        assertEquals("BR-CAT-003", update(user, rides, "public TRANSPORT", "none", "cat_transport_taxi").ruleId)
        assertEquals("Rides", row(user, rides).name)
    }

    private fun create(user: TestUser, name: String, parent: UUID? = null, type: String? = "expense", nature: String = "none", id: UUID = UUID.randomUUID()) =
        command(user, "CreateCategory", mapOf("id" to id, "parentId" to parent, "type" to type.takeIf { parent == null }, "name" to name, "nature" to nature, "icon" to "cat_food_groceries"))

    @Test
    fun `AC-CAT-002-02 duplicate ignoring case and accents`() {
        val user = registerUser()
        assertEquals("accepted", create(user, "Vivienda propia").outcome)
        assertEquals("BR-CAT-003", create(user, "VIVÍENDA PROPIA").ruleId)
        // AC-CAT-002-03: the same name in the other type.
        assertEquals("accepted", create(user, "Vivienda propia", type = "income").outcome)
        // AC-CAT-002-01: nature none unless chosen.
        val pets = UUID.randomUUID()
        assertEquals("accepted", create(user, "Pets care", id = pets).outcome)
        assertEquals("none", row(user, pets).nature)
    }

    @Test
    fun `AC-CAT-003-06 default names count in both languages`() {
        val user = registerUser()
        // The user's language is English.
        val food = defaultId(user, "food_drinks")
        assertEquals("BR-CAT-003", create(user, "comestibles", food).ruleId)
        assertEquals("BR-CAT-003", create(user, "GROCERIES", food).ruleId)
        // AC-CAT-003-01: a subcategory takes the type of its category.
        val snacks = UUID.randomUUID()
        assertEquals("accepted", create(user, "Snacks", food, nature = "want", id = snacks).outcome)
        assertEquals(listOf("Snacks", "want"), row(user, snacks).let { listOf(it.name, it.nature) })
        // AC-CAT-003-02: no third level. AC-CAT-003-03: the same name under another parent.
        assertEquals("BR-CAT-002", create(user, "Chips", snacks).ruleId)
        assertEquals("accepted", create(user, "Snacks", defaultId(user, "transportation")).outcome)
        // Renaming follows the same rule.
        assertEquals("BR-CAT-003", update(user, snacks, "Comestibles", "want", "cat_food_groceries").ruleId)
    }

    @Test
    fun `AC-CAT-004-04 a default category is never edited, not even its icon`() {
        val ana = registerUser()
        val taxi = defaultId(ana, "transportation_taxi")
        val before = row(ana, taxi).icon
        assertEquals("BR-CAT-009", update(ana, taxi, null, row(ana, taxi).nature, "cat_transport_bus").ruleId)
        assertEquals(before, row(ana, taxi).icon)
    }

    @Test
    fun `AC-CAT-004-05 name and nature of a default are fixed`() {
        val user = registerUser()
        val taxi = defaultId(user, "transportation_taxi")
        val before = row(user, taxi)
        assertEquals("BR-CAT-009", update(user, taxi, "Ride apps", before.nature, before.icon).ruleId)
        val other = if (before.nature == "want") "need" else "want"
        assertEquals("BR-CAT-009", update(user, taxi, null, other, before.icon).ruleId)
        val after = row(user, taxi)
        assertEquals(listOf(null, before.nature, before.icon), listOf(after.name, after.nature, after.icon))
    }

    @Test
    fun `BR-CAT-007 the database refuses a name on a default category`() {
        val user = registerUser()
        val taxi = defaultId(user, "transportation_taxi")
        assertFailsWith<DataAccessException> { asUser(user) { it.sql("update app.category set name = 'Ride apps' where id = ?").param(taxi).update() } }
        assertEquals(null, row(user, taxi).name)
    }

    @Test
    fun `BR-CAT-007 the database refuses another nature or type on a default category`() {
        val user = registerUser()
        val taxi = defaultId(user, "transportation_taxi")
        val nature = row(user, taxi).nature
        val other = if (nature == "want") "need" else "want"
        assertFailsWith<DataAccessException> { asUser(user) { it.sql("update app.category set nature = ? where id = ?").params(other, taxi).update() } }
        assertFailsWith<DataAccessException> { asUser(user) { it.sql("update app.category set type = 'income' where id = ?").param(taxi).update() } }
        // Nor can a row claim to be a default entry with other values, or stop being one.
        assertFailsWith<DataAccessException> {
            asUser(user) { it.sql("update app.category set default_key = null, name = 'Mine' where id = ?").param(taxi).update() }
        }
        assertEquals(nature, row(user, taxi).nature)
    }

    // ---- what a category serves for (BR-CAT-011) ----

    private var clock = Instant.parse("2026-03-10T15:00:00Z")

    private fun wallet(user: TestUser): UUID = UUID.randomUUID().also { id ->
        val answer = command(user, "CreateAccount", mapOf("id" to id, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 50_000_000))
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun record(user: TestUser, account: UUID, type: String, category: UUID): String {
        clock = clock.plusSeconds(60)
        val answer = command(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to type, "amountMinor" to 1_000_000, "accountId" to account, "categoryId" to category, "paymentMethod" to "cash"), recordedAt = clock)
        return answer.ruleId ?: answer.outcome
    }

    private fun createFor(user: TestUser, name: String, type: String, both: Boolean, id: UUID = UUID.randomUUID()) =
        command(user, "CreateCategory", mapOf("id" to id, "type" to type, "bothTypes" to both, "name" to name, "icon" to "cat_food_groceries"))

    private fun serveFor(user: TestUser, id: UUID, name: String, type: String, both: Boolean) =
        command(user, "UpdateCategory", mapOf("id" to id, "name" to name, "nature" to "none", "icon" to "cat_food_groceries", "type" to type, "bothTypes" to both))

    private fun serves(user: TestUser, id: UUID): Pair<String, Boolean> =
        asUser(user) { it.sql("select type, both_types from app.category where id = ?").param(id).query { rs, _ -> rs.getString(1) to rs.getBoolean(2) }.single() }

    @Test
    fun `AC-CAT-002-05 a category for both types is recorded in either`() {
        val user = registerUser()
        val account = wallet(user)
        val job = UUID.randomUUID()
        assertEquals("accepted", createFor(user, "Side job", "expense", both = true, id = job).outcome)
        assertEquals("expense" to true, serves(user, job))
        assertEquals("accepted", record(user, account, "income", job))
        assertEquals("accepted", record(user, account, "expense", job))
        // Its subcategories serve for the same.
        val tips = UUID.randomUUID()
        assertEquals("accepted", create(user, "Tips", job, id = tips).outcome)
        assertEquals("expense" to true, serves(user, tips))
        assertEquals("accepted", record(user, account, "income", tips))
        // One for a single type is still refused in the other.
        val pets = UUID.randomUUID()
        assertEquals("accepted", createFor(user, "Pets", "expense", both = false, id = pets).outcome)
        assertEquals("BR-CAT-008", record(user, account, "income", pets))
    }

    @Test
    fun `AC-CAT-002-06 a name for both types is free in both`() {
        val user = registerUser()
        assertEquals("accepted", createFor(user, "Tutoring", "income", both = false).outcome)
        assertEquals("BR-CAT-003", createFor(user, "TUTORING", "expense", both = true).ruleId)
        assertEquals("accepted", createFor(user, "Garage sale", "expense", both = true).outcome)
        assertEquals("BR-CAT-003", createFor(user, "garage sale", "income", both = false).ruleId)
    }

    @Test
    fun `AC-CAT-004-06 what a category serves for is widened with its records and subcategories`() {
        val user = registerUser()
        val account = wallet(user)
        val job = UUID.randomUUID().also { createFor(user, "Side job", "expense", both = false, id = it) }
        val tips = UUID.randomUUID().also { create(user, "Tips", job, id = it) }
        assertEquals("accepted", record(user, account, "expense", tips))
        assertEquals("accepted", serveFor(user, job, "Side job", "expense", both = true).outcome)
        assertEquals(listOf("expense" to true, "expense" to true), listOf(job, tips).map { serves(user, it) })
        assertEquals("accepted", record(user, account, "income", tips))
        // AC-CAT-004-07: with records of both types, neither is left out, though they are of a subcategory.
        assertEquals("BR-CAT-011", serveFor(user, job, "Side job", "expense", both = false).ruleId)
        assertEquals("BR-CAT-011", serveFor(user, job, "Side job", "income", both = false).ruleId)
        assertEquals("expense" to true, serves(user, job))
        // An edit that says nothing about it keeps it.
        assertEquals("accepted", update(user, job, "Side jobs", "none", "cat_food_groceries").outcome)
        assertEquals("expense" to true, serves(user, job))
        // A subcategory follows its category, and a default one never changes.
        assertEquals("BR-CAT-008", serveFor(user, tips, "Tips", "income", both = false).ruleId)
        assertEquals("BR-CAT-009", serveFor(user, defaultId(user, "vehicle"), "Vehicle", "expense", both = true).ruleId)
        assertEquals("BR-CAT-008", serveFor(user, job, "Side jobs", "transfer", both = true).ruleId)
    }

    @Test
    fun `AC-CAT-004-07 a planned payment or a budget also keeps the type`() {
        val user = registerUser()
        val account = wallet(user)
        val sales = UUID.randomUUID().also { createFor(user, "Sales", "income", both = true, id = it) }
        val answer = command(
            user, "CreatePlannedPayment",
            mapOf("id" to UUID.randomUUID(), "type" to "income", "name" to "Sales", "amountMinor" to 1_000_000, "currency" to "COP", "accountId" to account, "categoryId" to sales, "paymentMethod" to "cash",
                "frequency" to "one_time", "paymentDate" to "2027-01-15", "reminder" to "same_day", "tagIds" to emptyList<String>()),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals("BR-CAT-011", serveFor(user, sales, "Sales", "expense", both = false).ruleId)
        assertEquals("accepted", serveFor(user, sales, "Sales", "income", both = false).outcome)
        // A budget is an expense one, though it holds the category without a record yet.
        val food = UUID.randomUUID().also { createFor(user, "Street food", "expense", both = true, id = it) }
        val budget = command(
            user, "CreateBudget",
            mapOf("id" to UUID.randomUUID(), "name" to "Food", "period" to "monthly", "amountMinor" to 1_000_000, "currency" to "COP", "categoryIds" to listOf(food), "accountIds" to emptyList<String>(), "tagIds" to emptyList<String>(),
                "tendencyAlert" to false, "exceededAlert" to false),
        )
        assertEquals("accepted", budget.outcome, budget.body.toString())
        assertEquals("BR-CAT-011", serveFor(user, food, "Street food", "income", both = false).ruleId)
    }

    @Test
    fun `BR-CAT-011 the database keeps a subcategory with its category and a default one with one type`() {
        val user = registerUser()
        val job = UUID.randomUUID().also { createFor(user, "Side job", "expense", both = false, id = it) }
        val tips = UUID.randomUUID().also { create(user, "Tips", job, id = it) }
        assertFailsWith<DataAccessException> { asUser(user) { it.sql("update app.category set both_types = true where id = ?").param(tips).update() } }
        assertFailsWith<DataAccessException> { asUser(user) { it.sql("update app.category set both_types = true where id = ?").param(defaultId(user, "vehicle")).update() } }
        assertEquals("expense" to false, serves(user, tips))
    }
}
