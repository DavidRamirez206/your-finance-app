package com.yourfinanceapp.backend.accounts

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `CreateAccount`, `UpdateAccount` and `DeleteAccount` (FR-ACC-001, FR-ACC-009, FR-ACC-010). */
class AccountCommandsIT : IntegrationTest() {
    private fun account(
        id: UUID = UUID.randomUUID(),
        name: String = "Savings",
        description: String = "Emergency fund",
        type: String = "savings",
        currency: String = "COP",
        color: String = "#2E7D32",
        initialBalanceMinor: Long = 0,
        extra: Map<String, Any?> = emptyMap(),
    ): Map<String, Any?> = mapOf(
        "id" to id, "name" to name, "description" to description, "type" to type, "currency" to currency,
        "color" to color, "initialBalanceMinor" to initialBalanceMinor,
    ) + extra

    private val visa = mapOf("creditLimitMinor" to 200_000_000, "interestRate" to "24.00", "rateType" to "namv")

    private fun count(user: TestUser) = asUser(user) { it.sql("select count(*) from app.account").query(Long::class.java).single() }

    private fun <T> field(user: TestUser, id: UUID, column: String, type: Class<T>): T =
        asUser(user) { it.sql("select $column from app.account where id = ?").param(id).query(type).single() }

    private fun create(user: TestUser, payload: Map<String, Any?>): UUID {
        val answer = command(user, "CreateAccount", payload)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return payload["id"] as UUID
    }

    /** A transaction on the account, written straight to the ledger tables; [deleted] leaves it soft-deleted. */
    private fun record(user: TestUser, accountId: UUID, type: String = "income", method: String = "cash", amountMinor: Long = 100_000, deleted: Boolean = false) {
        asUser(user) { db ->
            val category = db.sql("select id from app.category where type = ? and parent_id is not null limit 1")
                .param(type).query(UUID::class.java).single()
            val transactionId = UUID.randomUUID()
            val delta = if (type == "income") amountMinor else -amountMinor
            val balance = db.sql("select balance_minor from app.account where id = ?").param(accountId).query(Long::class.java).single()
            val after = if (deleted) balance else balance + delta
            db.sql(
                """
                insert into app.transaction (id, user_id, type, amount_minor, currency, account_id, category_id, payment_method,
                  recorded_at, recorded_zone, received_at, deleted, deleted_at)
                values (?, ?, ?, ?, 'COP', ?, ?, ?, now(), 'America/Bogota', now(), ?, case when ? then now() end)
                """,
            ).params(transactionId, user.id, type, amountMinor, accountId, category, method, deleted, deleted).update()
            db.sql(
                """
                insert into app.account_entry (user_id, account_id, sequence, transaction_id, delta_minor, balance_after_minor, recorded_at, deleted)
                values (?, ?, 1, ?, ?, ?, now(), ?)
                """,
            ).params(user.id, accountId, transactionId, delta, balance + delta, deleted).update()
            db.sql("update app.account set last_sequence = 1, balance_minor = ? where id = ?").params(after, accountId).update()
        }
    }

    // ---- FR-ACC-001 ----

    @Test
    fun `AC-ACC-001-01 create a savings account`() {
        val user = registerUser()
        val id = create(user, account())
        assertEquals("Savings", field(user, id, "name", String::class.java))
        assertEquals(0L, field(user, id, "balance_minor", Long::class.java))
        assertEquals("COP", field(user, id, "currency", String::class.java).trim())
        assertTrue(field(user, id, "version", Long::class.java) > 0)
    }

    @Test
    fun `AC-ACC-001-03 name above the limit`() {
        val user = registerUser()
        val answer = command(user, "CreateAccount", account(name = "x".repeat(31)))
        assertEquals(422, answer.status)
        assertEquals("BR-ACC-001", answer.ruleId)
        assertEquals(0L, count(user))
    }

