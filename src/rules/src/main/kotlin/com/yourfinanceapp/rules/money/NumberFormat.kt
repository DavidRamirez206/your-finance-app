package com.yourfinanceapp.rules.money

import java.math.BigDecimal

/** Thousands and decimal separators chosen by the user (BR-SET-003, BR-XCT-002). */
enum class NumberFormat(val code: String, val thousands: Char, val decimal: Char) {
    /** 1,234.56 */
    COMMA_DOT("comma_dot", ',', '.'),

    /** 1.234,56 */
    DOT_COMMA("dot_comma", '.', ',');

    /** Formats minor units with two decimals, for example 123456 → "1,234.56". */
    fun format(minor: Long): String {
        val negative = minor < 0
        val digits = Money.fromMinor(kotlin.math.abs(minor)).toPlainString()
        val (whole, cents) = digits.split('.')
        val grouped = whole.reversed().chunked(3).joinToString(thousands.toString()).reversed()
        return (if (negative) "-" else "") + grouped + decimal + cents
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

        private val DOT_COMMA_COUNTRIES = setOf(
            "CO", "AR", "CL", "UY", "PY", "BO", "EC", "VE", "BR", "ES", "IT", "DE", "AT", "NL", "BE",
            "DK", "PT", "ID", "TR", "GR", "RO", "HR", "SI", "RS",
        )
    }
}
