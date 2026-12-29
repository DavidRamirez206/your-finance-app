package com.yourfinanceapp.backend.currencies

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.FakeRateProvider
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** The user's currencies and the rates the device keeps (CUR). */
class CurrenciesIT : IntegrationTest() {
    @Autowired private lateinit var provider: FakeRateProvider

    @BeforeTest
    fun rates() {
        provider.reset()
        provider.publish("2026-03-09", "COP" to "4000", "EUR" to "0.90909090", "CHF" to "0.88")
    }

    private val today = Instant.parse("2026-03-10T15:00:00Z")

    private fun currencies(user: TestUser, since: String? = null) = mapper.readTree(
        mockMvc.perform(get("/v1/currencies" + (since?.let { "?ratesSince=$it" } ?: "")).header(FakeTokenVerifier.HEADER, user.firebaseUid))
            .andReturn().response.contentAsString,
    )

    private fun refresh(user: TestUser) = mapper.readTree(
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v1/currencies/rates/refresh").header(FakeTokenVerifier.HEADER, user.firebaseUid))
            .andReturn().response.contentAsString,
    )

    private fun add(user: TestUser, code: String) = command(user, "AddCurrency", mapOf("code" to code), recordedAt = today)
    private fun remove(user: TestUser, code: String) = command(user, "RemoveCurrency", mapOf("code" to code), recordedAt = today)

    @Test
    fun `AC-CUR-002-01 defaults for a Colombian user`() {
        val user = registerUser()
        val answer = currencies(user)
        assertEquals("COP", answer.path("localCurrency").asText())
        assertEquals(listOf("COP", "USD"), answer.path("userCurrencies").map { it.asText() })
        // AC-CUR-002-02: another local currency.
        val european = registerUser("EUR")
        assertEquals(listOf("EUR", "USD"), currencies(european).path("userCurrencies").map { it.asText() })
    }

    @Test
    fun `AC-CUR-003-01 data loaded`() {
        val user = registerUser()
        assertEquals("accepted", add(user, "EUR").outcome)
        // Adding it again changes nothing.
        assertEquals("accepted", add(user, "eur").outcome)
        val answer = currencies(user, "2026-01-01")
        assertEquals(listOf("COP", "EUR", "USD"), answer.path("userCurrencies").map { it.asText() })
        val eur = answer.path("currencies").first { it.path("code").asText() == "EUR" }
        assertEquals("€", eur.path("symbol").asText())
        val rates = answer.path("rates").map { it.path("currency").asText() to it.path("date").asText() }
        assertTrue("EUR" to "2026-03-09" in rates, rates.toString())
        // A currency the app does not offer.
        assertEquals("FR-CUR-002", add(user, "XXX").ruleId)
    }

    @Test
    fun `DEC-200 refreshing asks the provider only for rates older than an hour, and each rate says when it was fetched`() {
        val user = registerUser()
        assertEquals("accepted", add(user, "EUR").outcome)
        // The local currency had no rate yet: the first refresh asks for it.
        assertTrue(refresh(user).path("refreshed").asBoolean())
        val before = provider.latestCalls
        assertTrue(refresh(user).path("refreshed").asBoolean())
        assertEquals(before, provider.latestCalls)
        com.yourfinanceapp.backend.support.TestDatabase.asOwner("update app.exchange_rate set fetched_at = now() - interval '2 hours'")
        assertTrue(refresh(user).path("refreshed").asBoolean())
        assertEquals(before + 1, provider.latestCalls)
        val eur = currencies(user, "2026-01-01").path("rates").first { it.path("currency").asText() == "EUR" }
        assertTrue(eur.path("fetchedAt").asText().isNotBlank(), eur.toString())
    }

    @Test
    fun `AC-CUR-003-02 no symbol uses the code`() {
        val user = registerUser()
        assertEquals("accepted", add(user, "CHF").outcome)
        val chf = currencies(user).path("currencies").first { it.path("code").asText() == "CHF" }
        assertEquals("CHF", chf.path("symbol").asText())
    }

