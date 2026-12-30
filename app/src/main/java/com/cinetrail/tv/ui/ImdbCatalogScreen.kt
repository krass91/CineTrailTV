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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinetrail.tv.ChannelViewModel
import com.cinetrail.tv.data.AddonMetaPreview
import com.cinetrail.tv.data.AppLanguage
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.data.ImdbCatalogFilter
import com.cinetrail.tv.data.ImdbCatalogSort
import com.cinetrail.tv.util.formatRating
import com.cinetrail.tv.util.localizedGenre
import kotlinx.coroutines.delay
import java.util.Locale

private val CATALOG_GENRES = listOf(
    "Action", "Drama", "Comedy", "Thriller", "Horror", "Sci-Fi", "Animation",
    "Romance", "Crime", "Adventure", "Fantasy", "Mystery", "Documentary", "Family"
)

private val CATALOG_DECADES = listOf(2020, 2010, 2000, 1990, 1980, 1970, 1960, 1950, 1900)

@Composable
fun ImdbCatalogScreen(
    viewModel: ChannelViewModel,
    onOpenDetails: (AddonMetaPreview) -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val state by viewModel.imdbBrowser.collectAsStateWithLifecycle()
    val films = state.films
    val filter = state.filter

    var searchDialog by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val gridState = rememberLazyGridState()

    BackHandler {
        if (searchDialog) searchDialog = false else onBack()
    }

    LaunchedEffect(Unit) {
        viewModel.openImdbBrowser()
    }

    LaunchedEffect(searchDialog) {
        if (!searchDialog) {
            delay(140L)
            runCatching { searchFocus.requestFocus() }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
    ) {
        val compact = maxHeight < 600.dp
        val side = if (compact) 34.dp else 52.dp
        val top = if (compact) 18.dp else 30.dp
        val columns = if (compact) 6 else 8
        val chipHeight = if (compact) 42.dp else 46.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Header.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = side, end = side, top = top, bottom = if (compact) 6.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandLockup(markSize = if (compact) 26.dp else 30.dp, textSize = if (compact) 16.sp else 18.sp, showLive = false)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = 0.2f)))
                Spacer(Modifier.width(14.dp))
                Text(
                    text = s.t("IMDb КАТАЛОГ", "IMDb CATALOG"),
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    letterSpacing = 1.7.sp
                )
                Spacer(Modifier.width(12.dp))
                GlassPill(
                    background = Palette.Gold.copy(alpha = 0.11f),
                    borderColor = Palette.Gold.copy(alpha = 0.35f),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = s.t("2 000 000+ ФИЛМА", "2,000,000+ MOVIES"),
                        color = Palette.GoldLight,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 0.8.sp
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (state.loading) {
                        s.t("Зареждаме от IMDb…", "Loading from IMDb…")
                    } else {
                        s.t("${films.size} заредени", "${films.size} loaded")
                    },
                    color = Palette.TextSecondary,
                    fontFamily = Onest,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }

            // Row 1: search + sort.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = side),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CatalogSearchChip(
                    query = filter.query,
                    strings = s,
                    height = chipHeight,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocus),
                    onClick = { searchDialog = true }
                )
                SortChip(
                    text = s.t("ПОПУЛЯРНИ", "POPULAR"),
                    selected = filter.sort == ImdbCatalogSort.POPULAR,
                    height = chipHeight,
                    onClick = { viewModel.setImdbFilter(filter.copy(year = null, sort = ImdbCatalogSort.POPULAR)) }
                )
                SortChip(
                    text = s.t("ТОП ОЦЕНЕНИ", "TOP RATED"),
                    selected = filter.sort == ImdbCatalogSort.TOP_RATED,
                    height = chipHeight,
                    onClick = { viewModel.setImdbFilter(filter.copy(year = null, sort = ImdbCatalogSort.TOP_RATED)) }
                )
                SortChip(
                    text = s.t("НАЙ-ГЛЕДАНИ", "MOST VOTED"),
                    selected = filter.sort == ImdbCatalogSort.MOST_VOTED,
                    height = chipHeight,
                    onClick = { viewModel.setImdbFilter(filter.copy(year = null, sort = ImdbCatalogSort.MOST_VOTED)) }
                )
            }
            Spacer(Modifier.height(if (compact) 6.dp else 8.dp))

            // Row 2: genres.
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = side),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                item(key = "genre-all") {
                    FilterChipTv(
                        text = s.t("ВСИЧКИ ЖАНРОВЕ", "ALL GENRES"),
                        selected = filter.genre == null,
                        height = chipHeight,
                        onClick = { viewModel.setImdbFilter(filter.copy(year = null, genre = null)) }
                    )
                }
                items(CATALOG_GENRES.size, key = { "genre-${CATALOG_GENRES[it]}" }) { index ->
                    val genre = CATALOG_GENRES[index]
                    FilterChipTv(
                        text = localizedGenre(genre, s.language).uppercase(Locale.getDefault()),
                        selected = filter.genre == genre,
                        height = chipHeight,
                        onClick = { viewModel.setImdbFilter(filter.copy(year = null, genre = if (filter.genre == genre) null else genre)) }
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 6.dp else 8.dp))

            // Row 3: decades.
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = side),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                item(key = "decade-all") {
                    FilterChipTv(
                        text = s.t("ВСИЧКИ ГОДИНИ", "ALL YEARS"),
                        selected = filter.decadeStart == null,
                        height = chipHeight,
                        onClick = { viewModel.setImdbFilter(filter.copy(year = null, decadeStart = null)) }
                    )
                }
                items(CATALOG_DECADES.size, key = { "decade-${CATALOG_DECADES[it]}" }) { index ->
                    val decade = CATALOG_DECADES[index]
                    FilterChipTv(
                        text = decadeLabel(decade, s),
                        selected = filter.decadeStart == decade,
                        height = chipHeight,
                        onClick = { viewModel.setImdbFilter(filter.copy(year = null, decadeStart = if (filter.decadeStart == decade) null else decade)) }
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 6.dp else 10.dp))

            // Poster grid.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    state.loading && films.isEmpty() -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = Palette.Gold, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = s.t("Търсим в пълния IMDb каталог…", "Searching the full IMDb catalog…"),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 15.sp
                            )
                        }
                    }

                    films.isEmpty() && state.error != null -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrandMark(size = 58.dp)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = localizeError(s, state.error.orEmpty()),
                                color = Palette.TextPrimary,
                                fontFamily = Onest,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            FilterChipTv(
                                text = s.t("ОПИТАЙ ОТНОВО", "TRY AGAIN"),
                                selected = false,
                                height = chipHeight,
                                accent = true,
                                onClick = { viewModel.retryImdb() }
                            )
                        }
                    }

                    films.isEmpty() && !state.loading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrandMark(size = 58.dp)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = s.t("Няма намерени филми", "No films found"),
                                color = Palette.TextPrimary,
                                fontFamily = Montserrat,
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = s.t(
                                    "Промени жанра, десетилетието или потърси с друг текст. Каталогът съдържа над 2 милиона заглавия от IMDb.",
                                    "Change the genre, decade or search for something else. The catalog contains 2M+ IMDb titles."
                                ),
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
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
                                items = films,
                                key = { _, film -> film.id }
                            ) { index, film ->
                                ImdbGridCard(
                                    film = film,
                                    compact = compact,
                                    strings = s,
                                    onClick = { onOpenDetails(film.toAddonPreview()) },
                                    onFocused = {
                                        if (index >= films.lastIndex - 8) viewModel.loadMoreImdb()
                                    }
                                )
                            }
                            item(
                                key = "imdb-catalog-footer",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                CatalogFooter(
                                    state = state,
                                    strings = s,
                                    onLoadMore = { viewModel.loadMoreImdb() },
                                    onRetry = { viewModel.retryImdb() }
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

        if (searchDialog) {
            InputDialog(
                title = s.t("Търсене в IMDb", "Search IMDb"),
                message = s.t(
                    "Търси по заглавие в целия IMDb каталог. Остави полето празно и натисни „Търси“, за да изчистиш търсенето.",
                    "Search by title across the whole IMDb catalog. Leave the field empty and press \"Search\" to clear the search."
                ),
                initial = filter.query,
                placeholder = s.t("Име на филм…", "Film title…"),
                confirmLabel = s.t("ТЪРСИ", "SEARCH"),
                cancelLabel = s.t("ОТКАЗ", "CANCEL"),
                allowEmpty = true,
                onConfirm = { query ->
                    searchDialog = false
                    viewModel.searchImdb(query)
                },
                onCancel = { searchDialog = false }
            )
        }
    }
}