    @Test
    fun `AC-ACC-001-04 duplicate name ignoring case and accents`() {
        val user = registerUser()
        create(user, account(name = "Ahorros"))
        val answer = command(user, "CreateAccount", account(name = "ahórros"))
        assertEquals("BR-ACC-001", answer.ruleId)
        assertEquals("error.br_acc_001.duplicate", answer.body.path("messageKey").asText())
        assertEquals(1L, count(user))
        // The same name is free for another user.
        create(registerUser(), account(name = "Ahorros"))
    }

    @Test
    fun `AC-ACC-001-05 description optional`() {
        val user = registerUser()
        val id = create(user, account(description = ""))
        assertEquals("", field(user, id, "description", String::class.java))
    }

    @Test
    fun `AC-ACC-001-07 negative initial balance on a non-debt account`() {
        val user = registerUser()
        assertEquals("BR-ACC-003", command(user, "CreateAccount", account(type = "cash", initialBalanceMinor = -100)).ruleId)
    }

    @Test
    fun `AC-ACC-001-09 credit card starting with debt`() {
        val user = registerUser()
        val id = create(user, account(name = "Visa", type = "credit_card", initialBalanceMinor = -150_000_000, extra = visa))
        assertEquals(-150_000_000L, field(user, id, "balance_minor", Long::class.java))
        assertEquals(200_000_000L, field(user, id, "credit_limit_minor", Long::class.java))
    }

    @Test
    fun `AC-ACC-001-10 credit card debt above the limit`() {
        val user = registerUser()
        val answer = command(user, "CreateAccount", account(name = "Visa", type = "credit_card", initialBalanceMinor = -200_000_001, extra = visa))
        assertEquals("BR-ACC-003", answer.ruleId)
        assertEquals(0L, count(user))
    }

    @Test
    fun `AC-ACC-003-01 custom color by code`() {
        val user = registerUser()
        val id = create(user, account(color = "#e7181e"))
        assertEquals("#E7181E", field(user, id, "color", String::class.java))
    }

    @Test
    fun `AC-ACC-003-02 invalid code`() {
        val user = registerUser()
        assertEquals("FR-ACC-003", command(user, "CreateAccount", account(color = "#E7181")).ruleId)
    }

    @Test
    fun `AC-ACC-011-02 credit limit required`() {
        val user = registerUser()
        val answer = command(user, "CreateAccount", account(name = "Visa", type = "credit_card", extra = visa - "creditLimitMinor"))
        assertEquals("BR-ACC-010", answer.ruleId)
    }

    @Test
    fun `AC-ACC-012-01 mortgage saved`() {
        val user = registerUser()
        val id = create(user, account(name = "Home", type = "mortgage", extra = mapOf("interestRate" to "12.00", "rateType" to "namv", "termMonths" to 240)))
        assertEquals(240, field(user, id, "term_months", Int::class.javaObjectType))
        assertEquals("namv", field(user, id, "rate_type", String::class.java))
    }

    @Test
    fun `FR-CUR-002 an account uses one of the user's currencies`() {
        val user = registerUser()
        assertEquals("FR-CUR-002", command(user, "CreateAccount", account(currency = "EUR")).ruleId)
        create(user, account(name = "Dollars", currency = "USD"))
    }

    @Test
    fun `BR-ACC-006 enabled alerts start armed`() {
        val user = registerUser()
        // Balance between both thresholds: neither condition holds, so both start armed.
        val id = create(user, account(initialBalanceMinor = 100_000, extra = mapOf("minAlertEnabled" to true, "maxAlertEnabled" to true, "maxAlertThresholdMinor" to 500_000_000)))
        assertEquals(0L, field(user, id, "min_alert_threshold_minor", Long::class.java))
        val armed = asUser(user) { it.sql("select kind from app.alert_state where account_id = ? and armed order by kind").param(id).query(String::class.java).list() }
        assertEquals(listOf("maximum", "minimum"), armed)
        // Turning an alert off removes its state.
        assertEquals("accepted", command(user, "UpdateAccount", account(id = id, extra = mapOf("minAlertEnabled" to true))).outcome)
        assertEquals(1L, asUser(user) { it.sql("select count(*) from app.alert_state where account_id = ?").param(id).query(Long::class.java).single() })
    }

