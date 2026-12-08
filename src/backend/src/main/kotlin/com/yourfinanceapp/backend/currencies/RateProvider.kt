package com.yourfinanceapp.backend.currencies

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.math.BigDecimal
import java.time.LocalDate
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException

/**
 * One rate: units of [currency] per 1 USD. [date] is the day its provider published it, which can be
 * earlier than the day asked for. [source] says where it came from, as stored in `exchange_rate.source`.
 */
data class ProviderRate(val date: LocalDate, val currency: String, val unitsPerUsd: BigDecimal, val source: String)

/** Source of exchange rates (ADR-0005). Only the backend calls it. */
interface RateProvider {
    /** The latest rates of [currencies]; a currency without rates is left out. */
    fun latest(currencies: Collection<String>): List<ProviderRate>

    /** The rates in force on [date]: those of that day, or of the latest earlier day with rates. */
    fun on(date: LocalDate, currencies: Collection<String>): List<ProviderRate>
}

/**
 * Frankfurter API version 2, the public instance or a self-hosted one (`yfa.rates.url`). COP comes from
 * BANREP, the official rate of Banco de la República; other currencies from Frankfurter's default blend.
 */
@Component
@ConditionalOnProperty(name = ["yfa.rates.provider"], havingValue = "frankfurter", matchIfMissing = true)
class FrankfurterRateProvider(builder: RestClient.Builder, @Value("\${yfa.rates.url}") baseUrl: String) : RateProvider {
    private val log = LoggerFactory.getLogger(javaClass)
    private val client = builder.baseUrl(baseUrl.trimEnd('/')).build()

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class Row(val date: LocalDate? = null, val quote: String? = null, val rate: BigDecimal? = null)

    override fun latest(currencies: Collection<String>): List<ProviderRate> = groups(currencies).flatMap { (provider, quotes) -> fetch(quotes, provider, null) }

    override fun on(date: LocalDate, currencies: Collection<String>): List<ProviderRate> =
        groups(currencies).flatMap { (provider, quotes) ->
            // A day without rates is answered with the latest earlier day; if nothing comes, ask for the days before.
            (0..MAX_DAYS_BACK).asSequence().map { fetch(quotes, provider, date.minusDays(it.toLong())) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        }

    /** Currencies by the provider they are asked from; null is Frankfurter's default. */
    private fun groups(currencies: Collection<String>): Map<String?, List<String>> =
        currencies.filter { it != BASE }.distinct().sorted().groupBy { OFFICIAL_PROVIDERS[it] }

    private fun fetch(quotes: List<String>, provider: String?, date: LocalDate?): List<ProviderRate> {
        val query = StringBuilder("/rates?base={base}&quotes={quotes}")
        val values = mutableListOf<Any>(BASE, quotes.joinToString(","))
        if (provider != null) {
            query.append("&providers={providers}")
            values += provider
        }
        if (date != null) {
            query.append("&date={date}")
            values += date.toString()
        }
        val rows = try {
            client.get().uri(query.toString(), *values.toTypedArray()).retrieve().body(Array<Row>::class.java).orEmpty()
        } catch (e: RestClientException) {
            log.warn("rate provider did not answer provider={} date={} error={}", provider ?: "default", date, e.javaClass.simpleName)
            return emptyList()
        }
        val source = if (provider == null) SOURCE else "$SOURCE:$provider"
        return rows.mapNotNull { row ->
            val day = row.date ?: return@mapNotNull null
            val quote = row.quote?.takeIf { it in quotes } ?: return@mapNotNull null
            val rate = row.rate?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
            ProviderRate(day, quote, rate, source)
        }
    }

    companion object {
        const val BASE = "USD"
        const val SOURCE = "frankfurter"
        const val MAX_DAYS_BACK = 7

        /** Currencies read from one official provider instead of the default blend. */
        val OFFICIAL_PROVIDERS = mapOf("COP" to "BANREP")
    }
}
