package com.tripian.trpcore.base.host

import org.junit.Assert.assertEquals
import org.junit.Test

class HostStrategyPriceTest {

    private val nbsp = " "
    private val default = HostStrategy()
    private val nexus = NexusHostStrategy()

    @Test fun defaultFormatPriceKeepsLegacyEuro() = assertEquals("25,00 €", default.formatPrice(25.0, "EUR", "USD"))
    @Test fun defaultFormatPriceKeepsLegacyDollar() = assertEquals("\$25,00", default.formatPrice(25.0, "USD", "EUR"))
    @Test fun defaultFormatPriceUnknownCodeIsPrefix() = assertEquals("MXN25,00", default.formatPrice(25.0, "MXN", "EUR"))
    @Test fun defaultFormatPriceBlankFallsBackToEuro() = assertEquals("25,00 €", default.formatPrice(25.0, " ", "USD"))
    @Test fun defaultFormatPriceNullFallsBackToEuro() = assertEquals("25,00 €", default.formatPrice(25.0, null, "USD"))
    @Test fun defaultFallbackCurrencyIsEuro() = assertEquals("EUR", default.fallbackCurrency("USD"))
    @Test fun nexusFallbackCurrencyIsSdkCurrency() = assertEquals("USD", nexus.fallbackCurrency("USD"))
    @Test fun nexusFormatPriceNaNIsEmpty() = assertEquals("", nexus.formatPrice(Double.NaN, "USD", "EUR"))
    @Test fun defaultFilterPriceIgnoresSdkCurrency() = assertEquals("25€", default.formatFilterPrice(25f, "EUR", "USD"))

    @Test fun nexusFormatPriceUsesNexusText() = assertEquals("USD \$25", nexus.formatPrice(25.0, "USD", "EUR"))
    @Test fun nexusFormatPriceEuro() = assertEquals("EUR 1.234,50$nbsp€", nexus.formatPrice(1234.5, "EUR", "USD"))
    @Test fun nexusFormatPriceBlankFallsBackToSdk() = assertEquals("GBP £25", nexus.formatPrice(25.0, "", "GBP"))
    @Test fun nexusFormatPriceNullFallsBackToSdk() = assertEquals("USD \$25", nexus.formatPrice(25.0, null, "USD"))

    @Test fun defaultFilterPriceEuroSuffix() = assertEquals("25€", default.formatFilterPrice(25.9f, "EUR", "USD"))
    @Test fun defaultFilterPriceUsd() = assertEquals("\$25", default.formatFilterPrice(25f, "USD", "USD"))
    @Test fun defaultFilterPriceGbp() = assertEquals("£25", default.formatFilterPrice(25f, "GBP", "USD"))
    @Test fun defaultFilterPriceTry() = assertEquals("₺25", default.formatFilterPrice(25f, "TRY", "USD"))
    @Test fun defaultFilterPriceOtherCodePrefix() = assertEquals("CHF25", default.formatFilterPrice(25f, "CHF", "USD"))

    @Test fun nexusFilterPriceUsesNexusText() = assertEquals("USD \$25", nexus.formatFilterPrice(25f, "USD", "USD"))
    @Test fun nexusFilterPriceEuro() = assertEquals("EUR 25$nbsp€", nexus.formatFilterPrice(25f, "EUR", "USD"))
    @Test fun nexusFilterPriceOtherCode() = assertEquals("CHF 25", nexus.formatFilterPrice(25f, "CHF", "USD"))
    @Test fun nexusFilterPriceBlankCurrencyFallsBackToSdkCurrency() = assertEquals("USD \$25", nexus.formatFilterPrice(25f, "", "USD"))
}
