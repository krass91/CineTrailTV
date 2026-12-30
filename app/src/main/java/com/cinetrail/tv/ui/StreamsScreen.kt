package com.cinetrail.tv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinetrail.tv.AddonViewModel
import com.cinetrail.tv.data.AddonStream
import com.cinetrail.tv.data.openExternalUrl
import com.cinetrail.tv.player.DeviceCodecs
import kotlinx.coroutines.delay

@Composable
fun StreamsScreen(
    viewModel: AddonViewModel,
    title: String,
    type: String,
    mediaId: String,
    posterUrl: String?,
    metaLine: String?,
    onPlay: (StreamPlayRequest) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val state by viewModel.streams.collectAsStateWithLifecycle()
    val activeAddons by viewModel.activeAddons.collectAsStateWithLifecycle()
    val addonSignature = activeAddons.joinToString(",") { it.id }
    val rawItems = if (state.key == "$type:$mediaId") state.streams else emptyList()
    // Prefer streams this device can actually decode (H.264 first, unsupported HEVC/AV1 last)
    // while keeping the addon/seeder order inside each group.
    val items = remember(rawItems) {
        rawItems.sortedBy { DeviceCodecs.streamRank(it.title, it.name, it.qualityLabel) }
    }
    val loading = state.key != "$type:$mediaId" || state.loading

    BackHandler(onBack = onBack)

    var selected by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val rootFocus = remember { FocusRequester() }

    LaunchedEffect(type, mediaId, addonSignature) {
        viewModel.loadStreams(type, mediaId)
    }

    LaunchedEffect(Unit) {
        rootFocus.requestFocus()
    }

    LaunchedEffect(state.key, state.loading) {
        if (!state.loading) selected = 0
    }

    LaunchedEffect(selected, items.size) {
        if (items.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(selected.coerceIn(0, items.lastIndex)) }
        }
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3200L)
            notice = null
        }
    }

    fun choose(stream: AddonStream) {
        if (stream.isExternalOnly) {
            val url = stream.externalUrl ?: stream.ytId?.let { "https://www.youtube.com/watch?v=$it" }
            if (url != null && openExternalUrl(context, url)) return
            notice = s.t(
                "Този поток е само външен (YouTube/браузър) и не може да се отвори на това устройство.",
                "This stream is external only (YouTube/browser) and cannot be opened on this device."
            )
            return
        }
        onPlay(
            StreamPlayRequest(
                title = title,
                addonName = stream.addonName,
                stream = stream,
                isLive = false,
                poster = posterUrl,
                mediaType = type,
                mediaId = mediaId
            )
        )
    }

    fun onKey(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        if (native.action != AndroidKeyEvent.ACTION_DOWN) return false
        val code = native.keyCode
        val isUp = code == AndroidKeyEvent.KEYCODE_DPAD_UP
        val isDown = code == AndroidKeyEvent.KEYCODE_DPAD_DOWN
        val isCenter = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
            code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER || code == AndroidKeyEvent.KEYCODE_SPACE ||
            code == AndroidKeyEvent.KEYCODE_BUTTON_A
        if (loading) {
            return isUp || isDown || isCenter || code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
        }
        if (items.isEmpty()) {
            if (!isCenter) return isUp || isDown || code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
            if (native.repeatCount > 0) return true
            when {
                state.queriedAddons == 0 -> onOpenSettings()
                state.failedAddons > 0 -> viewModel.loadStreams(type, mediaId, force = true)
                else -> viewModel.loadStreams(type, mediaId, force = true)
            }
            return true
        }
        when {
            isUp -> {
                if (selected > 0) selected--
                return true
            }
            isDown -> {
                if (selected < items.lastIndex) selected++
                return true
            }
            isCenter -> {
                if (native.repeatCount == 0) choose(items[selected.coerceIn(0, items.lastIndex)])
                return true
            }
            code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> return true
        }
        return false
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { onKey(it) }
    ) {
        val compact = maxHeight < 600.dp
        val side = if (compact) 36.dp else 56.dp
        val top = if (compact) 20.dp else 34.dp

        // Subtle cinematic backdrop.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF131624), Palette.Bg, Color(0xFF040406))
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xAA0A0C13), Color.Transparent)
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = side, end = side, top = top, bottom = if (compact) 8.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandLockup(markSize = if (compact) 26.dp else 30.dp, textSize = if (compact) 16.sp else 18.sp, showLive = false)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = 0.2f)))
                Spacer(Modifier.width(14.dp))
                Text(
                    text = s.t("ИЗТОЧНИЦИ", "STREAMS"),
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    letterSpacing = 1.7.sp
                )
                Spacer(Modifier.weight(1f))
                if (!loading) {
                    Text(
                        text = s.t(
                            "${items.size} потока  •  ${state.queriedAddons} добавки",
                            "${items.size} streams  •  ${state.queriedAddons} addons"
                        ),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }

            // Film / channel heading.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = side),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!posterUrl.isNullOrBlank()) {
                    NetworkImage(
                        url = posterUrl,
                        contentDescription = title,
                        modifier = Modifier
                            .width(if (compact) 52.dp else 64.dp)
                            .height(if (compact) 76.dp else 94.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        width = 240,
                        placeholderMarkSize = 20.dp
                    )
                    Spacer(Modifier.width(if (compact) 14.dp else 18.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 24.sp else 32.sp,
                        lineHeight = if (compact) 28.sp else 38.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!metaLine.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = metaLine,
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Medium,
                            fontSize = if (compact) 12.sp else 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 8.dp else 14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    loading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = Palette.Gold, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = if (state.queriedAddons > 0) {
                                    s.t("Търсим потоци в ${state.queriedAddons} добавки…", "Searching ${state.queriedAddons} addons for streams…")
                                } else {
                                    s.t("Търсим потоци…", "Searching for streams…")
                                },
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 15.sp
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = s.t(
                                    "Torrentio може да отнеме няколко секунди.",
                                    "Torrentio may take a few seconds."
                                ),
                                color = Palette.TextTertiary,
                                fontFamily = Onest,
                                fontSize = 12.sp
                            )
                        }
                    }

                    items.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .widthIn(max = 760.dp)
                                .padding(horizontal = 30.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrandMark(size = 64.dp)
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = if (state.queriedAddons == 0) {
                                    s.t("Няма инсталирана добавка за потоци", "No stream addon installed")
                                } else {
                                    s.t("Няма намерени потоци", "No streams found")
                                },
                                color = Palette.TextPrimary,
                                fontFamily = Montserrat,
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp,
                                lineHeight = 32.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (state.queriedAddons == 0) {
                                    s.t(
                                        "Инсталирай Torrentio или друга Stremio/Nuvio добавка за потоци от Настройки → Добавки, после натисни OK, за да опиташ отново.",
                                        "Install Torrentio or another Stremio/Nuvio stream addon from Settings → Addons, then press OK to try again."
                                    )
                                } else {
                                    s.t(
                                        "Добавките не върнаха източници за този филм. Натисни OK за ново търсене или опитай друг филм.",
                                        "The addons returned no sources for this title. Press OK to search again or try another film."
                                    )
                                },
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 14.sp,
                                lineHeight = 21.sp
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = if (state.queriedAddons == 0) {
                                    s.t("OK  →  НАСТРОЙКИ", "OK  →  SETTINGS")
                                } else {
                                    s.t("OK  →  НОВО ТЪРСЕНЕ", "OK  →  SEARCH AGAIN")
                                },
                                color = Palette.GoldLight,
                                fontFamily = Onest,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 0.7.sp
                            )
                        }
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = side, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 9.dp)
                        ) {
                            itemsIndexed(
                                items = items,
                                key = { index, stream -> "${stream.stableKey()}:$index" }
                            ) { index, stream ->
                                StreamRow(
                                    stream = stream,
                                    selected = index == selected,
                                    compact = compact,
                                    strings = s,
                                    unsupportedCodec = DeviceCodecs.unsupportedCodecLabel(stream.title, stream.name, stream.qualityLabel),
                                    onClick = {
                                        selected = index
                                        choose(stream)
                                    }
                                )
                            }
                        }
                    }
                }

                notice?.let { message ->
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 24.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xF21A1D29))
                            .border(1.dp, Palette.Live.copy(alpha = 0.6f), RoundedCornerShape(50))
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = message, color = Palette.TextPrimary, fontFamily = Onest, fontSize = 13.sp)
                    }
                }
            }

            HintBar(
                items = listOf(
                    "▲ ▼" to s.t("Избор", "Select"),
                    "OK" to s.t("Гледай", "Play"),
                    "BACK" to s.t("Назад", "Back")
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF07080C))
                    .padding(horizontal = side, vertical = if (compact) 9.dp else 12.dp)
            )
        }
    }
}

