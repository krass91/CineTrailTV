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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import com.cinetrail.tv.ChannelUiState
import com.cinetrail.tv.ChannelViewModel
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.util.formatRating
import com.cinetrail.tv.util.localizedGenre
import kotlinx.coroutines.delay

private val GENRE_SHELF_ORDER = listOf(
    "Action", "Drama", "Thriller", "Sci-Fi", "Adventure", "Comedy", "Horror",
    "Crime", "Fantasy", "Animation", "Mystery", "Romance", "Family",
    "Documentary", "Biography", "History", "War", "Western", "Music", "Sport"
)

private data class Shelf(
    val key: String,
    val title: String,
    val subtitle: String,
    val films: List<Film>,
    val live: Boolean = false,
    val newest: Boolean = false,
    val badge: String? = null
)

/** Built-in catalog shelves (Plex / Stremio-style), generated from the loaded IMDb programme. */
private fun buildShelves(films: List<Film>, currentFilm: Film?): List<Shelf> {
    if (films.isEmpty()) return emptyList()
    val shelves = ArrayList<Shelf>()

    if (currentFilm != null) {
        val start = films.indexOfFirst { it.id == currentFilm.id }.coerceAtLeast(0)
        val rotation = films.drop(start) + films.take(start)
        shelves += Shelf(
            key = "live",
            title = "В ЕФИРА СЕГА",
            subtitle = "Канал 01  •  текущ и следващи трейлъри",
            films = rotation.take(12),
            live = true
        )
    }

    val byYear = films.groupBy { it.year } // LinkedHashMap keeps newest year first
    val years = byYear.keys.toList()
    val newestYear = years.first()
    val newestFilms = byYear[newestYear].orEmpty()
    if (newestFilms.isNotEmpty()) {
        shelves += Shelf(
            key = "year-$newestYear",
            title = newestYear.toString(),
            subtitle = "${newestFilms.size} филма  •  Премиери от $newestYear",
            films = newestFilms,
            newest = true,
            badge = "НАЙ-НОВО"
        )
    }

    // Plex-style "Top Rated" shelf: built in from the loaded IMDb ratings and votes.
    val topRated = films
        .filter { it.hasRating && it.votes >= 1000 }
        .sortedWith(compareByDescending<Film> { it.rating ?: 0.0 }.thenByDescending { it.votes })
        .take(16)
    if (topRated.size >= 5) {
        shelves += Shelf(
            key = "top-rated",
            title = "ТОП ОЦЕНЕНИ",
            subtitle = "Най-висок IMDb рейтинг  •  ${topRated.size} филма",
            films = topRated,
            badge = "IMDb"
        )
    }

    val genreShelves = GENRE_SHELF_ORDER.mapNotNull { genre ->
        val matches = films.filter { genre in it.genres }
        if (matches.size < 2) return@mapNotNull null
        val label = localizedGenre(genre)
        Shelf(
            key = "genre-$genre",
            title = label.uppercase(),
            subtitle = "${matches.size} филма  •  Жанров каталог",
            films = matches.take(18),
            badge = "ЖАНР"
        )
    }.take(8)
    shelves += genreShelves

    years.drop(1).forEach { year ->
        val list = byYear[year].orEmpty()
        if (list.isNotEmpty()) {
            shelves += Shelf(
                key = "year-$year",
                title = year.toString(),
                subtitle = "${list.size} филма  •  Премиери от $year",
                films = list
            )
        }
    }
    return shelves
}

