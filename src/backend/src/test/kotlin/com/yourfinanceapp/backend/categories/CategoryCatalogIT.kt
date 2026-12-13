package com.yourfinanceapp.backend.categories

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.icon.IconCatalog
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** Default catalog, visibility, deletion and icons of categories (FR-CAT-001, FR-CAT-005, FR-CAT-006, FR-CAT-009). */
class CategoryCatalogIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun id(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun visible(user: TestUser, id: UUID): Boolean =
        asUser(user) { it.sql("select visible from app.category where id = ?").param(id).query(Boolean::class.java).single() }

    private fun exists(user: TestUser, id: UUID): Boolean =
        asUser(user) { it.sql("select count(*) from app.category where id = ?").param(id).query(Long::class.java).single() } > 0

    private fun own(user: TestUser, parent: UUID, name: String): UUID = UUID.randomUUID().also { id ->
        assertEquals("accepted", command(user, "CreateCategory", mapOf("id" to id, "parentId" to parent, "name" to name, "icon" to "cat_transport_taxi")).outcome)
    }

    private fun wallet(user: TestUser): UUID = UUID.randomUUID().also { id ->
        command(user, "CreateAccount", mapOf("id" to id, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 50_000_000))
    }

    private fun expense(user: TestUser, account: UUID, category: UUID): UUID = UUID.randomUUID().also { id ->
        val answer = command(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to 1_000_000, "accountId" to account, "categoryId" to category, "paymentMethod" to "cash"), recordedAt = tick())
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    @Test
    fun `AC-CAT-001-01 catalog with natures`() {
        val user = registerUser()
        val natures = asUser(user) {
            it.sql("select default_key, nature from app.category where default_key in ('food_drinks', 'food_drinks_bar_cafe')")
                .query { rs, _ -> rs.getString(1) to rs.getString(2) }.list().toMap()
        }
        assertEquals(mapOf("food_drinks" to "need", "food_drinks_bar_cafe" to "want"), natures)
    }

    @Test
    fun `AC-CAT-001-04 no junk entries`() {
        val user = registerUser()
        val names = asUser(user) {
            it.sql(
                """
                select d.name_en from app.category c join app.category p on p.id = c.parent_id join app.default_category d on d.key = c.default_key
                where p.default_key = 'food_drinks' order by d.name_en
                """,
            ).query(String::class.java).list()
        }
        assertEquals(listOf("Bar, café", "Groceries", "Restaurant, fast food"), names)
    }

    @Test
    fun `AC-CAT-003-04 default nature`() {
        val user = registerUser()
        val tolls = own(user, id(user, "transportation"), "Tolls")
        assertEquals("none", asUser(user) { it.sql("select nature from app.category where id = ?").param(tolls).query(String::class.java).single() })
    }

    @Test
    fun `AC-CAT-005-01 not offered when hidden`() {
        val user = registerUser()
        val food = id(user, "food_drinks")
        assertEquals("accepted", command(user, "SetCategoryVisibility", mapOf("id" to food, "visible" to false)).outcome)
        assertEquals(false, visible(user, food))
        // Its subcategories are hidden with it, and cannot be shown alone.
        val groceries = id(user, "food_drinks_groceries")
        assertEquals(false, visible(user, groceries))
        assertEquals("BR-CAT-006", command(user, "SetCategoryVisibility", mapOf("id" to groceries, "visible" to true)).ruleId)
        assertEquals("accepted", command(user, "SetCategoryVisibility", mapOf("id" to food, "visible" to true)).outcome)
        assertEquals("accepted", command(user, "SetCategoryVisibility", mapOf("id" to groceries, "visible" to true)).outcome)
    }

    @Test
    fun `AC-CAT-005-02 kept on history`() {
        val user = registerUser()
        val expense = expense(user, wallet(user), id(user, "food_drinks_groceries"))
        assertEquals("accepted", command(user, "SetCategoryVisibility", mapOf("id" to id(user, "food_drinks"), "visible" to false)).outcome)
        val category = asUser(user) { it.sql("select category_id from app.transaction where id = ?").param(expense).query(UUID::class.java).single() }
        assertEquals(id(user, "food_drinks_groceries"), category)
    }

    @Test
    fun `AC-CAT-006-01 delete unused`() {
        val user = registerUser()
        val tolls = own(user, id(user, "transportation"), "Tolls")
        assertEquals("accepted", command(user, "DeleteCategory", mapOf("id" to tolls)).outcome)
        assertEquals(false, exists(user, tolls))
    }

    @Test
    fun `AC-CAT-006-02 used by a deleted transaction`() {
        val user = registerUser()
        val taxi = own(user, id(user, "transportation"), "Taxi rides")
        val expense = expense(user, wallet(user), taxi)
        assertEquals("accepted", command(user, "DeleteTransaction", mapOf("id" to expense), recordedAt = tick()).outcome)
        val answer = command(user, "DeleteCategory", mapOf("id" to taxi))
        assertEquals("BR-CAT-004", answer.ruleId)
        assertEquals("error.br_cat_004.in_use", answer.body.path("messageKey").asText())
        assertEquals(1, answer.body.path("details").path("transactions").asInt())
        assertEquals(true, exists(user, taxi))
    }

    @Test
    fun `AC-CAT-006-03 has subcategories`() {
        val user = registerUser()
        val pets = UUID.randomUUID()
        assertEquals("accepted", command(user, "CreateCategory", mapOf("id" to pets, "type" to "expense", "name" to "Pets", "icon" to "cat_transport_taxi")).outcome)
        own(user, pets, "Vet")
        val answer = command(user, "DeleteCategory", mapOf("id" to pets))
        assertEquals("error.br_cat_004.has_subcategories", answer.body.path("messageKey").asText())
        assertEquals(true, exists(user, pets))
    }

    @Test
    fun `AC-CAT-006-05 a default category is never deleted`() {
        val user = registerUser()
        val vehicle = id(user, "vehicle")
        assertEquals("error.br_cat_009.default", command(user, "DeleteCategory", mapOf("id" to vehicle)).body.path("messageKey").asText())
        assertEquals(true, exists(user, vehicle))
    }

    @Test
    fun `BR-CAT-009 hiding or deleting changes only this user's copy`() {
        val user = registerUser()
        val other = registerUser()
        command(user, "SetCategoryVisibility", mapOf("id" to id(user, "food_drinks"), "visible" to false))
        assertEquals(true, visible(other, id(other, "food_drinks")))
    }

    @Test
    fun `BR-CAT-010 the database and the app offer the same icons`() {
        val user = registerUser()
        val stored = asUser(user) { db ->
            db.sql("select key, icon_group, theme from app.icon_catalog").query { rs, _ -> Triple(rs.getString(1), rs.getString(2), rs.getString(3)) }.list()
        }
        val categories = stored.filter { it.second == "category" }.groupBy({ it.third!! }, { it.first }).mapValues { (_, keys) -> keys.toSet() }
        assertEquals(IconCatalog.categoryThemes.mapValues { (_, keys) -> keys.toSet() }, categories)
        assertEquals(IconCatalog.allKeys.toSet(), stored.map { it.first }.toSet())
    }
}
