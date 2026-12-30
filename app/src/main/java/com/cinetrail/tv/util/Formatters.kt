package com.cinetrail.tv.util

import com.cinetrail.tv.data.AppLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BG = Locale.forLanguageTag("bg-BG")
private val US = Locale.US

private val MONTHS_BG = arrayOf(
    "януари", "февруари", "март", "април", "май", "юни",
    "юли", "август", "септември", "октомври", "ноември", "декември"
)

private val MONTHS_EN = arrayOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
)

fun formatRating(rating: Double?): String {
    if (rating == null || rating <= 0.0) return "—"
    return String.format(US, "%.1f", rating)
}

fun formatVotes(votes: Int, language: AppLanguage = AppLanguage.BG): String {
    if (language != AppLanguage.BG) {
        if (votes <= 0) return "no votes"
        if (votes == 1) return "1 vote"
        if (votes < 1000) return "$votes votes"
        return when {
            votes >= 1_000_000 -> "${String.format(US, "%.1f", votes / 1_000_000.0).removeSuffix(".0")}M votes"
            votes >= 100_000 -> "${votes / 1000}K votes"
            votes >= 10_000 -> "${String.format(US, "%.0f", votes / 1000.0)}K votes"
            else -> "${String.format(US, "%.1f", votes / 1000.0).removeSuffix(".0")}K votes"
        }
    }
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

fun formatRuntime(minutes: Int?, language: AppLanguage = AppLanguage.BG): String? {
    if (minutes == null || minutes <= 0) return null
    val hours = minutes / 60
    val rest = minutes % 60
    return if (language != AppLanguage.BG) {
        when {
            hours <= 0 -> "$rest min"
            rest == 0 -> "$hours h"
            else -> "$hours h $rest min"
        }
    } else {
        when {
            hours <= 0 -> "$rest мин"
            rest == 0 -> "$hours ч"
            else -> "$hours ч $rest мин"
        }
    }
}

fun formatReleaseDate(day: Int?, month: Int?, year: Int, language: AppLanguage = AppLanguage.BG): String? {
    if (year <= 0) return null
    val months = if (language != AppLanguage.BG) MONTHS_EN else MONTHS_BG
    val monthName = month?.takeIf { it in 1..12 }?.let { months[it - 1] }
        ?: return if (language == AppLanguage.EN) "$year" else "$year г."
    return when {
        day != null && day in 1..31 -> if (language == AppLanguage.EN) "$day $monthName $year" else "$day $monthName $year г."
        else -> if (language == AppLanguage.EN) "$monthName $year" else "$monthName $year г."
    }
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
    "Western" to "Уестърн",
    "Reality-TV" to "Риалити",
    "Talk-Show" to "Токшоу",
    "Game-Show" to "ТВ игра",
    "News" to "Новини"
)

fun localizedGenre(genre: String, language: AppLanguage = AppLanguage.BG): String =
    if (language != AppLanguage.BG) genre else GENRES_BG[genre] ?: genre

fun genresLine(genres: List<String>, max: Int = 3, language: AppLanguage = AppLanguage.BG): String {
    if (genres.isEmpty()) return ""
    return genres.take(max).joinToString(" • ") { localizedGenre(it, language) }
}

fun ageAndGenreLine(certificate: String?, genres: List<String>, runtime: String?, language: AppLanguage = AppLanguage.BG): String {
    return listOfNotNull(
        certificate?.takeIf { it.isNotBlank() },
        genresLine(genres, 3, language).takeIf { it.isNotBlank() },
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
