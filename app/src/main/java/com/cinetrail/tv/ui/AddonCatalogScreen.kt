package com.cinetrail.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinetrail.tv.AddonViewModel
import com.cinetrail.tv.data.AddonCatalogExtra
import com.cinetrail.tv.data.AddonMetaPreview
import com.cinetrail.tv.util.formatRating
import com.cinetrail.tv.util.localizedGenre

/**
 * Full-screen catalog browser for a Stremio/Nuvio addon catalog (e.g. Cinemeta "Popular",
 * "Featured", "New", genre/year filtered catalogs). Films load page by page (50 at a time) while
 * scrolling, so the whole catalog can be browsed endlessly – like Stremio's "See all" screen.
 */
@Composable
fun AddonCatalogScreen(
    viewModel: AddonViewModel,
    addonId: String,
    catalogType: String,
    catalogId: String,
    onOpenDetails: (AddonMetaPreview) -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val state by viewModel.addonCatalog.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()

    BackHandler(onBack = onBack)

    LaunchedEffect(addonId, catalogType, catalogId) {
        viewModel.openAddonCatalog(addonId, catalogType, catalogId)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
    ) {
        val compact = maxHeight < 600.dp
        val side = if (compact) 34.dp else 52.dp
        val top = if (compact) 16.dp else 28.dp
        val chipHeight = if (compact) 38.dp else 44.dp
        val columns = (maxWidth / 132.dp).toInt().coerceIn(4, 9)

        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = side, end = side, top = top, bottom = if (compact) 6.dp else 10.dp),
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
                    text = s.t("КАТАЛОГ", "CATALOG"),
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    letterSpacing = 1.7.sp
                )
                if (state.addonName.isNotBlank()) {
                    Spacer(Modifier.width(12.dp))
                    GlassPill(
                        background = Color(0xFF12141D),
                        borderColor = Color(0xFF242836),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = state.addonName,
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!state.loading || state.items.isNotEmpty()) {
                    Text(
                        text = s.t("${state.items.size} филма  •  още при скрол", "${state.items.size} films  •  more on scroll"),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }

            // Catalog title.
            Text(
                text = state.title.ifBlank { s.t("Каталог", "Catalog") },
                color = Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 26.sp else 34.sp,
                lineHeight = if (compact) 30.sp else 40.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = side)
            )

            // Filters (genre / year …) provided by the addon catalog manifest.
            state.extras.forEach { extra ->
                val options = extra.options
                if (!options.isNullOrEmpty()) {
                    Spacer(Modifier.height(if (compact) 6.dp else 9.dp))
                    AddonFilterRow(
                        extra = extra,
                        catalogId = state.catalogId,
                        selectedValue = state.filters[extra.name],
                        chipHeight = chipHeight,
                        side = side,
                        strings = s,
                        onSelect = { value -> viewModel.setAddonCatalogFilter(extra.name, value) }
                    )
                }
            }

            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    state.loading && state.items.isEmpty() -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = Palette.Gold, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = s.t("Зареждаме каталога…", "Loading catalog…"),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 14.sp
                            )
                        }
                    }

                    state.items.isEmpty() && state.error != null -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrandMark(size = 58.dp)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = s.t("Каталогът не се зареди", "Could not load the catalog"),
                                color = Palette.TextPrimary,
                                fontFamily = Montserrat,
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = state.error.orEmpty(),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            CatalogChip(
                                text = s.t("ОПИТАЙ ОТНОВО", "TRY AGAIN"),
                                selected = false,
                                height = chipHeight,
                                accent = true,
                                onClick = { viewModel.retryAddonCatalog() }
                            )
                        }
                    }

                    state.items.isEmpty() && !state.loading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrandMark(size = 58.dp)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = s.t("Няма филми в този каталог", "This catalog has no films"),
                                color = Palette.TextPrimary,
                                fontFamily = Montserrat,
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            )
                        }
                    }

                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = side, end = side, top = 2.dp, bottom = if (compact) 10.dp else 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
                            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)
                        ) {
                            itemsIndexed(
                                items = state.items,
                                key = { _, preview -> preview.id }
                            ) { index, preview ->
                                AddonCatalogCard(
                                    preview = preview,
                                    compact = compact,
                                    strings = s,
                                    onClick = { onOpenDetails(preview) },
                                    onFocused = {
                                        if (index >= state.items.lastIndex - 8) viewModel.loadMoreAddonCatalog()
                                    }
                                )
                            }
                            item(
                                key = "addon-catalog-footer",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                AddonCatalogFooter(
                                    state = state,
                                    strings = s,
                                    onLoadMore = { viewModel.loadMoreAddonCatalog() },
                                    onRetry = { viewModel.retryAddonCatalog() }
                                )
                            }
                        }
                    }
                }

                if (state.loadingMore) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xE60D0F17))
                            .border(1.dp, Palette.Gold.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = s.t("Зареждаме още филми…", "Loading more films…"),
                            color = Palette.TextPrimary,
                            fontFamily = Onest,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            HintBar(
                items = listOf(
                    "▲ ▼ ◀ ▶" to s.t("Навигация", "Navigate"),
                    "OK" to s.t("Отвори / избери", "Open / select"),
                    "BACK" to s.t("Назад", "Back")
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF07080C))
                    .padding(horizontal = side, vertical = if (compact) 8.dp else 11.dp)
            )
        }
    }
}

