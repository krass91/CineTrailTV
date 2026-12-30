package com.cinetrail.tv.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// ---------------------------------------------------------------------------------------------
// Stremio / Nuvio addon protocol models
// ---------------------------------------------------------------------------------------------

data class AddonResource(
    val name: String,
    val types: List<String>,
    val idPrefixes: List<String>?
)

data class AddonCatalogExtra(
    val name: String,
    val isRequired: Boolean = false,
    val options: List<String>? = null,
    val defaultValue: String? = null
)

data class AddonCatalogDescriptor(
    val type: String,
    val id: String,
    val name: String,
    val extra: List<AddonCatalogExtra> = emptyList()
) {
    val searchOnly: Boolean
        get() = extra.any { it.name.equals("search", ignoreCase = true) && it.isRequired }
}

data class AddonBehaviorHints(
    val configurable: Boolean? = null,
    val configurationRequired: Boolean? = null
)

data class StremioAddon(
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val logo: String?,
    val background: String?,
    val manifestUrl: String,
    val baseUrl: String,
    val types: List<String>,
    val resources: List<AddonResource>,
    val catalogs: List<AddonCatalogDescriptor>,
    val idPrefixes: List<String>,
    val behaviorHints: AddonBehaviorHints? = null,
    val installedAt: Long = System.currentTimeMillis()
) {
    val resourceNames: List<String>
        get() = resources.map { it.name.lowercase() }.distinct()

    fun supports(resource: String, type: String, id: String): Boolean {
        val res = resources.firstOrNull { it.name.equals(resource, ignoreCase = true) } ?: return false
        if (res.types.isNotEmpty() && type !in res.types) return false
        val prefixes = res.idPrefixes ?: idPrefixes
        if (prefixes.isEmpty()) return true
        return prefixes.any { id.startsWith(it, ignoreCase = true) || it.equals("all", ignoreCase = true) }
    }

    fun supportsType(resource: String, type: String): Boolean {
        val res = resources.firstOrNull { it.name.equals(resource, ignoreCase = true) } ?: return false
        return res.types.isEmpty() || type in res.types
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("version", version)
        put("description", description ?: JSONObject.NULL)
        put("logo", logo ?: JSONObject.NULL)
        put("background", background ?: JSONObject.NULL)
        put("manifestUrl", manifestUrl)
        put("baseUrl", baseUrl)
        put("types", JSONArray(types))
        put("idPrefixes", JSONArray(idPrefixes))
        put("resources", JSONArray().apply {
            resources.forEach { res ->
                put(JSONObject().apply {
                    put("name", res.name)
                    put("types", JSONArray(res.types))
                    if (res.idPrefixes != null) put("idPrefixes", JSONArray(res.idPrefixes)) else put("idPrefixes", JSONObject.NULL)
                })
            }
        })
        put("catalogs", JSONArray().apply {
            catalogs.forEach { cat ->
                put(JSONObject().apply {
                    put("type", cat.type)
                    put("id", cat.id)
                    put("name", cat.name)
                    put("extra", JSONArray().apply {
                        cat.extra.forEach { extra ->
                            put(JSONObject().apply {
                                put("name", extra.name)
                                put("isRequired", extra.isRequired)
                                if (extra.options != null) put("options", JSONArray(extra.options)) else put("options", JSONObject.NULL)
                                put("default", extra.defaultValue ?: JSONObject.NULL)
                            })
                        }
                    })
                })
            }
        })
        put("behaviorHints", behaviorHints?.let {
            JSONObject().apply {
                put("configurable", it.configurable ?: JSONObject.NULL)
                put("configurationRequired", it.configurationRequired ?: JSONObject.NULL)
            }
        } ?: JSONObject.NULL)
        put("installedAt", installedAt)
    }

    companion object {
        fun fromJson(json: JSONObject): StremioAddon? {
            val id = json.nullableString("id") ?: return null
            val manifestUrl = json.nullableString("manifestUrl") ?: return null
            val baseUrl = json.nullableString("baseUrl") ?: return null
            val resources = ArrayList<AddonResource>()
            json.optJSONArray("resources")?.let { array ->
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    resources += AddonResource(
                        name = obj.nullableString("name") ?: continue,
                        types = obj.stringList("types"),
                        idPrefixes = obj.optJSONArray("idPrefixes")?.let { arr -> arr.stringList() }
                    )
                }
            }
            val catalogs = ArrayList<AddonCatalogDescriptor>()
            json.optJSONArray("catalogs")?.let { array ->
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    catalogs += AddonCatalogDescriptor(
                        type = obj.nullableString("type") ?: continue,
                        id = obj.nullableString("id") ?: continue,
                        name = obj.nullableString("name") ?: obj.nullableString("id") ?: continue,
                        extra = parseCatalogExtras(obj.optJSONArray("extra"))
                    )
                }
            }
            val hints = json.optJSONObject("behaviorHints")?.let {
                AddonBehaviorHints(
                    configurable = it.optBooleanOrNull("configurable"),
                    configurationRequired = it.optBooleanOrNull("configurationRequired")
                )
            }
            return StremioAddon(
                id = id,
                name = json.nullableString("name") ?: id,
                version = json.nullableString("version") ?: "0.0.0",
                description = json.nullableString("description"),
                logo = json.nullableString("logo"),
                background = json.nullableString("background"),
                manifestUrl = manifestUrl,
                baseUrl = baseUrl,
                types = json.stringList("types"),
                resources = resources,
                catalogs = catalogs,
                idPrefixes = json.stringList("idPrefixes"),
                behaviorHints = hints,
                installedAt = json.optLong("installedAt", System.currentTimeMillis())
            )
        }

        internal fun parseCatalogExtras(array: JSONArray?): List<AddonCatalogExtra> {
            if (array == null) return emptyList()
            val result = ArrayList<AddonCatalogExtra>()
            for (i in 0 until array.length()) {
                when (val raw = array.opt(i)) {
                    is String -> {
                        val name = raw.trim().lowercase()
                        if (name.isNotBlank()) result += AddonCatalogExtra(name)
                    }
                    is JSONObject -> {
                        val name = raw.nullableString("name")?.trim()?.lowercase() ?: continue
                        if (name.isBlank()) continue
                        result += AddonCatalogExtra(
                            name = name,
                            isRequired = when (val req = raw.opt("isRequired")) {
                                is Boolean -> req
                                is String -> req.equals("true", ignoreCase = true)
                                is Number -> req.toInt() != 0
                                else -> false
                            },
                            options = raw.optJSONArray("options")?.stringList()?.takeIf { it.isNotEmpty() },
                            defaultValue = raw.nullableString("default")
                        )
                    }
                }
            }
            return result.distinctBy { it.name }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Catalogs / meta
// ---------------------------------------------------------------------------------------------

data class AddonMetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val posterShape: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val addonId: String = "",
    val addonName: String = "",
    val addonLogo: String? = null,
    val catalogId: String? = null,
    val inlineStreams: List<AddonStream> = emptyList()
) {
    val ratingValue: Double? get() = imdbRating?.toDoubleOrNull()
    val yearText: String? get() = releaseInfo?.take(4)?.takeIf { it.all(Char::isDigit) }
}

