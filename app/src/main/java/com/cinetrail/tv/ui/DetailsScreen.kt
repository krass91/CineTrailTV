package com.cinetrail.tv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.util.formatReleaseDate
import com.cinetrail.tv.util.formatRuntime
import com.cinetrail.tv.util.genresLine

private const val DETAIL_ACTION_TRAILER = 0
private const val DETAIL_ACTION_STREAMS = 1
private const val DETAIL_ACTION_BACK = 2
private const val DETAIL_ACTION_COUNT = 3

@Composable
fun DetailsScreen(
    film: Film,
    onWatchTrailerChannel: (Film) -> Unit,
    onWatchStreams: () -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    BackHandler(onBack = onBack)

    var selectedAction by remember(film.id) { mutableIntStateOf(DETAIL_ACTION_TRAILER) }
    val rootFocus = remember { FocusRequester() }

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
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                selectedAction = (selectedAction + DETAIL_ACTION_COUNT - 1) % DETAIL_ACTION_COUNT
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                selectedAction = (selectedAction + 1) % DETAIL_ACTION_COUNT
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            AndroidKeyEvent.KEYCODE_SPACE,
            AndroidKeyEvent.KEYCODE_BUTTON_A -> {
                when (selectedAction) {
                    DETAIL_ACTION_TRAILER -> onWatchTrailerChannel(film)
                    DETAIL_ACTION_STREAMS -> onWatchStreams()
                    DETAIL_ACTION_BACK -> onBack()
                }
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
            .onPreviewKeyEvent { onKeyEvent(it) }
    ) {
        val compact = maxHeight < 600.dp
        val side = if (compact) 36.dp else 56.dp
        val top = if (compact) 20.dp else 34.dp
        val posterWidth = if (compact) 184.dp else 244.dp
        val gap = if (compact) 26.dp else 38.dp
        val releaseDate = formatReleaseDate(film.day, film.month, film.year, s.language)
        val runtime = formatRuntime(film.runtimeMinutes, s.language)

        // Full-bleed key art from the trailer itself.
        NetworkImage(
            url = film.backdropUrl ?: film.posterUrl,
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
            // Top navigation / context bar.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = side, vertical = top),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandLockup(
                    markSize = if (compact) 26.dp else 30.dp,
                    textSize = if (compact) 16.sp else 18.sp,
                    showLive = false
                )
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
                Text(
                    text = episodeLabel(film, s.language),
                    color = Palette.TextSecondary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Medium,
                    fontSize = if (compact) 12.sp else 13.sp
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = side, end = side, bottom = if (compact) 18.dp else 28.dp)
            ) {
                // Poster with a subtle glass frame.
                Column(modifier = Modifier.width(posterWidth)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(if (compact) 16.dp else 20.dp))
                            .background(Palette.Surface)
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.2f),
                                RoundedCornerShape(if (compact) 16.dp else 20.dp)
                            )
                    ) {
                        NetworkImage(
                            url = film.posterUrl ?: film.backdropUrl,
                            contentDescription = film.title,
                            modifier = Modifier.fillMaxSize(),
                            width = 600,
                            placeholderMarkSize = 50.dp
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(if (compact) 64.dp else 84.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = s.t("ФИЛМ ${film.yearIndex} / ${film.yearTotal}", "FILM ${film.yearIndex} / ${film.yearTotal}"),
                                    color = Palette.TextPrimary,
                                    fontFamily = Onest,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    letterSpacing = 0.9.sp
                                )
                            }
                        }
                    }
                    if (!compact && !film.trailerName.isBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = s.t("ТРЕЙЛЪР", "TRAILER"),
                            color = Palette.Gold,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 1.5.sp
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = film.trailerName,
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.width(gap))

                // Editorial information and the two remote actions.
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MetaChip(text = film.year.toString(), accent = true)
                        if (runtime != null) MetaChip(text = runtime)
                        if (!film.certificate.isNullOrBlank()) MetaChip(text = film.certificate)
                        if (!compact && releaseDate != null) {
                            MetaChip(text = s.t("Премиера: $releaseDate", "Release: $releaseDate"))
                        }
                    }
                    Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
                    Text(
                        text = film.title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 34.sp else 48.sp,
                        lineHeight = if (compact) 38.sp else 52.sp,
                        letterSpacing = (-0.4).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val genres = genresLine(film.genres, 4, s.language)
                    if (genres.isNotBlank()) {
                        Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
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

                    Spacer(Modifier.height(if (compact) 10.dp else 16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RatingBadge(
                            rating = film.rating,
                            votes = film.votes,
                            large = true,
                            language = s.language
                        )
                    }
                    if (compact && releaseDate != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = s.t("Премиера: $releaseDate", "Release: $releaseDate"),
                            color = Palette.TextTertiary,
                            fontFamily = Onest,
                            fontSize = 12.sp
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
                        text = film.plot.ifBlank { s.t("Няма налично описание за този филм.", "No description available for this film.") },
                        color = Palette.TextPrimary.copy(alpha = 0.88f),
                        fontFamily = Onest,
                        fontSize = if (compact) 14.sp else 16.sp,
                        lineHeight = if (compact) 21.sp else 25.sp,
                        maxLines = if (compact) 4 else 5,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 980.dp)
                    )

                    Spacer(Modifier.weight(1f))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionButton(
                            text = s.t("ГЛЕДАЙ ТВ ЕФИРА", "WATCH TV CHANNEL"),
                            selected = selectedAction == DETAIL_ACTION_TRAILER,
                            primary = true,
                            leadingPlay = true
                        )
                        ActionButton(
                            text = s.t("ГЛЕДАЙ ФИЛМА", "WATCH FILM"),
                            selected = selectedAction == DETAIL_ACTION_STREAMS
                        )
                        ActionButton(
                            text = s.t("НАЗАД", "BACK"),
                            selected = selectedAction == DETAIL_ACTION_BACK
                        )
                    }
                    Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        KeyCap("◀ ▶", s.t("Избор", "Select"))
                        KeyCap("OK", s.t("Потвърди", "Confirm"))
                        KeyCap("BACK", s.t("Назад", "Back"))
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = s.t("Данни и трейлъри: IMDb", "Data & trailers: IMDb"),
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
