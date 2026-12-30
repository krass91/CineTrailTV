package com.cinetrail.tv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Interface languages. Every entry has a machine-translated UI dictionary in assets
 * (ui_translations.json); Bulgarian is the native source language and English the fallback.
 */
enum class AppLanguage(val code: String) {
    BG("bg"),
    EN("en"),
    ES("es"),
    FR("fr"),
    DE("de"),
    IT("it"),
    PT("pt"),
    PT_BR("pt-BR"),
    RU("ru"),
    TR("tr"),
    RO("ro"),
    EL("el"),
    PL("pl"),
    NL("nl"),
    CS("cs"),
    HU("hu"),
    SV("sv"),
    DA("da"),
    NO("no"),
    FI("fi"),
    UK("uk"),
    SR("sr"),
    HR("hr"),
    SK("sk"),
    SL("sl"),
    HE("he"),
    AR("ar"),
    HI("hi"),
    ZH_CN("zh-CN"),
    ZH_TW("zh-TW"),
    JA("ja"),
    KO("ko"),
    ID("id"),
    MS("ms"),
    TH("th"),
    VI("vi"),
    FA("fa");

    companion object {
        fun fromCode(code: String?): AppLanguage = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: BG
    }
}

data class UserProfile(
    val id: String,
    val name: String,
    val language: AppLanguage = AppLanguage.BG,
    /** "auto", "off" or any canonical language code (bg, en, es, ...). */
    val subtitlePref: String = "auto",
    val disabledAddonIds: Set<String> = emptySet(),
    /** Subtitle look & timing (Stremio-style subtitle settings). */
    val subtitleSize: String = "medium",
    val subtitleColor: String = "white",
    val subtitleDelayMs: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("language", language.code)
        put("subtitlePref", subtitlePref)
        put("disabledAddons", JSONArray(disabledAddonIds.toList()))
        put("subtitleSize", subtitleSize)
        put("subtitleColor", subtitleColor)
        put("subtitleDelayMs", subtitleDelayMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): UserProfile? {
            val id = obj.nullableString("id") ?: return null
            val name = obj.nullableString("name") ?: id
            val disabled = obj.optJSONArray("disabledAddons")?.stringList()?.toSet() ?: emptySet()
            return UserProfile(
                id = id,
                name = name,
                language = AppLanguage.fromCode(obj.nullableString("language")),
                subtitlePref = obj.nullableString("subtitlePref") ?: "auto",
                disabledAddonIds = disabled,
                subtitleSize = obj.nullableString("subtitleSize") ?: "medium",
                subtitleColor = obj.nullableString("subtitleColor") ?: "white",
                subtitleDelayMs = obj.optInt("subtitleDelayMs", 0)
            )
        }
    }
}

data class AppSettings(
    val profiles: List<UserProfile> = listOf(UserProfile(id = "p1", name = "Профил 1")),
    val activeProfileId: String = "p1"
) {
    val activeProfile: UserProfile
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()

    /** Preferred subtitle language code, or null when subtitles are switched off. */
    fun preferredSubtitleLanguage(): String? {
        val profile = activeProfile
        return when (val pref = profile.subtitlePref.lowercase()) {
            "off" -> null
            "auto", "" -> profile.language.code
            else -> resolveLanguageCode(pref)
        }
    }
}

class SettingsStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "cinetrail_settings.json")
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun activeProfile(): UserProfile = _settings.value.activeProfile

    fun addProfile(name: String): UserProfile {
        val current = _settings.value
        val cleanName = name.trim().ifBlank {
            val bg = current.activeProfile.language == AppLanguage.BG
            if (bg) "Профил ${current.profiles.size + 1}" else "Profile ${current.profiles.size + 1}"
        }.take(28)
        val profile = UserProfile(
            id = "p${System.currentTimeMillis()}",
            name = cleanName,
            language = current.activeProfile.language,
            subtitlePref = current.activeProfile.subtitlePref,
            subtitleSize = current.activeProfile.subtitleSize,
            subtitleColor = current.activeProfile.subtitleColor,
            subtitleDelayMs = current.activeProfile.subtitleDelayMs
        )
        update(current.copy(profiles = current.profiles + profile, activeProfileId = profile.id))
        return profile
    }

    fun renameProfile(profileId: String, name: String) {
        val clean = name.trim().take(28)
        if (clean.isBlank()) return
        updateProfile(profileId) { it.copy(name = clean) }
    }

    fun deleteProfile(profileId: String) {
        val current = _settings.value
        if (current.profiles.size <= 1) return
        val remaining = current.profiles.filterNot { it.id == profileId }
        if (remaining.isEmpty()) return
        val newActive = if (current.activeProfileId == profileId) remaining.first().id else current.activeProfileId
        update(current.copy(profiles = remaining, activeProfileId = newActive))
    }

    fun selectProfile(profileId: String) {
        val current = _settings.value
        if (current.profiles.none { it.id == profileId }) return
        update(current.copy(activeProfileId = profileId))
    }

    fun setLanguage(language: AppLanguage) {
        val id = activeProfile().id
        updateProfile(id) { it.copy(language = language) }
    }

    fun setSubtitlePref(pref: String) {
        val id = activeProfile().id
        updateProfile(id) { it.copy(subtitlePref = pref) }
    }

    fun setSubtitleSize(code: String) {
        val id = activeProfile().id
        updateProfile(id) { it.copy(subtitleSize = code) }
    }

    fun setSubtitleColor(code: String) {
        val id = activeProfile().id
        updateProfile(id) { it.copy(subtitleColor = code) }
    }

    fun setSubtitleDelay(ms: Int) {
        val id = activeProfile().id
        val clamped = ms.coerceIn(-30_000, 30_000)
        updateProfile(id) { it.copy(subtitleDelayMs = clamped) }
    }

    fun setAddonEnabled(addonId: String, enabled: Boolean) {
        val id = activeProfile().id
        updateProfile(id) { profile ->
            val updated = profile.disabledAddonIds.toMutableSet()
            if (enabled) updated.remove(addonId) else updated.add(addonId)
            profile.copy(disabledAddonIds = updated)
        }
    }

    fun forgetAddon(addonId: String) {
        val current = _settings.value
        update(current.copy(profiles = current.profiles.map { profile ->
            if (addonId in profile.disabledAddonIds) profile.copy(disabledAddonIds = profile.disabledAddonIds - addonId) else profile
        }))
    }

    private fun updateProfile(profileId: String, transform: (UserProfile) -> UserProfile) {
        val current = _settings.value
        update(current.copy(profiles = current.profiles.map { if (it.id == profileId) transform(it) else it }))
    }

    private fun update(settings: AppSettings) {
        _settings.value = settings
        save(settings)
    }

    private fun load(): AppSettings {
        if (!file.exists()) return AppSettings()
        return try {
            val root = JSONObject(file.readText())
            val profiles = ArrayList<UserProfile>()
            root.optJSONArray("profiles")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { UserProfile.fromJson(it) }?.let { profiles += it }
                }
            }
            if (profiles.isEmpty()) profiles += UserProfile(id = "p1", name = "Профил 1")
            val activeId = root.nullableString("activeProfileId")?.takeIf { id -> profiles.any { it.id == id } } ?: profiles.first().id
            AppSettings(
                profiles = profiles,
                activeProfileId = activeId
            )
        } catch (_: Exception) {
            AppSettings()
        }
    }

    private fun save(settings: AppSettings) {
        try {
            val root = JSONObject().apply {
                put("activeProfileId", settings.activeProfileId)
                put("profiles", JSONArray().apply { settings.profiles.forEach { put(it.toJson()) } })
            }
            val temp = File(file.parentFile, "cinetrail_settings.tmp")
            temp.writeText(root.toString())
            if (!temp.renameTo(file)) {
                file.writeText(root.toString())
                temp.delete()
            }
        } catch (_: Exception) {
            // Persistence failures should not break the current session.
        }
    }
}