    @Test
    fun `BR-ACC-006 the minimum alert can be turned on for a loan`() {
        val user = registerUser()
        val loan = mapOf("interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12)
        // Off by default (AC-ACC-004-05)…
        val id = create(user, account(name = "Car loan", type = "loan", extra = loan))
        assertEquals(false, field(user, id, "min_alert_enabled", Boolean::class.javaObjectType))
        // …and the user can turn it on. The debt is already below the threshold: the alert starts fired,
        // without notifying, as any threshold change re-evaluates it (ACC, alert state).
        val answer = command(user, "UpdateAccount", account(id = id, name = "Car loan", type = "loan", extra = loan + mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 0)))
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(true, field(user, id, "min_alert_enabled", Boolean::class.javaObjectType))
        val armed = asUser(user) { it.sql("select armed from app.alert_state where account_id = ? and kind = 'minimum'").param(id).query(Boolean::class.java).single() }
        assertFalse(armed)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.notification").query(Long::class.java).single() })
        // A mortgage created with the alert already on is accepted too.
        create(user, account(name = "Home", type = "mortgage", extra = loan + mapOf("termMonths" to 240, "minAlertEnabled" to true)))
    }

    // ---- FR-ACC-009 ----

    @Test
    fun `AC-ACC-009-01 rename`() {
        val user = registerUser()
        val wallet = create(user, account(name = "Wallet", type = "cash"))
        create(user, account(name = "Savings"))
        val answer = command(user, "UpdateAccount", account(id = wallet, name = "SAVINGS", type = "cash"))
        assertEquals("BR-ACC-001", answer.ruleId)
        assertEquals("Wallet", field(user, wallet, "name", String::class.java))
        // Keeping its own name, or changing its case, is not a duplicate.
        assertEquals("accepted", command(user, "UpdateAccount", account(id = wallet, name = "WALLET", type = "cash")).outcome)
    }

    @Test
    fun `AC-ACC-009-02 currency locked after the first transaction`() {
        val user = registerUser()
        val id = create(user, account())
        record(user, id)
        val answer = command(user, "UpdateAccount", account(id = id, currency = "USD"))
        assertEquals("BR-ACC-008", answer.ruleId)
        assertEquals("COP", field(user, id, "currency", String::class.java).trim())
        assertEquals("BR-ACC-008", command(user, "UpdateAccount", account(id = id, type = "checking")).ruleId)
        assertEquals("BR-ACC-008", command(user, "UpdateAccount", account(id = id, initialBalanceMinor = 5)).ruleId)
        // The other fields stay editable and the balance is untouched.
        assertEquals("accepted", command(user, "UpdateAccount", account(id = id, name = "Rainy day")).outcome)
        assertEquals(100_000L, field(user, id, "balance_minor", Long::class.java))
    }

    @Test
    fun `AC-ACC-009-03 initial balance editable before transactions`() {
        val user = registerUser()
        val id = create(user, account())
        assertEquals("accepted", command(user, "UpdateAccount", account(id = id, initialBalanceMinor = 25_000_000)).outcome)
        assertEquals(25_000_000L, field(user, id, "balance_minor", Long::class.java))
        assertEquals(25_000_000L, field(user, id, "initial_balance_minor", Long::class.java))
    }

    @Test
    fun `AC-ACC-009-05 description can be emptied`() {
        val user = registerUser()
        val id = create(user, account())
        assertEquals("accepted", command(user, "UpdateAccount", account(id = id, description = " ")).outcome)
        assertEquals("", field(user, id, "description", String::class.java))
    }

