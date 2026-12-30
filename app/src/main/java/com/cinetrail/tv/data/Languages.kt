package com.cinetrail.tv.data

import java.text.Collator
import java.util.Locale

/**
 * Language catalogue shared by the subtitle picker (all OpenSubtitles languages) and the
 * interface language picker (Stremio-style UI languages).
 *
 * [code] is the canonical code used in settings, [aliases] contains ISO 639-1 / 639-2 codes and
 * the language codes returned by OpenSubtitles-based subtitle addons.
 */
data class LanguageOption(
    val code: String,
    val nativeName: String,
    val englishName: String,
    val aliases: List<String> = emptyList(),
    val interfaceLanguage: Boolean = false
)

private fun lang(
    code: String,
    nativeName: String,
    englishName: String,
    vararg aliases: String,
    ui: Boolean = false
) = LanguageOption(code, nativeName, englishName, aliases.toList(), ui)

val LANGUAGE_OPTIONS: List<LanguageOption> = listOf(
    lang("af", "Afrikaans", "Afrikaans", "afr", "af"),
    lang("sq", "Shqip", "Albanian", "alb", "sqi", "sq"),
    lang("ar", "العربية", "Arabic", "ara", "ar", ui = true),
    lang("hy", "Հայերեն", "Armenian", "arm", "hye", "hy"),
    lang("az", "Azərbaycanca", "Azerbaijani", "aze", "az"),
    lang("eu", "Euskara", "Basque", "baq", "eus", "eu"),
    lang("be", "Беларуская", "Belarusian", "bel", "be"),
    lang("bn", "বাংলা", "Bengali", "ben", "bn"),
    lang("bs", "Bosanski", "Bosnian", "bos", "bs"),
    lang("br", "Brezhoneg", "Breton", "bre", "br"),
    lang("bg", "Български", "Bulgarian", "bul", "bg", ui = true),
    lang("my", "မြန်မာ", "Burmese", "bur", "mya", "my"),
    lang("ca", "Català", "Catalan", "cat", "ca"),
    lang("zh-CN", "中文（简体）", "Chinese (Simplified)", "chi", "zho", "zh", "chs", "zh-cn", "zh-hans", ui = true),
    lang("zh-TW", "中文（繁體）", "Chinese (Traditional)", "cht", "zht", "zh-tw", "zh-hant", ui = true),
    lang("hr", "Hrvatski", "Croatian", "hrv", "hr", ui = true),
    lang("cs", "Čeština", "Czech", "cze", "ces", "cs", ui = true),
    lang("da", "Dansk", "Danish", "dan", "da", ui = true),
    lang("nl", "Nederlands", "Dutch", "dut", "nld", "nl", ui = true),
    lang("en", "English", "English", "eng", "en", ui = true),
    lang("eo", "Esperanto", "Esperanto", "epo", "eo"),
    lang("et", "Eesti", "Estonian", "est", "et"),
    lang("fa", "فارسی", "Persian", "per", "fas", "fa", ui = true),
    lang("fi", "Suomi", "Finnish", "fin", "fi", ui = true),
    lang("fr", "Français", "French", "fre", "fra", "fr", ui = true),
    lang("gl", "Galego", "Galician", "glg", "gl"),
    lang("ka", "ქართული", "Georgian", "geo", "kat", "ka"),
    lang("de", "Deutsch", "German", "ger", "deu", "de", ui = true),
    lang("el", "Ελληνικά", "Greek", "ell", "gre", "el", ui = true),
    lang("he", "עברית", "Hebrew", "heb", "he", "iw", ui = true),
    lang("hi", "हिन्दी", "Hindi", "hin", "hi", ui = true),
    lang("hu", "Magyar", "Hungarian", "hun", "hu", ui = true),
    lang("is", "Íslenska", "Icelandic", "ice", "isl", "is"),
    lang("id", "Bahasa Indonesia", "Indonesian", "ind", "id", ui = true),
    lang("ga", "Gaeilge", "Irish", "gle", "ga"),
    lang("it", "Italiano", "Italian", "ita", "it", ui = true),
    lang("ja", "日本語", "Japanese", "jpn", "ja", ui = true),
    lang("kk", "Қазақша", "Kazakh", "kaz", "kk"),
    lang("km", "ភាសាខ្មែរ", "Khmer", "khm", "km"),
    lang("ko", "한국어", "Korean", "kor", "ko", ui = true),
    lang("ku", "Kurdî", "Kurdish", "kur", "ku"),
    lang("lv", "Latviešu", "Latvian", "lav", "lv"),
    lang("lt", "Lietuvių", "Lithuanian", "lit", "lt"),
    lang("lb", "Lëtzebuergesch", "Luxembourgish", "ltz", "lb"),
    lang("mk", "Македонски", "Macedonian", "mac", "mkd", "mk"),
    lang("ms", "Bahasa Melayu", "Malay", "may", "msa", "ms", ui = true),
    lang("ml", "മലയാളം", "Malayalam", "mal", "ml"),
    lang("mt", "Malti", "Maltese", "mlt", "mt"),
    lang("mn", "Монгол", "Mongolian", "mon", "mn"),
    lang("no", "Norsk", "Norwegian", "nor", "no", "nb", "nn", ui = true),
    lang("pl", "Polski", "Polish", "pol", "pl", ui = true),
    lang("pt", "Português", "Portuguese", "por", "pt", ui = true),
    lang("pt-BR", "Português (Brasil)", "Portuguese (Brazil)", "pob", "pb", "pt-br", ui = true),
    lang("ro", "Română", "Romanian", "rum", "ron", "ro", ui = true),
    lang("ru", "Русский", "Russian", "rus", "ru", ui = true),
    lang("sr", "Српски", "Serbian", "scc", "srp", "sr", ui = true),
    lang("si", "සිංහල", "Sinhala", "sin", "si"),
    lang("sk", "Slovenčina", "Slovak", "slo", "slk", "sk", ui = true),
    lang("sl", "Slovenščina", "Slovenian", "slv", "sl", ui = true),
    lang("so", "Soomaali", "Somali", "som", "so"),
    lang("es", "Español", "Spanish", "spa", "es", ui = true),
    lang("sw", "Kiswahili", "Swahili", "swa", "sw"),
    lang("sv", "Svenska", "Swedish", "swe", "sv", ui = true),
    lang("syr", "ܣܘܪܝܝܐ", "Syriac", "syr"),
    lang("tl", "Tagalog", "Tagalog", "tgl", "tl"),
    lang("ta", "தமிழ்", "Tamil", "tam", "ta"),
    lang("te", "తెలుగు", "Telugu", "tel", "te"),
    lang("th", "ไทย", "Thai", "tha", "th", ui = true),
    lang("tr", "Türkçe", "Turkish", "tur", "tr", ui = true),
    lang("uk", "Українська", "Ukrainian", "ukr", "uk", ui = true),
    lang("ur", "اردو", "Urdu", "urd", "ur"),
    lang("vi", "Tiếng Việt", "Vietnamese", "vie", "vi", ui = true),
    lang("cy", "Cymraeg", "Welsh", "wel", "cym", "cy")
)

