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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.cinetrail.tv.data.LiveChannel
import com.cinetrail.tv.data.LiveChannelGroup
import com.cinetrail.tv.data.openExternalUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface LiveDisplayItem {
    data class Header(val group: LiveChannelGroup) : LiveDisplayItem
    data class ChannelRow(val group: LiveChannelGroup, val channel: LiveChannel, val channelIndex: Int) : LiveDisplayItem
}

@Composable
fun LiveTvScreen(
    viewModel: AddonViewModel,
    onPlay: (StreamPlayRequest) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.liveTv.collectAsStateWithLifecycle()
    val activeAddons by viewModel.activeAddons.collectAsStateWithLifecycle()
    val addonSignature = activeAddons.joinToString(",") { it.id }
    val groups = state.groups
    val displayItems = remember(groups) {
        buildList {
            var running = 0
            groups.forEach { group ->
                add(LiveDisplayItem.Header(group))
                group.channels.forEach { channel ->
                    add(LiveDisplayItem.ChannelRow(group, channel, running))
                    running++
                }
            }
        }
    }
    val channels = remember(groups) { groups.flatMap { it.channels } }

    BackHandler(onBack = onBack)

    var selected by remember { mutableIntStateOf(0) }
    var resolvingChannelId by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val rootFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        rootFocus.requestFocus()
    }

    LaunchedEffect(addonSignature) {
        viewModel.loadLiveTv()
    }

    LaunchedEffect(selected, displayItems.size) {
        val target = displayItems.indexOfFirst { it is LiveDisplayItem.ChannelRow && it.channelIndex == selected }
        if (target >= 0) runCatching { listState.animateScrollToItem(target) }
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3400L)
            notice = null
        }
    }

    fun tune(channel: LiveChannel) {
        if (resolvingChannelId != null) return
        resolvingChannelId = channel.id
        scope.launch {
            val streams = try {
                viewModel.resolveLiveStreams(channel)
            } catch (_: Exception) {
                emptyList()
            }
            resolvingChannelId = null
            val stream = streams.firstOrNull { it.directUrl != null }
                ?: streams.firstOrNull { it.isTorrent }
                ?: streams.firstOrNull()
            if (stream == null) {
                notice = s.t(
                    "Каналът „${channel.name}“ не върна работещ поток. Опитай отново след малко.",
                    "Channel \"${channel.name}\" returned no working stream. Try again in a moment."
                )
                return@launch
            }
            if (stream.isExternalOnly) {
                val url = stream.externalUrl ?: stream.ytId?.let { "https://www.youtube.com/watch?v=$it" }
                if (url != null && openExternalUrl(context, url)) return@launch
                notice = s.t("Каналът е достъпен само във външно приложение.", "This channel is only available in an external app.")
                return@launch
            }
            onPlay(
                StreamPlayRequest(
                    title = channel.name,
                    addonName = stream.addonName.ifBlank { channel.addonName },
                    stream = stream,
                    isLive = true,
                    poster = channel.poster ?: channel.logo,
                    mediaType = channel.type,
                    mediaId = channel.id
                )
            )
        }
    }

    fun onKey(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        if (native.action != AndroidKeyEvent.ACTION_DOWN) return false
        val code = native.keyCode
        val isUp = code == AndroidKeyEvent.KEYCODE_DPAD_UP || code == AndroidKeyEvent.KEYCODE_CHANNEL_UP || code == AndroidKeyEvent.KEYCODE_PAGE_UP
        val isDown = code == AndroidKeyEvent.KEYCODE_DPAD_DOWN || code == AndroidKeyEvent.KEYCODE_CHANNEL_DOWN || code == AndroidKeyEvent.KEYCODE_PAGE_DOWN
        val isCenter = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
            code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER || code == AndroidKeyEvent.KEYCODE_SPACE ||
            code == AndroidKeyEvent.KEYCODE_BUTTON_A
        val isLeftRight = code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
        if (isLeftRight) return true
        if (state.loading && channels.isEmpty()) return isUp || isDown || isCenter
        if (channels.isEmpty()) {
            if (!isCenter) return isUp || isDown
            if (native.repeatCount > 0 || resolvingChannelId != null) return true
            val hasLiveCatalogs = activeAddons.any { addon ->
                addon.catalogs.any { (it.type == "tv" || it.type == "channel") && !it.searchOnly }
            }
            if (hasLiveCatalogs) viewModel.loadLiveTv(force = true) else onOpenSettings()
            return true
        }
        when {
            isUp -> {
                if (selected > 0) selected--
                return true
            }
            isDown -> {
                if (selected < channels.lastIndex) selected++
                return true
            }
            isCenter -> {
                if (native.repeatCount == 0) channels.getOrNull(selected.coerceIn(0, channels.lastIndex))?.let { tune(it) }
                return true
            }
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

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF101420), Palette.Bg, Color(0xFF040406))))
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Header.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = side, end = side, top = top, bottom = if (compact) 10.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandLockup(markSize = if (compact) 26.dp else 30.dp, textSize = if (compact) 16.sp else 18.sp, showLive = false)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = 0.2f)))
                Spacer(Modifier.width(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Palette.Live))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "LIVE TV",
                        color = Palette.Gold,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 12.sp else 13.sp,
                        letterSpacing = 1.7.sp
                    )
                }
                Spacer(Modifier.weight(1f))
                if (channels.isNotEmpty()) {
                    Text(
                        text = s.t(
                            "${channels.size} канала  •  ${groups.size} каталога",
                            "${channels.size} channels  •  ${groups.size} catalogs"
                        ),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = s.t("Телевизия на живо от добавки", "Live TV from addons"),
                color = Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 25.sp else 33.sp,
                lineHeight = if (compact) 29.sp else 38.sp,
                modifier = Modifier.padding(horizontal = side)
            )
            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))

            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when {
                    state.loading && channels.isEmpty() -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).widthIn(max = 720.dp).padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = Palette.Gold, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = s.t("Зареждаме каналите от Live TV добавките…", "Loading channels from Live TV addons…"),
                                color = Palette.TextPrimary,
                                fontFamily = Onest,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 17.sp
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(
                                text = s.t(
                                    "Famelack Live TV е безплатен сървър и първото му събуждане може да отнеме до 60 секунди. Каналите се появяват автоматично.",
                                    "Famelack Live TV is a free server and its first wake-up can take up to 60 seconds. Channels appear automatically."
                                ),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }

                    channels.isEmpty() && !state.loading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).widthIn(max = 760.dp).padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrandMark(size = 64.dp)
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = s.t("Няма налични Live TV канали", "No Live TV channels available"),
                                color = Palette.TextPrimary,
                                fontFamily = Montserrat,
                                fontWeight = FontWeight.Bold,
                                fontSize = 27.sp,
                                lineHeight = 33.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = s.t(
                                    "Инсталирай Live TV добавка от Настройки → Добавки (готови са Famelack Live TV с български канали, Pluto TV и USA TV Next) или добави свой manifest URL с ресурс „catalog“ и тип „tv“.",
                                    "Install a Live TV addon from Settings → Addons (Famelack Live TV with Bulgarian channels, Pluto TV and USA TV Next are ready) or add your own manifest URL with a \"catalog\" resource and type \"tv\"."
                                ),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = s.t("OK  →  НАСТРОЙКИ / ДОБАВКИ", "OK  →  SETTINGS / ADDONS"),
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
                            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
                        ) {
                            items(
                                count = displayItems.size,
                                key = { index ->
                                    when (val item = displayItems[index]) {
                                        is LiveDisplayItem.Header -> "header:${item.group.key}"
                                        is LiveDisplayItem.ChannelRow -> "channel:${item.channel.id}:${item.channelIndex}"
                                    }
                                }
                            ) { index ->
                                when (val item = displayItems[index]) {
                                    is LiveDisplayItem.Header -> LiveGroupHeader(item.group, compact, s)
                                    is LiveDisplayItem.ChannelRow -> LiveChannelRow(
                                        channel = item.channel,
                                        group = item.group,
                                        selected = item.channelIndex == selected,
                                        resolving = resolvingChannelId == item.channel.id,
                                        compact = compact,
                                        strings = s
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.loading && channels.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(horizontal = side, vertical = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xE60D0F17))
                            .border(1.dp, Palette.Gold.copy(alpha = 0.4f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = s.t("Обновяваме каналите…", "Refreshing channels…"),
                            color = Palette.TextPrimary,
                            fontFamily = Onest,
                            fontSize = 12.sp
                        )
                    }
                }

                notice?.let { message ->
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 24.dp, vertical = 12.dp)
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
                    "OK" to s.t("Гледай на живо", "Watch live"),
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
private fun LiveGroupHeader(group: LiveChannelGroup, compact: Boolean, strings: Strings) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (compact) 6.dp else 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(if (compact) 17.dp else 20.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Palette.Gold)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = group.title,
            color = Palette.TextPrimary,
            fontFamily = Montserrat,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 18.sp else 21.sp,
            lineHeight = if (compact) 23.sp else 27.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(10.dp))
        GlassPill(
            background = Palette.Gold.copy(alpha = 0.11f),
            borderColor = Palette.Gold.copy(alpha = 0.35f),
            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
        ) {
            Text(
                text = group.addonName.uppercase(),
                color = Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = strings.t("${group.channels.size} канала", "${group.channels.size} channels"),
            color = Palette.TextTertiary,
            fontFamily = Onest,
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun LiveChannelRow(
    channel: LiveChannel,
    group: LiveChannelGroup,
    selected: Boolean,
    resolving: Boolean,
    compact: Boolean,
    strings: Strings
) {
    val shape = RoundedCornerShape(if (compact) 14.dp else 16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) Color(0xFF1A1D2A) else Color(0xFF0D0F16))
            .border(if (selected) 2.dp else 1.dp, if (selected) Palette.Gold else Color(0xFF20232F), shape)
            .padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 54.dp else 64.dp)
                .clip(RoundedCornerShape(if (compact) 11.dp else 13.dp))
                .background(Color(0xFF080A10))
                .border(1.dp, if (selected) Palette.Gold.copy(alpha = 0.55f) else Color(0xFF252938), RoundedCornerShape(if (compact) 11.dp else 13.dp)),
            contentAlignment = Alignment.Center
        ) {
            val image = channel.logo?.takeIf { it.isNotBlank() } ?: channel.poster
            if (!image.isNullOrBlank()) {
                NetworkImage(
                    url = image,
                    contentDescription = channel.name,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    width = 240,
                    placeholderMarkSize = 22.dp
                )
            } else {
                BrandMark(size = 30.dp)
            }
        }
        Spacer(Modifier.width(if (compact) 12.dp else 15.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                color = Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 16.sp else 18.sp,
                lineHeight = if (compact) 20.sp else 23.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val genres = channel.genres.take(3).joinToString(" • ")
            val meta = listOfNotNull(
                genres.takeIf { it.isNotBlank() },
                group.addonName,
                channel.releaseInfo?.takeIf { it.isNotBlank() && !it.equals("LIVE", true) }
            ).joinToString("  •  ")
            Text(
                text = meta.ifBlank { strings.t("Канал на живо", "Live channel") },
                color = if (selected) Palette.Gold.copy(alpha = 0.95f) else Palette.TextSecondary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 11.sp else 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        when {
            resolving -> {
                CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.t("Свързваме…", "Tuning in…"),
                    color = Palette.GoldLight,
                    fontFamily = Onest,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
            }
            selected -> {
                GlassPill(
                    background = Palette.Gold,
                    borderColor = Palette.GoldLight,
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(Palette.Live))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.t("ГЛЕДАЙ", "WATCH"),
                        color = Color(0xFF1B1300),
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 0.7.sp
                    )
                }
            }
            else -> PlayGlyph(color = Palette.TextTertiary, size = 15.dp)
        }
    }
}
