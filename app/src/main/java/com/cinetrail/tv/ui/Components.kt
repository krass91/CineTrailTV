package com.cinetrail.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cinetrail.tv.data.AppLanguage
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.util.formatRating
import com.cinetrail.tv.util.formatVotes
import com.cinetrail.tv.util.resizedImdbImage

@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawRoundRect(
            color = Color(0xFF0D0F17),
            cornerRadius = CornerRadius(s * 0.24f, s * 0.24f)
        )
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Palette.GoldLight, Palette.Gold, Palette.GoldDeep),
                start = Offset(0f, 0f),
                end = Offset(s, s)
            ),
            radius = s * 0.37f,
            center = center
        )
        drawCircle(
            color = Color(0xFF0A0C13),
            radius = s * 0.275f,
            center = center
        )
        drawCircle(
            color = Palette.GoldLight.copy(alpha = 0.35f),
            radius = s * 0.275f,
            center = center,
            style = Stroke(width = s * 0.018f)
        )
        val play = Path().apply {
            moveTo(center.x - s * 0.085f, center.y - s * 0.155f)
            lineTo(center.x - s * 0.085f, center.y + s * 0.155f)
            lineTo(center.x + s * 0.17f, center.y)
            close()
        }
        drawPath(play, color = Color(0xFFFCFBF7))
    }
}

@Composable
fun BrandLockup(
    modifier: Modifier = Modifier,
    markSize: Dp = 34.dp,
    textSize: TextUnit = 21.sp,
    showLive: Boolean = true,
    liveText: String = "В ЕФИРА"
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        BrandMark(size = markSize)
        Spacer(Modifier.width(11.dp))
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = Palette.TextPrimary)) { append("CINETRAIL") }
                append(" ")
                withStyle(SpanStyle(color = Palette.Gold)) { append("TV") }
            },
            fontFamily = Montserrat,
            fontWeight = FontWeight.Bold,
            fontSize = textSize,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
        if (showLive) {
            Spacer(Modifier.width(16.dp))
            LiveBadge(text = liveText)
        }
    }
}

@Composable
fun LiveBadge(
    text: String = "В ЕФИРА",
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "live-dot")
    val dotAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "live-alpha"
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Palette.Live.copy(alpha = 0.14f))
            .border(1.dp, Palette.Live.copy(alpha = 0.55f), RoundedCornerShape(50))
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(RoundedCornerShape(50))
                .background(Palette.Live.copy(alpha = dotAlpha))
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            color = Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 1.1.sp,
            lineHeight = 14.sp
        )
    }
}

@Composable
fun ImdbBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Palette.ImdbYellow)
            .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 2.dp else 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "IMDb",
            color = Color(0xFF0B0B0B),
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 12.sp else 14.sp,
            lineHeight = if (compact) 14.sp else 16.sp,
            letterSpacing = (-0.2).sp
        )
    }
}

@Composable
fun RatingBadge(
    rating: Double?,
    votes: Int? = null,
    large: Boolean = false,
    modifier: Modifier = Modifier,
    language: AppLanguage = AppLanguage.BG
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        ImdbBadge(compact = !large)
        Spacer(Modifier.width(if (large) 12.dp else 8.dp))
        if (rating != null && rating > 0.0) {
            Text(
                text = formatRating(rating),
                color = if (large) Palette.ImdbYellow else Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (large) 32.sp else 18.sp,
                lineHeight = if (large) 36.sp else 22.sp
            )
            Text(
                text = if (large) "  / 10" else " / 10",
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = if (large) 15.sp else 13.sp,
                lineHeight = 18.sp
            )
            if (votes != null && votes > 0) {
                Spacer(Modifier.width(if (large) 14.dp else 9.dp))
                Text(
                    text = formatVotes(votes, language),
                    color = Palette.TextSecondary,
                    fontFamily = Onest,
                    fontSize = if (large) 14.sp else 12.sp,
                    lineHeight = 16.sp
                )
            }
        } else {
            Text(
                text = if (language == AppLanguage.BG) "Все още без оценка" else "Not rated yet",
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = if (large) 16.sp else 14.sp
            )
        }
    }
}