@Composable
private fun CatalogSearchChip(
    query: String,
    strings: Strings,
    height: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .height(height)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color(0xFF1A1D2A) else Color(0xFF0D0F16))
            .border(if (focused) 2.dp else 1.dp, if (focused) Palette.Gold else Color(0xFF242836), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = strings.t("ТЪРСИ", "SEARCH"),
            color = Palette.Gold,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 1.1.sp
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(1.dp).height(16.dp).background(Color.White.copy(alpha = 0.18f)))
        Spacer(Modifier.width(10.dp))
        Text(
            text = query.ifBlank { strings.t("Всички филми…", "All films…") },
            color = if (query.isBlank()) Palette.TextTertiary else Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = if (query.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "OK",
            color = if (focused) Palette.GoldLight else Palette.TextTertiary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
private fun SortChip(
    text: String,
    selected: Boolean,
    height: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val background by animateColorAsState(
        targetValue = if (selected) Palette.Gold else if (focused) Palette.SurfaceHigh else Color(0xFF0D0F16),
        animationSpec = tween(120),
        label = "sort-bg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) Palette.GoldLight else if (focused) Palette.Gold else Color(0xFF242836),
        animationSpec = tween(120),
        label = "sort-border"
    )
    Row(
        modifier = Modifier
            .height(height)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(background)
            .border(if (focused || selected) 2.dp else 1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = if (selected) Color(0xFF1B1300) else Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun FilterChipTv(
    text: String,
    selected: Boolean,
    height: androidx.compose.ui.unit.Dp,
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
        label = "filter-bg"
    )
    val border by animateColorAsState(
        targetValue = when {
            selected -> Palette.GoldLight
            focused -> Palette.Gold
            else -> Color(0xFF242836)
        },
        animationSpec = tween(120),
        label = "filter-border"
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
private fun ImdbGridCard(
    film: Film,
    compact: Boolean,
    strings: Strings,
    onClick: () -> Unit,
    onFocused: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.045f else 1f, tween(140), label = "imdb-poster-scale")
    val shape = RoundedCornerShape(if (compact) 12.dp else 14.dp)
    val border by animateColorAsState(
        targetValue = if (focused) Palette.Gold else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(130),
        label = "imdb-poster-border"
    )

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
                url = film.posterUrl ?: film.backdropUrl,
                contentDescription = film.title,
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
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(if (compact) 7.dp else 9.dp)
            ) {
                if (film.hasRating) {
                    Row(
                        modifier = Modifier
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
                            text = formatRating(film.rating),
                            color = Color(0xFF0B0B0B),
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            lineHeight = 13.sp
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0xD90B0D13))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "IMDb —",
                            color = Color.White.copy(alpha = 0.7f),
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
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
            text = film.title,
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
            val genre = film.genres.firstOrNull()?.let { localizedGenre(it, strings.language) }
            Text(
                text = listOfNotNull(film.year.toString(), genre).joinToString("  •  "),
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
private fun CatalogFooter(
    state: com.cinetrail.tv.ImdbBrowserUiState,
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
                        text = strings.t("Зареждаме още филми от IMDb…", "Loading more films from IMDb…"),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 13.sp
                    )
                }
            }
            state.error != null && state.films.isNotEmpty() -> {
                Text(
                    text = localizeError(strings, state.error.orEmpty()),
                    color = Palette.Live,
                    fontFamily = Onest,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                FilterChipTv(
                    text = strings.t("ОПИТАЙ ОТНОВО", "TRY AGAIN"),
                    selected = false,
                    height = 40.dp,
                    accent = true,
                    onClick = onRetry
                )
            }
            state.hasMore -> {
                FilterChipTv(
                    text = strings.t("ЗАРЕДИ ОЩЕ 50 ФИЛМА", "LOAD 50 MORE FILMS"),
                    selected = false,
                    height = 42.dp,
                    accent = true,
                    onClick = onLoadMore
                )
            }
            state.films.isNotEmpty() -> {
                Text(
                    text = strings.t(
                        "Край на резултатите  •  ${state.films.size} филма",
                        "End of results  •  ${state.films.size} films"
                    ),
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 12.sp
                )
            }
        }
    }
}

private fun decadeLabel(start: Int, strings: Strings): String {
    if (start <= 1900) return strings.t("40-те и по-стари", "1940s & older")
    return if (strings.language == AppLanguage.BG) {
        when (start) {
            2020 -> "2020-те"
            2010 -> "2010-те"
            2000 -> "2000-те"
            1990 -> "90-те"
            1980 -> "80-те"
            1970 -> "70-те"
            1960 -> "60-те"
            1950 -> "50-те"
            else -> "$start-те"
        }
    } else {
        "${start}s"
    }
}

private fun Film.toAddonPreview(): AddonMetaPreview = AddonMetaPreview(
    id = id,
    type = "movie",
    name = title,
    poster = posterUrl,
    posterShape = "poster",
    background = backdropUrl ?: posterUrl,
    description = plot.takeIf { it.isNotBlank() },
    releaseInfo = year.toString(),
    imdbRating = rating?.let { if (it > 0) String.format(Locale.US, "%.1f", it) else null },
    genres = genres,
    addonId = "",
    addonName = "IMDb",
    addonLogo = null,
    catalogId = "imdb-full-catalog"
)
