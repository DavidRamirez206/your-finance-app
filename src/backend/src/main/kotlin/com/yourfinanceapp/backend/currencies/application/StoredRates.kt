package com.yourfinanceapp.backend.currencies.application

import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.currency.RateTable
import com.yourfinanceapp.rules.ledger.OriginalAmount
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.TreeMap
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** The stored rates of some currencies from a day on, to convert many amounts without asking the database for each one. */
class RateBook(private val units: Map<String, TreeMap<LocalDate, BigDecimal>>) {
    /**
     * D06: the rate from [from] to [to] of [date], from the latest stored day not after it. Null while the rates of that
     * date are not known yet, that is, while one of them has no rate of that day or later: a rate of an earlier day is
     * never kept as final (BR-CUR-005).
     */
    fun rate(from: String, to: String, date: LocalDate): BigDecimal? = when {
        from == to -> BigDecimal.ONE
        listOf(from, to).any { it != RateTable.BASE && units[it]?.lastKey()?.isBefore(date) != false } -> null
        else -> RateTable(listOf(from, to).mapNotNull { code -> units[code]?.floorEntry(date)?.let { code to it.value } }.toMap()).stored(from, to)
    }
}

private fun RateTable.stored(from: String, to: String): BigDecimal? = rate(from, to)?.setScale(Conversion.STORED_RATE_DECIMALS, RoundingMode.HALF_UP)

/**
 * The rates kept in `app.exchange_rate`: the one place the server stores them in, reads them from and converts
 * with (ADR-0005, DEC-227). A day without rates uses the latest earlier one (FR-CUR-004).
 */
@Component
class StoredRates {
    private data class OnDate(val code: String, val units: BigDecimal?, val known: Boolean)

    /** [RateBook.rate] for a single amount; the job fills in later what is not known yet ([RatesJob]). */
    fun rate(db: JdbcClient, from: String, to: String, date: LocalDate): BigDecimal? =
        if (from == to) BigDecimal.ONE else on(db, from, to, date).takeIf { all -> all.all { it.known } }?.let { table(it).stored(from, to) }

    /** The rate from [from] to [to] in force on [date], final or not; null when one of them has none stored until then. */
    fun inForce(db: JdbcClient, from: String, to: String, date: LocalDate): BigDecimal? = table(on(db, from, to, date)).stored(from, to)

    private fun table(rates: List<OnDate>) = RateTable(rates.mapNotNull { r -> r.units?.let { r.code to it } }.toMap())

    private fun on(db: JdbcClient, from: String, to: String, date: LocalDate): List<OnDate> =
        db.sql(
            """
            select c.code,
                   (select units_per_usd from app.exchange_rate where currency = c.code and rate_date <= ? order by rate_date desc limit 1),
                   exists (select 1 from app.exchange_rate where currency = c.code and rate_date >= ?)
            from unnest(?::text[]) as c(code)
            """,
        ).params(date, date, array(listOf(from, to).filter { it != RateTable.BASE }.distinct()))
            .query { rs, _ -> OnDate(rs.getString(1), rs.getBigDecimal(2), rs.getBoolean(3)) }.list()

    /** The rates of [currencies] in force from [since] on. */
    fun book(db: JdbcClient, currencies: Collection<String>, since: LocalDate): RateBook {
        val wanted = currencies.filter { it != RateTable.BASE }.distinct()
        if (wanted.isEmpty()) return RateBook(emptyMap())
        val rows = db.sql(
            """
            select r.currency, r.rate_date, r.units_per_usd from app.exchange_rate r
            where r.currency = any(?::text[])
              and r.rate_date >= coalesce((select max(e.rate_date) from app.exchange_rate e where e.currency = r.currency and e.rate_date <= ?), ?)
            """,
        ).params(array(wanted), since, since).query { rs, _ -> Triple(rs.getString(1).trim(), rs.getObject(2, LocalDate::class.java), rs.getBigDecimal(3)) }.list()
        return RateBook(rows.groupBy { it.first }.mapValues { (_, days) -> TreeMap(days.associate { it.second to it.third }) })
    }

