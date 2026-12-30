package com.cinetrail.tv.data

import android.content.Context
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Client for the Stremio addon protocol (also used by Nuvio):
 * manifest, catalog, meta, stream, subtitles and live TV resources.
 */
class AddonManager(context: Context) {

    private val appContext = context.applicationContext
    private val subtitleDir = File(appContext.cacheDir, "addon_subtitles").apply { mkdirs() }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(50, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // -----------------------------------------------------------------------------------------
    // Manifest / installation
    // -----------------------------------------------------------------------------------------

    suspend fun fetchManifest(inputUrl: String): StremioAddon {
        val manifestUrl = normalizeManifestUrl(inputUrl)
        val response = httpGet(manifestUrl, timeoutMs = 45_000L)
        return parseManifestJson(parseJsonObject(response.body), manifestUrl)
    }

    /** Builds an addon from an already fetched manifest object (also used for Stremio account imports). */
    fun parseManifestJson(json: JSONObject, manifestUrlInput: String): StremioAddon {
        val manifestUrl = normalizeManifestUrl(manifestUrlInput)
        val types = json.stringList("types")
        val resources = parseResources(json.optJSONArray("resources"), types)
        if (resources.isEmpty()) throw IOException("Manifest has no resources")
        if (types.isEmpty()) throw IOException("Manifest has no content types")
        val id = json.nullableString("id") ?: throw IOException("Manifest has no id")
        val name = json.nullableString("name") ?: id
        val catalogs = parseCatalogs(json.optJSONArray("catalogs"))
        val hints = json.optJSONObject("behaviorHints")?.let {
            AddonBehaviorHints(
                configurable = it.optBooleanOrNull("configurable"),
                configurationRequired = it.optBooleanOrNull("configurationRequired")
            )
        }
        return StremioAddon(
            id = id,
            name = name,
            version = json.nullableString("version") ?: "0.0.0",
            description = json.nullableString("description"),
            logo = json.nullableString("logo"),
            background = json.nullableString("background"),
            manifestUrl = manifestUrl,
            baseUrl = baseUrlFromManifest(manifestUrl),
            types = types,
            resources = resources,
            catalogs = catalogs,
            idPrefixes = json.stringList("idPrefixes"),
            behaviorHints = hints
        )
    }

    // -----------------------------------------------------------------------------------------
    // Stremio account API
    // -----------------------------------------------------------------------------------------

    suspend fun stremioLogin(email: String, password: String): StremioSession {
        val payload = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
        }
        val response = httpPostJson("https://api.strem.io/api/login", payload, timeoutMs = 30_000L)
        val result = response.optJSONObject("result")
        val authKey = result?.nullableString("authKey") ?: throw StremioAuthException("Stremio login failed")
        val userEmail = result.optJSONObject("user")?.nullableString("email") ?: email.trim()
        return StremioSession(email = userEmail, authKey = authKey)
    }

