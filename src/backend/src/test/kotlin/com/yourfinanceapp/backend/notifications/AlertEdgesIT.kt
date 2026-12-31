package com.yourfinanceapp.backend.notifications

import com.yourfinanceapp.backend.currencies.application.RatesJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.FakeRateProvider
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.LocalDate
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired

/** Balance alerts of credit cards and alerts turned on above their threshold; rates already in store (ACC, CUR). */
class AlertEdgesIT : IntegrationTest() {
    @Autowired private lateinit var push: FakePushSender
    @Autowired private lateinit var rates: RatesJob
    @Autowired private lateinit var provider: FakeRateProvider

    @BeforeTest
    fun clean() = push.reset()

    private fun ok(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun titles(user: TestUser): List<String> = asUser(user) { db ->
        db.sql("select title from app.notification order by created_at, id").query(String::class.java).list()
    }

    private fun expense(user: TestUser, account: UUID, amount: Long, method: String = "cash") {
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_restaurant'").query(UUID::class.java).single() }
        ok(
            command(
                user, "RecordTransaction",
                mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category, "paymentMethod" to method),
            ),
        )
    }

    private fun account(user: TestUser, fields: Map<String, Any?>): UUID = UUID.randomUUID().also { id ->
        ok(command(user, "CreateAccount", mapOf("id" to id, "description" to "Account", "currency" to "COP", "color" to "#2E7D32") + fields))
    }

    @Test
    fun `AC-ACC-004-01 the minimum alert of a credit card watches the credit still available`() {
        val user = registerUser()
        val card = account(
            user,
            mapOf(
                "name" to "Visa", "type" to "credit_card", "creditLimitMinor" to 1_000_000, "interestRate" to "24.00", "rateType" to "namv",
                "minAlertEnabled" to true, "minAlertThresholdMinor" to 200_000,
            ),
        )
        expense(user, card, 700_000, method = "credit_card")
        assertEquals(emptyList(), titles(user))
        expense(user, card, 150_000, method = "credit_card")
        assertEquals(1, titles(user).size)
    }

    @Test
    fun `AC-ACC-004-07 the minimum alert leaves out what is in the pockets`() {
        val user = registerUser()
        val savings = account(user, mapOf("name" to "Savings", "type" to "savings", "initialBalanceMinor" to 50_000_000, "minAlertEnabled" to true, "minAlertThresholdMinor" to 10_000_000))
        val trip = UUID.randomUUID()
        ok(command(user, "CreatePocket", mapOf("id" to trip, "accountId" to savings, "name" to "Trip", "color" to "#1565C0", "icon" to "nav_goals")))
        fun move(delta: Long) = ok(command(user, "MovePocketMoney", mapOf("id" to UUID.randomUUID(), "pocketId" to trip, "deltaMinor" to delta)))
        fun bodies() = asUser(user) { it.sql("select body from app.notification order by created_at, id").query(String::class.java).list() }
        move(30_000_000)
        assertEquals(emptyList(), bodies())
        // 50,000.00 are left to use, although the account has 500,000.00.
        move(15_000_000)
        assertEquals(listOf("Savings has $ 50.000 without its pockets"), bodies())
        expense(user, savings, 1_000_000)
        assertEquals(1, bodies().size)
        // What is taken out can be used again, so the alert waits for the next time.
        move(-20_000_000)
        expense(user, savings, 20_000_000)
        assertEquals(2, bodies().size)
        // An older app deletes a pocket with money: it is available again.
        ok(command(user, "DeletePocket", mapOf("id" to trip)))
        assertEquals(true, asUser(user) { it.sql("select armed from app.alert_state where account_id = ?").param(savings).query(Boolean::class.java).single() })
    }

    @Test
    fun `AC-ACC-004-05 an alert a loan had from before does not notify`() {
        val user = registerUser()
        val loan = account(user, mapOf("name" to "Car", "type" to "loan", "initialBalanceMinor" to -500_000, "interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12))
        val savings = account(user, mapOf("name" to "Savings", "type" to "savings", "initialBalanceMinor" to 600_000, "minAlertEnabled" to true, "minAlertThresholdMinor" to 550_000))
        // As it was stored before DEC-293, armed and with its condition met.
        TestDatabase.asOwner("update app.account set min_alert_enabled = true, min_alert_threshold_minor = 0 where id = '$loan'")
        TestDatabase.asOwner("insert into app.alert_state (user_id, account_id, kind) select user_id, id, 'minimum' from app.account where id = '$loan'")
        ok(command(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 100_000, "sourceAccountId" to savings, "destinationAccountId" to loan, "paymentMethod" to "bank_transfer")))
        // Only the one of the savings account, which the same transfer crosses.
        val told = asUser(user) { it.sql("select target_id from app.notification where type = 'accounts'").query(UUID::class.java).list() }
        assertEquals(listOf(savings), told)
    }

    @Test
    fun `BR-ACC-006 a maximum alert turned on above its threshold waits for the balance to come back under it`() {
        val user = registerUser()
        val savings = account(user, mapOf("name" to "Savings", "type" to "savings", "initialBalanceMinor" to 600_000))
        val edited = mapOf(
            "id" to savings, "name" to "Savings", "description" to "Account", "type" to "savings", "currency" to "COP", "color" to "#2E7D32",
            "initialBalanceMinor" to 600_000, "maxAlertEnabled" to true, "maxAlertThresholdMinor" to 500_000,
        )
        ok(command(user, "UpdateAccount", edited))
        val armed = asUser(user) { it.sql("select armed from app.alert_state where account_id = ? and kind = 'maximum'").param(savings).query(Boolean::class.java).single() }
        assertFalse(armed)
        // Still above: nothing. Under it, the alert is armed again without a notification.
        expense(user, savings, 50_000)
        expense(user, savings, 100_000)
        assertEquals(emptyList(), titles(user))
    }

    @Test
    fun `FR-CUR-003 a currency whose rates are stored, or the dollar, needs no call to the provider`() {
        provider.reset()
        TestDatabase.asOwner("delete from app.exchange_rate where currency = 'JPY'")
        val today = LocalDate.of(2026, 3, 10)
        assertTrue(rates.ensureHistory("USD", today))
        fun stored(date: String) =
            TestDatabase.asOwner("insert into app.exchange_rate (rate_date, currency, units_per_usd, source) values (date '$date', 'JPY', 150, 'test') on conflict do nothing")
        // A recent rate is enough to use the currency, but its past is asked for once.
        stored("2026-03-08")
        assertTrue(rates.ensureHistory("JPY", today))
        assertEquals(listOf(today.minusDays(RatesJob.HISTORY_DAYS)..today), provider.requestedRanges)
        // With both ends stored nothing is asked.
        stored("2025-02-10")
        assertTrue(rates.ensureHistory("JPY", today))
        assertEquals(1, provider.requestedRanges.size)
        // Nothing recent and a provider that has nothing: no rate.
        assertFalse(rates.ensureHistory("JPY", LocalDate.of(2026, 6, 10)))
    }
}
