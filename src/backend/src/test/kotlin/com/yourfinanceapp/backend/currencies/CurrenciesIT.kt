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
        // AC-CUR-002-04: an unused currency is removed.
        assertEquals("accepted", add(user, "EUR").outcome)
        assertEquals("accepted", remove(user, "EUR").outcome)
        assertEquals(listOf("COP", "USD"), currencies(user).path("userCurrencies").map { it.asText() })
    }

    @Test
    fun `AC-CUR-007-01 records untouched when the local currency changes`() {
        val user = registerUser()
        assertEquals("FR-CUR-002", command(user, "UpdatePreferences", mapOf("localCurrency" to "EUR"), recordedAt = today).ruleId)
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("localCurrency" to "USD"), recordedAt = today).outcome)
        assertEquals("USD", currencies(user).path("localCurrency").asText())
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
