package com.yourfinanceapp.backend.currencies.application

import com.yourfinanceapp.backend.common.jobs.isolated
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.rules.currency.RateTable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service

/** What one run of the job did. */
data class RatesJobResult(val ratesStored: Int, val datesFetched: Int, val transactionsFilled: Int)

/**
 * Daily exchange-rate job (ADR-0005). It stores the latest rates of every currency in use and gives
 * transactions without a rate to the local currency the rate of their date (BR-CUR-002): a transaction
 * uploaded before the rates of its day were stored keeps `local_rate` empty until this job runs.
 */
@Service
class RatesJob(private val provider: RateProvider, private val system: SystemDatabase) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Pending(val id: UUID, val userId: UUID, val currency: String, val local: String, val date: LocalDate)

    fun run(): RatesJobResult {
        val currencies = system.run { db ->
            db.sql(
                """
                select distinct u.code from app.user_currency u join app.currency c on c.code = u.code
                where c.has_rates and u.code <> 'USD' order by 1
                """,
            ).query(String::class.java).list().map(String::trim)
        }
        var stored = 0
        if (currencies.isNotEmpty()) stored += store(provider.latest(currencies))

        // Dates of transactions still waiting for a rate, oldest first, a bounded number per run. The provider is
        // asked for each date that has no rates of its own stored: it answers with the rates in force that day.
        val pending = system.run { db -> pending(db) }
        val dates = pending.map { it.date }.distinct().sorted()
        var fetched = 0
        for (date in dates.take(MAX_DATES_PER_RUN)) {
            val needed = pending.filter { it.date == date }.flatMap { listOf(it.currency, it.local) }.filter { it != "USD" }.distinct()
            val missing = system.run { db -> needed.filter { ratesFor(db, date, listOf(it), sameDayOnly = true).isEmpty() } }
            if (missing.isEmpty()) continue
            stored += store(provider.on(date, missing))
            fetched++
        }

        // One short transaction per row, under the lock of its user, so the user's change feed stays in order.
        val filled = system.run { db -> pending(db) }.count { transaction ->
            isolated(log, "rates job", transaction.userId, false) {
                fillOne(transaction)
            }
        }
        log.info("rates job stored={} datesFetched={} transactionsFilled={}", stored, fetched, filled)
        return RatesJobResult(stored, fetched, filled)
    }

    private fun fillOne(transaction: Pending): Boolean =
            system.run { db ->
                val table = RateTable(ratesFor(db, transaction.date, listOf(transaction.currency, transaction.local)))
                val rate = table.rate(transaction.currency, transaction.local) ?: return@run false
                db.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))").param(transaction.userId.toString()).query { _, _ -> 0 }.list()
                db.sql("update app.transaction set local_rate = ? where id = ? and local_rate is null")
                    .params(rate.setScale(RATE_SCALE, RoundingMode.HALF_UP), transaction.id).update() == 1
            }

    private fun pending(db: JdbcClient): List<Pending> =
        db.sql(
            """
            select t.id, t.user_id, t.currency, u.local_currency, (t.recorded_at at time zone 'UTC')::date as day
            from app.transaction t join app.app_user u on u.id = t.user_id
            where t.local_rate is null order by t.recorded_at limit ?
            """,
        ).param(MAX_TRANSACTIONS_PER_RUN).query { rs, _ ->
            Pending(rs.getObject("id", UUID::class.java), rs.getObject("user_id", UUID::class.java), rs.getString("currency").trim(), rs.getString("local_currency").trim(), rs.getObject("day", LocalDate::class.java))
        }.list()

    /** Stored rates in force on [date] for [currencies]: the latest not after it, or only those of that very day. */
    private fun ratesFor(db: JdbcClient, date: LocalDate, currencies: List<String>, sameDayOnly: Boolean = false): Map<String, BigDecimal> {
        val wanted = currencies.filter { it != "USD" }.distinct()
        if (wanted.isEmpty()) return emptyMap()
        return db.sql(
            """
            select distinct on (currency) currency, units_per_usd from app.exchange_rate
            where currency in (${wanted.joinToString { "?" }}) and rate_date <= ? and rate_date >= ?
            order by currency, rate_date desc
            """,
        ).params(wanted + listOf(date, if (sameDayOnly) date else LocalDate.of(1990, 1, 1)))
            .query { rs, _ -> rs.getString(1).trim() to rs.getBigDecimal(2) }.list().toMap()
    }

    /**
     * FR-CUR-003: makes sure [currency] has a rate from the last [MAX_AGE_DAYS] days, asking the provider
     * when it has none. False when no rate can be obtained.
     */
    fun ensureLatest(currency: String, today: LocalDate): Boolean {
        if (currency == "USD") return true
        val recent = system.run { db ->
            db.sql("select count(*) from app.exchange_rate where currency = ? and rate_date >= ?").params(currency, today.minusDays(MAX_AGE_DAYS))
                .query(Long::class.java).single()
        }
        if (recent > 0) return true
        return store(provider.latest(listOf(currency))) > 0
    }

    /**
     * DEC-200: the user asks for the latest rates of [currencies]. The provider is asked only when the newest of
     * them was fetched more than [MIN_REFRESH_MINUTES] ago, so asking again and again costs nothing; true when
     * the stored rates are now that fresh, false when the provider could not answer.
     */
    fun refreshNow(currencies: List<String>): Boolean {
        val wanted = currencies.filter { it != "USD" }.distinct()
        if (wanted.isEmpty()) return true
        val fresh = system.run { db ->
            db.sql(
                "select count(distinct currency) from app.exchange_rate where currency in (${wanted.joinToString { "?" }}) and fetched_at > now() - make_interval(mins => ?)",
            ).params(wanted + listOf(MIN_REFRESH_MINUTES)).query(Long::class.java).single()
        }
        if (fresh >= wanted.size) return true
        return store(provider.latest(wanted)) > 0
    }

    private fun store(rates: List<ProviderRate>): Int {
        if (rates.isEmpty()) return 0
        return system.run { db ->
            rates.sumOf { rate ->
                db.sql(
                    """
                    insert into app.exchange_rate (rate_date, currency, units_per_usd, source) values (?, ?, ?, ?)
                    on conflict (rate_date, currency) do update
                      set units_per_usd = excluded.units_per_usd, source = excluded.source, fetched_at = now()
                    """,
                ).params(rate.date, rate.currency, rate.unitsPerUsd, rate.source).update()
            }
        }
    }

    companion object {
        const val RATE_SCALE = 12
        const val MAX_AGE_DAYS = 7L
        const val MIN_REFRESH_MINUTES = 60
        const val MAX_DATES_PER_RUN = 60
        const val MAX_TRANSACTIONS_PER_RUN = 5_000
    }
}
