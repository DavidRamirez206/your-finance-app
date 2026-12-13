package com.yourfinanceapp.rules.currency

import java.util.Currency
import java.util.Locale

/** A currency the app offers, with its names in the app's languages. */
data class OfferedCurrency(val code: String, val symbol: String, val nameEn: String, val nameEs: String) {
    fun name(language: String): String = if (language == "es") nameEs else nameEn
}

/**
 * The currencies the app offers (BR-CUR-003), the same as the server's catalog (`app.currency`). Bundled so a
 * local currency can be chosen at registration, before the account exists (DEC-163).
 */
object OfferedCurrencies {
    val all: List<OfferedCurrency> = listOf(
        OfferedCurrency("USD", "$", "US dollar", "Dólar estadounidense"),
        OfferedCurrency("COP", "$", "Colombian peso", "Peso colombiano"),
        OfferedCurrency("EUR", "€", "Euro", "Euro"),
        OfferedCurrency("GBP", "£", "British pound", "Libra esterlina"),
        OfferedCurrency("JPY", "¥", "Japanese yen", "Yen japonés"),
        OfferedCurrency("CAD", "$", "Canadian dollar", "Dólar canadiense"),
        OfferedCurrency("AUD", "$", "Australian dollar", "Dólar australiano"),
        OfferedCurrency("NZD", "$", "New Zealand dollar", "Dólar neozelandés"),
        OfferedCurrency("CHF", "CHF", "Swiss franc", "Franco suizo"),
        OfferedCurrency("CNY", "¥", "Chinese yuan", "Yuan chino"),
        OfferedCurrency("HKD", "$", "Hong Kong dollar", "Dólar de Hong Kong"),
        OfferedCurrency("SGD", "$", "Singapore dollar", "Dólar de Singapur"),
        OfferedCurrency("MXN", "$", "Mexican peso", "Peso mexicano"),
        OfferedCurrency("BRL", "R$", "Brazilian real", "Real brasileño"),
        OfferedCurrency("INR", "₹", "Indian rupee", "Rupia india"),
        OfferedCurrency("KRW", "₩", "South Korean won", "Won surcoreano"),
        OfferedCurrency("IDR", "Rp", "Indonesian rupiah", "Rupia indonesia"),
        OfferedCurrency("MYR", "RM", "Malaysian ringgit", "Ringgit malayo"),
        OfferedCurrency("PHP", "₱", "Philippine peso", "Peso filipino"),
        OfferedCurrency("THB", "฿", "Thai baht", "Baht tailandés"),
        OfferedCurrency("ILS", "₪", "Israeli shekel", "Séquel israelí"),
        OfferedCurrency("TRY", "₺", "Turkish lira", "Lira turca"),
        OfferedCurrency("ZAR", "R", "South African rand", "Rand sudafricano"),
        OfferedCurrency("SEK", "kr", "Swedish krona", "Corona sueca"),
        OfferedCurrency("NOK", "kr", "Norwegian krone", "Corona noruega"),
        OfferedCurrency("DKK", "kr", "Danish krone", "Corona danesa"),
        OfferedCurrency("ISK", "kr", "Icelandic krona", "Corona islandesa"),
        OfferedCurrency("PLN", "zł", "Polish zloty", "Esloti polaco"),
        OfferedCurrency("CZK", "Kč", "Czech koruna", "Corona checa"),
        OfferedCurrency("HUF", "Ft", "Hungarian forint", "Forinto húngaro"),
        OfferedCurrency("RON", "lei", "Romanian leu", "Leu rumano"),
    )

    private val byCode = all.associateBy { it.code }

    fun of(code: String): OfferedCurrency? = byCode[code.trim().uppercase()]

    /** DEC-163: the currency suggested for [country] (ISO 3166 alpha-2) when the app offers it, otherwise null. */
    fun suggestedFor(country: String?): String? {
        val code = country?.trim()?.uppercase()?.takeIf { it.length == 2 } ?: return null
        val currency = try {
            Currency.getInstance(Locale.Builder().setRegion(code).build())
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: java.util.IllformedLocaleException) {
            null
        }
        return currency?.currencyCode?.takeIf { it in byCode }
    }
}