data class AddonMetaDetails(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: Double? = null,
    val genres: List<String> = emptyList(),
    val runtime: String? = null,
    val cast: List<String> = emptyList(),
    val director: List<String> = emptyList(),
    val addonName: String = "",
    val trailerYtId: String? = null
) {
    val ratingText: String? get() = imdbRating?.let { if (it > 0) String.format(java.util.Locale.US, "%.1f", it) else null }
}

data class AddonShelf(
    val key: String,
    val addonId: String,
    val addonName: String,
    val addonLogo: String?,
    val title: String,
    val subtitle: String,
    val items: List<AddonMetaPreview>,
    val catalogType: String = "movie",
    val catalogId: String = ""
)

/** State of the full-screen addon catalog browser (infinite Cinemeta-style paging). */
data class AddonCatalogUiState(
    val addonId: String = "",
    val catalogType: String = "movie",
    val catalogId: String = "",
    val title: String = "",
    val addonName: String = "",
    val extras: List<AddonCatalogExtra> = emptyList(),
    val filters: Map<String, String> = emptyMap(),
    val items: List<AddonMetaPreview> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val hasMore: Boolean = true,
    val nextSkip: Int = 0
)

data class AddonShelvesState(
    val loading: Boolean = false,
    val shelves: List<AddonShelf> = emptyList(),
    val errors: List<String> = emptyList()
)

// ---------------------------------------------------------------------------------------------
// Streams
// ---------------------------------------------------------------------------------------------