private val aliasMap: Map<String, String> by lazy {
    val map = HashMap<String, String>()
    LANGUAGE_OPTIONS.forEach { option ->
        map[option.code.lowercase()] = option.code
        map[option.englishName.lowercase()] = option.code
        option.aliases.forEach { alias -> map[alias.lowercase()] = option.code }
    }
    // Additional legacy OpenSubtitles spellings seen in the wild.
    map["pt_br"] = "pt-BR"
    map["ptbr"] = "pt-BR"
    map["zh_cn"] = "zh-CN"
    map["zh_tw"] = "zh-TW"
    map["brazilian"] = "pt-BR"
    map["farsi"] = "fa"
    map["greek"] = "el"
    map
}

/** Resolves any ISO 639-1/639-2 code or language name to the canonical language code. */
fun resolveLanguageCode(raw: String): String {
    val value = raw.trim().lowercase().replace('_', '-')
    aliasMap[value]?.let { return it }
    // Try the part before a region suffix (e.g. "en-US" -> "en").
    val base = value.substringBefore('-')
    aliasMap[base]?.let { return it }
    return value.take(2).ifBlank { value }
}

val SUBTITLE_LANGUAGES: List<LanguageOption> by lazy {
    val collator = Collator.getInstance(Locale.ENGLISH)
    LANGUAGE_OPTIONS.sortedWith { a, b -> collator.compare(a.nativeName, b.nativeName) }
}

val INTERFACE_LANGUAGES: List<LanguageOption> by lazy {
    val collator = Collator.getInstance(Locale.ENGLISH)
    LANGUAGE_OPTIONS.filter { it.interfaceLanguage }.sortedWith { a, b -> collator.compare(a.nativeName, b.nativeName) }
}

fun languageOption(code: String): LanguageOption? = LANGUAGE_OPTIONS.firstOrNull { it.code == code }

fun languageDisplayName(code: String): String {
    val resolved = resolveLanguageCode(code)
    return languageOption(resolved)?.nativeName ?: code.uppercase()
}

fun languageEnglishName(code: String): String {
    val resolved = resolveLanguageCode(code)
    return languageOption(resolved)?.englishName ?: code.uppercase()
}

/** Human readable subtitle preference label (auto / off / concrete language). */
fun subtitlePreferenceLabel(pref: String, uiLanguage: AppLanguage): String {
    return when (pref.lowercase()) {
        "off" -> if (uiLanguage == AppLanguage.BG) "Изключени" else "Off"
        "auto", "" -> {
            val uiName = languageDisplayName(uiLanguage.code)
            if (uiLanguage == AppLanguage.BG) "Автоматично ($uiName)" else "Automatic ($uiName)"
        }
        else -> languageDisplayName(pref)
    }
}
