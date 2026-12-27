package com.yourfinanceapp.backend.currencies

import com.yourfinanceapp.backend.common.jobs.JobsController
import com.yourfinanceapp.backend.currencies.application.RatesJob
import com.yourfinanceapp.backend.support.FakeRateProvider
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** The daily exchange-rate job (ADR-0005, BR-CUR-002), with a fake provider in place of Frankfurter. */
class RatesJobIT : IntegrationTest() {
    @Autowired private lateinit var provider: FakeRateProvider
    @Autowired private lateinit var job: RatesJob

    @BeforeEach
    fun clean() {
        provider.reset()
        // Rates are shared by every user: each test starts without them and without transactions waiting.
        TestDatabase.asOwner("delete from app.exchange_rate; update app.transaction set local_rate = 1 where local_rate is null")
    }

    private fun account(user: TestUser, name: String, currency: String, balance: Long): UUID = UUID.randomUUID().also { id ->
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to name, "description" to name, "type" to "savings", "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun expense(user: TestUser, accountId: UUID, recordedAt: String): UUID = UUID.randomUUID().also { id ->
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to id, "type" to "expense", "amountMinor" to 1_000, "accountId" to accountId, "categoryId" to category, "paymentMethod" to "cash"),
            recordedAt = Instant.parse(recordedAt),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun localRate(user: TestUser, id: UUID): BigDecimal? =
        asUser(user) { it.sql("select local_rate from app.transaction where id = ?").param(id).query { rs, _ -> rs.getBigDecimal(1) }.list()[0] }

    private fun storedRate(date: String, currency: String): BigDecimal? = userTransaction.run(UUID.randomUUID()) {
        it.sql("select units_per_usd from app.exchange_rate where rate_date = ?::date and currency = ?").params(date, currency)
            .query { rs, _ -> rs.getBigDecimal(1) }.list().firstOrNull()
    }

    private fun storedSource(date: String, currency: String): String? = userTransaction.run(UUID.randomUUID()) {
        it.sql("select source from app.exchange_rate where rate_date = ?::date and currency = ?").params(date, currency).query(String::class.java).list().firstOrNull()
    }

    @Test
    fun `ADR-0005 a date without a BANREP rate uses the latest earlier business day`() {
        val user = registerUser(localCurrency = "COP")
        val dollars = account(user, "Dollars", "USD", 100_000)
        // Monday 2026-03-23 is a holiday in Colombia: BANREP published nothing since Friday the 20th.
        val holiday = expense(user, dollars, "2026-03-23T15:00:00Z")
        provider.publish("2026-03-20", "COP" to "3700.25")
        provider.publish("2026-03-24", "COP" to "3710")
        job.run()
        assertEquals(0, BigDecimal("3700.25").compareTo(localRate(user, holiday)))
        // The rate is stored under the day it was published, with its provider.
        assertEquals("frankfurter:BANREP", storedSource("2026-03-20", "COP"))
        assertNull(storedRate("2026-03-23", "COP"))
    }

    @Test
    fun `ADR-0005 the daily job stores the latest rates of the currencies in use`() {
        registerUser(localCurrency = "COP")
        provider.publish("2026-12-04", "COP" to "4000.5", "EUR" to "0.92", "JPY" to "150")
        val result = job.run()
        assertEquals(0, BigDecimal("4000.5").compareTo(storedRate("2026-12-04", "COP")))
        assertEquals("frankfurter:BANREP", storedSource("2026-12-04", "COP"))
        // The rates are stored under the day the provider published them, and only for currencies in use.
        assertNull(storedRate("2026-12-04", "JPY"))
        assertTrue(result.ratesStored >= 1)
        // Running it again the same day replaces the rate instead of failing.
        provider.publish("2026-12-04", "COP" to "4010")
        job.run()
        assertEquals(0, BigDecimal("4010").compareTo(storedRate("2026-12-04", "COP")))
    }

    @Test
    fun `BR-CUR-002 a transaction without a rate gets the rate of its date`() {
        val user = registerUser(localCurrency = "COP")
        val dollars = account(user, "Dollars", "USD", 100_000)
        // Uploaded before any rate was stored: the rate to the local currency stays empty.
        val tuesday = expense(user, dollars, "2026-03-10T15:00:00Z")
        val sunday = expense(user, dollars, "2026-03-15T15:00:00Z")
        assertNull(localRate(user, tuesday))

        provider.publish("2026-03-10", "COP" to "4000")
        provider.publish("2026-03-13", "COP" to "4100")
        provider.publish("2026-12-04", "COP" to "4500")
        val result = job.run()

        // Each one gets the rate of its own date, not today's; a day without rates uses the latest earlier one.
        assertEquals(0, BigDecimal("4000").compareTo(localRate(user, tuesday)))
        assertEquals(0, BigDecimal("4100").compareTo(localRate(user, sunday)))
        assertEquals(2, result.transactionsFilled)
        assertEquals(listOf("2026-03-10", "2026-03-15"), provider.requestedDates.map { it.toString() })
        // Nothing is left to do: the next run asks only for the latest rates.
        provider.requestedDates.clear()
        assertEquals(0, job.run().transactionsFilled)
        assertTrue(provider.requestedDates.isEmpty())
    }

