package com.tripian.trpcore.util

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Nexus price text: "<CODE> <body>", independent of device locale and SDK language.
 * The amount is rounded half-up to two decimals and shows no decimals when the
 * fraction is zero, otherwise exactly two.
 */
object NexusPriceFormatter {

    private const val NO_BREAK_SPACE = ' '

    private val dollarCodes = setOf("USD", "MXN", "CAD")

    /**
     * @param currencyCode the price's own currency; blank or null falls back to [sdkCurrency].
     * @param sdkCurrency the SDK's current currency code.
     * @return the price text, or an empty string when [amount] is NaN or infinite.
     */
    fun format(amount: Double, currencyCode: String?, sdkCurrency: String): String {
        if (!amount.isFinite()) return ""
        val code = (currencyCode?.trim()?.takeIf { it.isNotEmpty() } ?: sdkCurrency.trim()).uppercase()
        val rounded = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
        val body = when {
            code in dollarCodes -> "$" + number(rounded, ',', '.')
            code == "GBP" -> "£" + number(rounded, ',', '.')
            code == "EUR" -> number(rounded, '.', ',') + NO_BREAK_SPACE + "€"
            else -> number(rounded, ',', '.')
        }
        return if (code.isEmpty()) body else "$code $body"
    }

    private fun number(rounded: BigDecimal, groupSeparator: Char, decimalSeparator: Char): String {
        val negative = rounded.signum() < 0
        val absolute = rounded.abs()
        val integerPart = absolute.setScale(0, RoundingMode.DOWN)
        val fraction = absolute.subtract(integerPart).movePointRight(2).toInt()
        val grouped = integerPart.toPlainString().reversed().chunked(3).joinToString(groupSeparator.toString()).reversed()
        val sign = if (negative) "-" else ""
        return if (fraction == 0) {
            "$sign$grouped"
        } else {
            "$sign$grouped$decimalSeparator${fraction.toString().padStart(2, '0')}"
        }
    }
}
