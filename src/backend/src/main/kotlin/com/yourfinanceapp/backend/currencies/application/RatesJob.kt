package com.yourfinanceapp.backend.currencies.application

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.jobs.isolated
import com.yourfinanceapp.rules.currency.RateTable
import java.time.LocalDate
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** What one run of the job did. */
data class RatesJobResult(val ratesStored: Int, val datesFetched: Int, val transactionsFilled: Int)

/**
 * Daily exchange-rate job (ADR-0005). It stores the latest rates of every currency in use and gives
 * transactions without a rate to the local currency the rate of their date (BR-CUR-002): a transaction
 * uploaded before the rates of its day were stored keeps `local_rate` empty until this job runs.
 */
@Service
class RatesJob(private val provider: RateProvider, private val system: SystemDatabase, private val rates: StoredRates) {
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
        val latest = if (currencies.isEmpty()) 0 else store(provider.latest(currencies))
        val result = fill(null).let { it.copy(ratesStored = it.ratesStored + latest) }
        log.info("rates job stored={} datesFetched={} transactionsFilled={}", result.ratesStored, result.datesFetched, result.transactionsFilled)
        return result
    }

    /** Asks for the rates that transactions are waiting for, those of [userId] or everyone's, and gives them theirs. */
    fun fill(userId: UUID?): RatesJobResult {
        val waiting = system.run { db -> pending(db, userId) }
        if (waiting.isEmpty()) return RatesJobResult(0, 0, 0)
        val (stored, dates) = fetch(waiting)
        // One short transaction per row, under the lock of its user, so the user's change feed stays in order.
        val filled = waiting.count { transaction -> isolated(log, "rates job", transaction.userId, false) { fillOne(transaction) } }
        return RatesJobResult(stored, dates, filled)
    }

    /**
     * The rates of the days [waiting] needs and are not stored: a few days one by one, many in one question for the
     * whole time between them. The provider answers a day without rates with the ones in force that day.
     */
    private fun fetch(waiting: List<Pending>): Pair<Int, Int> {
        val needed = waiting.flatMap { t -> listOf(t.currency, t.local).filter { it != RateTable.BASE }.map { it to t.date } }.toSet()
        val missing = (needed - system.run { db -> rates.daysStored(db, needed.map { it.first }.toSet(), needed.map { it.second }.toSet()) })
            .groupBy({ it.second }, { it.first }).toSortedMap()
        if (missing.isEmpty()) return 0 to 0
        if (missing.size > MAX_DATES_ONE_BY_ONE) {
            val stored = store(provider.between(missing.firstKey().minusDays(DAYS_BEFORE), missing.lastKey(), missing.values.flatten().toSet()))
            if (stored > 0) return stored to missing.size
        }
        var stored = 0
        val dates = missing.entries.take(MAX_DATES_PER_RUN)
        for ((date, currencies) in dates) stored += store(provider.on(date, currencies))
        return stored to dates.size
    }

    private fun fillOne(transaction: Pending): Boolean =
        system.run { db ->
            val rate = rates.inForce(db, transaction.currency, transaction.local, transaction.date) ?: return@run false
            db.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))").param(transaction.userId.toString()).query { _, _ -> 0 }.list()
            db.sql("update app.transaction set local_rate = ? where id = ? and local_rate is null").params(rate, transaction.id).update() == 1
        }

    private fun pending(db: JdbcClient, userId: UUID?): List<Pending> =
        db.sql(
            """
            select t.id, t.user_id, t.currency, u.local_currency, (app.happened_at(t.occurred_on, t.recorded_at, t.recorded_zone) at time zone 'UTC')::date as day
            from app.transaction t join app.app_user u on u.id = t.user_id
            where t.local_rate is null and (?::uuid is null or t.user_id = ?::uuid) order by t.recorded_at limit ?
            """,
        ).params(userId?.toString(), userId?.toString(), MAX_TRANSACTIONS_PER_RUN).query { rs, _ ->
            Pending(rs.getObject("id", UUID::class.java), rs.getObject("user_id", UUID::class.java), rs.getString("currency").trim(), rs.getString("local_currency").trim(), rs.getObject("day", LocalDate::class.java))
        }.list()

    /**
     * FR-CUR-003: makes sure [currency] has a rate from the last [MAX_AGE_DAYS] days and the history the devices keep,
     * which the provider gives in one answer. False when no rate can be obtained.
     */
    fun ensureHistory(currency: String, today: LocalDate): Boolean {
        if (currency == RateTable.BASE) return true
        val since = today.minusDays(HISTORY_DAYS)
        fun recent(days: ClosedRange<LocalDate>?) = days != null && !days.endInclusive.isBefore(today.minusDays(MAX_AGE_DAYS))
        fun span() = system.run { db -> rates.span(db, currency, since) }
        val days = span()
        // Rates of the first days of that time may not exist: a month of margin saves asking again.
        if (recent(days) && !days!!.start.isAfter(since.plusDays(HISTORY_MARGIN_DAYS))) return true
        store(provider.between(since, today, listOf(currency)))
        return recent(span()) || store(provider.latest(listOf(currency))) > 0
    }

    /**
     * DEC-200: the user asks for the latest rates of [currencies]. The provider is asked only when the newest of
     * them was fetched more than [MIN_REFRESH_MINUTES] ago, so asking again and again costs nothing; true when
     * the stored rates are now that fresh, false when the provider could not answer.
     */
    fun refreshNow(currencies: List<String>): Boolean {
        val wanted = currencies.filter { it != RateTable.BASE }.distinct()
        if (wanted.isEmpty()) return true
        val fresh = system.run { db ->
            db.sql(
                "select count(distinct currency) from app.exchange_rate where currency in (${wanted.joinToString { "?" }}) and fetched_at > now() - make_interval(mins => ?)",
            ).params(wanted + listOf(MIN_REFRESH_MINUTES)).query(Long::class.java).single()
        }
        if (fresh >= wanted.size) return true
        return store(provider.latest(wanted)) > 0
    }

    private fun store(given: List<ProviderRate>): Int = if (given.isEmpty()) 0 else system.run { db -> rates.store(db, given) }

    companion object {
        /** The days of rates a device downloads for a currency it does not have yet. */
        const val HISTORY_DAYS = 400L
        const val HISTORY_MARGIN_DAYS = 30L
        const val MAX_AGE_DAYS = 7L
        const val MIN_REFRESH_MINUTES = 60
        const val MAX_DATES_PER_RUN = 60
        const val MAX_DATES_ONE_BY_ONE = 5

        /** A time starting on a holiday needs the rates of the business day before it. */
        const val DAYS_BEFORE = 7L
        const val MAX_TRANSACTIONS_PER_RUN = 5_000
    }
}

/** FR-CUR-007: the local currency of [userId] is another one; some transactions may still lack their rate to it. */
data class LocalCurrencyChanged(val userId: UUID)

/** Asks for the missing rates as soon as the change is saved, instead of waiting for the next run of the job. */
@Component
class LocalCurrencyRates(private val job: RatesJob) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: LocalCurrencyChanged) {
        try {
            job.fill(event.userId)
        } catch (e: RuntimeException) {
            // The change is saved: the next run of the job tries again.
            log.warn("rates of the new local currency not filled error={}", e.javaClass.simpleName)
        }
    }
}