@Composable
private fun StreamRow(
    stream: AddonStream,
    selected: Boolean,
    compact: Boolean,
    strings: Strings,
    unsupportedCodec: String?,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(if (compact) 14.dp else 16.dp)
    val headline = stream.title?.lineSequence()?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        ?: stream.displayName
    val tags = buildList {
        add(stream.addonName)
        if (stream.isTorrent) add(strings.t("торент", "torrent"))
        if (stream.directUrl != null) add(strings.t("директен", "direct"))
        if (stream.isExternalOnly) add("YouTube / ${strings.t("външен", "external")}")
        if (unsupportedCodec != null) add("⚠ $unsupportedCodec ${strings.t("не се поддържа", "unsupported")}")
        stream.sizeLabel?.let { add(it) }
        stream.seeds?.let { add(strings.t("сийдъри", "seeders") + " $it") }
        stream.providerLabel?.let { add(it) }
    }.joinToString("  •  ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) Color(0xFF1A1D2A) else Color(0xFF0D0F16))
            .border(if (selected) 2.dp else 1.dp, if (selected) Palette.Gold else Color(0xFF20232F), shape)
            .padding(horizontal = if (compact) 12.dp else 15.dp, vertical = if (compact) 9.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Quality / type badge.
        Box(
            modifier = Modifier
                .width(if (compact) 62.dp else 74.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (selected) Palette.Gold.copy(alpha = 0.17f) else Color(0xFF090B11))
                .border(1.dp, if (selected) Palette.Gold.copy(alpha = 0.55f) else Color(0xFF242836), RoundedCornerShape(11.dp))
                .padding(vertical = if (compact) 9.dp else 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stream.qualityLabel.ifBlank { if (stream.isTorrent) "P2P" else "URL" },
                color = if (selected) Palette.GoldLight else Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 13.sp else 15.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(if (compact) 12.dp else 15.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = headline,
                color = Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 14.sp else 16.sp,
                lineHeight = if (compact) 18.sp else 21.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = tags,
                color = when {
                    unsupportedCodec != null -> Palette.Live.copy(alpha = 0.92f)
                    selected -> Palette.Gold.copy(alpha = 0.95f)
                    else -> Palette.TextSecondary
                },
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 11.sp else 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!compact) {
                val secondary = stream.title?.lineSequence()?.drop(1)?.map { it.trim() }?.filter { it.isNotBlank() }?.joinToString(" • ")
                if (!secondary.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = secondary,
                        color = Palette.TextTertiary,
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
        if (selected) {
            GlassPill(
                background = Palette.Gold,
                borderColor = Palette.GoldLight,
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)
            ) {
                Text(
                    text = strings.t("ГЛЕДАЙ", "PLAY"),
                    color = Color(0xFF1B1300),
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 0.7.sp
                )
            }
        } else if (unsupportedCodec != null) {
            GlassPill(
                background = Palette.Live.copy(alpha = 0.14f),
                borderColor = Palette.Live.copy(alpha = 0.55f),
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "⚠ $unsupportedCodec",
                    color = Palette.Live,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
            }
        } else {
            PlayGlyph(color = Palette.TextTertiary, size = 15.dp)
        }
    }
}
