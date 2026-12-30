package com.cinetrail.tv

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cinetrail.tv.data.AddonCatalogDescriptor
import com.cinetrail.tv.data.AddonManager
import com.cinetrail.tv.data.AddonMetaDetails
import com.cinetrail.tv.data.AddonMetaPreview
import com.cinetrail.tv.data.AddonShelf
import com.cinetrail.tv.data.AddonShelvesState
import com.cinetrail.tv.data.AddonStream
import com.cinetrail.tv.data.AddonSubtitle
import com.cinetrail.tv.data.AppLanguage
import com.cinetrail.tv.data.AppSettings
import com.cinetrail.tv.data.LiveChannel
import com.cinetrail.tv.data.LiveChannelGroup
import com.cinetrail.tv.data.LiveTvUiState
import com.cinetrail.tv.data.PreparedSubtitle
import com.cinetrail.tv.data.RECOMMENDED_ADDONS
import com.cinetrail.tv.data.SettingsStore
import com.cinetrail.tv.data.StreamsUiState
import com.cinetrail.tv.data.StremioAddon
import com.cinetrail.tv.data.StremioImportSummary
import com.cinetrail.tv.data.StremioLinkCode
import com.cinetrail.tv.data.StremioQrPoll
import com.cinetrail.tv.data.StremioSession
import com.cinetrail.tv.data.TorrentStreamState
import com.cinetrail.tv.player.TorrentStreamer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * Profiles, settings, Stremio/Nuvio addons, aggregated catalogs, streams, subtitles and Live TV.
 */
class AddonViewModel(application: Application) : AndroidViewModel(application) {

    private val manager = AddonManager(application)
    private val settingsStore = SettingsStore(application)
    private val torrentStreamer = TorrentStreamer(application)
    private val addonsFile = File(application.filesDir, "cinetrail_addons.json")
    private val stremioSessionFile = File(application.filesDir, "cinetrail_stremio.json")

    val settings: StateFlow<AppSettings> = settingsStore.settings

    private val _stremioSession = MutableStateFlow(loadStremioSession())
    val stremioSession: StateFlow<StremioSession?> = _stremioSession.asStateFlow()

    private val _addons = MutableStateFlow(loadAddons())
    val addons: StateFlow<List<StremioAddon>> = _addons.asStateFlow()

    /** Installed addons that are enabled for the active profile. */
    val activeAddons: StateFlow<List<StremioAddon>> = combine(_addons, settings) { list, appSettings ->
        list.filter { addon -> addon.id !in appSettings.activeProfile.disabledAddonIds }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, _addons.value)

    private val _addonShelves = MutableStateFlow(AddonShelvesState())
    val addonShelves: StateFlow<AddonShelvesState> = _addonShelves.asStateFlow()

    private val _streams = MutableStateFlow(StreamsUiState())
    val streams: StateFlow<StreamsUiState> = _streams.asStateFlow()

    private val _liveTv = MutableStateFlow(LiveTvUiState())
    val liveTv: StateFlow<LiveTvUiState> = _liveTv.asStateFlow()

    val torrentState: StateFlow<TorrentStreamState> = torrentStreamer.state

    private var streamsJob: Job? = null
    private var liveJob: Job? = null
    private var streamsAddonSignature: String = ""
    private var streamsQueryKey: String = ""
    private var liveAddonSignature: String = ""