    @Test
    fun `BR-ACC-004 credit limit below the current debt`() {
        val user = registerUser()
        val id = create(user, account(name = "Visa", type = "credit_card", extra = visa))
        record(user, id, type = "expense", method = "credit_card", amountMinor = 150_000_000)
        fun withLimit(limit: Long) = command(user, "UpdateAccount", account(id = id, name = "Visa", type = "credit_card", extra = visa + ("creditLimitMinor" to limit)))
        assertEquals("BR-ACC-004", withLimit(149_999_999).ruleId)
        assertEquals(200_000_000L, field(user, id, "credit_limit_minor", Long::class.java))
        assertEquals("accepted", withLimit(150_000_000).outcome)
    }

    // ---- FR-ACC-010 ----

    @Test
    fun `AC-ACC-010-01 delete an unused account`() {
        val user = registerUser()
        val id = create(user, account(name = "Test"))
        assertEquals("accepted", command(user, "DeleteAccount", mapOf("id" to id)).outcome)
        assertEquals(0L, count(user))
        // Devices learn about it through a tombstone.
        val tombstones = asUser(user) { it.sql("select count(*) from app.tombstone where table_name = 'account' and row_id = ?").param(id).query(Long::class.java).single() }
        assertEquals(1L, tombstones)
    }

    @Test
    fun `AC-ACC-010-02 account with a deleted transaction`() {
        val user = registerUser()
        val id = create(user, account())
        record(user, id, deleted = true)
        val answer = command(user, "DeleteAccount", mapOf("id" to id))
        assertEquals(422, answer.status)
        assertEquals("BR-ACC-009", answer.ruleId)
        assertEquals(1, answer.body.path("details").path("transactions").asInt())
        assertEquals(1L, count(user))
    }

    @Test
    fun `AC-ACC-010-03 account linked to a goal`() {
        val user = registerUser()
        val id = create(user, account())
        asUser(user) { db ->
            val goal = UUID.randomUUID()
            db.sql(
                """
                insert into app.goal (id, user_id, name, target_minor, currency, desired_date, color, icon)
                values (?, ?, 'Trip', 1000000, 'COP', current_date + 30, '#2E7D32', 'cat_food_drinks')
                """,
            ).params(goal, user.id).update()
            db.sql("insert into app.goal_account (user_id, goal_id, account_id) values (?, ?, ?)").params(user.id, goal, id).update()
        }
        val answer = command(user, "DeleteAccount", mapOf("id" to id))
        assertEquals("BR-ACC-009", answer.ruleId)
        assertEquals("Trip", answer.body.path("details").path("goals").path(0).asText())
        assertEquals(1L, count(user))
    }

    @Test
    fun `AC-ACC-032-04 of a disabled account only its name and description change`() {
        val user = registerUser()
        val id = create(user, account(name = "Old", initialBalanceMinor = 0))
        assertEquals("accepted", command(user, "DisableAccount", mapOf("id" to id)).outcome)
        fun update(name: String = "Old", type: String = "savings", currency: String = "COP", initialBalanceMinor: Long = 0, extra: Map<String, Any?> = emptyMap()) =
            command(user, "UpdateAccount", account(id = id, name = name, type = type, currency = currency, initialBalanceMinor = initialBalanceMinor, extra = extra))
        assertEquals("BR-ACC-026", update(type = "cash").ruleId)
        assertEquals("BR-ACC-026", update(currency = "USD").ruleId)
        assertEquals("BR-ACC-026", update(initialBalanceMinor = 1).ruleId)
        assertEquals("BR-ACC-026", update(extra = mapOf("color" to "#112233")).ruleId)
        assertEquals("BR-ACC-026", update(extra = mapOf("creditLimitMinor" to 1_00)).ruleId)
        assertEquals("accepted", update(name = "Older").outcome)
        assertEquals("Older", field(user, id, "name", String::class.java))
    }
}