@Composable
fun LibraryScreen(
    viewModel: ChannelViewModel,
    state: ChannelUiState,
    onOpenDetails: (Film) -> Unit,
    onBack: () -> Unit
) {
    val films = state.films
    if (films.isEmpty()) return

    BackHandler(onBack = onBack)

    val currentFilm = state.currentFilm
    val shelves = remember(films, currentFilm?.id) { buildShelves(films, currentFilm) }
    val newestLoadedYear = films.first().year
    val oldestLoadedYear = films.last().year

    // Restore the last focused poster when returning from a film's details page.
    val storedShelfKey = viewModel.libraryFocusShelfKey?.takeIf { key -> shelves.any { it.key == key } }
    val resolvedShelfKey = storedShelfKey ?: shelves.first().key
    val targetShelfIndex = shelves.indexOfFirst { it.key == resolvedShelfKey }.coerceAtLeast(0)
    val targetShelf = shelves[targetShelfIndex]
    val targetFilmIndex = viewModel.libraryFocusFilmId
        ?.let { id -> targetShelf.films.indexOfFirst { it.id == id } }
        ?.takeIf { it >= 0 }
        ?: 0
    val targetFilmId = targetShelf.films.getOrNull(targetFilmIndex)?.id

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = targetShelfIndex)
    val targetFocus = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.loadMoreYears(3)
    }

    LaunchedEffect(Unit) {
        delay(260)
        runCatching { targetFocus.requestFocus() }
        initialFocusDone = true
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
    ) {
        val compact = maxHeight < 600.dp
        val side = if (compact) 34.dp else 52.dp
        val top = if (compact) 20.dp else 32.dp
        val posterWidth = if (compact) 136.dp else 168.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Library header.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = side, end = side, top = top, bottom = if (compact) 8.dp else 12.dp),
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
                    text = "БИБЛИОТЕКА",
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    letterSpacing = 1.7.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${films.size} филма  •  ${state.loadedYears.size} год.  •  $newestLoadedYear → $oldestLoadedYear",
                    color = Palette.TextSecondary,
                    fontFamily = Onest,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(top = if (compact) 2.dp else 6.dp, bottom = if (compact) 12.dp else 20.dp)
            ) {
                itemsIndexed(
                    items = shelves,
                    key = { _, shelf -> shelf.key }
                ) { shelfIndex, shelf ->
                    ShelfRow(
                        shelf = shelf,
                        currentFilmId = currentFilm?.id,
                        compact = compact,
                        posterWidth = posterWidth,
                        side = side,
                        targetFilmId = if (!initialFocusDone && shelf.key == resolvedShelfKey) targetFilmId else null,
                        targetFilmIndex = targetFilmIndex,
                        targetFocus = targetFocus,
                        onOpenDetails = { film ->
                            viewModel.onLibraryFocus(shelf.key, film.id)
                            onOpenDetails(film)
                        },
                        onPosterFocused = { film ->
                            viewModel.onLibraryFocus(shelf.key, film.id)
                            if (shelfIndex >= shelves.lastIndex - 1) {
                                val latest = viewModel.uiState.value
                                if (!latest.allYearsLoaded && !latest.loadingMore) viewModel.loadMoreYears(3)
                            }
                        }
                    )
                }

                item(key = "library-footer") {
                    LibraryFooter(
                        allLoaded = state.allYearsLoaded,
                        loading = state.loadingMore,
                        error = state.loadMoreError,
                        newestYear = newestLoadedYear,
                        oldestYear = state.oldestYear,
                        compact = compact,
                        side = side,
                        onLoadMore = {
                            if (!state.allYearsLoaded && !state.loadingMore) viewModel.loadMoreYears(4)
                        }
                    )
                }
            }

            HintBar(
                items = listOf(
                    "◀ ▶" to "Поредица",
                    "▲ ▼" to "Каталози",
                    "OK" to "Информация и оценка",
                    "BACK" to "Към ефира"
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
private fun ShelfRow(
    shelf: Shelf,
    currentFilmId: String?,
    compact: Boolean,
    posterWidth: androidx.compose.ui.unit.Dp,
    side: androidx.compose.ui.unit.Dp,
    targetFilmId: String?,
    targetFilmIndex: Int,
    targetFocus: FocusRequester,
    onOpenDetails: (Film) -> Unit,
    onPosterFocused: (Film) -> Unit
) {
    // Each poster appears once per shelf, so a stable id key keeps horizontal focus intact.
    val rowState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (targetFilmId != null) targetFilmIndex.coerceAtLeast(0) else 0
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (compact) 14.dp else 22.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = side, vertical = if (compact) 4.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (shelf.live) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Palette.Live))
                Spacer(Modifier.width(9.dp))
            }
            Text(
                text = shelf.title,
                color = if (shelf.live) Palette.TextPrimary else if (shelf.newest) Palette.Gold else Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 20.sp else 24.sp,
                lineHeight = if (compact) 25.sp else 30.sp,
                letterSpacing = (-0.1).sp,
                maxLines = 1
            )
            if (shelf.badge != null) {
                Spacer(Modifier.width(10.dp))
                GlassPill(
                    background = Palette.Gold.copy(alpha = 0.13f),
                    borderColor = Palette.Gold.copy(alpha = 0.4f),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = shelf.badge,
                        color = Palette.GoldLight,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        letterSpacing = 1.0.sp
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.White.copy(alpha = 0.16f), Color.Transparent)
                        )
                    )
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = shelf.subtitle,
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 11.sp else 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (compact) 230.dp else 360.dp)
            )
        }
        Spacer(Modifier.height(if (compact) 8.dp else 10.dp))

        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = side, vertical = if (compact) 2.dp else 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp)
        ) {
            itemsIndexed(
                items = shelf.films,
                key = { _, film -> "${shelf.key}:${film.id}" }
            ) { _, film ->
                PosterCard(
                    film = film,
                    isCurrent = film.id == currentFilmId,
                    compact = compact,
                    width = posterWidth,
                    focusRequester = if (targetFilmId == film.id) targetFocus else null,
                    onClick = { onOpenDetails(film) },
                    onFocused = { onPosterFocused(film) }
                )
            }
        }
    }
}