@Composable
private fun AddonFilterRow(
    extra: AddonCatalogExtra,
    catalogId: String,
    selectedValue: String?,
    chipHeight: Dp,
    side: Dp,
    strings: Strings,
    onSelect: (String?) -> Unit
) {
    val options = extra.options.orEmpty()
    val isYearOptions = options.all { it.length == 4 && it.all(Char::isDigit) }
    val label = when {
        extra.name.equals("genre", true) && (isYearOptions || catalogId.equals("year", true) || catalogId.equals("year", true)) ->
            strings.t("ГОДИНА", "YEAR")
        extra.name.equals("genre", true) -> strings.t("ЖАНР", "GENRE")
        extra.name.equals("year", true) -> strings.t("ГОДИНА", "YEAR")
        else -> extra.name.uppercase()
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = Palette.TextTertiary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(horizontal = side, vertical = 2.dp)
        )
        Spacer(Modifier.height(4.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = side, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!extra.isRequired) {
                item(key = "filter-${extra.name}-all") {
                    CatalogChip(
                        text = strings.t("ВСИЧКИ", "ALL"),
                        selected = selectedValue.isNullOrBlank(),
                        height = chipHeight,
                        onClick = { onSelect(null) }
                    )
                }
            }
            items(options, key = { "filter-${extra.name}-$it" }) { option ->
                CatalogChip(
                    text = option,
                    selected = selectedValue == option,
                    height = chipHeight,
                    onClick = { onSelect(option) }
                )
            }
        }
    }
}

@Composable
internal fun CatalogChip(
    text: String,
    selected: Boolean,
    height: Dp,
    onClick: () -> Unit,
    accent: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    val background by animateColorAsState(
        targetValue = when {
            selected -> Palette.Gold
            accent && focused -> Palette.Gold
            focused -> Palette.SurfaceHigh
            else -> Color(0xFF0D0F16)
        },
        animationSpec = tween(120),
        label = "catalog-chip-bg"
    )
    val border by animateColorAsState(
        targetValue = when {
            selected -> Palette.GoldLight
            focused -> Palette.Gold
            else -> Color(0xFF242836)
        },
        animationSpec = tween(120),
        label = "catalog-chip-border"
    )
    Row(
        modifier = Modifier
            .height(height)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(background)
            .border(if (focused || selected) 2.dp else 1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = if (selected || (accent && focused)) Color(0xFF1B1300) else if (accent) Palette.GoldLight else Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 0.5.sp,
            maxLines = 1
        )
    }
}

@Composable
internal fun AddonCatalogCard(
    preview: AddonMetaPreview,
    compact: Boolean,
    strings: Strings,
    onClick: () -> Unit,
    onFocused: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.045f else 1f, tween(140), label = "addon-catalog-scale")
    val shape = RoundedCornerShape(if (compact) 12.dp else 14.dp)
    val border by animateColorAsState(
        targetValue = if (focused) Palette.Gold else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(130),
        label = "addon-catalog-border"
    )
    val rating = preview.ratingValue
    val year = preview.releaseInfo?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
    val genre = preview.genres.firstOrNull()?.let { localizedGenre(it, strings.language) }

    Column(
        modifier = Modifier
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 0.42f)
            }
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(Palette.Surface)
        ) {
            NetworkImage(
                url = preview.poster,
                contentDescription = preview.name,
                modifier = Modifier.fillMaxSize(),
                width = 420,
                placeholderMarkSize = if (compact) 28.dp else 36.dp
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(if (compact) 46.dp else 60.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))))
            )
            if (rating != null && rating > 0.0) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(if (compact) 7.dp else 9.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Palette.ImdbYellow)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "IMDb",
                        color = Color(0xFF0B0B0B),
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        lineHeight = 12.sp
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = formatRating(rating),
                        color = Color(0xFF0B0B0B),
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        lineHeight = 13.sp
                    )
                }
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(if (focused) 2.5.dp else 1.dp, border, shape)
            )
        }
        Spacer(Modifier.height(if (compact) 5.dp else 7.dp))
        Text(
            text = preview.name,
            color = if (focused) Palette.TextPrimary else Palette.TextPrimary.copy(alpha = 0.9f),
            fontFamily = Onest,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 12.sp else 14.sp,
            lineHeight = if (compact) 16.sp else 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(if (compact) 33.dp else 38.dp)
        )
        Spacer(Modifier.height(1.dp))
        if (focused) {
            Text(
                text = strings.t("OK  •  Информация и потоци", "OK  •  Details & streams"),
                color = Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 9.sp else 10.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Text(
                text = listOfNotNull(year, genre).joinToString("  •  "),
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AddonCatalogFooter(
    state: com.cinetrail.tv.data.AddonCatalogUiState,
    strings: Strings,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            state.loadingMore -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = strings.t("Зареждаме още филми…", "Loading more films…"),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 13.sp
                    )
                }
            }
            state.error != null && state.items.isNotEmpty() -> {
                Text(
                    text = state.error.orEmpty(),
                    color = Palette.Live,
                    fontFamily = Onest,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                CatalogChip(
                    text = strings.t("ОПИТАЙ ОТНОВО", "TRY AGAIN"),
                    selected = false,
                    height = 40.dp,
                    accent = true,
                    onClick = onRetry
                )
            }
            state.hasMore -> {
                CatalogChip(
                    text = strings.t("ЗАРЕДИ ОЩЕ 50 ФИЛМА", "LOAD 50 MORE FILMS"),
                    selected = false,
                    height = 42.dp,
                    accent = true,
                    onClick = onLoadMore
                )
            }
            state.items.isNotEmpty() -> {
                Text(
                    text = strings.t(
                        "Край на каталога  •  ${state.items.size} филма",
                        "End of catalog  •  ${state.items.size} films"
                    ),
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 12.sp
                )
            }
        }
    }
}
