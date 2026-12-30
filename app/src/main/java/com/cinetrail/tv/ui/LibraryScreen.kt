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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinetrail.tv.AddonViewModel
import com.cinetrail.tv.ChannelUiState
import com.cinetrail.tv.ChannelViewModel
import com.cinetrail.tv.data.AddonMetaPreview
import com.cinetrail.tv.data.AddonShelf
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.data.ImdbCatalogFilter
import com.cinetrail.tv.data.ImdbCatalogSort
import com.cinetrail.tv.util.formatRating
import com.cinetrail.tv.util.localizedGenre
import kotlinx.coroutines.delay
import java.util.Locale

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

private sealed interface LibraryRow {
    data object ChannelHero : LibraryRow
    data object QuickActions : LibraryRow
    data class BuiltIn(val shelf: Shelf) : LibraryRow
    data class Addon(val shelf: com.cinetrail.tv.data.AddonShelf) : LibraryRow
    data object AddonLoading : LibraryRow
}

private fun filmCountLabel(count: Int, s: Strings): String =
    if (s.isBg) "$count филма" else if (count == 1) "1 film" else "$count films"

/** Built-in catalog shelves (Plex / Stremio-style), generated from the loaded IMDb programme. */
private fun buildShelves(films: List<Film>, currentFilm: Film?, s: Strings): List<Shelf> {
    if (films.isEmpty()) return emptyList()
    val shelves = ArrayList<Shelf>()

    if (currentFilm != null) {
        val start = films.indexOfFirst { it.id == currentFilm.id }.coerceAtLeast(0)
        val rotation = films.drop(start) + films.take(start)
        shelves += Shelf(
            key = "live",
            title = s.t("В ЕФИРА СЕГА", "NOW ON AIR"),
            subtitle = s.t("Канал 01  •  текущ и следващи трейлъри", "Channel 01  •  current and upcoming trailers"),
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
            subtitle = "${filmCountLabel(newestFilms.size, s)}  •  ${s.t("Премиери от $newestYear", "Releases from $newestYear")}",
            films = newestFilms,
            newest = true,
            badge = s.t("НАЙ-НОВО", "NEWEST")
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
            title = s.t("ТОП ОЦЕНЕНИ", "TOP RATED"),
            subtitle = s.t(
                "Най-висок IMDb рейтинг  •  ${topRated.size} филма",
                "Highest IMDb rating  •  ${topRated.size} films"
            ),
            films = topRated,
            badge = "IMDb"
        )
    }

    val genreShelves = GENRE_SHELF_ORDER.mapNotNull { genre ->
        val matches = films.filter { genre in it.genres }
        if (matches.size < 2) return@mapNotNull null
        val label = localizedGenre(genre, s.language)
        Shelf(
            key = "genre-$genre",
            title = label.uppercase(),
            subtitle = "${filmCountLabel(matches.size, s)}  •  ${s.t("Жанров каталог", "Genre catalog")}",
            films = matches.take(18),
            badge = s.t("ЖАНР", "GENRE")
        )
    }.take(8)
    shelves += genreShelves

    years.drop(1).forEach { year ->
        val list = byYear[year].orEmpty()
        if (list.isNotEmpty()) {
            shelves += Shelf(
                key = "year-$year",
                title = year.toString(),
                subtitle = "${filmCountLabel(list.size, s)}  •  ${s.t("Премиери от $year", "Releases from $year")}",
                films = list
            )
        }
    }
    return shelves
}

