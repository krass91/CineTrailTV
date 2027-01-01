package com.cinetrail.tv

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cinetrail.tv.data.Film
import com.cinetrail.tv.data.ImdbCatalog
import com.cinetrail.tv.data.ImdbCatalogFilter
import com.cinetrail.tv.data.ImdbCatalogSort
import com.cinetrail.tv.ui.ERROR_GENERIC
import com.cinetrail.tv.ui.ERROR_NETWORK
import com.cinetrail.tv.ui.ERROR_NO_TRAILERS
import com.cinetrail.tv.ui.ERROR_TIMEOUT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Calendar

data class ChannelUiState(
    val newestYear: Int = 2026,
    val oldestYear: Int = 1950,
    val loading: Boolean = true,
    val ready: Boolean = false,
    val error: String? = null,
    val films: List<Film> = emptyList(),
    val currentIndex: Int = 0,
    val loadedYears: List<Int> = emptyList(),
    val loadingMore: Boolean = false,
    val allYearsLoaded: Boolean = false,
    val loadMoreError: String? = null
) {
    val currentFilm: Film? get() = films.getOrNull(currentIndex)
}

data class ImdbBrowserUiState(
    val started: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val films: List<Film> = emptyList(),
    val hasMore: Boolean = true,
    val endCursor: String? = null,
    val filter: ImdbCatalogFilter = ImdbCatalogFilter(),
    val error: String? = null
)

data class LibraryCatalogUiState(
    val started: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val films: List<Film> = emptyList(),
    val hasMore: Boolean = true,
    val endCursor: String? = null,
    val error: String? = null,
    /** Genre section of the single big IMDb catalog ("Action", "Drama", …) or null for all. */
    val genre: String? = null,
    /** Free-text search inside the big IMDb catalog. */
    val query: String = ""
)

class ChannelViewModel(application: Application) : AndroidViewModel(application) {

    private val catalog = ImdbCatalog(application)
    private val newestYear: Int = Calendar.getInstance().get(Calendar.YEAR)
    private val oldestYear: Int = 1950
    private val years: List<Int> = (newestYear downTo oldestYear).toList()

    private val _uiState = MutableStateFlow(
        ChannelUiState(newestYear = newestYear, oldestYear = oldestYear)
    )
    val uiState: StateFlow<ChannelUiState> = _uiState.asStateFlow()

    /** Keeps the last focused poster when the user opens a film and comes back to the library. */
    var libraryFocusShelfKey: String? = null
    var libraryFocusFilmId: String? = null

    private val _imdbBrowser = MutableStateFlow(ImdbBrowserUiState())
    val imdbBrowser: StateFlow<ImdbBrowserUiState> = _imdbBrowser.asStateFlow()
    private var imdbJob: Job? = null

    /** Endless "all IMDb films" paging shown at the bottom of the Library (2M+ titles). */
    private val _libraryCatalog = MutableStateFlow(LibraryCatalogUiState())
    val libraryCatalog: StateFlow<LibraryCatalogUiState> = _libraryCatalog.asStateFlow()
    private var libraryCatalogJob: Job? = null

    private var nextYearIndex = 0
    private var bootstrapJob: Job? = null
    private var moreJob: Job? = null

    init {
        bootstrap()
    }

    fun retry() {
        bootstrap()
    }

