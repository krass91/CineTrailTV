package com.cinetrail.tv.ui

import android.content.Intent
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cinetrail.tv.AddonViewModel
import com.cinetrail.tv.data.AddonSubtitle
import com.cinetrail.tv.data.PreparedSubtitle
import com.cinetrail.tv.data.SubtitleFormatException
import com.cinetrail.tv.data.TorrentPhase
import com.cinetrail.tv.data.findSubtitleColor
import com.cinetrail.tv.data.findSubtitleSize
import com.cinetrail.tv.data.formatSubtitleDelay
import com.cinetrail.tv.data.languageDisplayName
import com.cinetrail.tv.data.resolveLanguageCode
import com.cinetrail.tv.player.CineRenderersFactory
import com.cinetrail.tv.player.ExternalPlaybackService
import com.cinetrail.tv.util.ExternalPlayerApp
import com.cinetrail.tv.util.ExternalPlayers
import com.cinetrail.tv.util.SubtitleCue
import com.cinetrail.tv.util.parseSubtitleCues
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.style.TextAlign

private const val P_ACTION_NONE = -1
private const val P_ACTION_PLAY = 0
private const val P_ACTION_REWIND = 1
private const val P_ACTION_FORWARD = 2
private const val P_ACTION_VOL_DOWN = 3
private const val P_ACTION_VOL_UP = 4
private const val P_ACTION_AUDIO = 5
private const val P_ACTION_SUBS = 6
private const val P_ACTION_SPEED = 7
private const val P_ACTION_BACK = 8
private const val P_ACTION_MUTE = 9
private const val P_ACTION_EXTERNAL = 10

private const val SEEK_STEP_MS = 10_000L
private const val VOLUME_STEP = 0.1f
private const val SUBTITLE_DELAY_STEP_MS = 250

private data class AudioTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val shortLabel: String,
    val selected: Boolean,
    val signature: String
)

private val PLAYBACK_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** Stable id of the side-loaded addon subtitle track so it can be explicitly selected. */
private const val SUBTITLE_TRACK_ID = "cinetrail-external-subtitle"

