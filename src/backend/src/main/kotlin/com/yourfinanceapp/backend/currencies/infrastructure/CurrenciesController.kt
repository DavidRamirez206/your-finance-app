package com.yourfinanceapp.backend.currencies.infrastructure

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import jakarta.servlet.http.HttpServletRequest
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import com.yourfinanceapp.backend.currencies.application.RatesJob
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class CurrencyCodePayload(val code: String)

/** A currency the app offers (BR-CUR-003): its symbol is the code when it has none. */
data class OfferedCurrency(val code: String, val symbol: String, val nameEn: String, val nameEs: String, val hasRates: Boolean)

/** A stored rate: units of [currency] per 1 USD on [date], and when it was fetched (DEC-200). */
data class StoredRate(val date: LocalDate, val currency: String, val unitsPerUsd: BigDecimal, val source: String, val fetchedAt: Instant? = null)

/** What `POST /v1/currencies/rates/refresh` answers: whether the rates are fresh now (DEC-200). */
data class RatesRefresh(val refreshed: Boolean)

/** What the device keeps for offline conversions (FR-CUR-004, BR-CUR-005). */
data class CurrenciesResponse(
    val localCurrency: String,
    val userCurrencies: List<String>,
    val currencies: List<OfferedCurrency>,
    val rates: List<StoredRate>,
)

/**
 * `GET /v1/currencies`: the currencies the app offers, the user's ones with the local currency, and the
 * rates of the user's currencies from [ratesSince] on (by default the last 400 days).
 */
@RestController
class CurrenciesController(private val userTransaction: UserTransaction, private val clock: Clock, private val rates: RatesJob) {
    /** DEC-200: the latest rates of the user's currencies and the local one, asked of the provider when they are old. */
    @PostMapping("/v1/currencies/rates/refresh")
    fun refreshRates(request: HttpServletRequest): RatesRefresh {
        val wanted = userTransaction.run(CurrentUser.of(request)) { db ->
            val local = db.sql("select local_currency from app.app_user where id = app.current_user_id()").query(String::class.java).single().trim()
            (db.sql("select code from app.user_currency").query(String::class.java).list().map(String::trim) + local).distinct()
        }
        return RatesRefresh(rates.refreshNow(wanted))
    }

    @GetMapping("/v1/currencies")
    fun currencies(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) ratesSince: LocalDate?,
        request: HttpServletRequest,
    ): CurrenciesResponse = userTransaction.run(CurrentUser.of(request)) { db ->
        val local = db.sql("select local_currency from app.app_user where id = app.current_user_id()").query(String::class.java).single().trim()
        val owned = db.sql("select code from app.user_currency order by code").query(String::class.java).list().map(String::trim)
        val offered = db.sql("select code, symbol, name_en, name_es, has_rates from app.currency order by code").query { rs, _ ->
            OfferedCurrency(rs.getString(1).trim(), rs.getString(2).ifBlank { rs.getString(1).trim() }, rs.getString(3), rs.getString(4), rs.getBoolean(5))
        }.list()
        val wanted = (owned + local).filter { it != "USD" }.distinct()
        val since = ratesSince ?: LocalDate.now(clock).minusDays(DEFAULT_DAYS)
        val rates = if (wanted.isEmpty()) {
            emptyList()
        } else {
            db.sql(
                """
                select rate_date, currency, units_per_usd, source, fetched_at from app.exchange_rate
                where currency in (${wanted.joinToString { "?" }}) and rate_date >= ? order by rate_date, currency
                """,
            ).params(wanted + listOf(since)).query { rs, _ ->
                StoredRate(rs.getObject(1, LocalDate::class.java), rs.getString(2).trim(), rs.getBigDecimal(3), rs.getString(4), rs.getObject(5, java.time.OffsetDateTime::class.java)?.toInstant())
            }.list()
        }
        CurrenciesResponse(local, owned, offered, rates)
    }

    private companion object {
        const val DEFAULT_DAYS = 400L
    }
}