@Composable
fun LibraryScreen(
    viewModel: ChannelViewModel,
    addonViewModel: AddonViewModel,
    state: ChannelUiState,
    onOpenChannel: () -> Unit,
    onOpenDetails: (Film) -> Unit,
    onOpenAddonDetails: (AddonMetaPreview) -> Unit,
    onOpenAddonCatalog: (addonId: String, catalogType: String, catalogId: String, title: String) -> Unit,
    onOpenImdbCatalogWithFilter: (ImdbCatalogFilter) -> Unit,
    onOpenImdbCatalog: () -> Unit,
    onOpenLiveTv: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val films = state.films
    if (films.isEmpty()) return

    BackHandler(onBack = onBack)

    val addonShelves by addonViewModel.addonShelves.collectAsStateWithLifecycle()
    val libraryCatalog by viewModel.libraryCatalog.collectAsStateWithLifecycle()
    val currentFilm = state.currentFilm
    val shelves = remember(films, currentFilm?.id, s.language) { buildShelves(films, currentFilm, s) }
    val newestLoadedYear = films.first().year
    val oldestLoadedYear = films.last().year

    val rows = remember(shelves, addonShelves, s.language) {
        val builtRows = shelves.map { LibraryRow.BuiltIn(it) }
        val addonRows = addonShelves.shelves.map { LibraryRow.Addon(it) }
        // Catalog addons (Cinemeta, etc.) are the default catalog rows, exactly like Stremio's
        // board: Popular / Featured / New … come right under the quick actions, followed by the
        // built-in IMDb shelves as a fallback / extra rows.
        val addonBlock = when {
            addonRows.isNotEmpty() -> addonRows
            addonShelves.loading -> listOf(LibraryRow.AddonLoading)
            else -> emptyList()
        }
        listOf(LibraryRow.ChannelHero, LibraryRow.QuickActions) + addonBlock + builtRows
    }

    // Resolve initial focus from the last focused poster (built-in or addon shelf).
    val storedKey = viewModel.libraryFocusShelfKey
    val storedItemId = viewModel.libraryFocusFilmId
    val builtTargetShelf = shelves.firstOrNull { it.key == storedKey }
    val addonTargetShelf = addonShelves.shelves.firstOrNull { it.key == storedKey }
    val fallbackRowIndex = rows.indexOfFirst { it is LibraryRow.ChannelHero }.coerceAtLeast(0)
    val targetRowIndex = when {
        builtTargetShelf != null ->
            rows.indexOfFirst { it is LibraryRow.BuiltIn && it.shelf.key == builtTargetShelf.key }.takeIf { it >= 0 } ?: fallbackRowIndex
        addonTargetShelf != null ->
            rows.indexOfFirst { it is LibraryRow.Addon && it.shelf.key == addonTargetShelf.key }.takeIf { it >= 0 } ?: fallbackRowIndex
        else -> fallbackRowIndex
    }
    val targetItemIndex = when (val row = rows.getOrNull(targetRowIndex)) {
        is LibraryRow.BuiltIn -> storedItemId?.let { id -> row.shelf.films.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        is LibraryRow.Addon -> storedItemId?.let { id -> row.shelf.items.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        else -> 0
    }
    val targetItemId: String? = when (val row = rows.getOrNull(targetRowIndex)) {
        is LibraryRow.BuiltIn -> row.shelf.films.getOrNull(targetItemIndex)?.id
        is LibraryRow.Addon -> row.shelf.items.getOrNull(targetItemIndex)?.id
        else -> null
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = targetRowIndex)
    val targetFocus = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.loadMoreYears(3)
        viewModel.startLibraryCatalog()
    }

    // Focus the channel hero (or the restored poster) once the lazy list has actually been laid out.
    LaunchedEffect(targetRowIndex, rows.size) {
        var attempts = 0
        while (!initialFocusDone && attempts < 24) {
            delay(160)
            runCatching { targetFocus.requestFocus() }
            attempts++
            if (initialFocusDone) break
        }
        if (!initialFocusDone) initialFocusDone = true
    }

    LaunchedEffect(Unit) {
        if (addonShelves.shelves.isEmpty() && addonShelves.errors.isNotEmpty()) {
            addonViewModel.refreshAddonShelves()
        }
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
        val gridColumns = if (compact) 6 else 8
        val catalogChunks = remember(libraryCatalog.films, gridColumns) {
            libraryCatalog.films.chunked(gridColumns)
        }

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
                    text = s.t("БИБЛИОТЕКА", "LIBRARY"),
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    letterSpacing = 1.7.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = s.t(
                        "${films.size} филма  •  ${state.loadedYears.size} год.  •  $newestLoadedYear → $oldestLoadedYear",
                        "${films.size} films  •  ${state.loadedYears.size} yrs  •  $newestLoadedYear → $oldestLoadedYear"
                    ),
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
                    items = rows,
                    key = { _, row ->
                        when (row) {
                            LibraryRow.ChannelHero -> "channel-hero"
                            LibraryRow.QuickActions -> "quick-actions"
                            is LibraryRow.BuiltIn -> row.shelf.key
                            is LibraryRow.Addon -> row.shelf.key
                            LibraryRow.AddonLoading -> "addon-shelves-loading"
                        }
                    }
                ) { rowIndex, row ->
                    when (row) {
                        LibraryRow.ChannelHero -> ChannelHeroCard(
                            compact = compact,
                            side = side,
                            strings = s,
                            focusRequester = if (rowIndex == targetRowIndex) targetFocus else null,
                            onFocused = { initialFocusDone = true },
                            onClick = onOpenChannel
                        )

                        LibraryRow.QuickActions -> LibraryQuickActions(
                            compact = compact,
                            side = side,
                            strings = s,
                            onOpenImdbCatalog = onOpenImdbCatalog,
                            onOpenLiveTv = onOpenLiveTv,
                            onOpenSettings = onOpenSettings
                        )

                        is LibraryRow.BuiltIn -> {
                            val shelf = row.shelf
                            ShelfRow(
                                shelf = shelf,
                                currentFilmId = currentFilm?.id,
                                compact = compact,
                                posterWidth = posterWidth,
                                side = side,
                                targetFilmId = if (rowIndex == targetRowIndex) targetItemId else null,
                                targetFilmIndex = targetItemIndex,
                                targetFocus = targetFocus,
                                onOpenDetails = { film ->
                                    viewModel.onLibraryFocus(shelf.key, film.id)
                                    onOpenDetails(film)
                                },
                                onPosterFocused = { film ->
                                    viewModel.onLibraryFocus(shelf.key, film.id)
                                    if (rowIndex == targetRowIndex && film.id == targetItemId) initialFocusDone = true
                                    if (rowIndex >= rows.lastIndex - 2) {
                                        val latest = viewModel.uiState.value
                                        if (!latest.allYearsLoaded && !latest.loadingMore) viewModel.loadMoreYears(3)
                                    }
                                },
                                onSeeAll = {
                                    val filter = when {
                                        shelf.key.startsWith("year-") ->
                                            ImdbCatalogFilter(year = shelf.key.removePrefix("year-").toIntOrNull())
                                        shelf.key == "top-rated" ->
                                            ImdbCatalogFilter(sort = ImdbCatalogSort.TOP_RATED)
                                        shelf.key.startsWith("genre-") ->
                                            ImdbCatalogFilter(genre = shelf.key.removePrefix("genre-"))
                                        else -> ImdbCatalogFilter()
                                    }
                                    onOpenImdbCatalogWithFilter(filter)
                                }
                            )
                        }

                        is LibraryRow.Addon -> {
                            val shelf = row.shelf
                            AddonShelfRow(
                                shelf = shelf,
                                compact = compact,
                                posterWidth = posterWidth,
                                side = side,
                                targetItemId = if (rowIndex == targetRowIndex) targetItemId else null,
                                targetItemIndex = targetItemIndex,
                                targetFocus = targetFocus,
                                strings = s,
                                onClick = { preview ->
                                    viewModel.onLibraryFocus(shelf.key, preview.id)
                                    onOpenAddonDetails(preview)
                                },
                                onFocused = { preview ->
                                    viewModel.onLibraryFocus(shelf.key, preview.id)
                                    if (rowIndex == targetRowIndex && preview.id == targetItemId) initialFocusDone = true
                                },
                                onSeeAll = {
                                    onOpenAddonCatalog(shelf.addonId, shelf.catalogType, shelf.catalogId, shelf.title)
                                }
                            )
                        }

                        LibraryRow.AddonLoading -> AddonShelvesLoadingRow(side, compact, s)
                    }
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

                // Endless full IMDb catalog inside the Library: all 2,000,000+ movies, 50 more
                // films are appended automatically as you scroll near the bottom.
                item(key = "library-imdb-catalog-title") {
                    LibraryImdbCatalogHeader(
                        count = libraryCatalog.films.size,
                        compact = compact,
                        side = side,
                        strings = s
                    )
                }
                itemsIndexed(
                    items = catalogChunks,
                    key = { index, chunk -> "lib-imdb-row-$index-${chunk.firstOrNull()?.id ?: index}" }
                ) { rowIndex, chunk ->
                    if (rowIndex >= catalogChunks.lastIndex - 2 && libraryCatalog.hasMore) {
                        LaunchedEffect(catalogChunks.size) { viewModel.loadMoreLibraryCatalog() }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = side)
                            .padding(bottom = if (compact) 10.dp else 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)
                    ) {
                        chunk.forEach { film ->
                            val preview = film.toCatalogPreview()
                            Box(modifier = Modifier.weight(1f)) {
                                AddonCatalogCard(
                                    preview = preview,
                                    compact = compact,
                                    strings = s,
                                    onClick = {
                                        viewModel.onLibraryFocus("imdb-all", film.id)
                                        onOpenAddonDetails(preview)
                                    },
                                    onFocused = {
                                        viewModel.onLibraryFocus("imdb-all", film.id)
                                    }
                                )
                            }
                        }
                        repeat(gridColumns - chunk.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                item(key = "library-imdb-catalog-footer") {
                    LibraryImdbCatalogFooter(
                        state = libraryCatalog,
                        compact = compact,
                        side = side,
                        strings = s,
                        onLoadMore = { viewModel.loadMoreLibraryCatalog() },
                        onRetry = { viewModel.retryLibraryCatalog() }
                    )
                }
            }

            HintBar(
                items = listOf(
                    "◀ ▶" to s.t("Поредица", "Row"),
                    "▲ ▼" to s.t("Каталози", "Catalogs"),
                    "OK" to s.t("Информация", "Details"),
                    "BACK" to s.t("Към ефира", "Back to channel")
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
    onPosterFocused: (Film) -> Unit,
    onSeeAll: () -> Unit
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
            SeeAllChip(strings = LocalStrings.current, compact = compact, onClick = onSeeAll)
            Spacer(Modifier.width(10.dp))
            Text(
                text = shelf.subtitle,
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 11.sp else 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (compact) 200.dp else 320.dp)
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
    val s = LocalStrings.current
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
                text = s.t("OK  •  Информация и оценка", "OK  •  Details & rating"),
                color = Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            val genre = film.genres.firstOrNull()?.let { localizedGenre(it, s.language) }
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
    val s = LocalStrings.current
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
            text = s.t("В ЕФИРА", "ON AIR"),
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
    val s = LocalStrings.current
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
                    loading -> s.t("Зареждаме още каталози от IMDb…", "Loading more catalogs from IMDb…")
                    allLoaded -> s.t(
                        "Край на библиотеката  •  Всички години от $newestYear до $oldestYear са вътре",
                        "End of library  •  All years from $newestYear to $oldestYear are included"
                    )
                    else -> s.t("Зареди още каталози  •  по-стари години", "Load more catalogs  •  older years")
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
                text = s.t(
                    "${localizeError(s, error.orEmpty())} Натисни OK за нов опит.",
                    "${localizeError(s, error.orEmpty())} Press OK to try again."
                ),
                color = Palette.Live,
                fontFamily = Onest,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        } else if (!allLoaded && !loading) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = s.t(
                    "Каталозите са вградени в приложението – не са нужни добавки.",
                    "The catalogs are built into the app – no addons required."
                ),
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun AddonShelvesLoadingRow(
    side: androidx.compose.ui.unit.Dp,
    compact: Boolean,
    strings: Strings
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = side, vertical = if (compact) 8.dp else 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = strings.t("КАТАЛОЗИ ОТ ДОБАВКИ", "ADDON CATALOGS"),
                color = Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 18.sp else 21.sp,
                lineHeight = 24.sp
            )
            Spacer(Modifier.width(12.dp))
            CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(9.dp))
            Text(
                text = strings.t("Зареждаме каталозите…", "Loading catalogs…"),
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = strings.t(
                "Каталозите идват от инсталираните Stremio / Nuvio добавки (Cinemeta и др.).",
                "Catalogs come from the installed Stremio / Nuvio addons (Cinemeta and others)."
            ),
            color = Palette.TextTertiary,
            fontFamily = Onest,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun AddonShelfRow(
    shelf: AddonShelf,
    compact: Boolean,
    posterWidth: androidx.compose.ui.unit.Dp,
    side: androidx.compose.ui.unit.Dp,
    targetItemId: String?,
    targetItemIndex: Int,
    targetFocus: FocusRequester,
    strings: Strings,
    onClick: (AddonMetaPreview) -> Unit,
    onFocused: (AddonMetaPreview) -> Unit,
    onSeeAll: () -> Unit
) {
    val rowState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (targetItemId != null) targetItemIndex.coerceAtLeast(0) else 0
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
            Text(
                text = shelf.title,
                color = Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 20.sp else 24.sp,
                lineHeight = if (compact) 25.sp else 30.sp,
                letterSpacing = (-0.1).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(10.dp))
            GlassPill(
                background = Palette.Gold.copy(alpha = 0.13f),
                borderColor = Palette.Gold.copy(alpha = 0.4f),
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = strings.t("ДОБАВКА", "ADDON"),
                    color = Palette.GoldLight,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 1.0.sp
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent)))
            )
            Spacer(Modifier.width(12.dp))
            SeeAllChip(strings = strings, compact = compact, onClick = onSeeAll)
            Spacer(Modifier.width(10.dp))
            Text(
                text = shelf.subtitle,
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 11.sp else 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (compact) 200.dp else 320.dp)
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
                items = shelf.items,
                key = { _, preview -> "${shelf.key}:${preview.id}" }
            ) { _, preview ->
                AddonPosterCard(
                    preview = preview,
                    compact = compact,
                    width = posterWidth,
                    focusRequester = if (targetItemId == preview.id) targetFocus else null,
                    strings = strings,
                    onClick = { onClick(preview) },
                    onFocused = { onFocused(preview) }
                )
            }
            // "See all" tile: opens the full catalog browser with endless scrolling.
            item(key = "${shelf.key}:see-all") {
                AddonSeeAllCard(
                    compact = compact,
                    width = posterWidth,
                    strings = strings,
                    onClick = onSeeAll
                )
            }
        }
    }
}