@Composable
fun StreamPlayerScreen(
    viewModel: AddonViewModel,
    request: StreamPlayRequest,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val torrentState by viewModel.torrentState.collectAsStateWithLifecycle()
    val preferredSubtitle = settings.preferredSubtitleLanguage()
    val activeProfile = settings.activeProfile
    val subtitleSizeOption = findSubtitleSize(activeProfile.subtitleSize)
    val subtitleColorValue = Color(findSubtitleColor(activeProfile.subtitleColor).argb)
    val subtitleDelayMs = activeProfile.subtitleDelayMs

    val isTorrent = request.stream.isTorrent
    val directUrl = request.stream.directUrl
    val fileNameHint = request.stream.behaviorHints?.filename
    val requestKey = remember(request.addonName, request.mediaId) { "${request.mediaId}:${request.stream.stableKey()}" }

    val renderersFactory = remember { CineRenderersFactory(context) }
    val dataSourceFactory = remember(requestKey) {
        val headers = request.stream.behaviorHints?.proxyHeaders?.request.orEmpty()
            .filterKeys { !it.equals("Range", ignoreCase = true) }
        DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
            // P2P streams can pause for a long time while peers are slow or reconnect. The local
            // 127.0.0.1 server keeps the socket open and resumes when data arrives, so the player
            // must never give up early with an IO timeout - it just keeps buffering. Direct addon
            // URLs stay snappy.
            .setConnectTimeoutMs(if (isTorrent) 30_000 else 15_000)
            .setReadTimeoutMs(if (isTorrent) 12 * 60 * 60 * 1000 else 30_000)
    }
    val mediaSourceFactory = remember(dataSourceFactory) {
        DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory)
    }
    val loadControl = remember {
        // Start playback as soon as a small buffer is ready and resume quickly after a stall,
        // while still buffering up to a minute ahead on healthy torrent swarms.
        DefaultLoadControl.Builder()
            // Start as soon as ~1.5 s is buffered, keep up to a minute ahead, and after a P2P
            // stall wait for a slightly larger cushion before resuming so it doesn't stutter.
            .setBufferDurationsMs(15_000, 60_000, 1_500, 5_000)
            .build()
    }
    val exo = remember {
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                setWakeMode(C.WAKE_MODE_LOCAL)
                setHandleAudioBecomingNoisy(true)
                playWhenReady = true
            }
    }

    var torrentStarted by remember { mutableStateOf(false) }
    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var isPlaying by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var autoRetryCount by remember { mutableIntStateOf(0) }

    var overlayVisible by remember { mutableStateOf(true) }
    var focusedAction by remember { mutableIntStateOf(P_ACTION_NONE) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }

    var rawSubtitles by remember { mutableStateOf<List<AddonSubtitle>>(emptyList()) }
    var subtitlesLoaded by remember { mutableStateOf(false) }
    var subtitlesLoading by remember { mutableStateOf(false) }
    var subtitleSwitching by remember { mutableStateOf(false) }
    var subtitleError by remember { mutableStateOf<String?>(null) }
    var selectedSubtitleId by remember { mutableStateOf<String?>(null) }
    var preparedSubtitle by remember { mutableStateOf<PreparedSubtitle?>(null) }
    var subtitlePanelVisible by remember { mutableStateOf(false) }
    var subtitlePanelIndex by remember { mutableIntStateOf(0) }
    var subtitleCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }

    var audioOptions by remember { mutableStateOf<List<AudioTrackOption>>(emptyList()) }
    var audioAuto by remember { mutableStateOf(true) }
    var selectedAudioSignature by remember { mutableStateOf<String?>(null) }
    var audioPanelVisible by remember { mutableStateOf(false) }
    var audioPanelIndex by remember { mutableIntStateOf(0) }
    var volume by remember { mutableFloatStateOf(1f) }
    var muted by remember { mutableStateOf(false) }
    var muteRestoreVolume by remember { mutableFloatStateOf(1f) }
    var speed by remember { mutableFloatStateOf(1f) }
    var externalPanelVisible by remember { mutableStateOf(false) }
    var externalPlayers by remember { mutableStateOf<List<ExternalPlayerApp>>(emptyList()) }
    var externalPanelIndex by remember { mutableIntStateOf(0) }

    // Full Stremio-style control set: seek, play/pause, volume, mute, audio tracks, subtitles,
    // speed and opening the stream in an external player (Kodi, VLC, MX Player, ...).
    val availableActions: List<Int> = buildList {
        if (!request.isLive) add(P_ACTION_REWIND)
        add(P_ACTION_PLAY)
        if (!request.isLive) add(P_ACTION_FORWARD)
        add(P_ACTION_VOL_DOWN)
        add(P_ACTION_VOL_UP)
        add(P_ACTION_MUTE)
        add(P_ACTION_AUDIO)
        if (!request.isLive) add(P_ACTION_SUBS)
        if (!request.isLive) add(P_ACTION_SPEED)
        add(P_ACTION_EXTERNAL)
        add(P_ACTION_BACK)
    }
    val selectedAudioShort: String? = audioOptions.firstOrNull { it.selected }?.shortLabel

    val rootFocus = remember { FocusRequester() }
    val subtitleListState = rememberLazyListState()

    val curatedSubtitles = remember(rawSubtitles, preferredSubtitle, requestKey) {
        curateSubtitles(rawSubtitles, preferredSubtitle, fileNameHint ?: request.stream.title)
    }
    val subtitleChoices: List<AddonSubtitle?> = remember(curatedSubtitles) { listOf<AddonSubtitle?>(null) + curatedSubtitles }
    val selectedSubtitle = curatedSubtitles.firstOrNull { it.id == selectedSubtitleId }

    val torrentReady = isTorrent && torrentStarted && torrentState.phase == TorrentPhase.READY && torrentState.localUrl != null
    val effectiveUri: String? = when {
        !isTorrent -> directUrl
        torrentReady -> torrentState.localUrl
        else -> null
    }
    val torrentError = isTorrent && torrentStarted && torrentState.phase == TorrentPhase.ERROR
    val fatalError: String? = when {
        !isTorrent && directUrl == null -> s.t("Потокът няма валиден URL адрес.", "This stream has no valid URL.")
        torrentError -> s.t(
            "Торентът не можа да стартира: ${torrentState.message ?: "няма връзка с пиъри"}",
            "The torrent could not start: ${torrentState.message ?: "no peers reachable"}"
        )
        playbackError != null -> {
            val code = playbackError.orEmpty()
            val codecProblem = code.contains("DECOD", ignoreCase = true) || code.contains("FORMAT", ignoreCase = true)
            val connectionProblem = code.contains("IO_", ignoreCase = true) || code.contains("TIMEOUT", ignoreCase = true)
            if (codecProblem) {
                s.t(
                    "Устройството не поддържа видео кодека на този поток (най-често HEVC/x265 10-bit или AV1). Върни се със BACK и избери поток с H.264 / x264.",
                    "This device cannot decode the video codec of this stream (usually HEVC/x265 10-bit or AV1). Go BACK and pick an H.264 / x264 stream."
                )
            } else if (connectionProblem && isTorrent) {
                s.t(
                    "Връзката с торент потока прекъсна (няма данни от пиърите). Натисни OK за нов опит или BACK за друг източник.",
                    "The torrent stream connection dropped (no data from peers). Press OK to retry or BACK for another source."
                )
            } else {
                s.t(
                    "Потокът не можа да се възпроизведе (${code.ifBlank { "грешка" }}).",
                    "The stream could not be played (${code.ifBlank { "error" }})."
                )
            }
        }
        else -> null
    }
    val waitingForTorrent = isTorrent && effectiveUri == null && !torrentError

    // ------------------------------------------------------------------ torrent lifecycle
    LaunchedEffect(requestKey) {
        autoRetryCount = 0
        audioOptions = emptyList()
        audioAuto = true
        selectedAudioSignature = null
        audioPanelVisible = false
        subtitlePanelVisible = false
        speed = 1f
        exo.setPlaybackSpeed(1f)
        subtitleCues = emptyList()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        if (isTorrent) {
            torrentStarted = false
            viewModel.startTorrent(request.stream)
            torrentStarted = true
        } else {
            viewModel.stopTorrent()
            torrentStarted = true
        }
    }
    DisposableEffect(requestKey) {
        onDispose { viewModel.stopTorrent() }
    }

    // ------------------------------------------------------------------ subtitles
    suspend fun loadSubtitles(auto: Boolean) {
        if (request.isLive || subtitlesLoaded || subtitlesLoading) return
        subtitlesLoading = true
        subtitleError = null
        val result = try {
            Result.success(viewModel.fetchSubtitles(request.mediaType, request.mediaId))
        } catch (cancel: CancellationException) {
            subtitlesLoading = false
            throw cancel
        } catch (error: Exception) {
            Result.failure(error)
        }
        subtitlesLoading = false
        subtitlesLoaded = true
        result.onSuccess { list ->
            rawSubtitles = list
            if (auto && preferredSubtitle != null && selectedSubtitleId == null) {
                val best = curateSubtitles(list, preferredSubtitle, fileNameHint ?: request.stream.title)
                    .firstOrNull { it.normalizedLang == preferredSubtitle }
                if (best != null) {
                    val prep = runCatching { viewModel.prepareSubtitle(best) }.getOrNull()
                    if (prep != null) {
                        preparedSubtitle = prep
                        selectedSubtitleId = best.id
                    }
                }
            }
        }.onFailure { error ->
            subtitleError = error.message
        }
    }

    LaunchedEffect(requestKey) {
        if (!request.isLive && preferredSubtitle != null) loadSubtitles(auto = true)
    }

    // ------------------------------------------------------------------ media loading
    LaunchedEffect(effectiveUri, reloadNonce) {
        val uri = effectiveUri ?: return@LaunchedEffect
        val builder = MediaItem.Builder().setUri(uri)
        if (isTorrent) {
            val mime = mimeFromFileName(torrentState.fileName ?: fileNameHint)
            if (mime != null) builder.setMimeType(mime)
        }
        // Subtitles are rendered by our own overlay (SubtitleCues + Compose Text) instead of
        // ExoPlayer's text renderer. This makes them locale-independent, fully styleable
        // (font size / colour) and allows live sync offset adjustment without reloading the video.
        val startAt = if (exo.currentMediaItem != null) exo.currentPosition.coerceAtLeast(0L) else 0L
        exo.setMediaItem(builder.build(), startAt)
        exo.prepare()
        exo.playWhenReady = true
    }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(newState: Int) {
                playbackState = newState
                ended = newState == Player.STATE_ENDED
                if (newState == Player.STATE_READY) playbackError = null
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                val options = ArrayList<AudioTrackOption>()
                var audioGroupIndex = 0
                tracks.groups.forEach { group ->
                    if (group.type == C.TRACK_TYPE_AUDIO) {
                        for (ti in 0 until group.length) {
                            val format = group.getTrackFormat(ti)
                            options.add(
                                AudioTrackOption(
                                    groupIndex = audioGroupIndex,
                                    trackIndex = ti,
                                    label = audioTrackLabel(format, options.size),
                                    shortLabel = audioTrackShortLabel(format, options.size),
                                    selected = group.isTrackSelected(ti),
                                    signature = "${format.language}|${format.sampleMimeType}|${format.label}|${format.channelCount}|$ti|${options.size}"
                                )
                            )
                        }
                        audioGroupIndex++
                    }
                }
                audioOptions = options
                // Embedded MKV text tracks stay hidden; addon subtitles are drawn by our overlay.
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                if (textGroups.any { g -> (0 until g.length).any { g.isTrackSelected(it) } }) {
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .build()
                }
                // Re-apply the chosen audio track after a silent reconnect / seek if the player
                // fell back to the automatic selection.
                if (!audioAuto) {
                    val wanted = selectedAudioSignature
                    val match = options.firstOrNull { it.signature == wanted }
                    if (match != null && !match.selected) {
                        val groups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                        groups.getOrNull(match.groupIndex)?.let { g ->
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, match.trackIndex))
                                .build()
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val codecProblem = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    error.errorCodeName.contains("DECOD", ignoreCase = true) ||
                    error.errorCodeName.contains("FORMAT", ignoreCase = true)
                if (isTorrent && !codecProblem) {
                    // P2P stream hiccup (peer drop, temporary stall, corrupted read while a piece
                    // was still being flushed): never stop with an error screen - transparently
                    // reconnect the local stream and keep the buffering indicator until data flows.
                    autoRetryCount++
                    playbackError = null
                    scope.launch {
                        val waitMs = when {
                            autoRetryCount <= 3 -> 500L
                            autoRetryCount <= 8 -> 1_500L
                            else -> 3_000L
                        }
                        delay(waitMs)
                        reloadNonce++
                    }
                    return
                }
                playbackError = error.errorCodeName
                overlayVisible = true
                focusedAction = P_ACTION_NONE
                interactionTick++
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }

    DisposableEffect(lifecycleOwner, exo) {
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = exo.playWhenReady
                    exo.pause()
                }
                Lifecycle.Event.ON_START -> {
                    // Returning from an external player: clear the keep-alive notification.
                    runCatching { context.stopService(Intent(context, ExternalPlaybackService::class.java)) }
                    if (resumeOnStart) {
                        exo.play()
                        resumeOnStart = false
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(effectiveUri, playbackState) {
        if (effectiveUri == null) return@LaunchedEffect
        while (playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED) {
            positionMs = exo.currentPosition.coerceAtLeast(0L)
            val d = exo.duration
            if (d != C.TIME_UNSET && d > 0L) durationMs = d
            // 100 ms tick keeps the custom subtitle overlay tightly in sync with playback.
            delay(100L)
        }
    }

    LaunchedEffect(effectiveUri) {
        positionMs = 0L
        durationMs = 0L
    }

    // Parse the prepared SRT/VTT once; the overlay then shows the right cue for the current
    // playback position, shifted by the user's subtitle delay.
    LaunchedEffect(preparedSubtitle?.file?.absolutePath, preparedSubtitle?.mimeType) {
        val sub = preparedSubtitle
        subtitleCues = if (sub == null) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    if (!sub.file.exists()) return@runCatching emptyList()
                    parseSubtitleCues(sub.file.readText(Charsets.UTF_8), vtt = sub.mimeType == MimeTypes.TEXT_VTT)
                }.getOrDefault(emptyList())
            }.also { cues ->
                android.util.Log.d("CineTrailSubs", "Parsed ${cues.size} subtitle cues from ${sub.file.name} (${sub.mimeType})")
            }
        }
    }

    LaunchedEffect(overlayVisible, focusedAction, interactionTick, subtitlePanelVisible, audioPanelVisible, externalPanelVisible, fatalError) {
        if (overlayVisible && focusedAction == P_ACTION_NONE && !subtitlePanelVisible && !audioPanelVisible && !externalPanelVisible && fatalError == null) {
            delay(8000L)
            overlayVisible = false
        }
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3400L)
            notice = null
        }
    }

    LaunchedEffect(subtitlePanelIndex, subtitlePanelVisible, subtitleChoices.size) {
        if (subtitlePanelVisible && subtitleChoices.isNotEmpty()) {
            runCatching { subtitleListState.animateScrollToItem(subtitlePanelIndex.coerceIn(0, subtitleChoices.lastIndex)) }
        }
    }

    LaunchedEffect(Unit) {
        rootFocus.requestFocus()
    }

    // ------------------------------------------------------------------ actions
    fun showOverlay() {
        overlayVisible = true
        interactionTick++
    }

    fun togglePlay() {
        if (exo.playbackState == Player.STATE_ENDED) {
            exo.seekTo(0L)
            exo.play()
        } else if (exo.isPlaying) {
            exo.pause()
        } else {
            exo.play()
        }
        showOverlay()
    }

    fun seekBy(deltaMs: Long) {
        if (request.isLive || effectiveUri == null) return
        val knownDuration = exo.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: durationMs
        var target = (exo.currentPosition + deltaMs).coerceAtLeast(0L)
        if (knownDuration > 0L) target = target.coerceAtMost((knownDuration - 400L).coerceAtLeast(0L))
        exo.seekTo(target)
        positionMs = target
        // Keep the current button focused so repeated presses seek again immediately.
        showOverlay()
    }

    fun adjustVolume(delta: Float) {
        val next = (volume + delta).coerceIn(0f, 1f)
        volume = next
        muted = next <= 0.001f
        if (!muted) muteRestoreVolume = next
        exo.volume = next
        notice = s.t("Звук: ${(next * 100).toInt()}%", "Volume: ${(next * 100).toInt()}%")
        showOverlay()
    }

    fun toggleMute() {
        if (muted || volume <= 0.001f) {
            val restore = muteRestoreVolume.coerceIn(0.1f, 1f)
            volume = restore
            muted = false
            exo.volume = restore
            notice = s.t("Звук: ${(restore * 100).toInt()}%", "Volume: ${(restore * 100).toInt()}%")
        } else {
            muteRestoreVolume = volume
            volume = 0f
            muted = true
            exo.volume = 0f
            notice = s.t("Звукът е изключен", "Muted")
        }
        showOverlay()
    }

    fun cycleSpeed() {
        if (request.isLive) return
        val idx = PLAYBACK_SPEEDS.indexOfFirst { kotlin.math.abs(it - speed) < 0.01f }.coerceAtLeast(0)
        val next = PLAYBACK_SPEEDS[(idx + 1) % PLAYBACK_SPEEDS.size]
        speed = next
        exo.setPlaybackSpeed(next)
        notice = s.t("Скорост: ${formatSpeedFactor(next)}", "Speed: ${formatSpeedFactor(next)}")
        showOverlay()
    }

    fun openAudioPanel() {
        if (audioOptions.isEmpty()) {
            notice = s.t("Аудио пътеките още се зареждат…", "Audio tracks are still loading…")
            showOverlay()
            return
        }
        audioPanelIndex = if (audioAuto) 0 else (audioOptions.indexOfFirst { it.selected } + 1).coerceAtLeast(0)
        audioPanelVisible = true
        subtitlePanelVisible = false
        focusedAction = P_ACTION_NONE
    }

    fun selectAudio(option: AudioTrackOption?) {
        val groups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (option == null) {
            audioAuto = true
            selectedAudioSignature = null
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .build()
            notice = s.t("Аудио: автоматично", "Audio: automatic")
        } else {
            val group = groups.getOrNull(option.groupIndex) ?: return
            audioAuto = false
            selectedAudioSignature = option.signature
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
                .build()
            notice = s.t("Аудио: ${option.label}", "Audio: ${option.label}")
        }
        audioPanelVisible = false
        showOverlay()
    }

    fun applyAudioChoice(index: Int) {
        if (index <= 0) selectAudio(null) else selectAudio(audioOptions.getOrNull(index - 1))
    }

    fun openExternalPanel() {
        if (effectiveUri == null) {
            notice = s.t("Потокът още не е готов. Изчакай секунда и опитай отново.", "The stream is not ready yet. Wait a second and try again.")
            showOverlay()
            return
        }
        externalPlayers = ExternalPlayers.installedPlayers(context)
        externalPanelIndex = 0
        externalPanelVisible = true
        audioPanelVisible = false
        subtitlePanelVisible = false
        focusedAction = P_ACTION_NONE
    }

    fun launchExternal(player: ExternalPlayerApp?) {
        val url = effectiveUri
        if (url == null) {
            notice = s.t("Потокът още не е готов. Изчакай секунда и опитай отново.", "The stream is not ready yet. Wait a second and try again.")
            showOverlay()
            return
        }
        val mime = mimeFromFileName(torrentState.fileName ?: fileNameHint) ?: "video/*"
        val started = ExternalPlayers.launch(context, player?.packageName, url, mime, request.title)
        if (!started) {
            notice = s.t(
                "Неуспешно отваряне на външен плеър. Инсталирай Kodi, VLC или друг видео плейър.",
                "Could not open an external player. Install Kodi, VLC or another video player."
            )
            showOverlay()
            return
        }
        externalPanelVisible = false
        // Keep the local torrent server alive while the external app is in front.
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ExternalPlaybackService::class.java)
                    .putExtra(ExternalPlaybackService.EXTRA_TITLE, request.title)
            )
        }
        showOverlay()
    }

    fun openSubtitlePanel() {
        if (request.isLive) {
            notice = s.t("Субтитрите не са налични за Live TV.", "Subtitles are not available for Live TV.")
            return
        }
        val currentIndex = selectedSubtitleId?.let { id ->
            curatedSubtitles.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.plus(1)
        } ?: 0
        subtitlePanelIndex = currentIndex
        subtitlePanelVisible = true
        audioPanelVisible = false
        focusedAction = P_ACTION_NONE
        if (!subtitlesLoaded && !subtitlesLoading) {
            scope.launch { loadSubtitles(auto = false) }
        }
    }

    fun applySubtitleChoice(index: Int) {
        if (subtitleSwitching) return
        val choice = subtitleChoices.getOrNull(index)
        if (choice == null) {
            selectedSubtitleId = null
            preparedSubtitle = null
            subtitlePanelVisible = false
            notice = s.t("Субтитрите са изключени.", "Subtitles are off.")
            return
        }
        subtitleSwitching = true
        scope.launch {
            val result = try {
                Result.success(viewModel.prepareSubtitle(choice))
            } catch (cancel: CancellationException) {
                subtitleSwitching = false
                throw cancel
            } catch (error: Exception) {
                Result.failure(error)
            }
            subtitleSwitching = false
            result.onSuccess { prep ->
                val cues = withContext(Dispatchers.IO) {
                    runCatching {
                        if (!prep.file.exists()) return@runCatching emptyList()
                        parseSubtitleCues(prep.file.readText(Charsets.UTF_8), vtt = prep.mimeType == MimeTypes.TEXT_VTT)
                    }.getOrDefault(emptyList())
                }
                if (cues.isEmpty()) {
                    subtitlePanelVisible = false
                    notice = s.t(
                        "Файлът със субтитри е празен или в неподдържан формат.",
                        "The subtitle file is empty or in an unsupported format."
                    )
                    showOverlay()
                    return@onSuccess
                }
                subtitleCues = cues
                preparedSubtitle = prep
                selectedSubtitleId = choice.id
                subtitlePanelVisible = false
                notice = s.t("Субтитри: ${choice.languageLabel}", "Subtitles: ${choice.languageLabel}")
                showOverlay()
            }.onFailure { error ->
                subtitlePanelVisible = false
                notice = if (error is SubtitleFormatException && error.message?.contains("ASS", true) == true) {
                    s.t("Форматът ASS/SSA не се поддържа от плейъра. Избери друг субтитър.", "The ASS/SSA format is not supported by the player. Pick another subtitle.")
                } else {
                    s.t("Субтитрите не можаха да се заредят.", "The subtitle could not be loaded.")
                }
            }
        }
    }

    fun performAction(action: Int) {
        when (action) {
            P_ACTION_PLAY -> togglePlay()
            P_ACTION_REWIND -> seekBy(-SEEK_STEP_MS)
            P_ACTION_FORWARD -> seekBy(SEEK_STEP_MS)
            P_ACTION_VOL_DOWN -> adjustVolume(-VOLUME_STEP)
            P_ACTION_VOL_UP -> adjustVolume(VOLUME_STEP)
            P_ACTION_MUTE -> toggleMute()
            P_ACTION_AUDIO -> openAudioPanel()
            P_ACTION_SUBS -> openSubtitlePanel()
            P_ACTION_SPEED -> cycleSpeed()
            P_ACTION_EXTERNAL -> openExternalPanel()
            P_ACTION_BACK -> onBack()
        }
    }

    fun retryPlayback() {
        playbackError = null
        autoRetryCount = 0
        if (isTorrent) {
            viewModel.startTorrent(request.stream)
        } else {
            reloadNonce++
        }
        showOverlay()
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val code = native.keyCode
        val isDown = native.action == AndroidKeyEvent.ACTION_DOWN
        val isCenter = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
            code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER || code == AndroidKeyEvent.KEYCODE_SPACE ||
            code == AndroidKeyEvent.KEYCODE_BUTTON_A
        val isLeft = code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND
        val isRight = code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT || code == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        val isUp = code == AndroidKeyEvent.KEYCODE_DPAD_UP
        val isDownKey = code == AndroidKeyEvent.KEYCODE_DPAD_DOWN
        val isBack = code == AndroidKeyEvent.KEYCODE_BACK || code == AndroidKeyEvent.KEYCODE_ESCAPE
        val isPlayPause = code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY ||
            code == AndroidKeyEvent.KEYCODE_MEDIA_PAUSE

        if (fatalError != null) {
            if (isDown && native.repeatCount == 0) {
                when {
                    isBack -> onBack()
                    isCenter -> retryPlayback()
                }
            }
            return true
        }

        if (subtitlePanelVisible) {
            if (!isDown) return true
            when {
                isLeft -> viewModel.adjustSubtitleDelay(-SUBTITLE_DELAY_STEP_MS)
                isRight -> viewModel.adjustSubtitleDelay(SUBTITLE_DELAY_STEP_MS)
                isUp || code == AndroidKeyEvent.KEYCODE_CHANNEL_UP || code == AndroidKeyEvent.KEYCODE_PAGE_UP -> {
                    if (subtitlePanelIndex > 0) subtitlePanelIndex--
                }
                isDownKey || code == AndroidKeyEvent.KEYCODE_CHANNEL_DOWN || code == AndroidKeyEvent.KEYCODE_PAGE_DOWN -> {
                    if (subtitlePanelIndex < subtitleChoices.lastIndex) subtitlePanelIndex++
                }
                isCenter -> if (native.repeatCount == 0) applySubtitleChoice(subtitlePanelIndex)
                isBack -> subtitlePanelVisible = false
                else -> Unit
            }
            return true
        }

        if (audioPanelVisible) {
            if (!isDown) return true
            when {
                isUp || code == AndroidKeyEvent.KEYCODE_CHANNEL_UP || code == AndroidKeyEvent.KEYCODE_PAGE_UP -> {
                    if (audioPanelIndex > 0) audioPanelIndex--
                }
                isDownKey || code == AndroidKeyEvent.KEYCODE_CHANNEL_DOWN || code == AndroidKeyEvent.KEYCODE_PAGE_DOWN -> {
                    if (audioPanelIndex < audioOptions.size) audioPanelIndex++
                }
                isCenter -> if (native.repeatCount == 0) applyAudioChoice(audioPanelIndex)
                isBack -> audioPanelVisible = false
                else -> Unit
            }
            return true
        }

        if (externalPanelVisible) {
            if (!isDown) return true
            val lastIndex = externalPlayers.size // last row = system chooser
            when {
                isUp || code == AndroidKeyEvent.KEYCODE_CHANNEL_UP || code == AndroidKeyEvent.KEYCODE_PAGE_UP -> {
                    if (externalPanelIndex > 0) externalPanelIndex--
                }
                isDownKey || code == AndroidKeyEvent.KEYCODE_CHANNEL_DOWN || code == AndroidKeyEvent.KEYCODE_PAGE_DOWN -> {
                    if (externalPanelIndex < lastIndex) externalPanelIndex++
                }
                isCenter -> if (native.repeatCount == 0) {
                    launchExternal(externalPlayers.getOrNull(externalPanelIndex))
                }
                isBack -> externalPanelVisible = false
                else -> Unit
            }
            return true
        }

        if (isBack) {
            if (!isDown) return true
            when {
                focusedAction != P_ACTION_NONE -> {
                    focusedAction = P_ACTION_NONE
                    interactionTick++
                }
                overlayVisible -> {
                    overlayVisible = false
                    interactionTick++
                }
                else -> onBack()
            }
            return true
        }

        if (!isDown) return false

        if (focusedAction != P_ACTION_NONE) {
            val actions = availableActions
            val currentIdx = actions.indexOf(focusedAction)
            when {
                isLeft -> {
                    val idx = if (currentIdx < 0) 0 else (currentIdx - 1 + actions.size) % actions.size
                    focusedAction = actions[idx]
                    interactionTick++
                }
                isRight -> {
                    val idx = if (currentIdx < 0) 0 else (currentIdx + 1) % actions.size
                    focusedAction = actions[idx]
                    interactionTick++
                }
                isCenter -> if (native.repeatCount == 0) performAction(focusedAction)
                isUp -> {
                    focusedAction = P_ACTION_NONE
                    interactionTick++
                }
                isDownKey -> Unit
                isPlayPause -> togglePlay()
                else -> return false
            }
            return true
        }

        when {
            isCenter -> {
                if (native.repeatCount == 0) {
                    overlayVisible = !overlayVisible
                    interactionTick++
                }
                return true
            }
            isLeft -> {
                seekBy(-SEEK_STEP_MS)
                return true
            }
            isRight -> {
                seekBy(SEEK_STEP_MS)
                return true
            }
            isDownKey -> {
                overlayVisible = true
                focusedAction = P_ACTION_PLAY
                interactionTick++
                return true
            }
            isUp -> {
                showOverlay()
                return true
            }
            isPlayPause -> {
                togglePlay()
                return true
            }
            code == AndroidKeyEvent.KEYCODE_MENU -> {
                showOverlay()
                return true
            }
        }
        return false
    }

    // ------------------------------------------------------------------ UI
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { onKeyEvent(it) }
    ) {
        val compact = maxHeight < 600.dp
        val screenHeightDp = maxHeight.value
        val side = if (compact) 38.dp else 56.dp
        val bottom = if (compact) 26.dp else 40.dp
        val buffering = playbackState == Player.STATE_IDLE || playbackState == Player.STATE_BUFFERING
        val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    // Large, high-contrast subtitles readable from the couch on any TV.
                    subtitleView?.setStyle(
                        androidx.media3.ui.CaptionStyleCompat(
                            android.graphics.Color.WHITE,
                            android.graphics.Color.BLACK,
                            android.graphics.Color.TRANSPARENT,
                            androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            android.graphics.Color.BLACK,
                            android.graphics.Typeface.DEFAULT_BOLD
                        )
                    )
                    subtitleView?.setFractionalTextSize(0.06f)
                    subtitleView?.setBottomPaddingFraction(0.08f)
                    player = exo
                }
            },
            update = { it.player = exo },
            modifier = Modifier.fillMaxSize()
        )

        if (fatalError == null) {
            // Full-screen ident while torrent metadata / peer connection is being prepared.
            AnimatedVisibility(
                visible = waitingForTorrent,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(250))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.90f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 760.dp).padding(horizontal = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        BrandMark(size = if (compact) 60.dp else 78.dp)
                        Spacer(Modifier.height(18.dp))
                        CircularProgressIndicator(color = Palette.Gold, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = when (torrentState.phase) {
                                TorrentPhase.METADATA -> s.t("Изтегляме метаданни от торента…", "Fetching torrent metadata…")
                                else -> s.t("Свързваме се към торент пиъри…", "Connecting to torrent peers…")
                            },
                            color = Palette.TextPrimary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (compact) 17.sp else 19.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = s.t(
                                "P2P поток през вградения торент двигател. Първото свързване може да отнеме до минута.",
                                "P2P stream through the built-in torrent engine. The first connection can take up to a minute."
                            ),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        if (torrentState.peers > 0 || torrentState.downloadRate > 0L) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = s.t(
                                    "Пиъри: ${torrentState.peers}  •  ${formatSpeed(torrentState.downloadRate)}",
                                    "Peers: ${torrentState.peers}  •  ${formatSpeed(torrentState.downloadRate)}"
                                ),
                                color = Palette.Gold,
                                fontFamily = Onest,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = request.title,
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }

            // Buffering over an existing stream.
            AnimatedVisibility(
                visible = effectiveUri != null && buffering && !torrentError,
                enter = fadeIn(tween(140)),
                exit = fadeOut(tween(250))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Palette.Gold, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = when {
                                isTorrent && autoRetryCount > 0 -> s.t("Възстановяваме връзката с пиърите…", "Reconnecting to peers…")
                                isTorrent -> s.t("Буфериране на торента…", "Buffering torrent…")
                                else -> s.t("Буфериране…", "Buffering…")
                            },
                            color = Palette.TextPrimary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        if (isTorrent && (torrentState.peers > 0 || torrentState.downloadRate > 0L)) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = s.t(
                                    "Пиъри: ${torrentState.peers}  •  ${formatSpeed(torrentState.downloadRate)}  •  ${(torrentState.progress * 100).toInt()}%",
                                    "Peers: ${torrentState.peers}  •  ${formatSpeed(torrentState.downloadRate)}  •  ${(torrentState.progress * 100).toInt()}%"
                                ),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // Minimal bug when controls are hidden.
            AnimatedVisibility(
                visible = !overlayVisible && effectiveUri != null && !buffering,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                GlassPill(
                    modifier = Modifier.padding(start = side, top = if (compact) 22.dp else 36.dp),
                    background = Color(0xB30A0C12),
                    borderColor = Color.White.copy(alpha = 0.12f),
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    BrandMark(size = 22.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = request.addonName.uppercase(),
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 12.sp else 13.sp,
                        letterSpacing = 0.4.sp,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(10.dp))
                    if (request.isLive) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Palette.Live))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = s.t("НА ЖИВО", "LIVE"),
                            color = Palette.TextPrimary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.0.sp
                        )
                    } else {
                        Text(
                            text = request.stream.qualityLabel.ifBlank { "VOD" },
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Full controls overlay.
            AnimatedVisibility(
                visible = overlayVisible && effectiveUri != null && fatalError == null,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(240))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.80f),
                                0.34f to Color.Black.copy(alpha = 0.18f),
                                0.60f to Color.Black.copy(alpha = 0.42f),
                                1f to Color.Black.copy(alpha = 0.96f)
                            )
                        )
                ) {
                    // Top bar.
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .padding(horizontal = side, vertical = if (compact) 22.dp else 36.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrandLockup(markSize = if (compact) 27.dp else 31.dp, textSize = if (compact) 17.sp else 19.sp, showLive = false)
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.width(1.dp).height(18.dp).background(Color.White.copy(alpha = 0.22f)))
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = request.addonName.uppercase(),
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 12.sp else 13.sp,
                            letterSpacing = 1.4.sp,
                            maxLines = 1
                        )
                        Spacer(Modifier.weight(1f))
                        if (request.isLive) {
                            LiveBadge(text = s.t("НА ЖИВО", "LIVE"))
                        } else if (!request.stream.qualityLabel.isBlank()) {
                            GlassPill(contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)) {
                                Text(
                                    text = request.stream.qualityLabel,
                                    color = Palette.GoldLight,
                                    fontFamily = Onest,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    letterSpacing = 0.7.sp
                                )
                            }
                        }
                    }

                    // Bottom block.
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(start = side, end = side, bottom = bottom)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (request.isLive) {
                                LiveBadge(text = s.t("НА ЖИВО", "LIVE"))
                                Spacer(Modifier.width(10.dp))
                            }
                            request.stream.sizeLabel?.let { size ->
                                MetaChip(text = size)
                                Spacer(Modifier.width(8.dp))
                            }
                            request.stream.seeds?.let { seeds ->
                                MetaChip(text = s.t("сийдъри: $seeds", "seeders: $seeds"))
                                Spacer(Modifier.width(8.dp))
                            }
                            request.stream.providerLabel?.let { provider ->
                                MetaChip(text = provider)
                            }
                        }
                        Spacer(Modifier.height(if (compact) 9.dp else 14.dp))
                        Text(
                            text = request.title,
                            color = Palette.TextPrimary,
                            fontFamily = Montserrat,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 32.sp else 46.sp,
                            lineHeight = if (compact) 36.sp else 50.sp,
                            letterSpacing = (-0.3).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = androidx.compose.ui.text.TextStyle(
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.85f),
                                    offset = Offset(0f, 3f),
                                    blurRadius = 12f
                                )
                            )
                        )
                        val streamNameLine = request.stream.title?.lineSequence()?.firstOrNull()?.trim()
                            ?.takeIf { it.isNotBlank() && it != request.title && request.stream.name.isNullOrBlank() }
                        if (!streamNameLine.isNullOrBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = streamNameLine,
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = if (compact) 12.sp else 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isTorrent && torrentReady) {
                            Spacer(Modifier.height(6.dp))
                            val stats = s.t(
                                "P2P: ${torrentState.peers} пиъра  •  ${formatSpeed(torrentState.downloadRate)}  •  ${(torrentState.progress * 100).toInt()}% от файла",
                                "P2P: ${torrentState.peers} peers  •  ${formatSpeed(torrentState.downloadRate)}  •  ${(torrentState.progress * 100).toInt()}% of file"
                            )
                            Text(
                                text = stats,
                                color = Palette.Gold.copy(alpha = 0.92f),
                                fontFamily = Onest,
                                fontWeight = FontWeight.Medium,
                                fontSize = if (compact) 11.sp else 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!request.isLive) {
                            Spacer(Modifier.height(if (compact) 9.dp else 14.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GoldProgressBar(fraction = progress, modifier = Modifier.weight(1f).height(4.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "${formatPlayerTime(positionMs)} / ${formatTimeOrLive(durationMs, s)}",
                                    color = Palette.TextSecondary,
                                    fontFamily = Onest,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = s.t("Излъчване на живо • без превъртане", "Live broadcast • no seeking"),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 12.sp
                            )
                        }

                        if (selectedSubtitle != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = s.t(
                                    "Субтитри: ${selectedSubtitle.languageLabel}  •  ${selectedSubtitle.addonName}",
                                    "Subtitles: ${selectedSubtitle.languageLabel}  •  ${selectedSubtitle.addonName}"
                                ),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.height(if (compact) 9.dp else 14.dp))
                        // Row 1: transport controls (rewind, play/pause, forward).
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!request.isLive) {
                                ActionButton(
                                    text = s.t("◀◀ 10 сек", "◀◀ 10 sec"),
                                    selected = focusedAction == P_ACTION_REWIND,
                                    dense = true
                                )
                            }
                            ActionButton(
                                text = when {
                                    ended -> s.t("ОТ НАЧАЛОТО", "FROM START")
                                    isPlaying -> s.t("ПАУЗА", "PAUSE")
                                    else -> s.t("ПРОДЪЛЖИ", "RESUME")
                                },
                                selected = focusedAction == P_ACTION_PLAY,
                                primary = true,
                                leadingPlay = !isPlaying || ended,
                                dense = true
                            )
                            if (!request.isLive) {
                                ActionButton(
                                    text = s.t("10 сек ▶▶", "10 sec ▶▶"),
                                    selected = focusedAction == P_ACTION_FORWARD,
                                    dense = true
                                )
                            }
                        }
                        Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
                        // Row 2: volume, audio tracks, subtitles, speed and back.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ActionButton(
                                text = s.t("ЗВУК −", "VOL −"),
                                selected = focusedAction == P_ACTION_VOL_DOWN,
                                dense = true
                            )
                            ActionButton(
                                text = s.t("ЗВУК +", "VOL +"),
                                selected = focusedAction == P_ACTION_VOL_UP,
                                dense = true
                            )
                            ActionButton(
                                text = if (muted) s.t("ЗВУК ВКЛ", "UNMUTE") else s.t("ТИШИНА", "MUTE"),
                                selected = focusedAction == P_ACTION_MUTE,
                                dense = true
                            )
                            ActionButton(
                                text = selectedAudioShort?.let { s.t("АУДИО: $it", "AUDIO: $it") } ?: s.t("АУДИО", "AUDIO"),
                                selected = focusedAction == P_ACTION_AUDIO,
                                dense = true
                            )
                            if (!request.isLive) {
                                ActionButton(
                                    text = selectedSubtitle?.let { s.t("СУБТИТРИ: ${it.normalizedLang.uppercase()}", "SUBTITLES: ${it.normalizedLang.uppercase()}") }
                                        ?: s.t("СУБТИТРИ", "SUBTITLES"),
                                    selected = focusedAction == P_ACTION_SUBS,
                                    dense = true
                                )
                                ActionButton(
                                    text = formatSpeedFactor(speed),
                                    selected = focusedAction == P_ACTION_SPEED,
                                    dense = true
                                )
                            }
                            ActionButton(
                                text = s.t("ВЪНШЕН", "EXTERNAL"),
                                selected = focusedAction == P_ACTION_EXTERNAL,
                                dense = true
                            )
                            ActionButton(
                                text = s.t("НАЗАД", "BACK"),
                                selected = focusedAction == P_ACTION_BACK,
                                dense = true
                            )
                        }
                        Spacer(Modifier.height(if (compact) 7.dp else 10.dp))
                        if (focusedAction == P_ACTION_NONE) {
                            Text(
                                text = if (request.isLive) {
                                    s.t("OK: скрий панела  •  ▼: действия", "OK: hide panel  •  ▼: actions")
                                } else {
                                    s.t("OK: скрий панела  •  ◀ ▶: ±10 сек  •  ▼: действия", "OK: hide panel  •  ◀ ▶: ±10 sec  •  ▼: actions")
                                },
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = if (compact) 12.sp else 13.sp
                            )
                        } else {
                            HintBar(
                                items = listOf("◀ ▶" to s.t("Избор", "Select"), "OK" to s.t("Потвърди", "Confirm"), "▲" to s.t("Към ефира", "Back to video"))
                            )
                        }
                    }
                }
            }
        }

        // Custom subtitle overlay: rendered on top of the video, the buffering dimmer and the
        // controls gradient (but below the full-screen panels), so the letters are always visible
        // regardless of system locale, player overlay state or buffering. Uses the configured
        // font size / colour and honours the manual subtitle delay for perfect sync.
        if (!subtitlePanelVisible && !audioPanelVisible && !externalPanelVisible && fatalError == null) {
            val activeCue = remember(positionMs, subtitleDelayMs, subtitleCues) {
                findActiveCue(subtitleCues, positionMs - subtitleDelayMs)
            }
            if (!activeCue.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = side + 24.dp)
                        .padding(
                            bottom = if (overlayVisible) {
                                if (compact) 200.dp else 240.dp
                            } else {
                                if (compact) 48.dp else 68.dp
                            }
                        ),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Text(
                        text = activeCue,
                        color = subtitleColorValue,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = (screenHeightDp * subtitleSizeOption.fraction).sp,
                        lineHeight = (screenHeightDp * subtitleSizeOption.fraction * 1.24f).sp,
                        textAlign = TextAlign.Center,
                        style = androidx.compose.ui.text.TextStyle(
                            shadow = Shadow(
                                color = Color.Black,
                                offset = Offset(0f, 2f),
                                blurRadius = 8f
                            )
                        )
                    )
                }
            }
        }

        // Subtitles selection panel.
        AnimatedVisibility(
            visible = subtitlePanelVisible,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(160))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF207080C))
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = side, end = side, top = if (compact) 20.dp else 32.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrandLockup(markSize = if (compact) 26.dp else 30.dp, textSize = if (compact) 16.sp else 18.sp, showLive = false)
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = 0.2f)))
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = s.t("СУБТИТРИ", "SUBTITLES"),
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 12.sp else 13.sp,
                            letterSpacing = 1.7.sp
                        )
                        Spacer(Modifier.weight(1f))
                        if (subtitlesLoading || subtitleSwitching) {
                            CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else if (!subtitlesLoaded) {
                            Text(
                                text = s.t("Зареждаме…", "Loading…"),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 12.sp
                            )
                        } else {
                            Text(
                                text = s.t("${curatedSubtitles.size} налични", "${curatedSubtitles.size} available"),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Text(
                        text = request.title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 24.sp else 30.sp,
                        lineHeight = if (compact) 28.sp else 36.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = side)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = side)
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s.t(
                                "Закъснение: ${formatSubtitleDelay(subtitleDelayMs, activeProfile.language)}",
                                "Subtitle delay: ${formatSubtitleDelay(subtitleDelayMs, activeProfile.language)}"
                            ),
                            color = if (subtitleDelayMs != 0) Palette.GoldLight else Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = s.t("◀ ▶ за синхронизиране (±0.25 сек)", "◀ ▶ to sync (±0.25 sec)"),
                            color = Palette.TextTertiary,
                            fontFamily = Onest,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.height(10.dp))

                    if (subtitlesLoading && rawSubtitles.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Palette.Gold, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = s.t("Търсим субтитри в добавките…", "Searching addons for subtitles…"),
                                    color = Palette.TextSecondary,
                                    fontFamily = Onest,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    } else if (rawSubtitles.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Column(
                                modifier = Modifier.widthIn(max = 720.dp).padding(horizontal = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                BrandMark(size = 54.dp)
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = s.t("Няма намерени субтитри", "No subtitles found"),
                                    color = Palette.TextPrimary,
                                    fontFamily = Montserrat,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 24.sp
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = s.t(
                                        "Инсталирай добавка за субтитри като OpenSubtitles v3 от Настройки → Добавки. Можеш да изключиш субтитрите и да продължиш с OK.",
                                        "Install a subtitle addon such as OpenSubtitles v3 from Settings → Addons. You can select \"Off\" and press OK to continue."
                                    ),
                                    color = Palette.TextSecondary,
                                    fontFamily = Onest,
                                    fontSize = 14.sp,
                                    lineHeight = 21.sp
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = subtitleListState,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(horizontal = side, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
                        ) {
                            itemsIndexed(subtitleChoices) { index, subtitle ->
                                SubtitleChoiceRow(
                                    index = index,
                                    subtitle = subtitle,
                                    selected = index == subtitlePanelIndex,
                                    current = if (subtitle == null) selectedSubtitleId == null else subtitle.id == selectedSubtitleId,
                                    compact = compact,
                                    strings = s
                                )
                            }
                        }
                    }

                    HintBar(
                        items = listOf(
                            "▲ ▼" to s.t("Избор", "Select"),
                            "OK" to s.t("Приложи", "Apply"),
                            "BACK" to s.t("Затвори", "Close")
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF050608))
                            .padding(horizontal = side, vertical = if (compact) 9.dp else 12.dp)
                    )
                }
            }
        }

        // Audio track selection panel.
        AnimatedVisibility(
            visible = audioPanelVisible,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(160))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF207080C))
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = side, end = side, top = if (compact) 20.dp else 32.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrandLockup(markSize = if (compact) 26.dp else 30.dp, textSize = if (compact) 16.sp else 18.sp, showLive = false)
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = 0.2f)))
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = s.t("АУДИО", "AUDIO"),
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 12.sp else 13.sp,
                            letterSpacing = 1.7.sp
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = s.t("${audioOptions.size} аудио пътеки", "${audioOptions.size} audio tracks"),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = request.title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 24.sp else 30.sp,
                        lineHeight = if (compact) 28.sp else 36.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = side)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(horizontal = side, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
                    ) {
                        item(key = "audio-auto") {
                            AudioChoiceRow(
                                badge = "AUTO",
                                title = s.t("Автоматично", "Automatic"),
                                detail = s.t("Плейърът избира най-подходящата пътека.", "The player picks the most suitable track."),
                                selected = audioPanelIndex == 0,
                                current = audioAuto,
                                compact = compact,
                                strings = s
                            )
                        }
                        itemsIndexed(audioOptions, key = { index, _ -> "audio-$index" }) { index, option ->
                            AudioChoiceRow(
                                badge = option.shortLabel.take(5).uppercase(),
                                title = option.label,
                                detail = if (option.selected) s.t("Текуща пътека", "Current track") else null,
                                selected = audioPanelIndex == index + 1,
                                current = option.selected,
                                compact = compact,
                                strings = s
                            )
                        }
                    }
                    HintBar(
                        items = listOf(
                            "▲ ▼" to s.t("Избор", "Select"),
                            "OK" to s.t("Приложи", "Apply"),
                            "BACK" to s.t("Затвори", "Close")
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF050608))
                            .padding(horizontal = side, vertical = if (compact) 9.dp else 12.dp)
                    )
                }
            }
        }

        // External player chooser (Kodi, VLC, MX Player, ...).
        AnimatedVisibility(
            visible = externalPanelVisible,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(160))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF207080C))
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = side, end = side, top = if (compact) 20.dp else 32.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrandLockup(markSize = if (compact) 26.dp else 30.dp, textSize = if (compact) 16.sp else 18.sp, showLive = false)
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = 0.2f)))
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = s.t("ВЪНШЕН ПЛЕЪР", "EXTERNAL PLAYER"),
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 12.sp else 13.sp,
                            letterSpacing = 1.7.sp
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = s.t("Отвори потока в Kodi, VLC или друг плеър", "Open the stream in Kodi, VLC or another player"),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = request.title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 24.sp else 30.sp,
                        lineHeight = if (compact) 28.sp else 36.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = side)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(horizontal = side, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
                    ) {
                        itemsIndexed(externalPlayers, key = { index, app -> "ext-$index-${app.packageName}" }) { index, app ->
                            AudioChoiceRow(
                                badge = app.label.take(1).uppercase(),
                                title = app.label,
                                detail = app.packageName,
                                selected = externalPanelIndex == index,
                                current = false,
                                compact = compact,
                                strings = s
                            )
                        }
                        item(key = "ext-system") {
                            AudioChoiceRow(
                                badge = "…",
                                title = s.t("Друг плеър (системен избор)", "Other player (system chooser)"),
                                detail = s.t("Ако желаният плеър не е в списъка", "If your player is not listed above"),
                                selected = externalPanelIndex == externalPlayers.size,
                                current = false,
                                compact = compact,
                                strings = s
                            )
                        }
                    }
                    HintBar(
                        items = listOf(
                            "▲ ▼" to s.t("Избор", "Select"),
                            "OK" to s.t("Отвори", "Open"),
                            "BACK" to s.t("Затвори", "Close")
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF050608))
                            .padding(horizontal = side, vertical = if (compact) 9.dp else 12.dp)
                    )
                }
            }
        }

        // Fatal error card (torrent error or player error).
        if (fatalError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF207080C)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .padding(horizontal = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BrandMark(size = 66.dp)
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = s.t("Възпроизвеждането не успя", "Playback failed"),
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = fatalError.orEmpty(),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = request.title,
                        color = Palette.TextTertiary,
                        fontFamily = Onest,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(20.dp))
                    HintBar(
                        items = listOf(
                            "OK" to s.t("Нов опит", "Try again"),
                            "BACK" to s.t("Назад към източниците", "Back to streams")
                        )
                    )
                }
            }
        }

        // Toast-like notice.
        notice?.let { message ->
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = if (compact) 44.dp else 58.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xF21A1D29))
                    .border(1.dp, Palette.Gold.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message,
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AudioChoiceRow(
    badge: String,
    title: String,
    detail: String?,
    selected: Boolean,
    current: Boolean,
    compact: Boolean,
    strings: Strings
) {
    val shape = RoundedCornerShape(if (compact) 13.dp else 15.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 50.dp else 56.dp)
            .clip(shape)
            .background(if (selected) Color(0xFF1A1D2A) else Color(0xFF0C0E15))
            .border(if (selected) 2.dp else 1.dp, if (selected) Palette.Gold else Color(0xFF20232F), shape)
            .padding(horizontal = if (compact) 12.dp else 15.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(if (compact) 58.dp else 68.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (selected) Palette.Gold.copy(alpha = 0.16f) else Color(0xFF080A10))
                .border(1.dp, Color(0xFF2A2E3C), RoundedCornerShape(9.dp))
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badge,
                color = if (selected) Palette.GoldLight else Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 14.sp else 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        if (current) {
            GlassPill(
                background = Palette.Gold,
                borderColor = Palette.GoldLight,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = strings.t("АКТИВНО", "ACTIVE"),
                    color = Color(0xFF1B1300),
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.7.sp
                )
            }
        } else if (selected) {
            Text(
                text = strings.t("OK ЗА ИЗБОР", "OK TO APPLY"),
                color = Palette.Gold,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.7.sp
            )
        }
    }
}