    private fun bootstrap() {
        bootstrapJob?.cancel()
        moreJob?.cancel()
        moreJob = null
        bootstrapJob = viewModelScope.launch {
            _uiState.value = ChannelUiState(
                newestYear = newestYear,
                oldestYear = oldestYear,
                loading = true
            )
            libraryFocusShelfKey = null
            libraryFocusFilmId = null
            nextYearIndex = 0
            try {
                val initialYears = ArrayList<Pair<Int, List<Film>>>()
                while (initialYears.size < 2 && nextYearIndex < years.size) {
                    val year = years[nextYearIndex]
                    val films = catalog.loadYear(year)
                    nextYearIndex++
                    if (films.isNotEmpty()) initialYears += year to films
                }
                if (initialYears.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            ready = false,
                            error = ERROR_NO_TRAILERS
                        )
                    }
                    return@launch
                }
                _uiState.value = ChannelUiState(
                    newestYear = newestYear,
                    oldestYear = oldestYear,
                    loading = false,
                    ready = true,
                    films = initialYears.flatMap { it.second },
                    currentIndex = 0,
                    loadedYears = initialYears.map { it.first },
                    allYearsLoaded = nextYearIndex >= years.size
                )
                // Prepare the next release years in the background while the first trailer plays.
                loadMoreYears(2)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(loading = false, ready = false, error = humanError(error))
                }
            }
        }
    }

    /**
     * Loads the next release years (newest remaining first) and appends them to the programme.
     * Guarded so quick D-pad presses never start overlapping loaders.
     */
    fun loadMoreYears(count: Int = 3) {
        if (moreJob?.isActive == true) return
        if (nextYearIndex >= years.size) {
            _uiState.update { it.copy(allYearsLoaded = true, loadingMore = false) }
            return
        }
        moreJob = viewModelScope.launch {
            _uiState.update { it.copy(loadingMore = true, loadMoreError = null) }
            try {
                var loaded = 0
                while (loaded < count && nextYearIndex < years.size) {
                    val year = years[nextYearIndex]
                    val films = catalog.loadYear(year)
                    nextYearIndex++
                    loaded++
                    if (films.isNotEmpty()) {
                        _uiState.update { state ->
                            state.copy(
                                films = state.films + films,
                                loadedYears = state.loadedYears + year
                            )
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        loadingMore = false,
                        allYearsLoaded = nextYearIndex >= years.size
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        loadingMore = false,
                        loadMoreError = humanError(error),
                        allYearsLoaded = nextYearIndex >= years.size
                    )
                }
            }
        }
    }

    /** Called by the player when the current trailer is getting close to the end of the loaded list. */
    fun ensureAhead(index: Int) {
        val size = _uiState.value.films.size
        if (size == 0) return
        if (index >= size - 6) loadMoreYears(4)
    }

    fun setCurrentIndex(index: Int) {
        val size = _uiState.value.films.size
        if (size == 0) return
        val safeIndex = index.coerceIn(0, size - 1)
        _uiState.update { it.copy(currentIndex = safeIndex) }
        ensureAhead(safeIndex)
    }

    fun playFilm(filmId: String) {
        val index = _uiState.value.films.indexOfFirst { it.id == filmId }
        if (index >= 0) setCurrentIndex(index)
    }

    fun onLibraryFocus(shelfKey: String, filmId: String) {
        libraryFocusShelfKey = shelfKey
        libraryFocusFilmId = filmId
    }

    // -----------------------------------------------------------------------------------------
    // Full IMDb movie catalogue browser (2M+ titles, fetched on demand with search/filter/paging)
    // -----------------------------------------------------------------------------------------

    fun openImdbBrowser() {
        val current = _imdbBrowser.value
        if (!current.started && !current.loading) loadImdbPage(reset = true)
    }

    /** Opens the full IMDb catalog screen pre-filtered (used by the "More" button on shelves). */
    fun openImdbBrowser(filter: ImdbCatalogFilter) {
        val current = _imdbBrowser.value
        if (current.filter == filter && current.started && current.films.isNotEmpty()) {
            openImdbBrowser()
        } else {
            setImdbFilter(filter)
        }
    }

    fun setImdbFilter(filter: ImdbCatalogFilter) {
        if (filter == _imdbBrowser.value.filter && _imdbBrowser.value.started) return
        _imdbBrowser.update { it.copy(filter = filter) }
        loadImdbPage(reset = true)
    }

    fun searchImdb(query: String) {
        setImdbFilter(_imdbBrowser.value.filter.copy(query = query.trim(), year = null))
    }

    fun retryImdb() {
        if (_imdbBrowser.value.films.isEmpty()) loadImdbPage(reset = true) else loadImdbPage(reset = false)
    }

    fun loadMoreImdb() {
        val current = _imdbBrowser.value
        if (current.loading || current.loadingMore || !current.hasMore) return
        loadImdbPage(reset = false)
    }

    private fun loadImdbPage(reset: Boolean) {
        val before = _imdbBrowser.value
        if (!reset && (before.loading || before.loadingMore || !before.hasMore)) return
        imdbJob?.cancel()
        val filter = before.filter
        _imdbBrowser.update {
            if (reset) {
                it.copy(started = true, loading = true, loadingMore = false, films = emptyList(), hasMore = true, endCursor = null, error = null)
            } else {
                it.copy(loadingMore = true, error = null)
            }
        }
        imdbJob = viewModelScope.launch {
            try {
                val page = catalog.searchCatalog(filter, after = if (reset) null else before.endCursor)
                _imdbBrowser.update { state ->
                    state.copy(
                        loading = false,
                        loadingMore = false,
                        films = if (reset) page.films else (state.films + page.films).distinctBy { it.id },
                        hasMore = page.hasMore,
                        endCursor = page.endCursor,
                        error = null
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _imdbBrowser.update {
                    it.copy(loading = false, loadingMore = false, error = humanError(error))
                }
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Endless IMDb catalog inside the Library (all 2M+ movies, 50 more on every page)
    // -----------------------------------------------------------------------------------------

    fun startLibraryCatalog() {
        val current = _libraryCatalog.value
        if (!current.started && !current.loading) loadLibraryCatalogPage(reset = true)
    }

    /** Switches the single Library catalog to a genre section (or all genres when null). */
    fun setLibraryCatalogGenre(genre: String?) {
        val current = _libraryCatalog.value
        if (current.genre == genre && current.films.isNotEmpty()) return
        libraryCatalogJob?.cancel()
        _libraryCatalog.value = current.copy(
            genre = genre,
            started = true,
            loading = true,
            loadingMore = false,
            films = emptyList(),
            hasMore = true,
            endCursor = null,
            error = null
        )
        loadLibraryCatalogPage(reset = true)
    }

    /** Searches by title inside the big IMDb catalog (resets to all genres, endless results). */
    fun searchLibraryCatalog(query: String) {
        val clean = query.trim()
        val current = _libraryCatalog.value
        if (current.query == clean && current.genre == null && current.films.isNotEmpty()) return
        libraryCatalogJob?.cancel()
        _libraryCatalog.value = current.copy(
            query = clean,
            genre = null,
            started = true,
            loading = true,
            loadingMore = false,
            films = emptyList(),
            hasMore = true,
            endCursor = null,
            error = null
        )
        loadLibraryCatalogPage(reset = true)
    }

    fun loadMoreLibraryCatalog() {
        val current = _libraryCatalog.value
        if (current.loading || current.loadingMore || !current.hasMore) return
        loadLibraryCatalogPage(reset = false)
    }

    fun retryLibraryCatalog() {
        val current = _libraryCatalog.value
        if (current.loading || current.loadingMore) return
        if (current.films.isEmpty()) loadLibraryCatalogPage(reset = true) else loadLibraryCatalogPage(reset = false)
    }

    private fun loadLibraryCatalogPage(reset: Boolean) {
        val before = _libraryCatalog.value
        if (!reset && (before.loading || before.loadingMore || !before.hasMore)) return
        libraryCatalogJob?.cancel()
        _libraryCatalog.update {
            if (reset) {
                it.copy(loading = true, loadingMore = false, error = null)
            } else {
                it.copy(loadingMore = true, error = null)
            }
        }
        libraryCatalogJob = viewModelScope.launch {
            try {
                val page = catalog.searchCatalog(
                    ImdbCatalogFilter(
                        query = before.query,
                        genre = before.genre,
                        sort = ImdbCatalogSort.POPULAR
                    ),
                    after = if (reset) null else before.endCursor,
                    pageSize = 50
                )
                _libraryCatalog.update { state ->
                    val merged = if (reset) page.films else (state.films + page.films).distinctBy { it.id }
                    state.copy(
                        loading = false,
                        loadingMore = false,
                        films = merged,
                        // Keep going as long as pages return new titles (the catalog has millions).
                        hasMore = page.hasMore && page.films.isNotEmpty(),
                        endCursor = page.endCursor,
                        error = null
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _libraryCatalog.update {
                    it.copy(loading = false, loadingMore = false, error = humanError(error))
                }
            }
        }
    }

    /** Fetches fresh signed stream URLs for a film after a playback error. */
    suspend fun refreshTrailer(filmId: String): Film? {
        val film = _uiState.value.films.firstOrNull { it.id == filmId } ?: return null
        val updated = withContext(Dispatchers.IO) { catalog.refreshTrailer(film) } ?: return null
        _uiState.update { state ->
            state.copy(films = state.films.map { if (it.id == updated.id) updated else it })
        }
        return updated
    }

    private fun humanError(error: Exception): String {
        val message = error.message.orEmpty()
        return when {
            error is UnknownHostException || error is IOException && message.contains("Unable to resolve host", true) ->
                ERROR_NETWORK
            error is SocketTimeoutException || message.contains("timeout", true) || message.contains("timed out", true) ->
                ERROR_TIMEOUT
            message.isNotBlank() -> message
            else -> ERROR_GENERIC
        }
    }
}