    suspend fun stremioAddonCollection(authKey: String): List<StremioAccountAddon> {
        val payload = JSONObject().apply {
            put("type", "AddonCollectionGet")
            put("authKey", authKey)
            put("update", true)
        }
        val response = httpPostJson("https://api.strem.io/api/addonCollectionGet", payload, timeoutMs = 45_000L)
        val addons = response.optJSONObject("result")?.optJSONArray("addons") ?: JSONArray()
        val result = ArrayList<StremioAccountAddon>(addons.length())
        for (i in 0 until addons.length()) {
            val obj = addons.optJSONObject(i) ?: continue
            val rawUrl = obj.nullableString("transportUrl") ?: continue
            if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true) && !rawUrl.startsWith("stremio://", true)) continue
            val normalized = normalizeManifestUrl(rawUrl)
            if (isLocalOrPrivateUrl(normalized)) continue
            val manifestObj = obj.optJSONObject("manifest")
            val name = manifestObj?.nullableString("name") ?: obj.nullableString("transportName") ?: normalized
            val isProtected = obj.optJSONObject("flags")?.optBoolean("protected", false) == true
            result += StremioAccountAddon(normalized, name, manifestObj, isProtected)
        }
        return result.distinctBy { it.transportUrl }
    }

    /** Step 1 of the QR login: ask link.stremio.com for a short code, approval link and QR image. */
    suspend fun stremioCreateLink(): StremioLinkCode {
        val json = httpGet(
            "https://link.stremio.com/api/v2/create?type=Create",
            timeoutMs = 20_000L,
            extraHeaders = mapOf(
                "Origin" to "https://web.stremio.com",
                "X-Requested-With" to "web.stremio.com"
            )
        ).let { parseJsonObject(it.body) }
        if (json.has("error") && !json.isNull("error")) {
            val error = json.opt("error")
            val message = (error as? JSONObject)?.nullableString("message") ?: "Stremio link error"
            throw IOException(message)
        }
        val result = json.optJSONObject("result")
        val code = result?.nullableString("code") ?: throw IOException("Stremio returned no link code")
        val link = result.nullableString("link") ?: "https://link.stremio.com/$code"
        val qr = result.nullableString("qrcode")
            ?: "https://link.stremio.com/qr?data=${URLEncoder.encode(link, "UTF-8")}"
        return StremioLinkCode(code = code, link = link, qrImageUrl = qr)
    }

    /** Step 2 of the QR login: poll until the user approves the code in Stremio. */
    suspend fun stremioPollLink(code: String): StremioQrPoll {
        val url = "https://link.stremio.com/api/v2/read?type=Read&code=${URLEncoder.encode(code, "UTF-8")}"
        return try {
            val json = parseJsonObject(
                httpGet(
                    url,
                    timeoutMs = 15_000L,
                    extraHeaders = mapOf(
                        "Origin" to "https://web.stremio.com",
                        "X-Requested-With" to "web.stremio.com"
                    )
                ).body
            )
            val authKey = json.optJSONObject("result")?.nullableString("authKey")
            if (!authKey.isNullOrBlank()) return StremioQrPoll(authKey = authKey)
            val error = json.optJSONObject("error")
            val errorCode = error?.optInt("code", -1) ?: -1
            when (errorCode) {
                101 -> StremioQrPoll(pending = true)
                404, 410 -> StremioQrPoll(expired = true)
                else -> {
                    val message = error?.nullableString("message").orEmpty()
                    if (message.contains("expired", ignoreCase = true)) StremioQrPoll(expired = true)
                    else if (error == null) StremioQrPoll(pending = true)
                    else StremioQrPoll(error = message.ifBlank { "Stremio link error $errorCode" })
                }
            }
        } catch (timeout: IOException) {
            if (timeout.message?.contains("timed out", ignoreCase = true) == true) StremioQrPoll(pending = true)
            else StremioQrPoll(error = timeout.message ?: "Network error")
        }
    }

    /** Fetches the account email after a QR login (optional; the login itself only returns authKey). */
    suspend fun stremioGetUserEmail(authKey: String): String? {
        return runCatching {
            val response = httpPostJson(
                "https://api.strem.io/api/getUser",
                JSONObject().apply {
                    put("type", "GetUser")
                    put("authKey", authKey)
                },
                timeoutMs = 15_000L
            )
            val result = response.optJSONObject("result")
            result?.optJSONObject("user")?.nullableString("email")
                ?: result?.nullableString("email")
                ?: result?.optJSONObject("user")?.optJSONObject("profile")?.nullableString("email")
        }.getOrNull()
    }

    suspend fun stremioLogout(authKey: String) {
        runCatching {
            httpPostJson(
                "https://api.strem.io/api/logout",
                JSONObject().apply {
                    put("type", "Logout")
                    put("authKey", authKey)
                },
                timeoutMs = 12_000L
            )
        }
    }

    private fun isLocalOrPrivateUrl(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        return host.isEmpty() || host == "localhost" || host.startsWith("127.") || host.startsWith("192.168.") ||
            host.startsWith("10.") || host.startsWith("172.16.") || host.startsWith("172.17.") || host.startsWith("172.18.") ||
            host.startsWith("172.19.") || host.startsWith("172.2") || host.startsWith("172.30.") || host.startsWith("172.31.")
    }

    private suspend fun httpPostJson(url: String, payload: JSONObject, timeoutMs: Long): JSONObject {
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Origin", "https://web.stremio.com")
            .header("Referer", "https://web.stremio.com/")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()
        val result = withContext(Dispatchers.IO) {
            try {
                withTimeout(timeoutMs) {
                    val call = client.newCall(request)
                    val response = call.await()
                    val text = response.use { it.body?.string().orEmpty() }
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    parseJsonObject(text)
                }
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                throw IOException("Request timed out")
            }
        }
        if (result.has("error") && !result.isNull("error")) {
            val error = result.opt("error")
            val message = when (error) {
                is JSONObject -> error.nullableString("message") ?: "Stremio error"
                else -> error?.toString() ?: "Stremio error"
            }
            val code = (error as? JSONObject)?.optInt("code", -1)?.takeIf { it >= 0 }
            throw StremioAuthException(message, code)
        }
        return result
    }

    fun normalizeManifestUrl(raw: String): String {
        var value = raw.trim()
        if (value.startsWith("stremio://", ignoreCase = true)) {
            value = "https://" + value.substring("stremio://".length)
        } else if (value.startsWith("stremio:", ignoreCase = true)) {
            value = "https://" + value.substringAfter("stremio:").trimStart('/')
        }
        if (!value.startsWith("http://", ignoreCase = true) && !value.startsWith("https://", ignoreCase = true)) {
            value = "https://$value"
        }
        val noQuery = value.substringBefore('?').substringBefore('#')
        return when {
            noQuery.endsWith("/manifest.json", ignoreCase = true) -> value
            noQuery.endsWith(".json", ignoreCase = true) -> value
            noQuery.endsWith("/") -> value + "manifest.json"
            else -> value.trimEnd('/') + "/manifest.json"
        }
    }

    fun baseUrlFromManifest(manifestUrl: String): String {
        val clean = manifestUrl.substringBefore('?').substringBefore('#').trimEnd('/')
        return when {
            clean.endsWith("/manifest.json", ignoreCase = true) -> clean.dropLast("/manifest.json".length)
            clean.endsWith(".json", ignoreCase = true) -> clean.substringBeforeLast('/')
            else -> clean
        }.trimEnd('/')
    }

    private fun parseResources(array: JSONArray?, manifestTypes: List<String>): List<AddonResource> {
        if (array == null) return emptyList()
        val result = ArrayList<AddonResource>()
        for (i in 0 until array.length()) {
            when (val raw = array.opt(i)) {
                is String -> {
                    if (raw.isNotBlank()) result += AddonResource(raw.trim().lowercase(), manifestTypes, null)
                }
                is JSONObject -> {
                    val name = raw.nullableString("name")?.lowercase() ?: continue
                    val types = raw.optJSONArray("types")?.stringList()?.takeIf { it.isNotEmpty() } ?: manifestTypes
                    val prefixes = raw.optJSONArray("idPrefixes")?.stringList()?.takeIf { it.isNotEmpty() }
                    result += AddonResource(name, types, prefixes)
                }
            }
        }
        return result.distinctBy { it.name + "|" + it.types.joinToString(",") }
    }

    private fun parseCatalogs(array: JSONArray?): List<AddonCatalogDescriptor> {
        if (array == null) return emptyList()
        val result = ArrayList<AddonCatalogDescriptor>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val type = obj.nullableString("type") ?: continue
            val id = obj.nullableString("id") ?: continue
            val name = obj.nullableString("name") ?: id
            val extras = StremioAddon.parseCatalogExtras(
                obj.optJSONArray("extra") ?: buildExtrasFromLegacy(obj)
            )
            result += AddonCatalogDescriptor(type = type, id = id, name = name, extra = extras)
        }
        return result
    }

    private fun buildExtrasFromLegacy(obj: JSONObject): JSONArray? {
        val supported = obj.optJSONArray("extraSupported")?.stringList() ?: return null
        val required = obj.optJSONArray("extraRequired")?.stringList()?.toSet().orEmpty()
        val arr = JSONArray()
        supported.forEach { name ->
            arr.put(JSONObject().apply {
                put("name", name)
                put("isRequired", name in required)
            })
        }
        return arr
    }

    // -----------------------------------------------------------------------------------------
    // Catalogs and metadata
    // -----------------------------------------------------------------------------------------

    suspend fun fetchCatalog(
        addon: StremioAddon,
        catalog: AddonCatalogDescriptor,
        extra: Map<String, String> = emptyMap(),
        timeoutMs: Long = 30_000L
    ): List<AddonMetaPreview> {
        val url = catalogUrl(addon, catalog, extra) ?: return emptyList()
        val json = parseJsonObject(httpGet(url, timeoutMs = timeoutMs).body)
        val metas = json.optJSONArray("metas") ?: return emptyList()
        val liveType = catalog.type == "tv" || catalog.type == "channel"
        val result = ArrayList<AddonMetaPreview>(metas.length())
        for (i in 0 until metas.length()) {
            val obj = metas.optJSONObject(i) ?: continue
            val preview = parseMetaPreview(obj, addon, catalog.id, liveType) ?: continue
            result += preview
        }
        return result
    }

    /**
     * Builds a Stremio catalog URL. Required extras (genre, skip, ...) are filled in from their
     * default/first option; search-only catalogs return null because there is no search screen.
     */
    fun catalogUrl(addon: StremioAddon, catalog: AddonCatalogDescriptor, extra: Map<String, String> = emptyMap()): String? {
        val values = LinkedHashMap<String, String>()
        values.putAll(extra)
        for (item in catalog.extra) {
            if (values.containsKey(item.name)) continue
            if (!item.isRequired) continue
            val fallback = when {
                item.name.equals("search", ignoreCase = true) -> return null
                item.name.equals("skip", ignoreCase = true) -> "0"
                else -> item.defaultValue ?: item.options?.firstOrNull() ?: return null
            }
            values[item.name] = fallback
        }
        val base = "${addon.baseUrl}/catalog/${encodeSegment(catalog.type)}/${encodeSegment(catalog.id)}"
        if (values.isEmpty()) return "$base.json"
        val extraPath = values.entries.joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, "UTF-8").replace("+", "%20")}"
        }
        return "$base/$extraPath.json"
    }

    suspend fun fetchMeta(addon: StremioAddon, type: String, id: String, timeoutMs: Long = 25_000L): AddonMetaDetails? {
        val url = "${addon.baseUrl}/meta/${encodeSegment(type)}/${encodeId(id)}.json"
        val json = runCatching { parseJsonObject(httpGet(url, timeoutMs = timeoutMs).body) }.getOrNull() ?: return null
        val meta = json.optJSONObject("meta") ?: return null
        val name = meta.nullableString("name") ?: return null
        val rating = parseRating(meta.opt("imdbRating"))
        val trailers = ArrayList<String>()
        meta.optJSONArray("trailerStreams")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.nullableString("ytId")?.let { trailers += it }
            }
        }
        if (trailers.isEmpty()) {
            meta.optJSONArray("trailers")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.nullableString("source")?.let { trailers += it }
                }
            }
        }
        return AddonMetaDetails(
            id = meta.nullableString("id") ?: id,
            type = meta.nullableString("type") ?: type,
            name = name,
            poster = meta.nullableString("poster"),
            background = meta.nullableString("background"),
            logo = meta.nullableString("logo"),
            description = meta.nullableString("description"),
            releaseInfo = meta.nullableString("releaseInfo") ?: meta.opt("releaseInfo")?.toString()?.takeIf { it != "null" }
                ?: meta.nullableString("year"),
            imdbRating = rating,
            genres = parseGenres(meta),
            runtime = meta.nullableString("runtime"),
            cast = meta.optJSONArray("cast")?.stringList() ?: emptyList(),
            director = meta.optJSONArray("director")?.stringList() ?: emptyList(),
            addonName = addon.name,
            trailerYtId = trailers.firstOrNull()
        )
    }

    private fun parseMetaPreview(
        obj: JSONObject,
        addon: StremioAddon,
        catalogId: String?,
        liveType: Boolean
    ): AddonMetaPreview? {
        val id = obj.nullableString("id") ?: return null
        val type = obj.nullableString("type") ?: if (liveType) "tv" else "movie"
        val name = obj.nullableString("name") ?: return null
        val inline = ArrayList<AddonStream>()
        obj.optJSONArray("streams")?.let { arr ->
            inline += parseStreamsArray(arr, addon, isLive = liveType)
        }
        return AddonMetaPreview(
            id = id,
            type = type,
            name = name,
            poster = obj.nullableString("poster") ?: obj.nullableString("logo"),
            posterShape = obj.nullableString("posterShape"),
            background = obj.nullableString("background"),
            logo = obj.nullableString("logo"),
            description = obj.nullableString("description"),
            releaseInfo = obj.nullableString("releaseInfo") ?: obj.nullableString("year"),
            imdbRating = obj.opt("imdbRating")?.toString()?.takeIf { it != "null" && it.isNotBlank() },
            genres = parseGenres(obj),
            addonId = addon.id,
            addonName = addon.name,
            addonLogo = addon.logo,
            catalogId = catalogId,
            inlineStreams = inline
        )
    }

    private fun parseGenres(obj: JSONObject): List<String> {
        obj.optJSONArray("genres")?.stringList()?.takeIf { it.isNotEmpty() }?.let { return it }
        obj.optJSONArray("genre")?.stringList()?.takeIf { it.isNotEmpty() }?.let { return it }
        return emptyList()
    }

    private fun parseRating(value: Any?): Double? = when (value) {
        is Number -> value.toDouble().takeIf { it > 0.0 }
        is String -> value.toDoubleOrNull()?.takeIf { it > 0.0 }
        else -> null
    }

    // -----------------------------------------------------------------------------------------
    // Streams
    // -----------------------------------------------------------------------------------------

    suspend fun fetchStreams(addon: StremioAddon, type: String, id: String, timeoutMs: Long = 30_000L): List<AddonStream> {
        val url = "${addon.baseUrl}/stream/${encodeSegment(type)}/${encodeId(id)}.json"
        val json = parseJsonObject(httpGet(url, timeoutMs = timeoutMs).body)
        val streams = json.optJSONArray("streams") ?: return emptyList()
        return parseStreamsArray(streams, addon, isLive = type == "tv" || type == "channel")
    }

    private fun parseStreamsArray(array: JSONArray, addon: StremioAddon, isLive: Boolean): List<AddonStream> {
        val result = ArrayList<AddonStream>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.nullableString("name")
            val title = obj.nullableString("title")
            val description = obj.nullableString("description")
            val url = obj.nullableString("url")
            val infoHash = obj.nullableString("infoHash")
            val ytId = obj.nullableString("ytId")
            val externalUrl = obj.nullableString("externalUrl")
            if (url.isNullOrBlank() && infoHash.isNullOrBlank() && ytId.isNullOrBlank() && externalUrl.isNullOrBlank()) continue
            val fileIdx = if (obj.has("fileIdx") && !obj.isNull("fileIdx")) obj.optInt("fileIdx", -1).takeIf { it >= 0 } else null
            val hintsObj = obj.optJSONObject("behaviorHints")
            val hints = hintsObj?.let {
                val proxy = it.optJSONObject("proxyHeaders")?.let { ph ->
                    StreamProxyHeaders(
                        request = ph.optJSONObject("request")?.let { req -> jsonObjectToStringMap(req) } ?: emptyMap(),
                        response = ph.optJSONObject("response")?.let { res -> jsonObjectToStringMap(res) } ?: emptyMap()
                    )
                }
                AddonStreamBehaviorHints(
                    filename = it.nullableString("filename"),
                    notWebReady = it.optBooleanOrNull("notWebReady"),
                    bingeGroup = it.nullableString("bingeGroup"),
                    videoHash = it.nullableString("videoHash"),
                    videoSize = if (it.has("videoSize") && !it.isNull("videoSize")) it.optLong("videoSize") else null,
                    proxyHeaders = proxy
                )
            }
            val sources = obj.optJSONArray("sources")?.stringList() ?: emptyList()
            val filename = hints?.filename
            val analysis = analyzeStream(addon.name, name, title, description, filename, isLive)
            result += AddonStream(
                addonId = addon.id,
                addonName = addon.name,
                addonLogo = addon.logo,
                name = name,
                title = title,
                description = description,
                url = url,
                infoHash = infoHash,
                fileIdx = fileIdx,
                ytId = ytId,
                externalUrl = externalUrl,
                behaviorHints = hints,
                sources = sources,
                qualityLabel = analysis.quality,
                sizeLabel = analysis.size,
                seeds = analysis.seeds,
                providerLabel = analysis.provider,
                isLive = isLive
            )
        }
        return result
    }

    private fun jsonObjectToStringMap(obj: JSONObject): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.optString(key)
            if (key.isNotBlank() && value.isNotBlank()) map[key] = value
        }
        return map
    }

    private data class StreamAnalysis(val quality: String, val size: String?, val seeds: Int?, val provider: String?)

    private fun analyzeStream(addonName: String, name: String?, title: String?, description: String?, filename: String?, isLive: Boolean): StreamAnalysis {
        val haystack = listOfNotNull(name, title, description, filename).joinToString(" ").uppercase()
        val quality = when {
            Regex("(2160P|\\b4K\\b|\\bUHD\\b)").containsMatchIn(haystack) -> "4K"
            Regex("1440P").containsMatchIn(haystack) -> "1440p"
            Regex("1080P").containsMatchIn(haystack) -> "1080p"
            Regex("720P").containsMatchIn(haystack) -> "720p"
            Regex("480P").containsMatchIn(haystack) -> "480p"
            Regex("\\bFHD\\b").containsMatchIn(haystack) -> "FHD"
            Regex("\\bHD\\b").containsMatchIn(haystack) -> "HD"
            Regex("\\bSD\\b").containsMatchIn(haystack) -> "SD"
            isLive -> "LIVE"
            else -> ""
        }
        val sizeText = listOfNotNull(title, description, filename).joinToString("\n")
        val size = Regex("(\\d+(?:[.,]\\d+)?)\\s*(TB|GB|MB)\\b", RegexOption.IGNORE_CASE)
            .find(sizeText)?.value?.replace(",", ".")?.uppercase()
        val seeds = Regex("[👤]\\s*(\\d+)").find(sizeText)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("(?i)seeds?\\s*[:•]?\\s*(\\d+)").find(sizeText)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val lastLine = title?.lineSequence()?.map { it.trim() }?.lastOrNull { it.isNotBlank() }
        val provider = lastLine?.let { line ->
            val idx = line.indexOf('⚙')
            if (idx >= 0) line.substring(idx + 1).trim().takeIf { it.length in 1..30 } else null
        }
        return StreamAnalysis(quality, size, seeds, provider)
    }

    // -----------------------------------------------------------------------------------------
    // Subtitles
    // -----------------------------------------------------------------------------------------

    suspend fun fetchSubtitles(addon: StremioAddon, type: String, id: String, timeoutMs: Long = 25_000L): List<AddonSubtitle> {
        val url = "${addon.baseUrl}/subtitles/${encodeSegment(type)}/${encodeId(id)}.json"
        val json = parseJsonObject(httpGet(url, timeoutMs = timeoutMs).body)
        val subtitles = json.optJSONArray("subtitles") ?: return emptyList()
        val result = ArrayList<AddonSubtitle>(subtitles.length())
        for (i in 0 until subtitles.length()) {
            val obj = subtitles.optJSONObject(i) ?: continue
            val subUrl = obj.nullableString("url") ?: continue
            val lang = obj.nullableString("lang") ?: "Unknown"
            val subId = obj.nullableString("id") ?: subUrl
            result += AddonSubtitle(
                id = "${addon.id}:$subId",
                url = subUrl,
                lang = lang,
                addonId = addon.id,
                addonName = addon.name,
                addonLogo = addon.logo,
                fileName = obj.nullableString("subtitleFileName"),
                releaseName = obj.nullableString("movieReleaseName") ?: obj.nullableString("releaseName"),
                encoding = obj.nullableString("SubEncoding") ?: obj.nullableString("encoding")
            )
        }
        return result.distinctBy { it.url }
    }

    /**
     * Downloads a subtitle, normalizes it to UTF-8 and stores it as .srt/.vtt for ExoPlayer.
     */
    suspend fun prepareSubtitle(subtitle: AddonSubtitle): PreparedSubtitle {
        val response = httpGet(subtitle.url, timeoutMs = 30_000L)
        val raw = response.bytes
        if (raw.isEmpty()) throw SubtitleFormatException("Empty subtitle")
        if (raw.size > 12 * 1024 * 1024) throw SubtitleFormatException("Subtitle is too large")
        val bytes = if (raw.size > 2 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()) {
            GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
        } else raw
        val text = decodeSubtitle(bytes).trimStart('\uFEFF', '\uFEFF', ' ', '\n', '\r', '\t')
        val lowerStart = text.take(400).uppercase()
        val (extension, mime, normalizedText) = when {
            lowerStart.startsWith("WEBVTT") -> Triple("vtt", "text/vtt", text)
            lowerStart.contains("[SCRIPT INFO]") || lowerStart.contains("DIALOGUE:") ->
                throw SubtitleFormatException("ASS/SSA subtitles are not supported")
            text.contains("-->") -> Triple("srt", "application/x-subrip", normalizeSrt(text))
            else -> throw SubtitleFormatException("Unknown subtitle format")
        }
        val digest = MessageDigest.getInstance("SHA-1").digest((subtitle.id + "|" + subtitle.url).toByteArray())
        val hash = digest.joinToString("") { "%02x".format(it) }
        val file = File(subtitleDir, "$hash.$extension")
        file.writeText(normalizedText, Charsets.UTF_8)
        return PreparedSubtitle(
            file = file,
            mimeType = mime,
            languageCode = subtitle.normalizedLang,
            label = subtitle.languageLabel
        )
    }

    private fun normalizeSrt(text: String): String {
        return text.replace("\r\n", "\n").replace('\r', '\n').trim() + "\n"
    }

    private fun decodeSubtitle(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1251"))
        }
    }

    // -----------------------------------------------------------------------------------------
    // HTTP plumbing
    // -----------------------------------------------------------------------------------------

    private data class HttpResult(val status: Int, val body: String, val bytes: ByteArray)

    private suspend fun httpGet(url: String, timeoutMs: Long, extraHeaders: Map<String, String> = emptyMap()): HttpResult {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "en-US,en;q=0.9,bg;q=0.8")
            .header("User-Agent", USER_AGENT)
        extraHeaders.forEach { (key, value) -> builder.header(key, value) }
        val request = builder.get().build()
        // OkHttp callbacks resume on the caller's dispatcher, so all socket reads (including the
        // response body) must happen on an IO thread, never on the Android main thread.
        return withContext(Dispatchers.IO) {
            try {
                withTimeout(timeoutMs) {
                    val call = client.newCall(request)
                    val response = call.await()
                    val bytes = response.use { it.body?.bytes() ?: ByteArray(0) }
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    HttpResult(response.code, bytes.toString(Charsets.UTF_8), bytes)
                }
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                throw IOException("Request timed out")
            }
        }
    }

    private fun parseJsonObject(text: String): JSONObject {
        return try {
            JSONObject(text)
        } catch (error: Exception) {
            throw IOException("Invalid JSON response", error)
        }
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun encodeId(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("%3A", ":")

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

        suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isCancelled) response.close() else continuation.resume(response)
                }
            })
        }
    }
}

