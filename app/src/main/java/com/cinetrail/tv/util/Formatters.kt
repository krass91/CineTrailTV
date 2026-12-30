package com.cinetrail.tv.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BG = Locale.forLanguageTag("bg-BG")
private val US = Locale.US

private val MONTHS_BG = arrayOf(
    "януари", "февруари", "март", "април", "май", "юни",
    "юли", "август", "септември", "октомври", "ноември", "декември"
)

fun formatRating(rating: Double?): String {
    if (rating == null || rating <= 0.0) return "—"
    return String.format(US, "%.1f", rating)
}

fun formatVotes(votes: Int): String {
    if (votes <= 0) return "без гласове"
    if (votes == 1) return "1 глас"
    if (votes < 1000) return "$votes гласа"
    return when {
        votes >= 1_000_000 -> {
            val value = String.format(BG, "%.1f", votes / 1_000_000.0).removeSuffix(",0")
            "$value млн. гласа"
        }
        votes >= 100_000 -> "${votes / 1000} хил. гласа"
        votes >= 10_000 -> "${String.format(BG, "%.0f", votes / 1000.0)} хил. гласа"
        else -> "${String.format(BG, "%.1f", votes / 1000.0).removeSuffix(",0")} хил. гласа"
    }
}

fun formatRuntime(minutes: Int?): String? {
    if (minutes == null || minutes <= 0) return null
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours <= 0 -> "$rest мин"
        rest == 0 -> "$hours ч"
        else -> "$hours ч $rest мин"
    }
}

fun formatReleaseDate(day: Int?, month: Int?, year: Int): String? {
    if (year <= 0) return null
    val monthName = month?.takeIf { it in 1..12 }?.let { MONTHS_BG[it - 1] } ?: return "$year г."
    return if (day != null && day in 1..31) "$day $monthName $year г." else "$monthName $year г."
}

private val GENRES_BG = mapOf(
    "Action" to "Екшън",
    "Adventure" to "Приключение",
    "Animation" to "Анимация",
    "Biography" to "Биография",
    "Comedy" to "Комедия",
    "Crime" to "Криминален",
    "Documentary" to "Документален",
    "Drama" to "Драма",
    "Family" to "Семеен",
    "Fantasy" to "Фентъзи",
    "Film-Noir" to "Нуар",
    "History" to "Исторически",
    "Horror" to "Ужас",
    "Music" to "Музика",
    "Musical" to "Мюзикъл",
    "Mystery" to "Мистерия",
    "Romance" to "Романтика",
    "Sci-Fi" to "Фантастика",
    "Short" to "Късометражен",
    "Sport" to "Спорт",
    "Thriller" to "Трилър",
    "War" to "Военен",
    "Western" to "Уестърн"
)

fun localizedGenre(genre: String): String = GENRES_BG[genre] ?: genre

fun genresLine(genres: List<String>, max: Int = 3): String {
    if (genres.isEmpty()) return ""
    return genres.take(max).joinToString(" • ") { localizedGenre(it) }
}

fun ageAndGenreLine(certificate: String?, genres: List<String>, runtime: String?): String {
    return listOfNotNull(
        certificate?.takeIf { it.isNotBlank() },
        genresLine(genres, 3).takeIf { it.isNotBlank() },
        runtime
    ).joinToString("  •  ")
}

/** Ask the Amazon/IMDb image CDN for a sensibly sized rendition instead of the full poster. */
fun resizedImdbImage(url: String?, width: Int): String? {
    if (url.isNullOrBlank()) return null
    if (!url.contains("m.media-amazon.com") || !url.contains("._V1_")) return url
    return url.replace(Regex("\\._V1_.*$"), "._V1_QL75_UX${width}_.jpg")
}

fun clockNow(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