@Composable
private fun SubtitleChoiceRow(
    index: Int,
    subtitle: AddonSubtitle?,
    selected: Boolean,
    current: Boolean,
    compact: Boolean,
    strings: Strings
) {
    val shape = RoundedCornerShape(if (compact) 13.dp else 15.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 50.dp else 56.dp)
            .clip(shape)
            .background(if (selected) Color(0xFF1A1D2A) else Color(0xFF0C0E15))
            .border(if (selected) 2.dp else 1.dp, if (selected) Palette.Gold else Color(0xFF20232F), shape)
            .padding(horizontal = if (compact) 12.dp else 15.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (subtitle == null) {
            Box(
                modifier = Modifier
                    .width(if (compact) 54.dp else 64.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) Palette.Gold.copy(alpha = 0.16f) else Color(0xFF080A10))
                    .border(1.dp, Color(0xFF2A2E3C), RoundedCornerShape(9.dp))
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(text = "OFF", color = if (selected) Palette.GoldLight else Palette.TextSecondary, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Spacer(Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.t("Изключени", "Off"),
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (compact) 14.sp else 15.sp
                )
                Text(
                    text = strings.t("Без субтитри", "No subtitles"),
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 11.sp
                )
            }
        } else {
            val lang = subtitle.normalizedLang
            Box(
                modifier = Modifier
                    .width(if (compact) 54.dp else 64.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) Palette.Gold.copy(alpha = 0.16f) else Color(0xFF080A10))
                    .border(1.dp, if (lang == "bg" || lang == "en") Palette.Gold.copy(alpha = 0.4f) else Color(0xFF2A2E3C), RoundedCornerShape(9.dp))
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = lang.uppercase(),
                    color = if (selected) Palette.GoldLight else Palette.TextPrimary,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = subtitle.languageLabel,
                        color = Palette.TextPrimary,
                        fontFamily = Onest,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (compact) 14.sp else 15.sp,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = subtitle.addonName,
                        color = Palette.TextTertiary,
                        fontFamily = Onest,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val detail = subtitle.releaseName ?: subtitle.fileName
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        if (current) {
            GlassPill(
                background = Palette.Gold,
                borderColor = Palette.GoldLight,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = strings.t("АКТИВНИ", "ACTIVE"),
                    color = Color(0xFF1B1300),
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.7.sp
                )
            }
        } else if (selected) {
            Text(
                text = strings.t("OK ЗА ИЗБОР", "OK TO APPLY"),
                color = Palette.Gold,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.7.sp
            )
        }
        @Suppress("UNUSED_VARIABLE") val unusedIndex = index
    }
}

