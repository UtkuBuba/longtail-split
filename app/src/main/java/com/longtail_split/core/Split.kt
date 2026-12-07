package com.longtail_split.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Fiat amounts are kept in minor units (cents, haléře) so splits always add up exactly. */
object Fiat {
    // Currencies people pay in whole units, even where ISO 4217 has minor units.
    private val zeroDecimal = setOf("jpy", "krw", "vnd", "idr", "huf")

    fun decimals(code: String): Int = if (code.lowercase() in zeroDecimal) 0 else 2

    fun toMinor(amount: BigDecimal, code: String): Long =
        amount.setScale(decimals(code), RoundingMode.HALF_UP).movePointRight(decimals(code)).longValueExact()

    fun parse(text: String, code: String): Long? {
        val cleaned = text.trim().replace(" ", "").replace(" ", "").replace(',', '.')
        if (cleaned.isEmpty() || cleaned.count { it == '.' } > 1) return null
        val value = cleaned.toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0) return null
        return runCatching { toMinor(value, code) }.getOrNull()
    }

    fun toMajor(minor: Long, code: String): BigDecimal = BigDecimal.valueOf(minor, decimals(code))

    // Format each currency the way its own users write it: 300,00 Kč, 300,00 €, ₺300,00, $300.00.
    private val natural = mapOf(
        "czk" to "cs-CZ", "eur" to "de-DE", "try" to "tr-TR", "usd" to "en-US", "gbp" to "en-GB", "pln" to "pl-PL",
        "huf" to "hu-HU", "chf" to "de-CH", "sek" to "sv-SE", "nok" to "nb-NO", "dkk" to "da-DK", "jpy" to "ja-JP",
        "inr" to "en-IN", "brl" to "pt-BR", "ngn" to "en-NG", "php" to "en-PH", "vnd" to "vi-VN", "idr" to "id-ID",
        "krw" to "ko-KR", "aud" to "en-AU", "cad" to "en-CA", "mxn" to "es-MX", "zar" to "en-ZA",
    )

    fun localeFor(code: String): Locale = natural[code.lowercase()]?.let(Locale::forLanguageTag) ?: Locale.getDefault()

    fun format(minor: Long, code: String, locale: Locale = localeFor(code)): String {
        val nf = NumberFormat.getCurrencyInstance(locale)
        runCatching { nf.currency = Currency.getInstance(code.uppercase()) }
        nf.minimumFractionDigits = decimals(code)
        nf.maximumFractionDigits = decimals(code)
        return nf.format(toMajor(minor, code))
    }
}

data class SeatShare(val name: String, val minor: Long)

object Split {
    const val MAX_SEATS = 12

    /** Adds a tip in percent, rounded half-up to the currency's minor unit. */
    fun withTip(subtotalMinor: Long, tipPercent: Int): Long {
        require(subtotalMinor > 0) { "subtotal must be positive" }
        require(tipPercent in 0..100) { "tip must be 0..100%" }
        return BigDecimal.valueOf(subtotalMinor)
            .multiply(BigDecimal.valueOf(100L + tipPercent))
            .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    /**
     * Equal split. The remainder is spread one minor unit at a time over the first seats, so
     * the shares always sum to the total and differ by at most one unit.
     */
    fun equal(totalMinor: Long, names: List<String>): List<SeatShare> {
        require(totalMinor > 0) { "total must be positive" }
        require(names.size in 1..MAX_SEATS) { "1..$MAX_SEATS seats" }
        val base = totalMinor / names.size
        val remainder = (totalMinor % names.size).toInt()
        return names.mapIndexed { i, n -> SeatShare(n, base + if (i < remainder) 1 else 0) }
    }

    /**
     * Split by weights (e.g. what each person ordered). Largest-remainder rounding keeps the
     * sum exact.
     */
    fun weighted(totalMinor: Long, names: List<String>, weights: List<Long>): List<SeatShare> {
        require(totalMinor > 0) { "total must be positive" }
        require(names.size == weights.size && names.size in 1..MAX_SEATS) { "names and weights must match" }
        require(weights.all { it >= 0 } && weights.sum() > 0) { "weights must be non-negative and not all zero" }
        val sum = weights.sum()
        val exact = weights.map { BigDecimal.valueOf(totalMinor).multiply(BigDecimal.valueOf(it)).divide(BigDecimal.valueOf(sum), 12, RoundingMode.DOWN) }
        val floors = exact.map { it.setScale(0, RoundingMode.DOWN).longValueExact() }
        var left = totalMinor - floors.sum()
        val order = exact.indices.sortedByDescending { exact[it].subtract(BigDecimal.valueOf(floors[it])) }
        val result = floors.toMutableList()
        for (i in order) {
            if (left == 0L) break
            result[i] += 1
            left--
        }
        return names.mapIndexed { i, n -> SeatShare(n, result[i]) }
    }
}
