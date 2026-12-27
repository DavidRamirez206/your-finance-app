package com.yourfinanceapp.backend.currencies.application

import java.math.BigDecimal
import java.time.LocalDate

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

    /** Every rate published from [from] to [to], both included, in one answer. */
    fun between(from: LocalDate, to: LocalDate, currencies: Collection<String>): List<ProviderRate>
}
