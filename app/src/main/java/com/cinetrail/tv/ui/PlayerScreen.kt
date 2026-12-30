package com.cinetrail.tv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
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
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cinetrail.tv.ChannelUiState
import com.cinetrail.tv.ChannelViewModel
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.util.clockNow
import com.cinetrail.tv.util.formatRuntime
import com.cinetrail.tv.util.genresLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ACTION_NONE = -1
private const val ACTION_INFO = 0
private const val ACTION_LIBRARY = 1
private const val ACTION_LIVE = 2
private const val ACTION_SETTINGS = 3
private const val ACTION_IMDB = 4
private const val ACTION_HIDE = 5
private const val ACTION_COUNT = 6

@Composable
fun PlayerScreen(
    viewModel: ChannelViewModel,
    state: ChannelUiState,
    onOpenDetails: (Film) -> Unit,
    onOpenCatalog: () -> Unit,
    onOpenLiveTv: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenImdbCatalog: () -> Unit,
    onExit: () -> Unit
) {
    val s = LocalStrings.current
    val films = state.films
    if (films.isEmpty()) return
    val safeIndex = state.currentIndex.coerceIn(0, films.lastIndex)
    val film = films[safeIndex]
    val nextFilm = films.getOrNull(safeIndex + 1) ?: films.firstOrNull()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val exo = remember {
        ExoPlayer.Builder(context).build().apply {
            setWakeMode(C.WAKE_MODE_LOCAL)
            setHandleAudioBecomingNoisy(true)
            playWhenReady = true
        }
    }

    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf((film.trailerDurationSec ?: 90) * 1000L) }

    var overlayVisible by remember { mutableStateOf(false) }
    var lowerThirdVisible by remember { mutableStateOf(true) }
    var focusedAction by remember { mutableIntStateOf(ACTION_NONE) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var exitDialogVisible by remember { mutableStateOf(false) }
    var exitChoice by remember { mutableIntStateOf(0) }
    var resumeAfterDialog by remember { mutableStateOf(true) }

    var useFallback by remember { mutableStateOf(false) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var errorCount by remember { mutableIntStateOf(0) }
    var recovering by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf(clockNow()) }

    val rootFocus = remember { FocusRequester() }

    fun goTo(index: Int, auto: Boolean) {
        val list = films
        if (list.isEmpty()) return
        val target = ((index % list.size) + list.size) % list.size
        useFallback = false
        retryNonce = 0
        errorCount = 0
        recovering = false
        focusedAction = ACTION_NONE
        overlayVisible = !auto
        interactionTick++
        viewModel.setCurrentIndex(target)
    }

    fun goNext(auto: Boolean = false) = goTo(safeIndex + 1, auto)
    fun goPrev() = goTo(safeIndex - 1, false)

    fun openExitDialog() {
        resumeAfterDialog = exo.playWhenReady
        exo.pause()
        exitChoice = 0
        exitDialogVisible = true
    }

    fun closeExitDialog() {
        exitDialogVisible = false
        if (resumeAfterDialog) exo.play()
    }

    fun handlePlaybackError() {
        if (recovering) return
        errorCount++
        val fallback = film.trailerFallbackUrl
        if (!useFallback && !fallback.isNullOrBlank() && fallback != film.trailerUrl) {
            useFallback = true
            return
        }
        if (errorCount <= 2) {
            val failedFilmId = film.id
            recovering = true
            overlayVisible = true
            focusedAction = ACTION_NONE
            interactionTick++
            scope.launch {
                val updated = try {
                    viewModel.refreshTrailer(failedFilmId)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
                if (viewModel.uiState.value.currentFilm?.id != failedFilmId) return@launch
                recovering = false
                if (updated != null) {
                    useFallback = false
                    retryNonce++
                } else {
                    goTo(safeIndex + 1, auto = true)
                }
            }
        } else {
            recovering = false
            goTo(safeIndex + 1, auto = true)
        }
    }

    val onEndedLatest by rememberUpdatedState { goNext(auto = true) }
    val onErrorLatest by rememberUpdatedState { handlePlaybackError() }

    fun performAction(action: Int) {
        when (action) {
            ACTION_INFO -> onOpenDetails(film)
            ACTION_LIBRARY -> onOpenCatalog()
            ACTION_LIVE -> onOpenLiveTv()
            ACTION_SETTINGS -> onOpenSettings()
            ACTION_IMDB -> onOpenImdbCatalog()
            ACTION_HIDE -> {
                focusedAction = ACTION_NONE
                overlayVisible = false
                interactionTick++
            }
        }
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val code = native.keyCode
        val action = native.action
        val isDown = action == AndroidKeyEvent.ACTION_DOWN

        if (exitDialogVisible) {
            if (isDown && native.repeatCount == 0) {
                when (code) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT ->
                        exitChoice = if (exitChoice == 0) 1 else 0
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                    AndroidKeyEvent.KEYCODE_SPACE,
                    AndroidKeyEvent.KEYCODE_BUTTON_A -> {
                        if (exitChoice == 0) closeExitDialog() else onExit()
                    }
                    AndroidKeyEvent.KEYCODE_BACK, AndroidKeyEvent.KEYCODE_ESCAPE -> closeExitDialog()
                }
            }
            return true
        }

        if (code == AndroidKeyEvent.KEYCODE_BACK || code == AndroidKeyEvent.KEYCODE_ESCAPE) {
            if (!isDown) return true
            when {
                focusedAction != ACTION_NONE -> {
                    focusedAction = ACTION_NONE
                    interactionTick++
                }
                overlayVisible -> {
                    overlayVisible = false
                    interactionTick++
                }
                else -> openExitDialog()
            }
            return true
        }

        if (!isDown) return false

        val isCenter = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
            code == AndroidKeyEvent.KEYCODE_ENTER ||
            code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER ||
            code == AndroidKeyEvent.KEYCODE_SPACE ||
            code == AndroidKeyEvent.KEYCODE_BUTTON_A
        val isLeft = code == AndroidKeyEvent.KEYCODE_DPAD_LEFT
        val isRight = code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
        val isUp = code == AndroidKeyEvent.KEYCODE_DPAD_UP
        val isDownKey = code == AndroidKeyEvent.KEYCODE_DPAD_DOWN
        val isMenu = code == AndroidKeyEvent.KEYCODE_MENU
        val isNextChannel = code == AndroidKeyEvent.KEYCODE_CHANNEL_UP ||
            code == AndroidKeyEvent.KEYCODE_PAGE_UP ||
            code == AndroidKeyEvent.KEYCODE_MEDIA_NEXT ||
            code == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        val isPrevChannel = code == AndroidKeyEvent.KEYCODE_CHANNEL_DOWN ||
            code == AndroidKeyEvent.KEYCODE_PAGE_DOWN ||
            code == AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS ||
            code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND
        val isPlayPause = code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY ||
            code == AndroidKeyEvent.KEYCODE_MEDIA_PAUSE

        if (focusedAction != ACTION_NONE) {
            when {
                isLeft -> {
                    focusedAction = (focusedAction + ACTION_COUNT - 1) % ACTION_COUNT
                    interactionTick++
                    return true
                }
                isRight -> {
                    focusedAction = (focusedAction + 1) % ACTION_COUNT
                    interactionTick++
                    return true
                }
                isCenter -> {
                    if (native.repeatCount == 0) performAction(focusedAction)
                    return true
                }
                isUp -> {
                    focusedAction = ACTION_NONE
                    interactionTick++
                    return true
                }
                isDownKey -> return true
                isMenu -> {
                    onOpenCatalog()
                    return true
                }
            }
            return false
        }

        when {
            isCenter -> {
                if (native.repeatCount == 0) {
                    overlayVisible = !overlayVisible
                    interactionTick++
                }
                return true
            }
            isLeft || isPrevChannel -> {
                goPrev()
                return true
            }
            isRight || isNextChannel -> {
                goNext(auto = false)
                return true
            }
            isDownKey -> {
                overlayVisible = true
                focusedAction = ACTION_INFO
                interactionTick++
                return true
            }
            isUp -> {
                overlayVisible = true
                interactionTick++
                return true
            }
            isMenu -> {
                onOpenCatalog()
                return true
            }
            isPlayPause -> {
                if (!exitDialogVisible && !recovering) {
                    if (exo.isPlaying) exo.pause() else exo.play()
                    overlayVisible = true
                    interactionTick++
                }
                return true
            }
        }
        return false
    }

    // Initial focus: the player consumes every remote key itself, so focus always stays on the root.
    LaunchedEffect(Unit) {
        rootFocus.requestFocus()
    }

    // Keep the clock in the channel bug current without recomposing every second.
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            clock = clockNow()
        }
    }

    // Reset the playback state for every new trailer (auto-next or manual surfing).
    LaunchedEffect(film.id) {
        positionMs = 0L
        durationMs = (film.trailerDurationSec ?: 90) * 1000L
    }

    // Load the trailer. HLS is preferred; the MP4 fallback and a fresh IMDb lookup cover expiry.
    val streamUrl = if (useFallback) film.trailerFallbackUrl ?: film.trailerUrl else film.trailerUrl
    LaunchedEffect(film.id, streamUrl, retryNonce) {
        val mime = if (streamUrl.contains(".m3u8", ignoreCase = true)) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4
        val item = MediaItem.Builder()
            .setUri(streamUrl)
            .setMimeType(mime)
            .build()
        exo.setMediaItem(item)
        exo.prepare()
        exo.playWhenReady = true
    }

    // Playback listener. The lambdas are kept fresh through rememberUpdatedState.
    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(newState: Int) {
                playbackState = newState
                if (newState == Player.STATE_ENDED) onEndedLatest()
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                onErrorLatest()
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }

    // Stop audio when the user leaves the app (Home / app switch), resume when returning.
    DisposableEffect(lifecycleOwner, exo) {
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = exo.playWhenReady
                    exo.pause()
                }
                Lifecycle.Event.ON_START -> {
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

    // Poll progress only while the player is active.
    LaunchedEffect(film.id, playbackState) {
        while (playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED) {
            positionMs = exo.currentPosition.coerceAtLeast(0L)
            val reported = exo.duration
            if (reported != C.TIME_UNSET && reported > 0L) durationMs = reported
            delay(250L)
        }
    }

    // Compact lower third appears at the start of every trailer and shortly after closing the overlay.
    LaunchedEffect(film.id, overlayVisible) {
        if (overlayVisible) {
            lowerThirdVisible = false
        } else {
            lowerThirdVisible = true
            delay(6500L)
            lowerThirdVisible = false
        }
    }

    // Auto-hide the full overlay unless the action row is focused.
    LaunchedEffect(overlayVisible, focusedAction, interactionTick) {
        if (overlayVisible && focusedAction == ACTION_NONE) {
            delay(8500L)
            overlayVisible = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { onKeyEvent(it) }
    ) {
        val compact = maxHeight < 600.dp
        val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
        val runtime = formatRuntime(film.runtimeMinutes, s.language)
        val buffering = playbackState == Player.STATE_IDLE || playbackState == Player.STATE_BUFFERING

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    player = exo
                }
            },
            update = { it.player = exo },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering / stream-recovery ident.
        AnimatedVisibility(
            visible = buffering || recovering,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(300))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.88f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BrandMark(size = if (compact) 58.dp else 76.dp)
                    Spacer(Modifier.height(18.dp))
                    CircularProgressIndicator(
                        color = Palette.Gold,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (recovering) s.t("Обновяваме връзката с IMDb…", "Refreshing the IMDb stream…") else s.t("Свързваме ефира…", "Connecting to the channel…"),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = if (compact) 15.sp else 17.sp,
                        letterSpacing = 0.4.sp
                    )
                }
            }
        }

        // Compact channel bug, visible whenever the full overlay is closed.
        AnimatedVisibility(
            visible = !overlayVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            ChannelBug(
                clock = clock,
                compact = compact,
                modifier = Modifier.padding(
                    start = if (compact) 36.dp else 54.dp,
                    top = if (compact) 24.dp else 40.dp
                )
            )
        }

        // Lower third: what is playing right now, in the style of a live TV channel.
        AnimatedVisibility(
            visible = !overlayVisible && lowerThirdVisible && !recovering && !buffering,
            enter = fadeIn(tween(260)),
            exit = fadeOut(tween(420)),
            modifier = Modifier.align(Alignment.BottomStart)
        ) {
            LowerThird(
                film = film,
                progress = progress,
                positionMs = positionMs,
                durationMs = durationMs,
                compact = compact,
                modifier = Modifier.padding(
                    start = if (compact) 36.dp else 54.dp,
                    end = if (compact) 36.dp else 54.dp,
                    bottom = if (compact) 28.dp else 44.dp
                )
            )
        }

        // Full TV overlay: film details, rating, stream progress and the three remote actions.
        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(260))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.80f),
                            0.36f to Color.Black.copy(alpha = 0.20f),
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
                        .padding(
                            horizontal = if (compact) 40.dp else 56.dp,
                            vertical = if (compact) 24.dp else 38.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrandLockup(markSize = if (compact) 28.dp else 32.dp, textSize = if (compact) 18.sp else 20.sp, showLive = false)
                    Spacer(Modifier.width(14.dp))
                    Box(Modifier.width(1.dp).height(18.dp).background(Color.White.copy(alpha = 0.22f)))
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = s.t("КАНАЛ 01", "CHANNEL 01"),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        letterSpacing = 1.4.sp
                    )
                    Spacer(Modifier.weight(1f))
                    if (!isPlaying && playbackState == Player.STATE_READY) {
                        GlassPill(
                            background = Palette.Gold.copy(alpha = 0.16f),
                            borderColor = Palette.Gold.copy(alpha = 0.5f),
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = s.t("ПАУЗА", "PAUSED"),
                                color = Palette.GoldLight,
                                fontFamily = Onest,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                letterSpacing = 1.2.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        text = clock,
                        color = Palette.TextPrimary,
                        fontFamily = Onest,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (compact) 15.sp else 17.sp
                    )
                }

                // Bottom information block.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(
                            start = if (compact) 40.dp else 56.dp,
                            end = if (compact) 40.dp else 56.dp,
                            bottom = if (compact) 26.dp else 40.dp
                        )
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassPill(contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)) {
                            RatingBadge(rating = film.rating, votes = null, large = false, language = s.language)
                        }
                        Spacer(Modifier.width(8.dp))
                        MetaChip(text = film.year.toString(), accent = true)
                        if (runtime != null) {
                            Spacer(Modifier.width(8.dp))
                            MetaChip(text = runtime)
                        }
                        if (!film.certificate.isNullOrBlank()) {
                            Spacer(Modifier.width(8.dp))
                            MetaChip(text = film.certificate)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = episodeLabel(film, s.language),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Medium,
                            fontSize = if (compact) 13.sp else 14.sp,
                            maxLines = 1
                        )
                    }

                    Spacer(Modifier.height(if (compact) 10.dp else 16.dp))
                    Text(
                        text = film.title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 34.sp else 48.sp,
                        lineHeight = if (compact) 38.sp else 52.sp,
                        letterSpacing = (-0.3).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = androidx.compose.ui.text.TextStyle(
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.8f),
                                offset = Offset(0f, 3f),
                                blurRadius = 12f
                            )
                        )
                    )
                    val genres = genresLine(film.genres, 3, s.language)
                    if (genres.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = genres.uppercase(),
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 12.sp else 13.sp,
                            letterSpacing = 1.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (film.plot.isNotBlank()) {
                        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
                        Text(
                            text = film.plot,
                            color = Palette.TextPrimary.copy(alpha = 0.88f),
                            fontFamily = Onest,
                            fontSize = if (compact) 14.sp else 16.sp,
                            lineHeight = if (compact) 20.sp else 24.sp,
                            maxLines = if (compact) 2 else 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(if (compact) 10.dp else 16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GoldProgressBar(fraction = progress, modifier = Modifier.weight(1f).height(4.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "${formatTrailerTime(positionMs)} / ${formatTrailerTime(durationMs)}",
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                    if (nextFilm != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = s.t("СЛЕД ТОВА  •  ${nextFilm.title} (${nextFilm.year})", "UP NEXT  •  ${nextFilm.title} (${nextFilm.year})"),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Medium,
                            fontSize = if (compact) 12.sp else 13.sp,
                            letterSpacing = 0.3.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(
                            text = s.t("ИНФОРМАЦИЯ", "INFO"),
                            selected = focusedAction == ACTION_INFO,
                            primary = true
                        )
                        ActionButton(
                            text = s.t("БИБЛИОТЕКА", "LIBRARY"),
                            selected = focusedAction == ACTION_LIBRARY
                        )
                        ActionButton(
                            text = "LIVE TV",
                            selected = focusedAction == ACTION_LIVE
                        )
                        ActionButton(
                            text = s.t("НАСТРОЙКИ", "SETTINGS"),
                            selected = focusedAction == ACTION_SETTINGS
                        )
                        ActionButton(
                            text = "IMDb",
                            selected = focusedAction == ACTION_IMDB
                        )
                        ActionButton(
                            text = s.t("СКРИЙ", "HIDE"),
                            selected = focusedAction == ACTION_HIDE
                        )
                    }

                    Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                    if (focusedAction == ACTION_NONE) {
                        Text(
                            text = s.t(
                                "Натисни  ▼  за да избереш действие  •  ◀ ▶  за друг трейлър",
                                "Press  ▼  for actions  •  ◀ ▶  for another trailer"
                            ),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = if (compact) 12.sp else 13.sp
                        )
                    } else {
                        HintBar(
                            items = listOf(
                                "◀ ▶" to s.t("Избор", "Select"),
                                "OK" to s.t("Потвърди", "Confirm"),
                                "▲" to s.t("Към ефира", "Back to video")
                            )
                        )
                    }
                }
            }
        }

        // Exit confirmation dialog.
        AnimatedVisibility(
            visible = exitDialogVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.80f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth(0.84f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
                        .padding(horizontal = if (compact) 30.dp else 38.dp, vertical = if (compact) 26.dp else 34.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandMark(size = if (compact) 34.dp else 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = s.t("Да излезем ли от канала?", "Leave the channel?"),
                            color = Palette.TextPrimary,
                            fontFamily = Montserrat,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 23.sp else 27.sp,
                            lineHeight = 32.sp
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = s.t(
                            "Текущият трейлър ще продължи от началото, когато отново пуснеш канала от библиотеката.",
                            "The current trailer will restart from the beginning when you open the channel again from the library."
                        ),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = if (compact) 14.sp else 15.sp,
                        lineHeight = 22.sp
                    )
                    Spacer(Modifier.height(if (compact) 20.dp else 26.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton(
                            text = s.t("ОСТАНИ В ЕФИР", "STAY ON AIR"),
                            selected = exitChoice == 0,
                            primary = true
                        )
                        ActionButton(
                            text = s.t("КЪМ БИБЛИОТЕКАТА", "BACK TO LIBRARY"),
                            selected = exitChoice == 1
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    HintBar(
                        items = listOf(
                            "◀ ▶" to s.t("Избор", "Select"),
                            "OK" to s.t("Потвърди", "Confirm"),
                            "BACK" to s.t("Остани", "Stay")
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelBug(
    clock: String,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    GlassPill(
        modifier = modifier,
        background = Color(0xB30A0C12),
        borderColor = Color.White.copy(alpha = 0.12f),
        contentPadding = PaddingValues(
            horizontal = if (compact) 10.dp else 12.dp,
            vertical = if (compact) 6.dp else 7.dp
        )
    ) {
        BrandMark(size = if (compact) 22.dp else 24.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = "CINETRAIL TV",
            color = Palette.TextPrimary,
            fontFamily = Montserrat,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 13.sp else 14.sp,
            letterSpacing = 0.4.sp
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(3.dp).clip(CircleShape).background(Palette.TextTertiary))
        Spacer(Modifier.width(10.dp))
        Text(
            text = "01",
            color = Palette.Gold,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
        Spacer(Modifier.width(11.dp))
        Box(Modifier.size(6.dp).clip(CircleShape).background(Palette.Live))
        Spacer(Modifier.width(6.dp))
        Text(
            text = s.t("В ЕФИРА", "LIVE"),
            color = Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 1.0.sp
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = clock,
            color = Palette.TextSecondary,
            fontFamily = Onest,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun LowerThird(
    film: Film,
    progress: Float,
    positionMs: Long,
    durationMs: Long,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val runtime = formatRuntime(film.runtimeMinutes, s.language)
    Column(modifier = modifier.widthIn(max = 1120.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassPill(contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)) {
                RatingBadge(rating = film.rating, votes = null, large = false, language = s.language)
            }
            Spacer(Modifier.width(8.dp))
            MetaChip(text = film.year.toString(), accent = true)
            if (runtime != null) {
                Spacer(Modifier.width(8.dp))
                MetaChip(text = runtime)
            }
            if (!film.certificate.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                MetaChip(text = film.certificate)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = episodeLabel(film, s.language),
                color = Palette.TextPrimary.copy(alpha = 0.78f),
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 12.sp else 13.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(if (compact) 9.dp else 12.dp))
        Text(
            text = film.title,
            color = Palette.TextPrimary,
            fontFamily = Montserrat,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 30.sp else 40.sp,
            lineHeight = if (compact) 34.sp else 44.sp,
            letterSpacing = (-0.2).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.9f),
                    offset = Offset(0f, 3f),
                    blurRadius = 14f
                )
            )
        )
        val genres = genresLine(film.genres, 3, s.language)
        if (genres.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = genres.uppercase(),
                color = Palette.Gold,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 12.sp else 13.sp,
                letterSpacing = 1.1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(if (compact) 9.dp else 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GoldProgressBar(fraction = progress, modifier = Modifier.weight(1f).height(4.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                text = "${formatTrailerTime(positionMs)} / ${formatTrailerTime(durationMs)}",
                color = Palette.TextPrimary.copy(alpha = 0.82f),
                fontFamily = Onest,
                fontSize = 12.sp,
                maxLines = 1
            )
        }
    }
}

private fun formatTrailerTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}
