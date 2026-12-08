package com.yourfinanceapp.backend.transactions

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.springframework.dao.DataIntegrityViolationException

/** BR-DBT-010 in the database itself: the category and payment method exception is tied to origin = 'debt'. */
class DebtMovementShapeIT : IntegrationTest() {
    private fun wallet(user: TestUser): UUID {
        val id = UUID.randomUUID()
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 10_000_000),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    private fun groceries(user: TestUser): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }

    private fun insert(user: TestUser, account: UUID, origin: String, category: UUID?, method: String?) = asUser(user) { db ->
        db.sql(
            """
            insert into app.transaction (id, user_id, type, amount_minor, currency, account_id, category_id, payment_method, origin, recorded_at, recorded_zone)
            values (?, ?, 'expense', 100000, 'COP', ?, ?, ?, ?, now(), 'America/Bogota')
            """,
        ).params(UUID.randomUUID(), user.id, account, category, method, origin).update()
    }

    @Test
    fun `BR-DBT-010 an ordinary expense still needs a category and a payment method`() {
        val user = registerUser()
        val account = wallet(user)
        assertFailsWith<DataIntegrityViolationException> { insert(user, account, "manual", null, "cash") }
        assertFailsWith<DataIntegrityViolationException> { insert(user, account, "manual", groceries(user), null) }
        assertEquals(1, insert(user, account, "manual", groceries(user), "cash"))
    }

    @Test
    fun `BR-DBT-010 a debt movement has neither a category nor a payment method`() {
        val user = registerUser()
        val account = wallet(user)
        assertFailsWith<DataIntegrityViolationException> { insert(user, account, "debt", groceries(user), null) }
        assertFailsWith<DataIntegrityViolationException> { insert(user, account, "debt", null, "cash") }
        assertEquals(1, insert(user, account, "debt", null, null))
    }
}
