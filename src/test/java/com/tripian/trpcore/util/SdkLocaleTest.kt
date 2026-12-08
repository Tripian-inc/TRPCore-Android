package com.tripian.trpcore.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class SdkLocaleTest {

    private lateinit var originalLocale: Locale
    private lateinit var originalZone: TimeZone

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        originalZone = TimeZone.getDefault()
        Locale.setDefault(Locale.GERMANY)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
        TimeZone.setDefault(originalZone)
    }

    @Test
    fun englishAndSpanishResolveByLanguage() {
        assertEquals("en", SdkLocale.forLanguage("en").language)
        assertEquals("es", SdkLocale.forLanguage("es").language)
    }

    @Test
    fun regionTagsAcceptDashAndUnderscore() {
        listOf("pt-BR", "pt_BR").forEach {
            val locale = SdkLocale.forLanguage(it)
            assertEquals("pt", locale.language)
            assertEquals("BR", locale.country)
        }
    }

    @Test
    fun blankNullAndWhitespaceFallBackToDefault() {
        assertEquals(Locale.GERMANY, SdkLocale.forLanguage(null))
        assertEquals(Locale.GERMANY, SdkLocale.forLanguage(""))
        assertEquals(Locale.GERMANY, SdkLocale.forLanguage("   "))
    }

    @Test
    fun invalidTagFallsBackToDefault() {
        assertEquals(Locale.GERMANY, SdkLocale.forLanguage("!!"))
    }

    @Test
    fun spanishLocaleNamesFriday() {
        val friday = Calendar.getInstance().apply { clear(); set(2026, Calendar.NOVEMBER, 27, 12, 0) }.time
        assertEquals("viernes", SimpleDateFormat("EEEE", SdkLocale.forLanguage("es")).format(friday))
    }

    @Test
    fun englishLocaleNamesNovember() {
        val date = Calendar.getInstance().apply { clear(); set(2026, Calendar.NOVEMBER, 15, 12, 0) }.time
        assertEquals("November", SimpleDateFormat("MMMM", SdkLocale.forLanguage("en")).format(date))
    }
}