    /** The user's local currency (FR-CUR-001). */
    fun local(db: JdbcClient, userId: UUID): String =
        db.sql("select local_currency from app.app_user where id = ?").param(userId).query(String::class.java).single().trim()

    /** BR-CUR-002: the rate to the user's local currency that a transaction recorded on [date] keeps; null while it is not known. */
    fun toLocal(db: JdbcClient, userId: UUID, amountMinor: Long, currency: String, original: OriginalAmount?, date: LocalDate): BigDecimal? {
        val local = local(db, userId)
        return OriginalAmount.exactRate(amountMinor, original, local) ?: rate(db, currency, local, date)
    }

    /**
     * FR-CUR-007: every transaction of the user gets again its rate to the local currency, which is now [local]. One
     * whose rate is not known yet waits without it for the job.
     */
    fun refill(db: JdbcClient, userId: UUID, local: String): Int {
        data class Row(val id: UUID, val amount: Long, val currency: String, val original: OriginalAmount?, val date: LocalDate)
        val rows = db.sql(
            """
            select id, amount_minor, currency, original_amount_minor, original_currency, (app.happened_at(occurred_on, recorded_at, recorded_zone) at time zone 'UTC')::date
            from app.transaction where user_id = ?
            """,
        ).param(userId).query { rs, _ ->
            Row(
                rs.getObject(1, UUID::class.java), rs.getLong(2), rs.getString(3).trim(),
                OriginalAmount.of(rs.getObject(4) as Long?, rs.getString(5)), rs.getObject(6, LocalDate::class.java),
            )
        }.list()
        if (rows.isEmpty()) return 0
        val book = book(db, rows.map { it.currency } + local, rows.minOf { it.date })
        val rates = rows.map { OriginalAmount.exactRate(it.amount, it.original, local) ?: book.rate(it.currency, local, it.date) }
        return db.sql(
            """
            update app.transaction t set local_rate = v.rate
            from unnest(?::uuid[], ?::numeric[]) as v(id, rate)
            where t.id = v.id and t.local_rate is distinct from v.rate
            """,
        ).params(array(rows.map { it.id }), array(rates.map { it?.toPlainString() })).update()
    }

    /** Which days of [dates] each of [currencies] has a rate of its own stored. */
    fun daysStored(db: JdbcClient, currencies: Collection<String>, dates: Collection<LocalDate>): Set<Pair<String, LocalDate>> =
        db.sql("select currency, rate_date from app.exchange_rate where currency = any(?::text[]) and rate_date = any(?::date[])")
            .params(array(currencies), array(dates)).query { rs, _ -> rs.getString(1).trim() to rs.getObject(2, LocalDate::class.java) }.set()

    /** The first and last day with a stored rate of [currency] from [since] on; null when there is none. */
    fun span(db: JdbcClient, currency: String, since: LocalDate): ClosedRange<LocalDate>? =
        db.sql("select min(rate_date), max(rate_date) from app.exchange_rate where currency = ? and rate_date >= ?").params(currency, since)
            .query { rs, _ -> rs.getObject(1, LocalDate::class.java)?.let { it..rs.getObject(2, LocalDate::class.java) } }.list().firstOrNull()

    /** Stores what the provider gave, replacing the rates of the same day; returns how many. */
    fun store(db: JdbcClient, rates: List<ProviderRate>): Int {
        // A day given twice counts once: one statement cannot write the same row two times.
        val rows = rates.associateBy { it.date to it.currency }.values
        if (rows.isEmpty()) return 0
        return db.sql(
            """
            insert into app.exchange_rate (rate_date, currency, units_per_usd, source)
            select * from unnest(?::date[], ?::text[], ?::numeric[], ?::text[])
            on conflict (rate_date, currency) do update
              set units_per_usd = excluded.units_per_usd, source = excluded.source, fetched_at = now()
            """,
        ).params(array(rows.map { it.date }), array(rows.map { it.currency }), array(rows.map { it.unitsPerUsd.toPlainString() }), array(rows.map { it.source })).update()
    }

    /** A PostgreSQL array literal; none of the values has a comma, a quote or a brace. */
    private fun array(values: Collection<Any?>): String = values.joinToString(",", "{", "}") { it?.toString() ?: "NULL" }
}
