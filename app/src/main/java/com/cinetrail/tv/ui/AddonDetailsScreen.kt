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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinetrail.tv.AddonViewModel
import com.cinetrail.tv.data.AddonMetaDetails
import com.cinetrail.tv.data.AddonMetaPreview
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.util.genresLine

/**
 * Details page for an item coming from a Stremio/Nuvio addon catalog or from the full IMDb
 * catalogue browser. Metadata is fetched from installed meta addons (Cinemeta) when available;
 * the catalog preview is shown immediately in the meantime.
 */
@Composable
fun AddonDetailsScreen(
    viewModel: AddonViewModel,
    preview: AddonMetaPreview,
    channelFilm: Film?,
    onWatchStreams: () -> Unit,
    onWatchTrailerChannel: (Film) -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val activeAddons by viewModel.activeAddons.collectAsStateWithLifecycle()
    val addonSignature = activeAddons.joinToString(",") { it.id }
    var details by remember(preview.id) { mutableStateOf<AddonMetaDetails?>(null) }
    var metaLoading by remember(preview.id) { mutableStateOf(true) }

    BackHandler(onBack = onBack)

    LaunchedEffect(preview.id, addonSignature) {
        metaLoading = true
        details = runCatching { viewModel.loadMeta(preview) }.getOrNull()
        metaLoading = false
    }

    val title = details?.name ?: preview.name
    val poster = details?.poster ?: preview.poster
    val background = details?.background ?: preview.background ?: poster
    val description = details?.description?.takeIf { it.isNotBlank() } ?: preview.description
    val releaseInfo = details?.releaseInfo ?: preview.releaseInfo
    val rating = details?.imdbRating ?: preview.ratingValue ?: preview.imdbRating?.toDoubleOrNull()
    val genres = details?.genres?.takeIf { it.isNotEmpty() } ?: preview.genres
    val runtime = details?.runtime
    val sourceName = details?.addonName?.takeIf { it.isNotBlank() } ?: preview.addonName.ifBlank { "IMDb" }
    val yearText = releaseInfo?.take(4)?.takeIf { it.all(Char::isDigit) } ?: preview.yearText

    val actionWatch = 0
    val actionTrailer = 1
    val actionBack = if (channelFilm != null) 2 else 1
    val actionCount = if (channelFilm != null) 3 else 2

    var selectedAction by remember(preview.id) { mutableIntStateOf(actionWatch) }
    val rootFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        rootFocus.requestFocus()
    }

    fun perform(action: Int) {
        when (action) {
            actionWatch -> onWatchStreams()
            actionTrailer -> channelFilm?.let(onWatchTrailerChannel)
            actionBack -> onBack()
        }
    }

    fun onKey(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        if (native.action != AndroidKeyEvent.ACTION_DOWN) return false
        if (native.repeatCount > 0) {
            return native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT || native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT ||
                native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP || native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
        }
        return when (native.keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                selectedAction = (selectedAction + actionCount - 1) % actionCount
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                selectedAction = (selectedAction + 1) % actionCount
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            AndroidKeyEvent.KEYCODE_SPACE,
            AndroidKeyEvent.KEYCODE_BUTTON_A -> {
                perform(selectedAction)
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> false
        }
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
        val posterWidth = if (compact) 184.dp else 244.dp
        val gap = if (compact) 26.dp else 38.dp

        NetworkImage(
            url = background,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(alpha = 0.68f),
            width = 1280,
            placeholderMarkSize = 72.dp
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Palette.Bg.copy(alpha = 0.95f),
                        0.34f to Palette.Bg.copy(alpha = 0.84f),
                        0.70f to Palette.Bg.copy(alpha = 0.44f),
                        1f to Palette.Bg.copy(alpha = 0.80f)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Palette.Bg.copy(alpha = 0.76f),
                        0.22f to Color.Transparent,
                        0.66f to Palette.Bg.copy(alpha = 0.24f),
                        1f to Palette.Bg
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = side, vertical = top),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandLockup(markSize = if (compact) 26.dp else 30.dp, textSize = if (compact) 16.sp else 18.sp, showLive = false)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = 0.2f)))
                Spacer(Modifier.width(14.dp))
                Text(
                    text = s.t("ФИЛМОВА ИНФОРМАЦИЯ", "FILM INFORMATION"),
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    letterSpacing = 1.6.sp
                )
                Spacer(Modifier.weight(1f))
                if (metaLoading) {
                    Text(
                        text = s.t("Зареждаме данните…", "Loading details…"),
                        color = Palette.TextTertiary,
                        fontFamily = Onest,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.width(12.dp))
                }
                GlassPill(
                    background = Color(0xD90D0F17),
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = sourceName.uppercase(),
                        color = Palette.GoldLight,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 0.9.sp,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = side, end = side, bottom = if (compact) 18.dp else 28.dp)
            ) {
                Column(modifier = Modifier.width(posterWidth)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(if (compact) 16.dp else 20.dp))
                            .background(Palette.Surface)
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(if (compact) 16.dp else 20.dp))
                    ) {
                        NetworkImage(
                            url = poster,
                            contentDescription = title,
                            modifier = Modifier.fillMaxSize(),
                            width = 600,
                            placeholderMarkSize = 50.dp
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(if (compact) 60.dp else 78.dp)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))
                        )
                    }
                }

                Spacer(Modifier.width(gap))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!yearText.isNullOrBlank()) MetaChip(text = yearText, accent = true)
                        if (!runtime.isNullOrBlank()) MetaChip(text = runtime)
                        if (preview.type == "movie") MetaChip(text = s.t("ФИЛМ", "MOVIE"))
                    }
                    Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
                    Text(
                        text = title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 32.sp else 46.sp,
                        lineHeight = if (compact) 36.sp else 50.sp,
                        letterSpacing = (-0.4).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val genreText = genresLine(genres, 4, s.language)
                    if (genreText.isNotBlank()) {
                        Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
                        Text(
                            text = genreText.uppercase(),
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) 12.sp else 13.sp,
                            letterSpacing = 1.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(if (compact) 10.dp else 16.dp))
                    RatingBadge(rating = rating, votes = null, large = true)
                    if (rating == null && metaLoading) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = s.t("Оценката се зарежда…", "Rating is loading…"),
                            color = Palette.TextTertiary,
                            fontFamily = Onest,
                            fontSize = 11.sp
                        )
                    }

                    Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
                    Text(
                        text = s.t("СЮЖЕТ", "PLOT"),
                        color = Palette.Gold,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.8.sp
                    )
                    Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                    Text(
                        text = description?.takeIf { it.isNotBlank() }
                            ?: s.t("Няма налично описание за този филм.", "No description available for this title."),
                        color = Palette.TextPrimary.copy(alpha = 0.88f),
                        fontFamily = Onest,
                        fontSize = if (compact) 14.sp else 16.sp,
                        lineHeight = if (compact) 21.sp else 25.sp,
                        maxLines = if (compact) 4 else 5,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 980.dp)
                    )

                    if (!compact && (!details?.director.isNullOrEmpty() || !details?.cast.isNullOrEmpty())) {
                        Spacer(Modifier.height(10.dp))
                        val director = details?.director?.take(2)?.joinToString(", ")
                        val cast = details?.cast?.take(4)?.joinToString(", ")
                        Text(
                            text = listOfNotNull(
                                director?.let { s.t("Режисьор: $it", "Director: $it") },
                                cast?.let { s.t("В ролите: $it", "Cast: $it") }
                            ).joinToString("  •  "),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton(
                            text = s.t("ГЛЕДАЙ ФИЛМА", "WATCH FILM"),
                            selected = selectedAction == actionWatch,
                            primary = true,
                            leadingPlay = true
                        )
                        if (channelFilm != null) {
                            ActionButton(
                                text = s.t("ГЛЕДАЙ ТВ ЕФИРА", "WATCH TV CHANNEL"),
                                selected = selectedAction == actionTrailer
                            )
                        }
                        ActionButton(
                            text = s.t("НАЗАД", "BACK"),
                            selected = selectedAction == actionBack
                        )
                    }
                    Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        KeyCap("◀ ▶", s.t("Избор", "Select"))
                        KeyCap("OK", s.t("Потвърди", "Confirm"))
                        KeyCap("BACK", s.t("Назад", "Back"))
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = s.t("Потоци и субтитри: добавки", "Streams & subtitles: addons"),
                            color = Palette.TextTertiary,
                            fontFamily = Onest,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
