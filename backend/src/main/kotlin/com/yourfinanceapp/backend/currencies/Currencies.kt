package com.yourfinanceapp.backend.currencies

import com.yourfinanceapp.backend.commands.CommandContext
import com.yourfinanceapp.backend.commands.CommandHandler
import com.yourfinanceapp.backend.commands.CommandRejected
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.rates.RatesJob
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import jakarta.servlet.http.HttpServletRequest
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

data class CurrencyCodePayload(val code: String)

/** A currency the app offers (BR-CUR-003): its symbol is the code when it has none. */
data class OfferedCurrency(val code: String, val symbol: String, val nameEn: String, val nameEs: String, val hasRates: Boolean)

/** A stored rate: units of [currency] per 1 USD on [date]. */
data class StoredRate(val date: LocalDate, val currency: String, val unitsPerUsd: BigDecimal, val source: String)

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
class CurrenciesController(private val userTransaction: UserTransaction, private val clock: Clock) {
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
                select rate_date, currency, units_per_usd, source from app.exchange_rate
                where currency in (${wanted.joinToString { "?" }}) and rate_date >= ? order by rate_date, currency
                """,
            ).params(wanted + listOf(since)).query { rs, _ ->
                StoredRate(rs.getObject(1, LocalDate::class.java), rs.getString(2).trim(), rs.getBigDecimal(3), rs.getString(4))
            }.list()
        }
        CurrenciesResponse(local, owned, offered, rates)
    }

    private companion object {
        const val DEFAULT_DAYS = 400L
    }
}

/**
 * FR-CUR-002, FR-CUR-003: adds a currency the provider offers; adding it again changes nothing. Its rate
 * is obtained at once; without one the currency is not added.
 */
@Component
class AddCurrencyHandler(private val ledger: TransactionLedger, private val rates: RatesJob) : CommandHandler {
    override val type = "AddCurrency"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val code = ledger.payload(context, CurrencyCodePayload::class.java).code.trim().uppercase()
        val db = context.db
        val offered = db.sql("select has_rates from app.currency where code = ?").param(code).query(Boolean::class.java).list().firstOrNull()
        if (offered != true) throw CommandRejected("FR-CUR-002", "not_offered")
        val today = context.request.recordedAt.atZone(ZoneId.of(context.request.recordedZone)).toLocalDate()
        if (!rates.ensureLatest(code, today)) throw CommandRejected("FR-CUR-003", "provider_unavailable")
        val added = db.sql("insert into app.user_currency (user_id, code) values (?, ?) on conflict do nothing").params(context.userId, code).update()
        return mapOf("code" to code, "added" to (added == 1))
    }
}

/** FR-CUR-002, BR-CUR-004: removes a currency nothing uses; otherwise names what uses it. */
@Component
class RemoveCurrencyHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "RemoveCurrency"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val code = ledger.payload(context, CurrencyCodePayload::class.java).code.trim().uppercase()
        val db = context.db
        val local = db.sql("select local_currency from app.app_user where id = ?").param(context.userId).query(String::class.java).single().trim()
        if (local == code) throw CommandRejected("BR-CUR-004", "local_currency")
        for ((table, what) in USERS) {
            val name = db.sql("select name from app.$table where currency = ? order by name limit 1").param(code).query(String::class.java).list().firstOrNull()
            if (name != null) throw CommandRejected("BR-CUR-004", what, mapOf("name" to name))
        }
        val debts = db.sql("select count(*) from app.debt where currency = ?").param(code).query(Long::class.java).single()
        if (debts > 0) throw CommandRejected("BR-CUR-004", "debt")
        val removed = db.sql("delete from app.user_currency where code = ?").param(code).update()
        return mapOf("code" to code, "removed" to (removed == 1))
    }

    private companion object {
        /** Tables whose rows keep a currency of the user, and the word that names them in the message. */
        val USERS = listOf("account" to "account", "planned_payment" to "planned_payment", "budget" to "budget", "goal" to "goal")
    }
}