@Composable
private fun AddonSeeAllCard(
    compact: Boolean,
    width: androidx.compose.ui.unit.Dp,
    strings: Strings,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.045f else 1f,
        animationSpec = tween(140),
        label = "see-all-scale"
    )
    val shape = RoundedCornerShape(if (compact) 16.dp else 20.dp)
    val border by animateColorAsState(
        targetValue = if (focused) Palette.Gold else Color.White.copy(alpha = 0.12f),
        animationSpec = tween(130),
        label = "see-all-border"
    )
    Column(
        modifier = Modifier
            .width(width)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 0.45f)
            }
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        if (focused) listOf(Color(0xFF2A2210), Color(0xFF141017))
                        else listOf(Color(0xFF1A1424), Color(0xFF0D0B13))
                    )
                )
                .border(if (focused) 2.5.dp else 1.dp, border, shape),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "→",
                    color = if (focused) Palette.GoldLight else Palette.Gold,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 30.sp else 38.sp,
                    lineHeight = if (compact) 34.sp else 42.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = strings.t("ВСИЧКИ", "SEE ALL"),
                    color = if (focused) Palette.GoldLight else Palette.TextPrimary,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 14.sp else 16.sp,
                    letterSpacing = 1.2.sp,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = strings.t("целият каталог", "full catalog"),
                    color = Palette.TextSecondary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Medium,
                    fontSize = if (compact) 10.sp else 11.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 2
                )
            }
        }
        Spacer(Modifier.height(if (compact) 7.dp else 9.dp))
        Text(
            text = strings.t("Отвори целия каталог", "Open the full catalog"),
            color = if (focused) Palette.GoldLight else Palette.TextSecondary,
            fontFamily = Onest,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 11.sp else 12.sp,
            lineHeight = if (compact) 14.sp else 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AddonPosterCard(
    preview: AddonMetaPreview,
    compact: Boolean,
    width: androidx.compose.ui.unit.Dp,
    focusRequester: FocusRequester?,
    strings: Strings,
    onClick: () -> Unit,
    onFocused: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.045f else 1f,
        animationSpec = tween(140),
        label = "addon-poster-scale"
    )
    val shape = RoundedCornerShape(if (compact) 12.dp else 14.dp)
    val borderColor by animateColorAsState(
        targetValue = if (focused) Palette.Gold else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(130),
        label = "addon-poster-border"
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
                .clip(shape)
                .background(Palette.Surface)
        ) {
            NetworkImage(
                url = preview.poster ?: preview.background,
                contentDescription = preview.name,
                modifier = Modifier.fillMaxSize(),
                width = 420,
                placeholderMarkSize = if (compact) 30.dp else 38.dp
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(if (compact) 54.dp else 68.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f))))
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(if (compact) 7.dp else 9.dp)
            ) {
                val rating = preview.ratingValue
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
                } else if (!preview.addonName.isBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0xD90B0D13))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = preview.addonName.uppercase(Locale.getDefault()),
                            color = Palette.GoldLight,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(if (focused) 2.5.dp else 1.dp, borderColor, shape)
            )
        }
        Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
        Text(
            text = preview.name,
            color = if (focused) Palette.TextPrimary else Palette.TextPrimary.copy(alpha = 0.9f),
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
                text = strings.t("OK  •  Информация и потоци", "OK  •  Details & streams"),
                color = Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            val genre = preview.genres.firstOrNull()?.let { localizedGenre(it, strings.language) }
            val meta = listOfNotNull(preview.yearText, genre).joinToString("  •  ")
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
private fun ChannelHeroCard(
    compact: Boolean,
    side: androidx.compose.ui.unit.Dp,
    strings: Strings,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (compact) 18.dp else 22.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .padding(horizontal = side, vertical = if (compact) 6.dp else 8.dp)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    if (focused) listOf(Color(0xFF33270D), Color(0xFF1B1D29), Color(0xFF12141D))
                    else listOf(Color(0xFF221B0C), Color(0xFF151721), Color(0xFF0D0F16))
                )
            )
            .border(
                if (focused) 2.5.dp else 1.dp,
                if (focused) Palette.GoldLight else Palette.Gold.copy(alpha = 0.38f),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 18.dp else 24.dp, vertical = if (compact) 12.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Big gold play icon with a red LIVE dot.
        Box(
            modifier = Modifier
                .size(if (compact) 54.dp else 64.dp)
                .clip(CircleShape)
                .background(BrandGoldGradient),
            contentAlignment = Alignment.Center
        ) {
            PlayGlyph(color = Color(0xFF1B1300), size = if (compact) 24.dp else 28.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(if (compact) 14.dp else 16.dp)
                    .clip(CircleShape)
                    .background(Palette.Live)
                    .border(2.dp, Color(0xFF221B0C), CircleShape)
            )
        }
        Spacer(Modifier.width(if (compact) 15.dp else 19.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = strings.t("ТЕЛЕВИЗИОНЕН КАНАЛ С ТРЕЙЛЪРИ", "TRAILER TV CHANNEL"),
                    color = Palette.TextPrimary,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 18.sp else 22.sp,
                    lineHeight = if (compact) 22.sp else 27.sp,
                    letterSpacing = 0.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = strings.t(
                    "В ефир: 2026 → 1950  •  нов трейлър автоматично  •  гледай като телевизия",
                    "On air: 2026 → 1950  •  trailers switch automatically  •  watch it like TV"
                ),
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = if (compact) 11.sp else 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        GlassPill(
            background = if (focused) Palette.Gold else Palette.Gold.copy(alpha = 0.14f),
            borderColor = if (focused) Palette.GoldLight else Palette.Gold.copy(alpha = 0.45f),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = strings.t("ГЛЕДАЙ КАНАЛА", "WATCH CHANNEL"),
                color = if (focused) Color(0xFF1B1300) else Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 11.sp else 12.sp,
                letterSpacing = 0.8.sp,
                maxLines = 1
            )
            Spacer(Modifier.width(7.dp))
            PlayGlyph(color = if (focused) Color(0xFF1B1300) else Palette.GoldLight, size = 11.dp)
        }
    }
}

