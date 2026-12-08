package com.tripian.trpcore.util

import org.junit.Assert.assertEquals
import org.junit.Test

class NexusPriceFormatterTest {

    private val nbsp = " "

    private fun f(amount: Double, code: String?, sdk: String = "USD") = NexusPriceFormatter.format(amount, code, sdk)

    @Test fun wholeUsdHasNoDecimals() = assertEquals("USD \$59", f(59.0, "USD"))
    @Test fun lowercaseCodeIsUppercased() = assertEquals("USD \$59", f(59.0, "usd"))
    @Test fun usdKeepsTwoDecimals() = assertEquals("USD \$36.81", f(36.81, "USD"))
    @Test fun singleDecimalIsPaddedToTwo() = assertEquals("USD \$36.80", f(36.8, "USD"))
    @Test fun roundingUpToWholeDropsDecimals() = assertEquals("USD \$59", f(58.999, "USD"))
    @Test fun usdThousandsAndPaddedDecimals() = assertEquals("USD \$1,234.50", f(1234.5, "USD"))
    @Test fun mxnUsesDollarSign() = assertEquals("MXN \$1,234", f(1234.0, "MXN"))
    @Test fun cadUsesDollarSign() = assertEquals("CAD \$94", f(94.0, "CAD"))
    @Test fun gbpUsesPoundSign() = assertEquals("GBP £89", f(89.0, "GBP"))
    @Test fun eurPutsSymbolAfterWithNoBreakSpace() = assertEquals("EUR 59$nbsp€", f(59.0, "EUR"))
    @Test fun eurUsesDotThousandsAndCommaDecimal() = assertEquals("EUR 1.234,50$nbsp€", f(1234.5, "EUR"))
    @Test fun otherCurrencyHasBareNumber() = assertEquals("CHF 59", f(59.0, "CHF"))
    @Test fun blankCodeFallsBackToSdkCurrency() = assertEquals("USD \$59", f(59.0, "  "))
    @Test fun nullCodeFallsBackToSdkCurrency() = assertEquals("USD \$59", f(59.0, null))
    @Test fun codeIsTrimmed() = assertEquals("EUR 59$nbsp€", f(59.0, " eur "))
    @Test fun largeAmountGroupsEveryThreeDigits() = assertEquals("USD \$1,234,567.89", f(1234567.891, "USD"))
    @Test fun halfCentRoundsUp() = assertEquals("USD \$0.01", f(0.005, "USD"))
    @Test fun zeroHasNoDecimals() = assertEquals("USD \$0", f(0.0, "USD"))
    @Test fun nanIsEmpty() = assertEquals("", f(Double.NaN, "USD"))
    @Test fun positiveInfinityIsEmpty() = assertEquals("", f(Double.POSITIVE_INFINITY, "USD"))
    @Test fun negativeInfinityIsEmpty() = assertEquals("", f(Double.NEGATIVE_INFINITY, "USD"))
    @Test fun decimalLiteralRoundsHalfUpAtOnePointZeroZeroFive() = assertEquals("USD \$1.01", f(1.005, "USD", "EUR"))
    @Test fun decimalLiteralRoundsHalfUpAtTwoPointSixSevenFive() = assertEquals("USD \$2.68", f(2.675, "USD", "EUR"))
    @Test fun emptyResolvedCodeReturnsBodyOnly() = assertEquals("1,234", f(1234.0, "", ""))
    @Test fun quadrillionGroupsEveryThreeDigits() = assertEquals("USD \$1,000,000,000,000,000", f(1e15, "USD", "EUR"))
    @Test fun negativeAmountKeepsSignAfterSymbol() = assertEquals("USD \$-5", f(-5.0, "USD", "EUR"))
}