    @Test
    fun `FR-CUR-003 without a rate the currency is not added`() {
        val user = registerUser()
        provider.reset()
        assertEquals("FR-CUR-003", add(user, "CHF").ruleId)
        assertEquals(listOf("COP", "USD"), currencies(user).path("userCurrencies").map { it.asText() })
    }

    @Test
    fun `AC-CUR-002-03 currency in use cannot be removed`() {
        val user = registerUser()
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to UUID.randomUUID(), "name" to "Dollars", "description" to "Dollars", "type" to "savings", "currency" to "USD", "color" to "#2E7D32", "initialBalanceMinor" to 0),
            recordedAt = today,
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        val refused = remove(user, "USD")
        assertEquals("BR-CUR-004", refused.ruleId)
        assertEquals("Dollars", refused.body.path("details").path("name").asText())
        assertEquals("BR-CUR-004", remove(user, "COP").ruleId)
        // Money lent in a currency keeps it too, although the account was another's.
        val owes = registerUser()
        val wallet = UUID.randomUUID(); val luis = UUID.randomUUID()
        assertEquals("accepted", command(owes, "CreateAccount", mapOf("id" to wallet, "name" to "Wallet", "description" to "", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 100_000_00), recordedAt = today).outcome)
        assertEquals("accepted", command(owes, "CreateCounterparty", mapOf("id" to luis, "firstName" to "Luis", "lastName" to "Ruiz")).outcome)
        val lent = command(owes, "CreateDebt", mapOf("id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to luis, "accountId" to wallet, "currency" to "USD",
            "amountMinor" to 10_00, "accountAmountMinor" to 40_000_00))
        assertEquals("accepted", lent.outcome, lent.body.toString())
        assertEquals("error.br_cur_004.debt", remove(owes, "USD").body.path("messageKey").asText())
        // AC-CUR-002-04: an unused currency is removed.
        assertEquals("accepted", add(user, "EUR").outcome)
        assertEquals("accepted", remove(user, "EUR").outcome)
        assertEquals(listOf("COP", "USD"), currencies(user).path("userCurrencies").map { it.asText() })
    }

    @Test
    fun `AC-CUR-007-01 records untouched when the local currency changes`() {
        val user = registerUser()
        assertEquals("FR-CUR-002", command(user, "UpdatePreferences", mapOf("localCurrency" to "EUR"), recordedAt = today).ruleId)
        val wallet = account(user, "Wallet", "COP", 10_000_000)
        val lunch = expense(user, wallet, 4_000_000, "2026-03-09T15:00:00Z")
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("localCurrency" to "USD"), recordedAt = today).outcome)
        assertEquals("USD", currencies(user).path("localCurrency").asText())
        assertEquals(4_000_000L to "COP", asUser(user) { it.sql("select amount_minor, currency from app.transaction where id = ?").param(lunch).query { rs, _ -> rs.getLong(1) to rs.getString(2).trim() }.single() })
        assertEquals(6_000_000L, asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(wallet).query(Long::class.java).single() })
    }

    private fun account(user: TestUser, name: String, currency: String, balance: Long): UUID = UUID.randomUUID().also { id ->
        val answer = command(user, "CreateAccount", mapOf("id" to id, "name" to name, "description" to name, "type" to "savings", "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance))
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun expense(user: TestUser, accountId: UUID, amount: Long, at: String, original: Pair<Long, String>? = null): UUID = UUID.randomUUID().also { id ->
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to accountId, "categoryId" to category, "paymentMethod" to "cash",
                "originalAmountMinor" to original?.first, "originalCurrency" to original?.second),
            recordedAt = Instant.parse(at),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun localRate(user: TestUser, id: UUID): java.math.BigDecimal? =
        asUser(user) { it.sql("select local_rate from app.transaction where id = ?").param(id).query { rs, _ -> rs.getBigDecimal(1) }.list()[0] }

    private fun assertWorth(expectedMinor: Long, amountMinor: Long, rate: java.math.BigDecimal?) =
        assertEquals(expectedMinor, com.yourfinanceapp.rules.currency.Conversion.convert(amountMinor, rate!!))

    @Test
    fun `AC-CUR-007-02 after changing the local currency each transaction is worth its date's rate in the new one`() {
        com.yourfinanceapp.backend.support.TestDatabase.asOwner("delete from app.exchange_rate")
        val user = registerUser()
        provider.reset()
        provider.publish("2026-01-10", "COP" to "4000", "EUR" to "0.8")
        provider.publish("2026-03-09", "COP" to "4500", "EUR" to "0.9")
        assertEquals("accepted", add(user, "EUR").outcome)
        assertEquals("accepted", add(user, "COP").outcome)
        val wallet = account(user, "Wallet", "COP", 100_000_000)
        val january = expense(user, wallet, 4_000_000, "2026-01-10T15:00:00Z")
        // Typed in dollars from the account in pesos: once dollars are the local currency, it is worth what was typed.
        val typed = expense(user, wallet, 4_111_111, "2026-01-10T16:00:00Z", original = 1_000L to "USD")
        assertWorth(4_000_000, 4_000_000, localRate(user, january))
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("localCurrency" to "USD"), recordedAt = today).outcome)
        // 40,000.00 COP of 2026-01-10 at 1 USD = 4,000.00 COP.
        assertWorth(1_000, 4_000_000, localRate(user, january))
        assertWorth(1_000, 4_111_111, localRate(user, typed))
        // And to a third currency: 40,000.00 COP = 10.00 USD = 8.00 EUR that day.
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("localCurrency" to "EUR"), recordedAt = today).outcome)
        assertWorth(800, 4_000_000, localRate(user, january))
    }

    @Test
    fun `FR-CUR-007 the rates missing for the new local currency are asked for at once`() {
        com.yourfinanceapp.backend.support.TestDatabase.asOwner("delete from app.exchange_rate")
        val user = registerUser()
        asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'EUR')").param(user.id).update() }
        val wallet = account(user, "Wallet", "COP", 100_000_000)
        val lunch = expense(user, wallet, 4_000_000, "2026-03-09T15:00:00Z")
        // Nothing stored yet: the provider is asked when the change is saved, without waiting for the job.
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("localCurrency" to "EUR"), recordedAt = today).outcome)
        // 1 USD = 4,000.00 COP = 0.90909090 EUR.
        assertWorth(909, 4_000_000, localRate(user, lunch))
        // Choosing the same one again changes nothing.
        val before = provider.requestedDates.size
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("localCurrency" to "EUR"), recordedAt = today).outcome)
        assertEquals(before, provider.requestedDates.size)
    }

    @Test
    fun `FR-CUR-003 adding a currency brings its rates of the last months too`() {
        val user = registerUser()
        provider.publish("2026-01-05", "GBP" to "0.75")
        provider.publish("2026-03-06", "GBP" to "0.76")
        assertEquals("accepted", add(user, "GBP").outcome)
        val days = currencies(user, "2025-06-01").path("rates").filter { it.path("currency").asText() == "GBP" }.map { it.path("date").asText() }
        assertEquals(listOf("2026-01-05", "2026-03-06"), days)
    }

    @Test
    fun `DEC-163 the app bundles the same currencies the database offers`() {
        val user = registerUser()
        val stored = asUser(user) { db ->
            db.sql("select code, symbol, name_en, name_es from app.currency").query { rs, _ ->
                com.yourfinanceapp.rules.currency.OfferedCurrency(rs.getString(1).trim(), rs.getString(2), rs.getString(3), rs.getString(4))
            }.list()
        }
        assertEquals(com.yourfinanceapp.rules.currency.OfferedCurrencies.all.toSet(), stored.toSet())
    }
}