@Composable
private fun LibraryQuickActions(
    compact: Boolean,
    side: androidx.compose.ui.unit.Dp,
    strings: Strings,
    onOpenImdbCatalog: () -> Unit,
    onOpenLiveTv: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = side, end = side, top = if (compact) 4.dp else 6.dp, bottom = if (compact) 10.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)
    ) {
        LibraryQuickButton(
            title = strings.t("IMDb КАТАЛОГ", "IMDb CATALOG"),
            subtitle = strings.t("2 000 000+ филма", "2,000,000+ films"),
            compact = compact,
            modifier = Modifier.weight(1f),
            onClick = onOpenImdbCatalog
        )
        LibraryQuickButton(
            title = "LIVE TV",
            subtitle = strings.t("Канали от добавки", "Addon channels"),
            compact = compact,
            modifier = Modifier.weight(1f),
            onClick = onOpenLiveTv
        )
        LibraryQuickButton(
            title = strings.t("НАСТРОЙКИ", "SETTINGS"),
            subtitle = strings.t("Профили, език, добавки", "Profiles, language, addons"),
            compact = compact,
            modifier = Modifier.weight(1f),
            onClick = onOpenSettings
        )
    }
}

@Composable
private fun LibraryQuickButton(
    title: String,
    subtitle: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (compact) 13.dp else 15.dp)
    val background by animateColorAsState(
        targetValue = if (focused) Color(0xFF1A1D2A) else Color(0xFF0D0F16),
        animationSpec = tween(120),
        label = "quick-bg"
    )
    val border by animateColorAsState(
        targetValue = if (focused) Palette.Gold else Color(0xFF20232F),
        animationSpec = tween(120),
        label = "quick-border"
    )
    Row(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(background)
            .border(if (focused) 2.dp else 1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 15.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 28.dp else 32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Palette.Gold.copy(alpha = if (focused) 0.24f else 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title.take(1).uppercase(),
                color = Palette.GoldLight,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 13.sp else 15.sp
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (focused) Palette.GoldLight else Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 12.sp else 14.sp,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontSize = if (compact) 9.sp else 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SeeAllChip(strings: Strings, compact: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .height(if (compact) 28.dp else 32.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Palette.Gold else Color(0xFF17130A))
            .border(if (focused) 2.dp else 1.dp, if (focused) Palette.GoldLight else Palette.Gold.copy(alpha = 0.55f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = strings.t("??? ?", "MORE ?"),
            color = if (focused) Color(0xFF1B1300) else Palette.GoldLight,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 10.sp else 11.sp,
            letterSpacing = 0.7.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun LibraryImdbCatalogHeader(count: Int, compact: Boolean, side: androidx.compose.ui.unit.Dp, strings: Strings) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = side)
            .padding(top = if (compact) 6.dp else 12.dp, bottom = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = strings.t("?????? ????? ?? IMDB", "ALL FILMS FROM IMDb"),
            color = Palette.Gold,
            fontFamily = Montserrat,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 20.sp else 24.sp,
            lineHeight = if (compact) 25.sp else 30.sp,
            maxLines = 1
        )
        Spacer(Modifier.width(10.dp))
        GlassPill(
            background = Palette.Gold.copy(alpha = 0.13f),
            borderColor = Palette.Gold.copy(alpha = 0.4f),
            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
        ) {
            Text(
                text = strings.t("2 000 000+ ?????", "2,000,000+ MOVIES"),
                color = Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent)))
        )
        Spacer(Modifier.width(12.dp))
        if (count > 0) {
            Text(
                text = strings.t("$count ????????  ?  ??? ??? ?????", "$count loaded  ?  more on scroll"),
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = if (compact) 11.sp else 12.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LibraryImdbCatalogFooter(
    state: com.cinetrail.tv.LibraryCatalogUiState,
    compact: Boolean,
    side: androidx.compose.ui.unit.Dp,
    strings: Strings,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = side)
            .padding(top = 4.dp, bottom = if (compact) 18.dp else 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            state.loadingMore || (state.loading && state.films.isEmpty()) -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = strings.t("????????? ??? ????? ?? IMDb?", "Loading more films from IMDb?"),
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 13.sp
                    )
                }
            }
            state.error != null -> {
                Text(
                    text = localizeError(strings, state.error.orEmpty()),
                    color = Palette.Live,
                    fontFamily = Onest,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                SeeAllChip(strings = strings, compact = compact, onClick = onRetry)
            }
            state.hasMore -> {
                SeeAllChip(strings = strings, compact = compact, onClick = onLoadMore)
            }
            state.films.isNotEmpty() -> {
                Text(
                    text = strings.t("???? ?? ????????  ?  ${state.films.size} ?????", "End of catalog  ?  ${state.films.size} films"),
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 12.sp
                )
            }
        }
    }
}

private fun Film.toCatalogPreview(): AddonMetaPreview = AddonMetaPreview(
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
    catalogId = "imdb-library-catalog"
)
