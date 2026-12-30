package com.cinetrail.tv.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * One trailer in the CineTrail TV programme. All editorial data and the trailer streams come
 * from IMDb; the app only groups the films by release year (newest year first).
 */
data class Film(
    val id: String,
    val title: String,
    val year: Int,
    val month: Int? = null,
    val day: Int? = null,
    val rating: Double? = null,
    val votes: Int = 0,
    val runtimeMinutes: Int? = null,
    val certificate: String? = null,
    val genres: List<String> = emptyList(),
    val plot: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val trailerUrl: String,
    val trailerFallbackUrl: String? = null,
    val trailerIsHls: Boolean = true,
    val trailerName: String = "",
    val trailerDurationSec: Int? = null,
    val yearIndex: Int = 1,
    val yearTotal: Int = 1
) {
    val hasRating: Boolean get() = rating != null && rating > 0.0

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("year", year)
        put("month", month ?: JSONObject.NULL)
        put("day", day ?: JSONObject.NULL)
        put("rating", rating ?: JSONObject.NULL)
        put("votes", votes)
        put("runtimeMinutes", runtimeMinutes ?: JSONObject.NULL)
        put("certificate", certificate ?: JSONObject.NULL)
        put("genres", JSONArray(genres))
        put("plot", plot)
        put("posterUrl", posterUrl ?: JSONObject.NULL)
        put("backdropUrl", backdropUrl ?: JSONObject.NULL)
        put("trailerUrl", trailerUrl)
        put("trailerFallbackUrl", trailerFallbackUrl ?: JSONObject.NULL)
        put("trailerIsHls", trailerIsHls)
        put("trailerName", trailerName)
        put("trailerDurationSec", trailerDurationSec ?: JSONObject.NULL)
        put("yearIndex", yearIndex)
        put("yearTotal", yearTotal)
    }

    companion object {
        fun fromJson(json: JSONObject): Film? {
            val id = json.nullableString("id") ?: return null
            val trailerUrl = json.nullableString("trailerUrl") ?: return null
            val genresJson = json.optJSONArray("genres")
            val genres = buildList {
                if (genresJson != null) {
                    for (i in 0 until genresJson.length()) {
                        val value = genresJson.optString(i)
                        if (value.isNotBlank()) add(value)
                    }
                }
            }
            return Film(
                id = id,
                title = json.nullableString("title") ?: id,
                year = json.optInt("year", 0),
                month = json.nullableInt("month"),
                day = json.nullableInt("day"),
                rating = json.nullableDouble("rating"),
                votes = json.optInt("votes", 0),
                runtimeMinutes = json.nullableInt("runtimeMinutes"),
                certificate = json.nullableString("certificate"),
                genres = genres,
                plot = json.nullableString("plot") ?: "",
                posterUrl = json.nullableString("posterUrl"),
                backdropUrl = json.nullableString("backdropUrl"),
                trailerUrl = trailerUrl,
                trailerFallbackUrl = json.nullableString("trailerFallbackUrl"),
                trailerIsHls = json.optBoolean("trailerIsHls", true),
                trailerName = json.nullableString("trailerName") ?: "",
                trailerDurationSec = json.nullableInt("trailerDurationSec"),
                yearIndex = json.optInt("yearIndex", 1),
                yearTotal = json.optInt("yearTotal", 1)
            )
        }
    }
}

internal fun JSONObject.nullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).takeIf { it.isNotBlank() }
}

internal fun JSONObject.nullableInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val value = optInt(key, Int.MIN_VALUE)
    return value.takeIf { it != Int.MIN_VALUE }
}

internal fun JSONObject.nullableDouble(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val value = optDouble(key, Double.NaN)
    return value.takeIf { !it.isNaN() }
}