    @Test
    fun `BR-CUR-002 the rate is derived through USD for other local currencies`() {
        val user = registerUser(localCurrency = "COP")
        asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'EUR')").param(user.id).update() }
        val euros = account(user, "Euros", "EUR", 100_000)
        val id = expense(user, euros, "2026-03-10T15:00:00Z")
        provider.publish("2026-03-10", "COP" to "4000", "EUR" to "0.8")
        job.run()
        // 1 EUR = 4000 / 0.8 = 5000 COP.
        assertEquals(0, BigDecimal("5000").compareTo(localRate(user, id)))
    }

    @Test
    fun `BR-CUR-002 a transaction waits while the provider has no rate for its date`() {
        val user = registerUser(localCurrency = "COP")
        val dollars = account(user, "Dollars", "USD", 100_000)
        val id = expense(user, dollars, "2026-03-10T15:00:00Z")
        assertEquals(0, job.run().transactionsFilled)
        assertNull(localRate(user, id))
        // Filling the rate reaches the devices as a change of the transaction.
        val before = asUser(user) { it.sql("select version from app.transaction where id = ?").param(id).query(Long::class.java).single() }
        provider.publish("2026-03-09", "COP" to "3990")
        job.run()
        assertEquals(0, BigDecimal("3990").compareTo(localRate(user, id)))
        assertTrue(asUser(user) { it.sql("select version from app.transaction where id = ?").param(id).query(Long::class.java).single() } > before)
    }

    @Test
    fun `BR-CUR-002 many days without rates are asked for in one question`() {
        val user = registerUser(localCurrency = "COP")
        val dollars = account(user, "Dollars", "USD", 100_000)
        val days = (2..9).map { "2026-03-0$it" }
        val expenses = days.map { expense(user, dollars, "${it}T15:00:00Z") }
        // The first of March is a Sunday: the rate of the Friday before serves the whole week that has none of its own.
        provider.publish("2026-02-27", "COP" to "3900")
        provider.publish("2026-03-06", "COP" to "4000")
        assertEquals(days.size, job.run().transactionsFilled)
        assertEquals(1, provider.requestedRanges.size)
        assertEquals(emptyList(), provider.requestedDates)
        assertEquals(0, BigDecimal("3900").compareTo(localRate(user, expenses.first())))
        assertEquals(0, BigDecimal("4000").compareTo(localRate(user, expenses.last())))
    }

    @Test
    fun `BR-CUR-002 when the whole time has no answer the days are asked one by one`() {
        val user = registerUser(localCurrency = "COP")
        val dollars = account(user, "Dollars", "USD", 100_000)
        val expenses = (2..9).map { expense(user, dollars, "2026-03-0${it}T15:00:00Z") }
        // Published long before the first day: outside the time asked for, but in force on every one of them.
        provider.publish("2026-01-05", "COP" to "3800")
        assertEquals(expenses.size, job.run().transactionsFilled)
        assertEquals(expenses.size, provider.requestedDates.size)
        assertEquals(0, BigDecimal("3800").compareTo(localRate(user, expenses.last())))
    }

    @Test
    fun `ADR-0023 job endpoints accept only the scheduler's token`() {
        registerUser(localCurrency = "COP")
        provider.publish("2026-12-04", "COP" to "4000")
        val refused = mockMvc.perform(post("/internal/jobs/daily")).andReturn().response
        assertEquals(401, refused.status)
        assertEquals("", refused.contentAsString)
        assertEquals(401, mockMvc.perform(post("/internal/jobs/daily").header(JobsController.HEADER, "wrong")).andReturn().response.status)
        assertEquals(0, provider.latestCalls)
        val ok = mockMvc.perform(post("/internal/jobs/daily").header(JobsController.HEADER, "test-jobs-token")).andReturn().response
        assertEquals(200, ok.status)
        assertTrue(mapper.readTree(ok.contentAsString).path("ratesStored").asInt() >= 1)
    }
}
