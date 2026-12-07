package com.yourfinanceapp.backend.categories

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import org.springframework.dao.DataAccessException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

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

    @Test
    fun `AC-CAT-004-04 only this user's copy`() {
        val ana = registerUser()
        val luis = registerUser()
        val taxi = defaultId(ana, "transportation_taxi")
        val before = row(luis, defaultId(luis, "transportation_taxi")).icon
        val answer = update(ana, taxi, null, row(ana, taxi).nature, "cat_transport_bus")
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals("cat_transport_bus", row(ana, taxi).icon)
        assertEquals(before, row(luis, defaultId(luis, "transportation_taxi")).icon)
    }

    @Test
    fun `AC-CAT-004-05 name and nature of a default are fixed`() {
        val user = registerUser()
        val taxi = defaultId(user, "transportation_taxi")
        val before = row(user, taxi)
        assertEquals("BR-CAT-007", update(user, taxi, "Ride apps", before.nature, before.icon).ruleId)
        val other = if (before.nature == "want") "need" else "want"
        assertEquals("BR-CAT-007", update(user, taxi, null, other, before.icon).ruleId)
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
}
