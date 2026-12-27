package com.yourfinanceapp.rules.money

import java.math.BigDecimal
import java.math.RoundingMode

/** Thousands and decimal separators chosen by the user (BR-SET-003, BR-XCT-002). */
enum class NumberFormat(val code: String, val thousands: Char, val decimal: Char) {
    /** 1,234.56 */
    COMMA_DOT("comma_dot", ',', '.'),

    /** 1.234,56 */
    DOT_COMMA("dot_comma", '.', ',');

    /** Formats minor units with two decimals, for example 123456 → "1,234.56". */
    fun format(minor: Long): String = plain(Money.fromMinor(minor).setScale(2))

    /** BR-XCT-023: the figure of an amount of [currency]: its cents are left out when they are zero and nobody uses them. */
    fun amount(minor: Long, currency: String): String =
        if (minor % 100 == 0L && currency.uppercase() in WITHOUT_CENTS) plain(Money.fromMinor(minor).setScale(0)) else format(minor)

    /** BR-XCT-023: an exchange rate in [currency], with the decimals it has unless they are the cents nobody uses. */
    fun rate(value: BigDecimal, currency: String): String =
        plain(if (currency.uppercase() in WITHOUT_CENTS && value.stripTrailingZeros().scale() <= 0) value.setScale(0) else value)

    /** "1,234.56 USD", "1.234 COP": the figure with the code of its currency after it. */
    fun money(minor: Long, currency: String): String = "${amount(minor, currency)} $currency"

    /**
     * BR-XCT-022: the amount in ever shorter ways, for a place where the whole one does not fit: as it is, without
     * decimals and, from a million on, in millions with one decimal ("12,345,678.90", "12,345,679", "12.3 M").
     */
    fun shorter(minor: Long, currency: String): List<String> {
        val amount = Money.fromMinor(minor)
        val million = BigDecimal(1_000_000)
        return listOfNotNull(
            amount(minor, currency),
            plain(amount.setScale(0, RoundingMode.HALF_UP)),
            if (amount.abs() >= million) plain(amount.divide(million, 1, RoundingMode.HALF_UP)) + " M" else null,
        ).distinct()
    }

    /** [value] with the separators of this format and the decimals it has: an exchange rate, for example. */
    fun plain(value: BigDecimal): String {
        val parts = value.abs().toPlainString().split('.')
        val grouped = parts[0].reversed().chunked(3).joinToString(thousands.toString()).reversed()
        return (if (value.signum() < 0) "-" else "") + grouped + if (parts.size > 1) decimal + parts[1] else ""
    }

    /** Parses a plain number typed in this format ("1.234,5" → 1234.5); null when it is not a number. */
    fun parse(text: String): BigDecimal? {
        val cleaned = text.trim().replace(thousands.toString(), "").replace(decimal, '.')
        if (cleaned.isEmpty() || !cleaned.matches(Regex("""\d+(\.\d+)?"""))) return null
        return BigDecimal(cleaned)
    }

    companion object {
        fun fromCode(code: String): NumberFormat = entries.first { it.code == code }

        /** Default for a country (DEC-058): dot for thousands where that is customary, such as Colombia. */
        fun defaultFor(countryCode: String): NumberFormat =
            if (countryCode.uppercase() in DOT_COMMA_COUNTRIES) DOT_COMMA else COMMA_DOT

        /** Currencies whose cents are not used in daily life. */
        val WITHOUT_CENTS = setOf("COP", "CLP", "PYG", "JPY", "KRW", "VND", "ISK", "IDR")

        private val DOT_COMMA_COUNTRIES = setOf(
            "CO", "AR", "CL", "UY", "PY", "BO", "EC", "VE", "BR", "ES", "IT", "DE", "AT", "NL", "BE",
            "DK", "PT", "ID", "TR", "GR", "RO", "HR", "SI", "RS",
        )
    }
}