data class StreamProxyHeaders(
    val request: Map<String, String> = emptyMap(),
    val response: Map<String, String> = emptyMap()
)

data class AddonStreamBehaviorHints(
    val filename: String? = null,
    val notWebReady: Boolean? = null,
    val bingeGroup: String? = null,
    val videoHash: String? = null,
    val videoSize: Long? = null,
    val proxyHeaders: StreamProxyHeaders? = null
)

data class AddonStream(
    val addonId: String,
    val addonName: String,
    val addonLogo: String? = null,
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val ytId: String? = null,
    val externalUrl: String? = null,
    val behaviorHints: AddonStreamBehaviorHints? = null,
    val sources: List<String> = emptyList(),
    val qualityLabel: String = "",
    val sizeLabel: String? = null,
    val seeds: Int? = null,
    val providerLabel: String? = null,
    val isLive: Boolean = false
) {
    val directUrl: String?
        get() = url?.trim()?.takeIf { (it.startsWith("http://", true) || it.startsWith("https://", true)) }

    val effectiveInfoHash: String?
        get() {
            infoHash?.trim()?.takeIf { it.isNotBlank() }?.let { return it.lowercase() }
            for (candidate in listOfNotNull(url, externalUrl)) {
                if (candidate.startsWith("magnet:", ignoreCase = true)) {
                    extractMagnetHash(candidate)?.let { return it.lowercase() }
                }
                if (candidate.startsWith("torrent:", ignoreCase = true)) {
                    val clean = candidate.substringAfter("torrent://").substringAfter("torrent:")
                        .substringBefore('?').trimEnd('/')
                    val hash = clean.substringBefore('/')
                    if (hash.length == 40 || hash.length == 32) return hash.lowercase()
                }
            }
            return null
        }

    val magnetUri: String?
        get() = listOfNotNull(url, externalUrl).firstOrNull { it.startsWith("magnet:", ignoreCase = true) }

    val isTorrent: Boolean
        get() = directUrl == null && !effectiveInfoHash.isNullOrBlank()

    val isExternalOnly: Boolean
        get() = directUrl == null && !isTorrent && (!externalUrl.isNullOrBlank() || !ytId.isNullOrBlank())

    val playable: Boolean
        get() = directUrl != null || isTorrent || isExternalOnly

    val trackers: List<String>
        get() {
            val result = ArrayList<String>()
            magnetUri?.let { magnet ->
                Regex("[?&]tr=([^&]+)").findAll(magnet).forEach { match ->
                    runCatching { java.net.URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrNull()?.let { result += it }
                }
            }
            sources.forEach { src ->
                if (src.startsWith("tracker:", ignoreCase = true)) {
                    result += src.substringAfter("tracker:")
                }
            }
            return result.distinct()
        }

    val displayName: String
        get() = name?.lineSequence()?.map { it.trim() }?.filter { it.isNotBlank() }?.joinToString(" • ")
            ?.takeIf { it.isNotBlank() } ?: addonName

    val sortRank: Int
        get() = when {
            directUrl != null -> 0
            isTorrent -> 1
            else -> 2
        }

    val qualityOrder: Int
        get() = when {
            qualityLabel.contains("1080", true) -> 0
            qualityLabel.contains("720", true) -> 1
            qualityLabel.contains("4K", true) -> 2
            qualityLabel.contains("1440", true) -> 3
            qualityLabel.contains("480", true) -> 4
            qualityLabel.contains("SD", true) -> 5
            else -> 6
        }

    fun stableKey(): String = listOf(
        addonId, directUrl ?: effectiveInfoHash ?: ytId ?: externalUrl ?: "", fileIdx?.toString() ?: "",
        name ?: "", qualityLabel
    ).joinToString("|")

    companion object {
        internal fun extractMagnetHash(magnet: String): String? {
            val btih = magnet.substringAfter("urn:btih:", "").substringBefore('&').substringBefore('?')
            return btih.takeIf { it.length == 40 || it.length == 32 }
        }
    }
}

data class StreamsUiState(
    val key: String = "",
    val loading: Boolean = false,
    val streams: List<AddonStream> = emptyList(),
    val queriedAddons: Int = 0,
    val failedAddons: Int = 0,
    val error: String? = null
)

// ---------------------------------------------------------------------------------------------
// Subtitles
// ---------------------------------------------------------------------------------------------

data class AddonSubtitle(
    val id: String,
    val url: String,
    val lang: String,
    val addonId: String,
    val addonName: String,
    val addonLogo: String? = null,
    val fileName: String? = null,
    val releaseName: String? = null,
    val encoding: String? = null,
    val fromStream: Boolean = false
) {
    val normalizedLang: String get() = normalizeLanguageCode(lang)
    val languageLabel: String get() = languageDisplayName(normalizedLang)
}

data class PreparedSubtitle(
    val file: File,
    val mimeType: String,
    val languageCode: String,
    val label: String
)

class SubtitleFormatException(message: String) : Exception(message)

// ---------------------------------------------------------------------------------------------
// Live TV
// ---------------------------------------------------------------------------------------------

data class LiveChannel(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val logo: String? = null,
    val genres: List<String> = emptyList(),
    val description: String? = null,
    val releaseInfo: String? = null,
    val addonId: String,
    val addonName: String,
    val addonLogo: String? = null,
    val catalogId: String? = null,
    val inlineStreams: List<AddonStream> = emptyList()
)

data class LiveChannelGroup(
    val key: String,
    val addonId: String,
    val addonName: String,
    val addonLogo: String?,
    val title: String,
    val channels: List<LiveChannel>
)

data class LiveTvUiState(
    val loading: Boolean = false,
    val groups: List<LiveChannelGroup> = emptyList(),
    val queriedAddons: Int = 0,
    val failedAddons: Int = 0
) {
    val totalChannels: Int get() = groups.sumOf { it.channels.size }
}

// ---------------------------------------------------------------------------------------------
// Torrent streaming state
// ---------------------------------------------------------------------------------------------

enum class TorrentPhase { IDLE, CONNECTING, METADATA, BUFFERING, READY, ERROR }

data class TorrentStreamState(
    val phase: TorrentPhase = TorrentPhase.CONNECTING,
    val localUrl: String? = null,
    val fileName: String? = null,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val peers: Int = 0,
    val downloadRate: Long = 0L,
    val message: String? = null
) {
    val isReady: Boolean get() = phase == TorrentPhase.READY && localUrl != null
    val isError: Boolean get() = phase == TorrentPhase.ERROR
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

// ---------------------------------------------------------------------------------------------
// Stremio account (login + addon collection import)
// ---------------------------------------------------------------------------------------------

data class StremioSession(
    val email: String,
    val authKey: String,
    val importedAt: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("email", email)
        put("authKey", authKey)
        put("importedAt", importedAt)
    }

    companion object {
        fun fromJson(obj: JSONObject): StremioSession? {
            val authKey = obj.nullableString("authKey") ?: return null
            return StremioSession(
                email = obj.nullableString("email") ?: "",
                authKey = authKey,
                importedAt = obj.optLong("importedAt", 0L)
            )
        }
    }
}

data class StremioAccountAddon(
    val transportUrl: String,
    val name: String,
    val manifest: JSONObject?,
    val protected: Boolean
)

data class StremioImportSummary(
    val total: Int,
    val added: Int,
    val updated: Int,
    val failed: Int
)

class StremioAuthException(message: String, val code: Int? = null) : Exception(message)

/** A short-lived code + QR image for the "Sign in on another device" flow (link.stremio.com). */
data class StremioLinkCode(
    val code: String,
    val link: String,
    val qrImageUrl: String
)

data class StremioQrPoll(
    val authKey: String? = null,
    val pending: Boolean = false,
    val expired: Boolean = false,
    val error: String? = null
)

// ---------------------------------------------------------------------------------------------
// Language helpers
// ---------------------------------------------------------------------------------------------

/** Maps ISO 639-2/639-1 codes and full names used by subtitle addons to the canonical code. */
fun normalizeLanguageCode(raw: String): String = resolveLanguageCode(raw)

// ---------------------------------------------------------------------------------------------
// Small JSON helpers
// ---------------------------------------------------------------------------------------------

internal fun JSONArray.stringList(): List<String> {
    val result = ArrayList<String>(length())
    for (i in 0 until length()) {
        val value = optString(i).trim()
        if (value.isNotEmpty()) result += value
    }
    return result
}

internal fun JSONObject.optBooleanOrNull(key: String): Boolean? {
    if (!has(key) || isNull(key)) return null
    return optBoolean(key)
}

internal fun JSONObject.stringList(key: String): List<String> = optJSONArray(key)?.stringList() ?: emptyList()