    init {
        // No addons are pre-installed: every user installs their own addons (by URL, from the
        // ready-made list in Settings, or by signing in to Stremio and importing them).
        // Rebuild the addon catalog shelves whenever installed/enabled addons change.
        viewModelScope.launch {
            activeAddons.collectLatest { list ->
                delay(650L)
                loadAddonShelves(list)
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Profiles & settings
    // -----------------------------------------------------------------------------------------

    fun addProfile(name: String) = settingsStore.addProfile(name)
    fun renameProfile(profileId: String, name: String) = settingsStore.renameProfile(profileId, name)
    fun deleteProfile(profileId: String) = settingsStore.deleteProfile(profileId)
    fun selectProfile(profileId: String) = settingsStore.selectProfile(profileId)
    fun setLanguage(language: AppLanguage) = settingsStore.setLanguage(language)
    fun setSubtitlePref(pref: String) = settingsStore.setSubtitlePref(pref)
    fun setSubtitleSize(code: String) = settingsStore.setSubtitleSize(code)
    fun setSubtitleColor(code: String) = settingsStore.setSubtitleColor(code)
    fun setSubtitleDelay(ms: Int) = settingsStore.setSubtitleDelay(ms)
    fun adjustSubtitleDelay(deltaMs: Int) = settingsStore.setSubtitleDelay(settingsStore.activeProfile().subtitleDelayMs + deltaMs)
    fun setAddonEnabled(addonId: String, enabled: Boolean) = settingsStore.setAddonEnabled(addonId, enabled)

    /** Debug-only helpers used by adb test intents. */
    fun debugStartTorrent(hash: String) = torrentStreamer.start(hash, null, emptyList())
    fun debugStopTorrent() = torrentStreamer.stop()

    // -----------------------------------------------------------------------------------------
    // Addon installation / removal
    // -----------------------------------------------------------------------------------------

    suspend fun installAddon(url: String): Result<StremioAddon> {
        val result = runCatching { manager.fetchManifest(url) }
        result.onSuccess { addon ->
            val updated = _addons.value.filterNot { it.id == addon.id } + addon
            updateAddons(updated)
            settingsStore.setAddonEnabled(addon.id, true)
        }.onFailure { error ->
            android.util.Log.w("CineTrailAddons", "Failed to install addon from $url", error)
        }
        return result
    }

    fun removeAddon(addonId: String) {
        updateAddons(_addons.value.filterNot { it.id == addonId })
        settingsStore.forgetAddon(addonId)
    }

    suspend fun installRecommended(presetKey: String): Result<StremioAddon> {
        val preset = RECOMMENDED_ADDONS.firstOrNull { it.key == presetKey }
            ?: return Result.failure(IllegalArgumentException("Unknown addon preset"))
        return installAddon(preset.manifestUrl)
    }

    // -----------------------------------------------------------------------------------------
    // Stremio account login + importing the addons of the given Stremio profile
    // -----------------------------------------------------------------------------------------

    suspend fun stremioCreateQrLink(): Result<StremioLinkCode> =
        runCatching { manager.stremioCreateLink() }

    suspend fun stremioPollQrLink(code: String): StremioQrPoll = manager.stremioPollLink(code)

    /** Saves the session after the QR code was approved in Stremio and resolves the account email. */
    suspend fun stremioCompleteQrLogin(authKey: String): StremioSession {
        val email = manager.stremioGetUserEmail(authKey)?.takeIf { it.isNotBlank() } ?: "Stremio"
        val session = StremioSession(email = email, authKey = authKey)
        _stremioSession.value = session
        saveStremioSession(session)
        return session
    }

    suspend fun stremioLogin(email: String, password: String): Result<StremioSession> {
        val result = runCatching { manager.stremioLogin(email, password) }
        result.onSuccess { session ->
            _stremioSession.value = session
            saveStremioSession(session)
        }
        return result
    }

    suspend fun stremioImportAddons(): Result<StremioImportSummary> {
        val session = _stremioSession.value
            ?: return Result.failure(IllegalStateException("Not signed in to Stremio"))
        val collection = runCatching { manager.stremioAddonCollection(session.authKey) }
        val descriptors = collection.getOrElse { return Result.failure(it) }
        val current = _addons.value.toMutableList()
        var added = 0
        var updated = 0
        var failed = 0
        val importedIds = ArrayList<String>()
        for (descriptor in descriptors) {
            // The collection normally embeds the manifest; fetch it only when it is missing or invalid.
            val embeddedAddon = descriptor.manifest?.let { manifest ->
                runCatching { manager.parseManifestJson(manifest, descriptor.transportUrl) }.getOrNull()
            }
            val addon = embeddedAddon ?: runCatching { manager.fetchManifest(descriptor.transportUrl) }.getOrNull()
            if (addon == null) {
                failed++
                continue
            }
            val existingIndex = current.indexOfFirst { it.id == addon.id || it.manifestUrl == addon.manifestUrl }
            if (existingIndex >= 0) {
                current[existingIndex] = addon
                updated++
            } else {
                current += addon
                added++
            }
            importedIds += addon.id
        }
        if (added > 0 || updated > 0) {
            updateAddons(current)
            // Imported addons are enabled in the active profile (other profiles keep their own switches).
            importedIds.forEach { id -> settingsStore.setAddonEnabled(id, true) }
        }
        val updatedSession = session.copy(importedAt = System.currentTimeMillis())
        _stremioSession.value = updatedSession
        saveStremioSession(updatedSession)
        return Result.success(StremioImportSummary(total = descriptors.size, added = added, updated = updated, failed = failed))
    }

    suspend fun stremioLogout() {
        val session = _stremioSession.value
        _stremioSession.value = null
        runCatching { stremioSessionFile.delete() }
        if (session != null) manager.stremioLogout(session.authKey)
    }

    private fun loadStremioSession(): StremioSession? {
        if (!stremioSessionFile.exists()) return null
        return try {
            StremioSession.fromJson(org.json.JSONObject(stremioSessionFile.readText()))
        } catch (_: Exception) {
            null
        }
    }

    private fun saveStremioSession(session: StremioSession) {
        try {
            stremioSessionFile.writeText(session.toJson().toString())
        } catch (_: Exception) {
            // Session remains valid for this run even if the file cannot be written.
        }
    }

    private fun updateAddons(list: List<StremioAddon>) {
        _addons.value = list
        saveAddons(list)
    }

    private fun loadAddons(): List<StremioAddon> {
        if (!addonsFile.exists()) return emptyList()
        return try {
            val array = JSONArray(addonsFile.readText())
            val result = ArrayList<StremioAddon>(array.length())
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { StremioAddon.fromJson(it) }?.let { result += it }
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAddons(list: List<StremioAddon>) {
        try {
            val array = JSONArray()
            list.forEach { array.put(it.toJson()) }
            val temp = File(addonsFile.parentFile, "cinetrail_addons.tmp")
            temp.writeText(array.toString())
            if (!temp.renameTo(addonsFile)) {
                addonsFile.writeText(array.toString())
                temp.delete()
            }
        } catch (_: Exception) {
            // Non-fatal: addons remain active for this session.
        }
    }

    // -----------------------------------------------------------------------------------------
    // Addon catalogs (Plex/Stremio style shelves in the Library)
    // -----------------------------------------------------------------------------------------

    fun refreshAddonShelves() {
        viewModelScope.launch { loadAddonShelves(activeAddons.value) }
    }

    private suspend fun loadAddonShelves(addons: List<StremioAddon>) {
        val catalogPairs = addons.flatMap { addon ->
            addon.catalogs
                .filter { it.type == "movie" && !it.searchOnly }
                .map { addon to it }
        }
        if (catalogPairs.isEmpty()) {
            _addonShelves.value = AddonShelvesState()
            return
        }
        _addonShelves.value = AddonShelvesState(loading = true, shelves = _addonShelves.value.shelves)
        val results = coroutineScope {
            catalogPairs.map { (addon, catalog) ->
                async {
                    val result = runCatching { manager.fetchCatalog(addon, catalog, timeoutMs = 28_000L) }
                    Triple(addon, catalog, result)
                }
            }.awaitAll()
        }
        val shelves = ArrayList<AddonShelf>()
        val errors = ArrayList<String>()
        for ((addon, catalog, result) in results) {
            result.onSuccess { items ->
                if (items.isNotEmpty()) {
                    shelves += AddonShelf(
                        key = "addon:${addon.id}:${catalog.type}:${catalog.id}",
                        addonId = addon.id,
                        addonName = addon.name,
                        addonLogo = addon.logo,
                        title = catalog.name,
                        subtitle = "${addon.name}  •  ${items.size}",
                        items = items.take(80)
                    )
                }
            }.onFailure { error ->
                errors += "${addon.name} / ${catalog.name}: ${error.message ?: "error"}"
            }
        }
        _addonShelves.value = AddonShelvesState(loading = false, shelves = shelves, errors = errors)
    }

    // -----------------------------------------------------------------------------------------
    // Metadata for addon catalog items
    // -----------------------------------------------------------------------------------------

    suspend fun loadMeta(preview: AddonMetaPreview): AddonMetaDetails? {
        val candidates = activeAddons.value
            .filter { it.supports("meta", preview.type, preview.id) }
            .sortedBy { if (it.id == preview.addonId) 0 else 1 }
        if (candidates.isEmpty()) return null
        return coroutineScope {
            val results = candidates.map { addon ->
                async { runCatching { manager.fetchMeta(addon, preview.type, preview.id, timeoutMs = 22_000L) }.getOrNull() }
            }.awaitAll()
            results.firstOrNull { it != null }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Streams
    // -----------------------------------------------------------------------------------------

    fun loadStreams(type: String, id: String, force: Boolean = false) {
        val key = "$type:$id"
        val signature = activeAddons.value.joinToString(",") { it.id }
        if (!force && _streams.value.key == key && streamsQueryKey == key && streamsAddonSignature == signature) return
        streamsJob?.cancel()
        val addons = activeAddons.value.filter { it.supports("stream", type, id) }
        streamsQueryKey = key
        streamsAddonSignature = signature
        _streams.value = StreamsUiState(key = key, loading = true, queriedAddons = addons.size)
        if (addons.isEmpty()) {
            _streams.value = StreamsUiState(key = key, loading = false, queriedAddons = 0)
            return
        }
        streamsJob = viewModelScope.launch {
            val results = coroutineScope {
                addons.map { addon ->
                    async {
                        val result = runCatching { manager.fetchStreams(addon, type, id, timeoutMs = 35_000L) }
                        addon to result
                    }
                }.awaitAll()
            }
            val all = ArrayList<AddonStream>()
            var failed = 0
            for ((_, result) in results) {
                result.onSuccess { all += it }.onFailure { failed++ }
            }
            val sorted = all
                .filter { it.playable }
                .distinctBy { it.stableKey() }
                .sortedWith(
                    compareBy<AddonStream> { it.sortRank }
                        .thenBy { it.qualityOrder }
                        .thenByDescending { it.seeds ?: -1 }
                        .thenByDescending { it.directUrl != null }
                )
            _streams.value = StreamsUiState(
                key = key,
                loading = false,
                streams = sorted,
                queriedAddons = addons.size,
                failedAddons = failed
            )
        }
    }

    // -----------------------------------------------------------------------------------------
    // Subtitles
    // -----------------------------------------------------------------------------------------

    suspend fun fetchSubtitles(type: String, id: String): List<AddonSubtitle> {
        val addons = activeAddons.value.filter { it.supports("subtitles", type, id) }
        if (addons.isEmpty()) return emptyList()
        return coroutineScope {
            addons.map { addon ->
                async {
                    runCatching { manager.fetchSubtitles(addon, type, id, timeoutMs = 22_000L) }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().distinctBy { it.url }
        }
    }

    suspend fun prepareSubtitle(subtitle: AddonSubtitle): PreparedSubtitle =
        withContext(Dispatchers.IO) { manager.prepareSubtitle(subtitle) }

    // -----------------------------------------------------------------------------------------
    // Live TV addons
    // -----------------------------------------------------------------------------------------

    fun loadLiveTv(force: Boolean = false) {
        val signature = activeAddons.value.joinToString(",") { it.id }
        if (!force && signature == liveAddonSignature && (liveJob?.isActive == true || _liveTv.value.queriedAddons > 0)) return
        liveJob?.cancel()
        liveAddonSignature = signature
        liveJob = viewModelScope.launch {
            val addons = activeAddons.value
            val catalogPairs = addons.flatMap { addon ->
                addon.catalogs
                    .filter { (it.type == "tv" || it.type == "channel") && !it.searchOnly }
                    .map { addon to it }
            }
            if (catalogPairs.isEmpty()) {
                _liveTv.value = LiveTvUiState(loading = false, queriedAddons = 0)
                return@launch
            }
            val previous = _liveTv.value
            _liveTv.value = previous.copy(loading = true, queriedAddons = addons.size, failedAddons = 0)
            val results = coroutineScope {
                catalogPairs.map { (addon, catalog) ->
                    async {
                        val result = runCatching { manager.fetchCatalog(addon, catalog, timeoutMs = 75_000L) }
                        Triple(addon, catalog, result)
                    }
                }.awaitAll()
            }
            val groups = ArrayList<LiveChannelGroup>()
            var failed = 0
            for ((addon, catalog, result) in results) {
                result.onSuccess { previews ->
                    val channels = previews.map { preview ->
                        LiveChannel(
                            id = preview.id,
                            type = preview.type,
                            name = preview.name,
                            poster = preview.poster,
                            logo = preview.logo,
                            genres = preview.genres,
                            description = preview.description,
                            releaseInfo = preview.releaseInfo,
                            addonId = addon.id,
                            addonName = addon.name,
                            addonLogo = addon.logo,
                            catalogId = catalog.id,
                            inlineStreams = preview.inlineStreams
                        )
                    }
                    if (channels.isNotEmpty()) {
                        groups += LiveChannelGroup(
                            key = "live:${addon.id}:${catalog.type}:${catalog.id}",
                            addonId = addon.id,
                            addonName = addon.name,
                            addonLogo = addon.logo,
                            title = catalog.name,
                            channels = channels
                        )
                    }
                }.onFailure { failed++ }
            }
            _liveTv.value = LiveTvUiState(
                loading = false,
                groups = groups,
                queriedAddons = addons.size,
                failedAddons = failed
            )
        }
    }

    suspend fun resolveLiveStreams(channel: LiveChannel): List<AddonStream> {
        if (channel.inlineStreams.isNotEmpty()) {
            return channel.inlineStreams.filter { it.playable }.sortedWith(
                compareBy<AddonStream> { it.sortRank }.thenBy { liveQualityOrder(it) }
            )
        }
        val addons = activeAddons.value.filter { it.supports("stream", channel.type, channel.id) }
        if (addons.isEmpty()) return emptyList()
        val streams = coroutineScope {
            addons.map { addon ->
                async {
                    runCatching { manager.fetchStreams(addon, channel.type, channel.id, timeoutMs = 30_000L) }
                        .getOrDefault(emptyList())
                        .map { stream -> if (stream.addonName.isBlank()) stream.copy(addonName = addon.name) else stream }
                }
            }.awaitAll().flatten()
        }
        return streams.filter { it.playable }.distinctBy { it.stableKey() }.sortedWith(
            compareBy<AddonStream> { it.sortRank }.thenBy { liveQualityOrder(it) }
        )
    }

    private fun liveQualityOrder(stream: AddonStream): Int = when (stream.qualityLabel.uppercase()) {
        "FHD" -> 0
        "HD" -> 1
        "4K" -> 2
        "1080P" -> 3
        "720P" -> 4
        "SD" -> 5
        else -> 6
    }

    // -----------------------------------------------------------------------------------------
    // Torrent streaming
    // -----------------------------------------------------------------------------------------

    fun startTorrent(stream: AddonStream) {
        val hash = stream.effectiveInfoHash
        if (hash.isNullOrBlank()) {
            torrentStreamer.stop()
            return
        }
        torrentStreamer.start(hash, stream.fileIdx, stream.trackers)
    }

    fun stopTorrent() = torrentStreamer.stop()

    override fun onCleared() {
        super.onCleared()
        torrentStreamer.stop()
    }
}
