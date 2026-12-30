package com.cinetrail.tv.ui

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.cinetrail.tv.data.AppLanguage
import org.json.JSONObject

/**
 * Loads machine translations for the UI dictionary shipped in assets/ui_translations.json.
 * The file maps a language code to a map of English source strings -> translated strings.
 * Bulgarian is the native source language and English is the fallback when a translation is missing.
 */
object UiTranslations {
    @Volatile
    private var cache: Map<String, Map<String, String>> = emptyMap()

    fun load(context: Context) {
        if (cache.isNotEmpty()) return
        synchronized(this) {
            if (cache.isNotEmpty()) return
            val loaded = HashMap<String, Map<String, String>>()
            runCatching {
                context.applicationContext.assets.open("ui_translations.json").bufferedReader(Charsets.UTF_8).use { reader ->
                    val root = JSONObject(reader.readText())
                    val languages = root.keys()
                    while (languages.hasNext()) {
                        val lang = languages.next()
                        val obj = root.optJSONObject(lang) ?: continue
                        val map = HashMap<String, String>()
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            val value = obj.optString(key)
                            if (value.isNotBlank()) map[key] = value
                        }
                        loaded[lang] = map
                    }
                }
            }
            cache = loaded
        }
    }

    fun map(language: AppLanguage): Map<String, String> = cache[language.code].orEmpty()
}

@Immutable
data class Strings(
    val language: AppLanguage,
    val translations: Map<String, String> = UiTranslations.map(language)
) {
    val isBg: Boolean get() = language == AppLanguage.BG

    fun t(bg: String, en: String): String = when {
        language == AppLanguage.BG -> bg
        language == AppLanguage.EN -> en
        else -> translations[en] ?: en
    }

    fun select(bg: String, en: String): String = t(bg, en)
}

val LocalStrings = staticCompositionLocalOf { Strings(AppLanguage.BG) }

// Error codes shared between the ViewModels and the localized UI.
const val ERROR_NO_TRAILERS = "no_trailers"
const val ERROR_NETWORK = "network"
const val ERROR_TIMEOUT = "timeout"
const val ERROR_GENERIC = "generic"

fun localizeError(s: Strings, codeOrMessage: String): String = when (codeOrMessage) {
    ERROR_NO_TRAILERS -> s.t(
        "Няма намерени филмови трейлъри. Провери интернет връзката и опитай отново.",
        "No movie trailers were found. Check the internet connection and try again."
    )
    ERROR_NETWORK -> s.t(
        "Няма връзка с IMDb. Провери интернет връзката на телевизора.",
        "Cannot reach IMDb. Check the TV's internet connection."
    )
    ERROR_TIMEOUT -> s.t(
        "Връзката с IMDb се забави. Опитай отново след малко.",
        "The IMDb connection timed out. Please try again in a moment."
    )
    ERROR_GENERIC -> s.t(
        "Възникна проблем при зареждането на ефира. Опитай отново.",
        "Something went wrong while loading the channel. Please try again."
    )
    else -> codeOrMessage
}
