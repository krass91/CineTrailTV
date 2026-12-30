package com.cinetrail.tv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinetrail.tv.AddonViewModel
import com.cinetrail.tv.ChannelUiState
import com.cinetrail.tv.ChannelViewModel
import com.cinetrail.tv.data.AddonMetaPreview
import com.cinetrail.tv.data.AppLanguage
import com.cinetrail.tv.data.Film

private sealed interface AppScreen {
    data object Player : AppScreen
    data object Library : AppScreen
    data object Settings : AppScreen
    data object LiveTv : AppScreen
    data object ImdbCatalog : AppScreen
    data class Details(val filmId: String) : AppScreen
    data class AddonDetails(val preview: AddonMetaPreview) : AppScreen
    data class AddonCatalog(
        val addonId: String,
        val catalogType: String,
        val catalogId: String,
        val title: String
    ) : AppScreen
    data class Streams(
        val title: String,
        val type: String,
        val mediaId: String,
        val posterUrl: String?,
        val metaLine: String?
    ) : AppScreen
    data class StreamPlayer(val request: StreamPlayRequest) : AppScreen
}

@Composable
fun CineTrailApp(
    channelViewModel: ChannelViewModel,
    addonViewModel: AddonViewModel,
    onExit: () -> Unit
) {
    val state by channelViewModel.uiState.collectAsStateWithLifecycle()
    val settings by addonViewModel.settings.collectAsStateWithLifecycle()
    val strings = Strings(settings.activeProfile.language)
    // The app opens in the built-in library. The trailer TV channel never starts by itself –
    // it is opened only when the user selects its icon/button.
    val backStack = remember { mutableStateListOf<AppScreen>(AppScreen.Library) }

    fun goBack() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun push(screen: AppScreen) {
        backStack.add(screen)
    }

    fun retryAll() {
        backStack.clear()
        backStack.add(AppScreen.Library)
        channelViewModel.retry()
    }

    fun returnToHome() {
        backStack.clear()
        backStack.add(AppScreen.Library)
    }

    fun playTrailerChannel(film: Film) {
        channelViewModel.playFilm(film.id)
        if (backStack.lastOrNull() != AppScreen.Player) backStack.add(AppScreen.Player)
    }

    fun openStreams(preview: AddonMetaPreview) {
        val metaLine = listOfNotNull(
            preview.releaseInfo,
            preview.imdbRating?.let { "IMDb $it" },
            preview.addonName.takeIf { it.isNotBlank() && it != "IMDb" }
        ).joinToString("  •  ")
        push(
            AppScreen.Streams(
                title = preview.name,
                type = preview.type.ifBlank { "movie" },
                mediaId = preview.id,
                posterUrl = preview.poster,
                metaLine = metaLine.takeIf { it.isNotBlank() }
            )
        )
    }

    CompositionLocalProvider(LocalStrings provides strings) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Palette.Bg)
        ) {
            if (!state.ready) {
                if (state.error != null) {
                    ErrorScreen(
                        error = state.error.orEmpty(),
                        newestYear = state.newestYear,
                        oldestYear = state.oldestYear,
                        onRetry = { retryAll() },
                        onExit = onExit
                    )
                } else {
                    LoadingScreen(state = state)
                }
            } else {
                when (val screen = backStack.lastOrNull() ?: AppScreen.Library) {
                    AppScreen.Player -> PlayerScreen(
                        viewModel = channelViewModel,
                        state = state,
                        onOpenDetails = { film -> push(AppScreen.Details(film.id)) },
                        onOpenCatalog = { returnToHome() },
                        onOpenLiveTv = { if (backStack.lastOrNull() != AppScreen.LiveTv) push(AppScreen.LiveTv) },
                        onOpenSettings = { if (backStack.lastOrNull() != AppScreen.Settings) push(AppScreen.Settings) },
                        onOpenImdbCatalog = { if (backStack.lastOrNull() != AppScreen.ImdbCatalog) push(AppScreen.ImdbCatalog) },
                        // Leaving the channel always returns to the Library / Home interface.
                        onExit = { returnToHome() }
                    )

                    AppScreen.Library -> LibraryScreen(
                        viewModel = channelViewModel,
                        addonViewModel = addonViewModel,
                        state = state,
                        onOpenChannel = { if (backStack.lastOrNull() != AppScreen.Player) push(AppScreen.Player) },
                        onOpenDetails = { film -> push(AppScreen.Details(film.id)) },
                        onOpenAddonDetails = { preview -> push(AppScreen.AddonDetails(preview)) },
                        onOpenAddonCatalog = { addonId, catalogType, catalogId, title ->
                            push(AppScreen.AddonCatalog(addonId, catalogType, catalogId, title))
                        },
                        onOpenImdbCatalogWithFilter = { filter ->
                            channelViewModel.openImdbBrowser(filter)
                            if (backStack.lastOrNull() != AppScreen.ImdbCatalog) push(AppScreen.ImdbCatalog)
                        },
                        onOpenImdbCatalog = { push(AppScreen.ImdbCatalog) },
                        onOpenLiveTv = { push(AppScreen.LiveTv) },
                        onOpenSettings = { push(AppScreen.Settings) },
                        onBack = { if (backStack.size > 1) goBack() else onExit() }
                    )

                    AppScreen.Settings -> SettingsScreen(
                        viewModel = addonViewModel,
                        onBack = { goBack() },
                        onOpenLiveTv = { push(AppScreen.LiveTv) },
                        onOpenImdbCatalog = { push(AppScreen.ImdbCatalog) }
                    )

                    AppScreen.LiveTv -> LiveTvScreen(
                        viewModel = addonViewModel,
                        onPlay = { request -> push(AppScreen.StreamPlayer(request)) },
                        onOpenSettings = { push(AppScreen.Settings) },
                        onBack = { goBack() }
                    )

                    AppScreen.ImdbCatalog -> ImdbCatalogScreen(
                        viewModel = channelViewModel,
                        onOpenDetails = { preview -> push(AppScreen.AddonDetails(preview)) },
                        onBack = { goBack() }
                    )

                    is AppScreen.Details -> {
                        val film = state.films.firstOrNull { it.id == screen.filmId }
                        if (film != null) {
                            val preview = film.toMetaPreview()
                            DetailsScreen(
                                film = film,
                                onWatchTrailerChannel = { playTrailerChannel(film) },
                                onWatchStreams = { openStreams(preview) },
                                onBack = { goBack() }
                            )
                        } else {
                            LaunchedEffect(screen.filmId) { goBack() }
                        }
                    }

                    is AppScreen.AddonCatalog -> AddonCatalogScreen(
                        viewModel = addonViewModel,
                        addonId = screen.addonId,
                        catalogType = screen.catalogType,
                        catalogId = screen.catalogId,
                        onOpenDetails = { preview -> push(AppScreen.AddonDetails(preview)) },
                        onBack = { goBack() }
                    )

                    is AppScreen.AddonDetails -> {
                        val preview = screen.preview
                        AddonDetailsScreen(
                            viewModel = addonViewModel,
                            preview = preview,
                            channelFilm = state.films.firstOrNull { it.id == preview.id },
                            onWatchStreams = { openStreams(preview) },
                            onWatchTrailerChannel = { film -> playTrailerChannel(film) },
                            onBack = { goBack() }
                        )
                    }

                    is AppScreen.Streams -> StreamsScreen(
                        viewModel = addonViewModel,
                        title = screen.title,
                        type = screen.type,
                        mediaId = screen.mediaId,
                        posterUrl = screen.posterUrl,
                        metaLine = screen.metaLine,
                        onPlay = { request -> push(AppScreen.StreamPlayer(request)) },
                        onOpenSettings = { push(AppScreen.Settings) },
                        onBack = { goBack() }
                    )

                    is AppScreen.StreamPlayer -> StreamPlayerScreen(
                        viewModel = addonViewModel,
                        request = screen.request,
                        onBack = { goBack() }
                    )
                }
            }
        }
    }
}