data class RecommendedAddon(
    val key: String,
    val name: String,
    val descriptionBg: String,
    val descriptionEn: String,
    val manifestUrl: String,
    val resourcesLabel: String
)

val RECOMMENDED_ADDONS = listOf(
    RecommendedAddon(
        key = "cinemeta",
        name = "Cinemeta",
        descriptionBg = "Официалните каталози и метаданни на Stremio – Популярни, Топ оценени, по жанр и година.",
        descriptionEn = "Stremio's official catalogs and metadata – Popular, Top Rated, by genre and year.",
        manifestUrl = "https://v3-cinemeta.strem.io/manifest.json",
        resourcesLabel = "catalog • meta"
    ),
    RecommendedAddon(
        key = "opensubtitles",
        name = "OpenSubtitles v3",
        descriptionBg = "Субтитри на много езици, включително български и английски.",
        descriptionEn = "Subtitles in many languages, including Bulgarian and English.",
        manifestUrl = "https://opensubtitles-v3.strem.io/manifest.json",
        resourcesLabel = "subtitles"
    ),
    RecommendedAddon(
        key = "torrentio",
        name = "Torrentio",
        descriptionBg = "Торент потоци от популярни източници – 4K, 1080p, 720p. Плейърът има вграден торент двигател.",
        descriptionEn = "Torrent streams from popular sources – 4K, 1080p, 720p. The player has a built-in torrent engine.",
        manifestUrl = "https://torrentio.strem.fun/manifest.json",
        resourcesLabel = "stream • torrent"
    ),
    RecommendedAddon(
        key = "publicdomain",
        name = "Public Domain Movies",
        descriptionBg = "Общодостъпни филми с директни потоци – без торенти и без регистрация.",
        descriptionEn = "Public domain movies with direct streams – no torrents, no account.",
        manifestUrl = "https://caching.stremio.net/publicdomainmovies.now.sh/manifest.json",
        resourcesLabel = "catalog • direct stream"
    ),
    RecommendedAddon(
        key = "famelack",
        name = "Famelack Live TV",
        descriptionBg = "Български телевизии и световни канали на живо с EPG. Сървърът може да се събужда до 60 секунди.",
        descriptionEn = "Bulgarian TV and world live channels with EPG. The free server may take up to 60 seconds to wake up.",
        manifestUrl = "https://famelack-live-tv.onrender.com/manifest.json",
        resourcesLabel = "live TV"
    ),
    RecommendedAddon(
        key = "pluto",
        name = "Pluto TV",
        descriptionBg = "Безплатни канали на Pluto TV (основно английски).",
        descriptionEn = "Free Pluto TV channels (mostly English).",
        manifestUrl = "https://dev.nebulawp.org/stremio/pluto-tv-addon/manifest.json",
        resourcesLabel = "live TV"
    ),
    RecommendedAddon(
        key = "usatvnext",
        name = "USA TV Next",
        descriptionBg = "169 американски канала, статичен и бърз addon за Live TV.",
        descriptionEn = "169 US channels, a fast static Live TV addon.",
        manifestUrl = "https://raw.githubusercontent.com/yowmamasita/usa-tv-next/main/manifest.json",
        resourcesLabel = "live TV"
    )
)

/** Opens an external URL (YouTube/external streams) with the system player or browser. */
fun openExternalUrl(context: Context, url: String): Boolean {
    return try {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