// ---------------------------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------------------------

private fun mimeFromFileName(name: String?): String? {
    val lower = name?.lowercase()?.substringBefore('?') ?: return null
    return when {
        lower.endsWith(".mkv") -> MimeTypes.VIDEO_MATROSKA
        lower.endsWith(".mp4") || lower.endsWith(".m4v") -> MimeTypes.VIDEO_MP4
        lower.endsWith(".webm") -> MimeTypes.VIDEO_WEBM
        lower.endsWith(".ts") -> "video/mp2t"
        lower.endsWith(".mov") -> MimeTypes.VIDEO_MP4
        else -> null
    }
}

private fun formatSpeed(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0L) return "0 KB/s"
    return when {
        bytesPerSecond >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSecond / (1024.0 * 1024.0))
        else -> "${bytesPerSecond / 1024L} KB/s"
    }
}

private fun formatPlayerTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val sec = total % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

private fun formatTimeOrLive(ms: Long, strings: Strings): String {
    return if (ms > 0L) formatPlayerTime(ms) else strings.t("--:--", "--:--")
}

/** Binary search for the cue active at [positionMs] (after applying the subtitle delay). */
private fun findActiveCue(cues: List<SubtitleCue>, positionMs: Long): String? {
    if (cues.isEmpty() || positionMs < 0L) return null
    var low = 0
    var high = cues.size - 1
    var candidate = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (cues[mid].startMs <= positionMs) {
            candidate = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    if (candidate < 0) return null
    val cue = cues[candidate]
    return if (positionMs < cue.endMs) cue.text else null
}

private fun formatSpeedFactor(value: Float): String =
    if (kotlin.math.abs(value - value.toInt()) < 0.001f) "${value.toInt()}x"
    else "${String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')}x"

private fun audioCodecLabel(mime: String?): String {
    if (mime.isNullOrBlank()) return ""
    return when {
        mime.contains("eac3", true) -> "E-AC-3"
        mime.contains("ac3", true) -> "AC-3"
        mime.contains("truehd", true) -> "TrueHD"
        mime.contains("dts", true) -> "DTS"
        mime.contains("mp4a", true) -> "AAC"
        mime.contains("opus", true) -> "Opus"
        mime.contains("vorbis", true) -> "Vorbis"
        mime.contains("flac", true) -> "FLAC"
        mime.contains("mpeg", true) -> "MP3"
        else -> mime.substringAfter('/').substringBefore(';').uppercase()
    }
}

private fun audioChannelsLabel(count: Int): String = when (count) {
    1 -> "1.0"
    2 -> "2.0"
    3 -> "2.1"
    4 -> "4.0"
    5 -> "5.0"
    6 -> "5.1"
    7 -> "6.1"
    8 -> "7.1"
    else -> if (count > 0) "$count ch" else ""
}

private fun audioTrackLabel(format: androidx.media3.common.Format, index: Int): String {
    val parts = ArrayList<String>()
    val lang = format.language
    if (!lang.isNullOrBlank() && !lang.equals("und", true) && !lang.equals("mis", true)) {
        parts.add(languageDisplayName(resolveLanguageCode(lang)))
    } else {
        parts.add("Аудио ${index + 1}")
    }
    format.label?.takeIf { it.isNotBlank() && !parts[0].equals(it, true) }?.let { parts.add(it) }
    val codec = audioCodecLabel(format.sampleMimeType)
    val channels = audioChannelsLabel(format.channelCount)
    val technical = listOf(codec, channels).filter { it.isNotBlank() }.joinToString(" ")
    if (technical.isNotBlank()) parts.add(technical)
    return parts.joinToString(" • ")
}

private fun audioTrackShortLabel(format: androidx.media3.common.Format, index: Int): String {
    val lang = format.language
    if (!lang.isNullOrBlank() && !lang.equals("und", true) && !lang.equals("mis", true)) {
        return resolveLanguageCode(lang).substringBefore('-').uppercase()
    }
    val codec = audioCodecLabel(format.sampleMimeType)
    return if (codec.isNotBlank()) codec else "A${index + 1}"
}

private fun subtitleScore(subtitle: AddonSubtitle, filename: String?): Int {
    val haystack = filename?.lowercase().orEmpty()
    val release = (subtitle.releaseName ?: subtitle.fileName)?.lowercase().orEmpty()
    if (haystack.isBlank() || release.isBlank()) return 0
    var score = 0
    val tokens = listOf(
        "2160p", "1080p", "720p", "480p", "bluray", "blu-ray", "brrip", "bdrip", "web-dl", "webdl", "webrip", "hdtv",
        "remux", "x264", "x265", "h264", "h265", "hevc", "av1", "aac", "ac3", "eac3", "dts", "atmos", "proper", "repack"
    )
    for (token in tokens) {
        if (token in haystack && token in release) score += 4
    }
    val tail = haystack.substringAfterLast('-').substringBefore('.').trim()
    if (tail.length in 2..24 && release.contains(tail)) score += 12
    if (haystack.contains(release.take(24))) score += 24
    return score
}

private fun curateSubtitles(
    all: List<AddonSubtitle>,
    preferredLanguage: String?,
    filename: String?
): List<AddonSubtitle> {
    if (all.isEmpty()) return emptyList()
    val grouped = all.groupBy { it.normalizedLang }
    fun sorted(lang: String): List<AddonSubtitle> =
        grouped[lang].orEmpty().sortedWith(compareByDescending<AddonSubtitle> { subtitleScore(it, filename) }.thenBy { it.id })
    val result = ArrayList<AddonSubtitle>()
    val preferred = preferredLanguage
    if (preferred != null) {
        result += sorted(preferred).take(60)
    }
    val otherMain = when (preferred) {
        "bg" -> "en"
        "en" -> "bg"
        else -> "bg"
    }
    result += sorted(otherMain).take(if (preferred == null) 25 else 25)
    if (preferred == null) {
        result += sorted("en").take(25)
    }
    val usedIds = result.map { it.id }.toSet()
    val rest = grouped
        .filterKeys { it != preferred && it != otherMain && !(preferred == null && it == "en") }
        .values.flatten()
        .sortedWith(compareByDescending<AddonSubtitle> { subtitleScore(it, filename) })
        .filterNot { it.id in usedIds }
        .take(35)
    result += rest
    return result.distinctBy { it.id }
}
