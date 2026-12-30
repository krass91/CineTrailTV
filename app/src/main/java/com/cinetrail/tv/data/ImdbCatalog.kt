package com.cinetrail.tv.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

enum class ImdbCatalogSort(val sortBy: String, val order: String) {
    POPULAR("POPULARITY", "ASC"),
    TOP_RATED("USER_RATING", "DESC"),
    MOST_VOTED("USER_RATING_COUNT", "DESC")
}

data class ImdbCatalogFilter(
    val query: String = "",
    val genre: String? = null,
    val decadeStart: Int? = null,
    val sort: ImdbCatalogSort = ImdbCatalogSort.POPULAR,
    /** Exact release year filter (takes precedence over [decadeStart]); used by year shelves. */
    val year: Int? = null
)

data class ImdbCatalogPage(
    val films: List<Film>,
    val hasMore: Boolean,
    val endCursor: String?
)

/**
 * IMDb-backed catalogue.
 *
 * The app talks to IMDb's public web GraphQL endpoint, which needs no API key. For every release
 * year (newest first) it pulls the most popular feature films, resolves one playable official
 * trailer for each and caches the result locally. Signed IMDb video URLs live for roughly a day,
 * so cached years are refreshed every few hours (or immediately when a stream is rejected).
 */
class ImdbCatalog(context: Context) {

    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.filesDir, "catalog_cache").apply { mkdirs() }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Loads [year] from the local cache when it is fresh, otherwise fetches it from IMDb.
     * If the network is unavailable a stale cache is still returned so the UI can open.
     */
    suspend fun loadYear(year: Int): List<Film> {
        val cached = readCache(year)
        if (cached != null && isFresh(cached)) return cached.films
        return try {
            val fresh = fetchYear(year)
            if (fresh.isNotEmpty()) {
                writeCache(year, fresh)
                fresh
            } else {
                cached?.films ?: emptyList()
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (cached != null && cached.films.isNotEmpty()) cached.films else throw error
        }
    }

    /**
     * Searches the whole IMDb movie catalogue (not only the 14 trailer titles per year used by
     * the live channel). Supports free-text search, genre, decade and sort order with cursor paging.
     */
    suspend fun searchCatalog(filter: ImdbCatalogFilter, after: String?, pageSize: Int = 50): ImdbCatalogPage {
        val constraints = StringBuilder("{ titleTypeConstraint: { anyTitleTypeIds: [\"movie\"] }")
        if (filter.query.isNotBlank()) {
            constraints.append(", titleTextConstraint: { searchTerm: ${JSONObject.quote(filter.query.trim())} }")
        }
        if (!filter.genre.isNullOrBlank()) {
            constraints.append(", genreConstraint: { allGenreIds: [${JSONObject.quote(filter.genre)}] }")
        }
        val exactYear = filter.year
        val decadeStart = filter.decadeStart
        if (exactYear != null) {
            constraints.append(", releaseDateConstraint: { releaseDateRange: { start: \"$exactYear-01-01\", end: \"$exactYear-12-31\" } }")
        } else if (decadeStart != null) {
            val endYear = if (decadeStart <= 1900) 1949 else minOf(decadeStart + 9, Calendar.getInstance().get(Calendar.YEAR))
            constraints.append(", releaseDateConstraint: { releaseDateRange: { start: \"$decadeStart-01-01\", end: \"$endYear-12-31\" } }")
        }
        if (filter.sort == ImdbCatalogSort.TOP_RATED) {
            constraints.append(", userRatingsConstraint: { aggregateRatingRange: { min: 6.0 }, ratingsCountRange: { min: 1000 } }")
        }
        constraints.append(" }")

        val query = """
            query CatalogSearch(${'$'}first: Int!, ${'$'}after: String) {
              advancedTitleSearch(
                first: ${'$'}first,
                after: ${'$'}after,
                constraints: $constraints,
                sort: { sortBy: ${filter.sort.sortBy}, sortOrder: ${filter.sort.order} }
              ) {
                edges {
                  node {
                    title {
                      id
                      titleText { text }
                      originalTitleText { text }
                      releaseYear { year }
                      releaseDate { year month day }
                      ratingsSummary { aggregateRating voteCount }
                      runtime { seconds }
                      plot { plotText { plainText } }
                      certificate { rating }
                      genres { genres { text } }
                      primaryImage { url }
                    }
                  }
                }
                pageInfo { hasNextPage endCursor }
              }
            }
        """
        val variables = JSONObject().apply {
            put("first", pageSize.coerceIn(1, 100))
            put("after", after ?: JSONObject.NULL)
        }
        val data = graphQl(query, variables).optJSONObject("data") ?: return ImdbCatalogPage(emptyList(), false, null)
        val search = data.optJSONObject("advancedTitleSearch") ?: return ImdbCatalogPage(emptyList(), false, null)
        val edges = search.optJSONArray("edges") ?: JSONArray()
        val films = ArrayList<Film>(edges.length())
        for (i in 0 until edges.length()) {
            val title = edges.optJSONObject(i)?.optJSONObject("node")?.optJSONObject("title") ?: continue
            parseCandidate(title)?.let { films += it.toCatalogFilm() }
        }
        val pageInfo = search.optJSONObject("pageInfo")
        return ImdbCatalogPage(
            films = films,
            hasMore = pageInfo?.optBoolean("hasNextPage", false) == true,
            endCursor = pageInfo?.nullableString("endCursor")
        )
    }

    /** Re-resolves a fresh trailer URL for a single film (used when IMDb's signed URL expires). */
    suspend fun refreshTrailer(film: Film): Film? {
        val videos = fetchTrailers(listOf(film.id))[film.id] ?: return null
        val choice = chooseTrailer(videos) ?: return null
        return film.copy(
            trailerUrl = choice.url,
            trailerFallbackUrl = choice.fallbackUrl,
            trailerIsHls = choice.isHls,
            trailerName = choice.name,
            trailerDurationSec = choice.durationSec,
            backdropUrl = choice.thumbnailUrl ?: film.backdropUrl
        )
    }

    private suspend fun fetchYear(year: Int): List<Film> {
        val selected = ArrayList<Film>(FILMS_PER_YEAR)
        var after: String? = null
        var page = 0

        while (selected.size < FILMS_PER_YEAR && page < 2) {
            val search = searchYear(year, after) ?: break
            val candidates = search.candidates
            if (candidates.isEmpty()) break

            var batchStart = 0
            while (batchStart < candidates.size && selected.size < FILMS_PER_YEAR) {
                val batch = candidates.subList(batchStart, minOf(batchStart + TRAILER_BATCH, candidates.size))
                val trailers = fetchTrailers(batch.map { it.id })
                for (candidate in batch) {
                    if (selected.size >= FILMS_PER_YEAR) break
                    val videos = trailers[candidate.id] ?: continue
                    val choice = chooseTrailer(videos) ?: continue
                    selected += candidate.toFilm(choice)
                }
                batchStart += TRAILER_BATCH
            }

            if (selected.size >= FILMS_PER_YEAR || !search.hasNextPage || search.endCursor.isNullOrBlank()) break
            after = search.endCursor
            page++
        }

        if (selected.isEmpty()) return emptyList()
        val total = selected.size
        return selected.mapIndexed { index, film -> film.copy(yearIndex = index + 1, yearTotal = total) }
    }

    private suspend fun searchYear(year: Int, after: String?): SearchPage? {
        val variables = JSONObject().apply {
            put("first", SEARCH_PAGE_SIZE)
            put("start", "$year-01-01")
            put("end", "$year-12-31")
            put("after", after ?: JSONObject.NULL)
        }
        val data = graphQl(SEARCH_QUERY, variables).optJSONObject("data") ?: return null
        val search = data.optJSONObject("advancedTitleSearch") ?: return null
        val edges = search.optJSONArray("edges") ?: JSONArray()
        val candidates = ArrayList<Candidate>(edges.length())
        for (i in 0 until edges.length()) {
            val title = edges.optJSONObject(i)
                ?.optJSONObject("node")
                ?.optJSONObject("title") ?: continue
            parseCandidate(title)?.let { candidates += it }
        }
        val pageInfo = search.optJSONObject("pageInfo")
        return SearchPage(
            candidates = candidates,
            hasNextPage = pageInfo?.optBoolean("hasNextPage", false) == true,
            endCursor = pageInfo?.nullableString("endCursor")
        )
    }

    /** Fetches up to four related videos for several titles in a single GraphQL request. */
    private suspend fun fetchTrailers(ids: List<String>): Map<String, List<JSONObject>> {
        if (ids.isEmpty()) return emptyMap()
        val safeIds = ids.filter { IMDB_ID.matches(it) }
        if (safeIds.isEmpty()) return emptyMap()

        val fields = StringBuilder()
        safeIds.forEachIndexed { index, id ->
            if (index > 0) fields.append(' ')
            fields.append(
                "t$index: title(id: \"$id\") { primaryVideos(first: 4) { edges { node { " +
                    "id name { value } contentType { id } playbackURLs { url videoMimeType videoDefinition } " +
                    "thumbnail { url } runtime { value } } } } }"
            )
        }
        val data = graphQl("query Trailers { $fields }", null).optJSONObject("data") ?: return emptyMap()
        val result = HashMap<String, List<JSONObject>>(safeIds.size)
        safeIds.forEachIndexed { index, id ->
            val edges = data.optJSONObject("t$index")
                ?.optJSONObject("primaryVideos")
                ?.optJSONArray("edges") ?: return@forEachIndexed
            val nodes = ArrayList<JSONObject>(edges.length())
            for (i in 0 until edges.length()) {
                edges.optJSONObject(i)?.optJSONObject("node")?.let { nodes += it }
            }
            if (nodes.isNotEmpty()) result[id] = nodes
        }
        return result
    }

    private fun chooseTrailer(videos: List<JSONObject>): TrailerChoice? {
        data class ParsedVideo(
            val contentType: String,
            val name: String,
            val thumbnailUrl: String?,
            val durationSec: Int?,
            val urls: List<PlaybackUrl>
        )

        val parsed = videos.mapNotNull { node ->
            val contentType = node.optJSONObject("contentType")?.nullableString("id") ?: ""
            val name = node.optJSONObject("name")?.nullableString("value") ?: "Official Trailer"
            val thumb = node.optJSONObject("thumbnail")?.nullableString("url")
            val duration = node.optJSONObject("runtime")?.nullableInt("value")?.takeIf { it in 5..1800 }
            val urlsJson = node.optJSONArray("playbackURLs") ?: return@mapNotNull null
            val urls = ArrayList<PlaybackUrl>(urlsJson.length())
            for (i in 0 until urlsJson.length()) {
                val item = urlsJson.optJSONObject(i) ?: continue
                val url = item.nullableString("url") ?: continue
                if (!url.startsWith("https://")) continue
                val mime = item.nullableString("videoMimeType")?.uppercase() ?: continue
                val definition = item.nullableString("videoDefinition")?.uppercase() ?: ""
                if (mime == "M3U8" || mime == "MP4") urls += PlaybackUrl(url, mime, definition)
            }
            if (urls.isEmpty()) null else ParsedVideo(contentType, name, thumb, duration, urls)
        }
        if (parsed.isEmpty()) return null

        // Prefer an actual trailer over a teaser, and only fall back to clips if nothing else exists.
        val ordered = parsed.sortedBy { video ->
            when {
                video.contentType.endsWith(".trailer", ignoreCase = true) -> 0
                video.contentType.endsWith(".teaser", ignoreCase = true) -> 1
                else -> 2
            }
        }

        for (video in ordered) {
            val hls = video.urls.firstOrNull { it.mime == "M3U8" && it.definition == "DEF_AUTO" }
                ?: video.urls.firstOrNull { it.mime == "M3U8" }
            val mp4 = pickMp4(video.urls)
            if (hls != null) {
                return TrailerChoice(
                    url = hls.url,
                    fallbackUrl = mp4?.url,
                    isHls = true,
                    name = video.name,
                    durationSec = video.durationSec,
                    thumbnailUrl = video.thumbnailUrl
                )
            }
            if (mp4 != null) {
                val alternate = pickMp4(video.urls.filter { it.url != mp4.url })
                return TrailerChoice(
                    url = mp4.url,
                    fallbackUrl = alternate?.url,
                    isHls = false,
                    name = video.name,
                    durationSec = video.durationSec,
                    thumbnailUrl = video.thumbnailUrl
                )
            }
        }
        return null
    }

    /** Balanced MP4 fallback order: 720p starts quickly and looks good on a TV. */
    private fun pickMp4(urls: List<PlaybackUrl>): PlaybackUrl? {
        val mp4 = urls.filter { it.mime == "MP4" }
        if (mp4.isEmpty()) return null
        val order = listOf("DEF_720p", "DEF_1080p", "DEF_480p", "DEF_SD", "DEF_360p", "DEF_240p")
        for (definition in order) {
            mp4.firstOrNull { it.definition == definition }?.let { return it }
        }
        return mp4.firstOrNull()
    }

    private fun parseCandidate(title: JSONObject): Candidate? {
        val id = title.nullableString("id") ?: return null
        if (!IMDB_ID.matches(id)) return null
        val displayTitle = title.optJSONObject("titleText")?.nullableString("text")
            ?: title.optJSONObject("originalTitleText")?.nullableString("text")
            ?: return null
        val releaseDate = title.optJSONObject("releaseDate")
        val year = title.optJSONObject("releaseYear")?.nullableInt("year")
            ?: releaseDate?.nullableInt("year")
            ?: return null
        val ratingSummary = title.optJSONObject("ratingsSummary")
        val rating = ratingSummary?.nullableDouble("aggregateRating")?.takeIf { it > 0.0 }
        val votes = ratingSummary?.optInt("voteCount", 0)?.coerceAtLeast(0) ?: 0
        val runtimeSeconds = title.optJSONObject("runtime")?.nullableInt("seconds")
        val runtimeMinutes = runtimeSeconds?.takeIf { it > 60 }?.let { (it / 60.0).roundToInt() }
        val plot = title.optJSONObject("plot")?.optJSONObject("plotText")?.nullableString("plainText").orEmpty().trim()
        val certificate = title.optJSONObject("certificate")?.nullableString("rating")
        val genres = ArrayList<String>()
        title.optJSONObject("genres")?.optJSONArray("genres")?.let { array ->
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.nullableString("text")?.let { genres += it }
            }
        }
        val poster = title.optJSONObject("primaryImage")?.nullableString("url")
        val month = releaseDate?.nullableInt("month")?.takeIf { it in 1..12 }
        val day = releaseDate?.nullableInt("day")?.takeIf { it in 1..31 }

        return Candidate(
            id = id,
            title = displayTitle,
            year = year,
            month = month,
            day = day,
            rating = rating,
            votes = votes,
            runtimeMinutes = runtimeMinutes,
            certificate = certificate,
            genres = genres,
            plot = plot,
            posterUrl = poster
        )
    }

    private suspend fun graphQl(query: String, variables: JSONObject?): JSONObject {
        val payload = JSONObject().apply {
            put("query", query)
            if (variables != null) put("variables", variables)
        }
        val request = Request.Builder()
            .url(GRAPHQL_ENDPOINT)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("x-imdb-client-name", "cinetrail-tv")
            .header("User-Agent", USER_AGENT)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        // Keep the complete HTTP exchange, including reading the body, on an IO thread.
        val response = withContext(Dispatchers.IO) { client.newCall(request).await() }
        val bodyText = withContext(Dispatchers.IO) { response.use { it.body?.string().orEmpty() } }
        if (!response.isSuccessful) {
            throw IOException("IMDb върна грешка ${response.code}.")
        }
        val json = try {
            JSONObject(bodyText)
        } catch (error: Exception) {
            throw IOException("Неочакван отговор от IMDb.", error)
        }
        val errors = json.optJSONArray("errors")
        if (errors != null && errors.length() > 0 && json.optJSONObject("data") == null) {
            val message = errors.optJSONObject(0)?.optString("message").orEmpty()
            throw IOException(message.ifBlank { "IMDb не успя да обработи заявката." })
        }
        return json
    }

    private fun readCache(year: Int): CachedYear? {
        val file = cacheFile(year)
        if (!file.exists()) return null
        return try {
            val root = JSONObject(file.readText())
            val filmsJson = root.optJSONArray("films") ?: return null
            val films = ArrayList<Film>(filmsJson.length())
            for (i in 0 until filmsJson.length()) {
                val item = filmsJson.optJSONObject(i) ?: continue
                Film.fromJson(item)?.let { films += it }
            }
            if (films.isEmpty()) null else CachedYear(root.optLong("cachedAt", 0L), films)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(year: Int, films: List<Film>) {
        try {
            val root = JSONObject().apply {
                put("cachedAt", System.currentTimeMillis())
                put("films", JSONArray().apply { films.forEach { put(it.toJson()) } })
            }
            val target = cacheFile(year)
            val temp = File(cacheDir, "year_$year.tmp")
            temp.writeText(root.toString())
            if (!temp.renameTo(target)) {
                target.writeText(root.toString())
                temp.delete()
            }
        } catch (_: Exception) {
            // A cache write failure must never break playback; the next launch simply re-fetches.
        }
    }

    private fun cacheFile(year: Int) = File(cacheDir, "year_$year.json")

    private fun isFresh(cached: CachedYear): Boolean {
        val age = System.currentTimeMillis() - cached.cachedAt
        if (age < 0 || age > CACHE_TTL_MS) return false
        val nowSec = System.currentTimeMillis() / 1000
        val minimumExpiry = cached.films.mapNotNull { expiresAt(it.trailerUrl) }.minOrNull()
        return minimumExpiry == null || minimumExpiry > nowSec + URL_SAFETY_MARGIN_SEC
    }

    private fun expiresAt(url: String): Long? {
        return EXPIRES_REGEX.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    private data class CachedYear(val cachedAt: Long, val films: List<Film>)

    private data class SearchPage(val candidates: List<Candidate>, val hasNextPage: Boolean, val endCursor: String?)

    private data class Candidate(
        val id: String,
        val title: String,
        val year: Int,
        val month: Int?,
        val day: Int?,
        val rating: Double?,
        val votes: Int,
        val runtimeMinutes: Int?,
        val certificate: String?,
        val genres: List<String>,
        val plot: String,
        val posterUrl: String?
    ) {
        fun toFilm(choice: TrailerChoice): Film = Film(
            id = id,
            title = title,
            year = year,
            month = month,
            day = day,
            rating = rating,
            votes = votes,
            runtimeMinutes = runtimeMinutes,
            certificate = certificate,
            genres = genres,
            plot = plot,
            posterUrl = posterUrl,
            backdropUrl = choice.thumbnailUrl ?: posterUrl,
            trailerUrl = choice.url,
            trailerFallbackUrl = choice.fallbackUrl,
            trailerIsHls = choice.isHls,
            trailerName = choice.name,
            trailerDurationSec = choice.durationSec
        )

        /** Metadata-only film for the full IMDb catalogue browser (no trailer is attached). */
        fun toCatalogFilm(): Film = Film(
            id = id,
            title = title,
            year = year,
            month = month,
            day = day,
            rating = rating,
            votes = votes,
            runtimeMinutes = runtimeMinutes,
            certificate = certificate,
            genres = genres,
            plot = plot,
            posterUrl = posterUrl,
            backdropUrl = posterUrl,
            trailerUrl = ""
        )
    }

    private data class PlaybackUrl(val url: String, val mime: String, val definition: String)

    private data class TrailerChoice(
        val url: String,
        val fallbackUrl: String?,
        val isHls: Boolean,
        val name: String,
        val durationSec: Int?,
        val thumbnailUrl: String?
    )

    private companion object {
        const val GRAPHQL_ENDPOINT = "https://api.graphql.imdb.com/"
        const val FILMS_PER_YEAR = 14
        const val SEARCH_PAGE_SIZE = 36
        const val TRAILER_BATCH = 18
        const val CACHE_TTL_MS = 4L * 60L * 60L * 1000L
        const val URL_SAFETY_MARGIN_SEC = 30L * 60L
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val IMDB_ID = Regex("^tt\\d+$")
        val EXPIRES_REGEX = Regex("[?&]Expires=(\\d+)")

        val SEARCH_QUERY = """
            query YearTitles(${'$'}first: Int!, ${'$'}start: Date, ${'$'}end: Date, ${'$'}after: String) {
              advancedTitleSearch(
                first: ${'$'}first,
                after: ${'$'}after,
                constraints: {
                  titleTypeConstraint: { anyTitleTypeIds: ["movie"] },
                  releaseDateConstraint: { releaseDateRange: { start: ${'$'}start, end: ${'$'}end } }
                },
                sort: { sortBy: POPULARITY, sortOrder: ASC }
              ) {
                edges {
                  node {
                    title {
                      id
                      titleText { text }
                      originalTitleText { text }
                      releaseYear { year }
                      releaseDate { year month day }
                      ratingsSummary { aggregateRating voteCount }
                      runtime { seconds }
                      plot { plotText { plainText } }
                      certificate { rating }
                      genres { genres { text } }
                      primaryImage { url }
                    }
                  }
                }
                pageInfo { hasNextPage endCursor }
              }
            }
        """
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isCancelled) {
                response.close()
            } else {
                continuation.resume(response)
            }
        }
    })
}