private fun Film.toMetaPreview(): AddonMetaPreview = AddonMetaPreview(
    id = id,
    type = "movie",
    name = title,
    poster = posterUrl,
    posterShape = "poster",
    background = backdropUrl ?: posterUrl,
    description = plot.takeIf { it.isNotBlank() },
    releaseInfo = year.toString(),
    imdbRating = rating?.let { if (it > 0) String.format(java.util.Locale.US, "%.1f", it) else null },
    genres = genres,
    addonId = "",
    addonName = "IMDb",
    catalogId = "cinetrail"
)

@Composable
private fun LoadingScreen(state: ChannelUiState) {
    val s = LocalStrings.current
    val transition = rememberInfiniteTransition(label = "loading-glow")
    val glow by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "loading-alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF2A1D06), Color(0xFF0B0C12), Palette.Bg),
                        radius = 1100f
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(154.dp)
                        .alpha(0.35f + glow * 0.65f)
                        .clip(CircleShape)
                        .background(Palette.Gold.copy(alpha = 0.10f))
                        .border(1.dp, Palette.Gold.copy(alpha = 0.16f), CircleShape)
                )
                BrandMark(size = 98.dp)
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Palette.TextPrimary)) { append("CINETRAIL") }
                    append(" ")
                    withStyle(SpanStyle(color = Palette.Gold)) { append("TV") }
                },
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = 42.sp,
                lineHeight = 48.sp,
                letterSpacing = 0.8.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = s.t("НОВИТЕ ФИЛМОВИ ТРЕЙЛЪРИ В ЕФИР", "NEW MOVIE TRAILERS ON AIR"),
                color = Palette.Gold,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 2.2.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(34.dp))
            CircularProgressIndicator(
                color = Palette.Gold,
                trackColor = Color.White.copy(alpha = 0.08f),
                strokeWidth = 3.dp,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = s.t("Настройваме ефира…", "Tuning the channel…"),
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = 17.sp,
                letterSpacing = 0.3.sp
            )
            Spacer(Modifier.height(7.dp))
            Text(
                text = s.t(
                    "Подреждаме филмите от ${state.newestYear} към ${state.oldestYear}. Първите трейлъри тръгват след секунди.",
                    "Lining up films from ${state.newestYear} to ${state.oldestYear}. The first trailers start in seconds."
                ),
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 44.dp, vertical = 26.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s.t(
                    "КАНАЛ 01  •  ЕФИР ${state.newestYear} → ${state.oldestYear}",
                    "CHANNEL 01  •  ON AIR ${state.newestYear} → ${state.oldestYear}"
                ),
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                letterSpacing = 1.3.sp
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = s.t("Данни и трейлъри: IMDb", "Data & trailers: IMDb"),
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun ErrorScreen(
    error: String,
    newestYear: Int,
    oldestYear: Int,
    onRetry: () -> Unit,
    onExit: () -> Unit
) {
    val s = LocalStrings.current
    var selected by remember { mutableIntStateOf(0) }
    val rootFocus = remember { FocusRequester() }

    BackHandler(onBack = onExit)

    LaunchedEffect(Unit) {
        rootFocus.requestFocus()
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        if (native.action != AndroidKeyEvent.ACTION_DOWN) return false
        if (native.repeatCount > 0) {
            return native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT ||
                native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT ||
                native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP ||
                native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
        }
        return when (native.keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                selected = 1 - selected
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            AndroidKeyEvent.KEYCODE_SPACE,
            AndroidKeyEvent.KEYCODE_BUTTON_A -> {
                if (selected == 0) onRetry() else onExit()
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF14111A), Palette.Bg, Color.Black)
                )
            )
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { onKeyEvent(it) }
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 48.dp, vertical = 32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrandLockup(markSize = 30.dp, textSize = 18.sp, showLive = false)
            Spacer(Modifier.weight(1f))
            Text(
                text = s.t("ЕФИР $newestYear → $oldestYear", "ON AIR $newestYear → $oldestYear"),
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                letterSpacing = 1.2.sp
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 820.dp)
                .padding(horizontal = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GlassPill(
                background = Palette.Live.copy(alpha = 0.14f),
                borderColor = Palette.Live.copy(alpha = 0.5f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Palette.Live))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s.t("НЯМА ВРЪЗКА С ЕФИРА", "NO SIGNAL"),
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 1.3.sp
                )
            }
            Spacer(Modifier.height(22.dp))
            Text(
                text = s.t("Не успяхме да заредим трейлърите", "Could not load the trailers"),
                color = Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = 36.sp,
                lineHeight = 44.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = localizeError(s, error),
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = 16.sp,
                lineHeight = 25.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton(
                    text = s.t("ОПИТАЙ ОТНОВО", "TRY AGAIN"),
                    selected = selected == 0,
                    primary = true
                )
                ActionButton(
                    text = s.t("ИЗХОД", "EXIT"),
                    selected = selected == 1
                )
            }
            Spacer(Modifier.height(18.dp))
            HintBar(
                items = listOf(
                    "◀ ▶" to s.t("Избор", "Select"),
                    "OK" to s.t("Потвърди", "Confirm"),
                    "BACK" to s.t("Изход", "Exit")
                )
            )
        }
    }
}