@Composable
private fun PosterCard(
    film: Film,
    isCurrent: Boolean,
    compact: Boolean,
    width: androidx.compose.ui.unit.Dp,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    onFocused: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.045f else 1f,
        animationSpec = tween(140),
        label = "poster-scale"
    )
    val posterShape = RoundedCornerShape(if (compact) 12.dp else 14.dp)
    val borderColor by animateColorAsState(
        targetValue = if (focused) Palette.Gold else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(130),
        label = "poster-border"
    )
    val titleColor by animateColorAsState(
        targetValue = if (focused) Palette.TextPrimary else Palette.TextPrimary.copy(alpha = 0.9f),
        animationSpec = tween(130),
        label = "poster-title"
    )

    Column(
        modifier = Modifier
            .width(width)
            .zIndex(if (focused) 1f else 0f)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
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
                .clip(posterShape)
                .background(Palette.Surface)
        ) {
            NetworkImage(
                url = film.posterUrl ?: film.backdropUrl,
                contentDescription = film.title,
                modifier = Modifier.fillMaxSize(),
                width = 420,
                placeholderMarkSize = if (compact) 30.dp else 38.dp
            )
            // Darken the lower edge so the poster fades smoothly into the shelf background.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(if (compact) 54.dp else 68.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f))
                        )
                    )
            )
            // Rating badge (and the live badge when this trailer is on air right now).
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(if (compact) 7.dp else 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PosterScorePill(film.rating)
                Spacer(Modifier.weight(1f))
                if (isCurrent) {
                    PosterLiveBadge()
                }
            }
            // Crisp focus ring drawn above the poster image.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(if (focused) 2.5.dp else 1.dp, borderColor, posterShape)
            )
        }
        Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
        Text(
            text = film.title,
            color = titleColor,
            fontFamily = Onest,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 13.sp else 15.sp,
            lineHeight = if (compact) 17.sp else 19.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(if (compact) 35.dp else 40.dp)
        )
        Spacer(Modifier.height(2.dp))
        if (focused) {
            Text(
                text = "OK  •  Информация и оценка",
                color = Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            val genre = film.genres.firstOrNull()?.let { localizedGenre(it) }
            val meta = listOfNotNull(film.year.toString(), genre, if (compact) null else formatRating(film.rating).takeIf { film.hasRating }).joinToString("  •  ")
            Text(
                text = meta,
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PosterScorePill(rating: Double?) {
    if (rating != null && rating > 0.0) {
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
                lineHeight = 12.sp,
                letterSpacing = (-0.2).sp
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
    } else {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0xD90B0D13))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(7.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "IMDb",
                color = Palette.ImdbYellow,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                lineHeight = 12.sp
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = "—",
                color = Color.White.copy(alpha = 0.75f),
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                lineHeight = 12.sp
            )
        }
    }
}

@Composable
private fun PosterLiveBadge() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xE60A0C12))
            .border(1.dp, Palette.Live.copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(Palette.Live))
        Spacer(Modifier.width(4.dp))
        Text(
            text = "В ЕФИРА",
            color = Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            lineHeight = 11.sp,
            letterSpacing = 0.7.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun LibraryFooter(
    allLoaded: Boolean,
    loading: Boolean,
    error: String?,
    newestYear: Int,
    oldestYear: Int,
    compact: Boolean,
    side: androidx.compose.ui.unit.Dp,
    onLoadMore: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val borderColor by animateColorAsState(
        targetValue = if (focused) Palette.Gold.copy(alpha = 0.8f) else Color(0xFF242836),
        animationSpec = tween(130),
        label = "library-footer-border"
    )

    // Focusing the footer while older years are still loading is a convenient auto-load trigger.
    LaunchedEffect(focused, allLoaded) {
        if (focused && !allLoaded) onLoadMore()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = side, vertical = if (compact) 8.dp else 12.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color(0xFF151823) else Color(0xFF0B0D13))
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onLoadMore)
            .padding(horizontal = 18.dp, vertical = if (compact) 12.dp else 15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (loading) {
                CircularProgressIndicator(
                    color = Palette.Gold,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = when {
                    loading -> "Зареждаме още каталози от IMDb…"
                    allLoaded -> "Край на библиотеката  •  Всички години от $newestYear до $oldestYear са вътре"
                    else -> "Зареди още каталози  •  по-стари години"
                },
                color = if (allLoaded) Palette.TextTertiary else Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 13.sp else 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!allLoaded && !loading) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = "OK",
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 0.4.sp
                )
            }
        }
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "$error Натисни OK за нов опит.",
                color = Palette.Live,
                fontFamily = Onest,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        } else if (!allLoaded && !loading) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = "Каталозите са вградени в приложението – не са нужни добавки.",
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
    }
}
