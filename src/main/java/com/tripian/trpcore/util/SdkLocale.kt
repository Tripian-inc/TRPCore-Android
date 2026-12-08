package com.tripian.trpcore.util

import com.tripian.trpcore.base.TRPCore
import java.util.Locale

/**
 * Locale of the SDK's active language, used for dates and labels so they follow
 * the SDK language instead of the device language.
 */
object SdkLocale {

    /**
     * Locale for an SDK language code such as "en", "es" or "pt-BR" ("pt_BR" is accepted too).
     * Falls back to the device default when [language] is blank or not a valid language tag.
     */
    fun forLanguage(language: String?): Locale {
        val tag = language?.trim()?.replace('_', '-')?.takeIf { it.isNotEmpty() }
            ?: return Locale.getDefault()
        val locale = Locale.forLanguageTag(tag)
        return if (locale.language.isNullOrEmpty()) Locale.getDefault() else locale
    }

    /** Locale of the language the SDK currently runs in. */
    fun current(): Locale = forLanguage(TRPCore.core.appConfig.appLanguage)
}
