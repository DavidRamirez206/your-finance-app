package com.yourfinanceapp.backend.currencies

import com.yourfinanceapp.backend.currencies.application.ProviderRate
import com.yourfinanceapp.backend.currencies.infrastructure.FrankfurterRateProvider
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient

/** The requests sent to Frankfurter version 2 and how its answers are read (ADR-0005); no network involved. */
class FrankfurterRateProviderTest {
    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build()
    private val provider = FrankfurterRateProvider(builder, "https://rates.example.test/v2/")
    private val base = "https://rates.example.test/v2/rates?base=USD"

    private fun json(body: String) = withSuccess(body, MediaType.APPLICATION_JSON)

    @Test
    fun `ADR-0005 COP is asked from BANREP and other currencies from the default providers`() {
        server.expect(requestTo("$base&quotes=EUR%2CJPY"))
            .andRespond(json("""[{"date":"2026-12-07","base":"USD","quote":"EUR","rate":0.92307},{"date":"2026-12-07","base":"USD","quote":"JPY","rate":150.1}]"""))
        server.expect(requestTo("$base&quotes=COP&providers=BANREP"))
            .andRespond(json("""[{"date":"2026-12-05","base":"USD","quote":"COP","rate":3523.12}]"""))
        val rates = provider.latest(listOf("EUR", "USD", "COP", "JPY")).associateBy { it.currency }
        // Each rate keeps the day its provider published it and where it came from.
        assertEquals(ProviderRate(LocalDate.parse("2026-12-05"), "COP", BigDecimal("3523.12"), "frankfurter:BANREP"), rates["COP"])
        assertEquals(ProviderRate(LocalDate.parse("2026-12-07"), "EUR", BigDecimal("0.92307"), "frankfurter"), rates["EUR"])
        assertEquals(3, rates.size)
        server.verify()
    }

    @Test
    fun `ADR-0005 the rates of a past date are asked with the date`() {
        server.expect(requestTo("$base&quotes=COP&providers=BANREP&date=2026-03-15"))
            .andRespond(json("""[{"date":"2026-03-14","base":"USD","quote":"COP","rate":3685.53}]"""))
        val rate = provider.on(LocalDate.parse("2026-03-15"), listOf("COP")).single()
        assertEquals(LocalDate.parse("2026-03-14"), rate.date)
        server.verify()
    }

    @Test
    fun `ADR-0005 a date without a BANREP rate uses the latest earlier business day`() {
        server.expect(requestTo("$base&quotes=COP&providers=BANREP&date=2026-03-23")).andRespond(json("[]"))
        server.expect(requestTo("$base&quotes=COP&providers=BANREP&date=2026-03-22")).andRespond(json("[]"))
        server.expect(requestTo("$base&quotes=COP&providers=BANREP&date=2026-03-21"))
            .andRespond(json("""[{"date":"2026-03-20","base":"USD","quote":"COP","rate":3700.25}]"""))
        val rate = provider.on(LocalDate.parse("2026-03-23"), listOf("COP")).single()
        assertEquals(LocalDate.parse("2026-03-20"), rate.date)
        assertEquals(BigDecimal("3700.25"), rate.unitsPerUsd)
        server.verify()
    }

    @Test
    fun `ADR-0005 the rates of a whole time are asked in one question by provider`() {
        server.expect(requestTo("$base&quotes=EUR&from=2026-01-01&to=2026-03-31"))
            .andRespond(json("""[{"date":"2026-01-02","base":"USD","quote":"EUR","rate":0.91},{"date":"2026-03-31","base":"USD","quote":"EUR","rate":0.92}]"""))
        server.expect(requestTo("$base&quotes=COP&providers=BANREP&from=2026-01-01&to=2026-03-31"))
            .andRespond(json("""[{"date":"2026-01-03","base":"USD","quote":"COP","rate":3700}]"""))
        val rates = provider.between(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-03-31"), listOf("COP", "EUR", "USD"))
        assertEquals(listOf("COP" to "2026-01-03", "EUR" to "2026-01-02", "EUR" to "2026-03-31"), rates.map { it.currency to it.date.toString() }.sortedBy { it.toString() })
        server.verify()
    }

    @Test
    fun `ADR-0005 a provider failure yields no rates instead of an error`() {
        server.expect(requestTo("$base&quotes=EUR")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))
        assertTrue(provider.latest(listOf("EUR")).isEmpty())
        // Nothing is asked when only USD is in use.
        assertTrue(provider.latest(listOf("USD")).isEmpty())
        server.verify()
    }

    @Test
    fun `ADR-0005 rows without a date, of a currency not asked for, or with a rate not above zero are ignored`() {
        server.expect(requestTo("$base&quotes=EUR"))
            .andRespond(
                json(
                    """[{"quote":"EUR","rate":0.9},{"date":"2026-12-07","quote":"GBP","rate":0.8},{"date":"2026-12-07","rate":0.8},
                    {"date":"2026-12-07","quote":"EUR","rate":0},{"date":"2026-12-07","quote":"EUR","rate":-1},{"date":"2026-12-07","quote":"EUR"},
                    {"date":"2026-12-07","quote":"EUR","rate":0.92,"extra":"ignored"}]""",
                ),
            )
        assertEquals(listOf(BigDecimal("0.92")), provider.latest(listOf("EUR")).map { it.unitsPerUsd })
        server.verify()
    }

    @Test
    fun `ADR-0005 a past date that has no rate in a week gives none, and an empty answer is not an error`() {
        for (back in 0..FrankfurterRateProvider.MAX_DAYS_BACK) {
            server.expect(requestTo("$base&quotes=EUR&date=${LocalDate.parse("2026-03-23").minusDays(back.toLong())}")).andRespond(json("[]"))
        }
        assertTrue(provider.on(LocalDate.parse("2026-03-23"), listOf("EUR")).isEmpty())
        server.verify()
    }

    @Test
    fun `NFR-REL-002 an answer that is not a list of rates yields no rates`() {
        server.expect(requestTo("$base&quotes=EUR")).andRespond(json("""{"message":"not found"}"""))
        assertTrue(provider.latest(listOf("EUR")).isEmpty())
        server.verify()
    }
}