@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    background: Color = Color(0xD911131B),
    borderColor: Color = Color.White.copy(alpha = 0.14f),
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun MetaChip(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (accent) Palette.Gold.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.07f))
            .border(
                1.dp,
                if (accent) Palette.Gold.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.1f),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (accent) Palette.GoldLight else Palette.TextSecondary,
            fontFamily = Onest,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            letterSpacing = 0.3.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun KeyCap(key: String, label: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF1A1D29))
                .border(1.dp, Color(0xFF3A3F52), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = key,
                color = Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                letterSpacing = 0.6.sp
            )
        }
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            color = Palette.TextSecondary,
            fontFamily = Onest,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 1
        )
    }
}

@Composable
fun HintBar(
    items: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (key, label) -> KeyCap(key, label) }
    }
}

@Composable
fun GoldProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = Color.White.copy(alpha = 0.2f), cornerRadius = radius)
        val width = size.width * fraction.coerceIn(0f, 1f)
        if (width > 0.5f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Palette.GoldLight, Palette.Gold, Palette.GoldDeep),
                    startX = 0f,
                    endX = size.width
                ),
                size = Size(width, size.height),
                cornerRadius = radius
            )
        }
    }
}

@Composable
fun PlayGlyph(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.10f)
            lineTo(w * 0.18f, h * 0.90f)
            lineTo(w * 0.90f, h * 0.50f)
            close()
        }
        drawPath(path, color = color)
    }
}

@Composable
fun NetworkImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    width: Int = 640,
    placeholderMarkSize: Dp? = 34.dp
) {
    val context = LocalContext.current
    val placeholder = Brush.linearGradient(listOf(Color(0xFF1B1E2B), Color(0xFF0A0B11)))
    Box(
        modifier = modifier.background(placeholder),
        contentAlignment = Alignment.Center
    ) {
        if (!url.isNullOrBlank()) {
            val request = ImageRequest.Builder(context)
                .data(resizedImdbImage(url, width))
                .crossfade(320)
                .build()
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.matchParentSize()
            )
        } else if (placeholderMarkSize != null) {
            BrandMark(modifier = Modifier.alpha(0.55f), size = placeholderMarkSize)
        }
    }
}

@Composable
fun ActionButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    leadingPlay: Boolean = false,
    dense: Boolean = false
) {
    val shape = RoundedCornerShape(14.dp)
    val background by animateColorAsState(
        targetValue = when {
            primary && selected -> Palette.Gold
            primary -> Color(0xFF1B160A)
            selected -> Palette.SurfaceHigh
            else -> Color(0xB30B0D13)
        },
        animationSpec = tween(140),
        label = "action-bg"
    )
    val border by animateColorAsState(
        targetValue = when {
            primary && selected -> Palette.GoldLight
            primary -> Palette.Gold.copy(alpha = if (selected) 0.4f else 0.55f)
            selected -> Palette.Gold
            else -> Color.White.copy(alpha = 0.13f)
        },
        animationSpec = tween(140),
        label = "action-border"
    )
    val foreground = if (primary && selected) Color(0xFF1B1300) else if (primary) Palette.GoldLight else Palette.TextPrimary
    val borderWidth = if (selected) 2.dp else 1.dp

    Row(
        modifier = modifier
            .height(if (dense) 44.dp else 54.dp)
            .clip(shape)
            .background(background)
            .border(borderWidth, border, shape)
            .padding(horizontal = if (dense) 14.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingPlay) {
            PlayGlyph(color = foreground, size = if (dense) 13.dp else 16.dp)
            Spacer(Modifier.width(if (dense) 8.dp else 11.dp))
        }
        Text(
            text = text,
            color = foreground,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = if (dense) 13.sp else 15.sp,
            lineHeight = if (dense) 17.sp else 20.sp,
            letterSpacing = if (dense) 0.5.sp else 0.9.sp,
            maxLines = 1
        )
    }
}

fun episodeLabel(film: Film, language: AppLanguage = AppLanguage.BG): String {
    return if (language == AppLanguage.BG) {
        "Филм ${film.yearIndex} от ${film.yearTotal}"
    } else {
        "Film ${film.yearIndex} of ${film.yearTotal}"
    }
}
