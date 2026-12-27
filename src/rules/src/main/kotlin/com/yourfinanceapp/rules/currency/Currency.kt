package com.yourfinanceapp.rules.currency

import com.yourfinanceapp.rules.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.util.TreeMap

/**
 * Exchange rates of one day, as units of each currency per 1 USD (the form the rates are stored in).
 * USD itself is always 1. Any pair is derived through USD, which is the cross rate of FR-CUR-005.
 */
class RateTable(unitsPerUsd: Map<String, BigDecimal>) {
    private val units: Map<String, BigDecimal> = unitsPerUsd + (BASE to BigDecimal.ONE)

    init {
        require(units.values.all { it.signum() > 0 }) { "rates are greater than 0" }
    }

    /** Units of [to] per 1 unit of [from], or null when a currency has no rate in this table. */
    fun rate(from: String, to: String): BigDecimal? {
        if (from == to) return BigDecimal.ONE
        val fromUnits = units[from] ?: return null
        val toUnits = units[to] ?: return null
        return toUnits.divide(fromUnits, MathContext.DECIMAL128)
    }

    companion object {
        const val BASE = "USD"
    }
}

/**
 * Rates by date. A date without rates (weekend, holiday) uses the latest earlier date (FR-CUR-004).
 * Flows are converted with [rate] of the transaction's date (BR-CUR-002); current balances with
 * [latestRate] and historical points with [rate] of their day (BR-CUR-006).
 */
class RateHistory(tables: Map<LocalDate, RateTable>) {
    private val byDate = TreeMap(tables)

    /** Rate in force on [date]; null when no rates exist on or before it, or a currency is unknown. */
    fun rate(from: String, to: String, date: LocalDate): BigDecimal? =
        if (from == to) BigDecimal.ONE else byDate.floorEntry(date)?.value?.rate(from, to)

    /** The most recent stored rate, used for current values and while offline (BR-CUR-005). */
    fun latestRate(from: String, to: String): BigDecimal? =
        if (from == to) BigDecimal.ONE else byDate.lastEntry()?.value?.rate(from, to)
}

/** BR-CUR-007: a rate as it is written: 1 [unit] = [value] [other], [unit] being the currency worth more. */
data class RateQuote(val unit: String, val other: String, val value: BigDecimal)

/** Conversion arithmetic (BR-CUR-001, BR-CUR-002, BR-XCT-003). */
object Conversion {
    /** Decimals of the inverse rate shown with a currency (AC-CUR-003-01). */
    const val INVERSE_RATE_DECIMALS = 6

    /** Decimals kept for a stored rate. */
    const val STORED_RATE_DECIMALS = 12

    /** [amountMinor] × [rate], rounded to cents half away from zero. */
    fun convert(amountMinor: Long, rate: BigDecimal): Long =
        Money.toMinor(Money.fromMinor(amountMinor).multiply(rate, MathContext.DECIMAL128))

    /** The exact converted value, for sums that are rounded once at the end (BR-XCT-003). */
    fun convertExact(amountMinor: Long, rate: BigDecimal): BigDecimal =
        Money.fromMinor(amountMinor).multiply(rate, MathContext.DECIMAL128)

    /** 1 ÷ [rate], rounded to six decimals. */
    fun inverseRate(rate: BigDecimal): BigDecimal =
        BigDecimal.ONE.divide(rate, INVERSE_RATE_DECIMALS, RoundingMode.HALF_UP)

    /**
     * BR-CUR-007: [rate], in units of [to] per unit of [from], the way people read it: "1 USD = 4,100.00 COP",
     * never "1 COP = 0.00 USD". Two decimals from 100 on; below, up to four.
     */
    fun quote(from: String, to: String, rate: BigDecimal): RateQuote {
        val (unit, other, value) = if (rate >= BigDecimal.ONE) Triple(from, to, rate) else Triple(to, from, BigDecimal.ONE.divide(rate, MathContext.DECIMAL128))
        val short = value.setScale(if (value >= HUNDRED) 2 else 4, RoundingMode.HALF_UP).stripTrailingZeros()
        return RateQuote(unit, other, if (short.scale() < 2) short.setScale(2) else short)
    }

    private val HUNDRED = BigDecimal(100)

    /** Rate implied by the two amounts of a cross-currency transfer (BR-CUR-002). */
    fun effectiveRate(sourceMinor: Long, destinationMinor: Long): BigDecimal {
        require(sourceMinor > 0 && destinationMinor > 0) { "amounts are greater than 0" }
        return BigDecimal.valueOf(destinationMinor)
            .divide(BigDecimal.valueOf(sourceMinor), STORED_RATE_DECIMALS, RoundingMode.HALF_UP)
    }
}
