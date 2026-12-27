package com.yourfinanceapp.backend.support

import com.yourfinanceapp.backend.currencies.application.ProviderRate
import com.yourfinanceapp.backend.currencies.application.RateProvider
import com.yourfinanceapp.backend.currencies.infrastructure.FrankfurterRateProvider
import java.math.BigDecimal
import java.time.LocalDate
import java.util.TreeMap
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/**
 * Stands in for Frankfurter in tests: answers from the rates a test gives it and records what was asked.
 * Like the real one, a day without rates is answered with the latest earlier day, and COP is marked as
 * coming from BANREP.
 */
@Component
@ConditionalOnProperty(name = ["yfa.rates.provider"], havingValue = "fake")
class FakeRateProvider : RateProvider {
    private val byDate = TreeMap<LocalDate, Map<String, BigDecimal>>()
    val requestedDates = mutableListOf<LocalDate>()
    val requestedRanges = mutableListOf<ClosedRange<LocalDate>>()
    var latestCalls = 0

    fun reset() {
        byDate.clear()
        requestedDates.clear()
        requestedRanges.clear()
        latestCalls = 0
    }

    fun publish(date: String, vararg rates: Pair<String, String>) {
        byDate[LocalDate.parse(date)] = rates.associate { it.first to BigDecimal(it.second) }
    }

    override fun latest(currencies: Collection<String>): List<ProviderRate> {
        latestCalls++
        if (byDate.isEmpty()) return emptyList()
        return currencies.mapNotNull { rate(it, byDate.lastKey()) }
    }

    override fun on(date: LocalDate, currencies: Collection<String>): List<ProviderRate> {
        requestedDates += date
        return currencies.mapNotNull { rate(it, date) }
    }

    override fun between(from: LocalDate, to: LocalDate, currencies: Collection<String>): List<ProviderRate> {
        requestedRanges += from..to
        return byDate.subMap(from, true, to, true).keys.flatMap { day -> currencies.mapNotNull { rate(it, day) }.filter { it.date == day } }
    }

    /** The rate of [currency] on the latest day not after [date] that has one. */
    private fun rate(currency: String, date: LocalDate): ProviderRate? =
        byDate.headMap(date, true).descendingMap().entries.firstOrNull { currency in it.value }?.let { (day, rates) ->
            val provider = FrankfurterRateProvider.OFFICIAL_PROVIDERS[currency]
            ProviderRate(day, currency, rates.getValue(currency), if (provider == null) "frankfurter" else "frankfurter:$provider")
        }
}
