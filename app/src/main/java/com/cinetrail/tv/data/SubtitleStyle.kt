package com.cinetrail.tv.data

/** Subtitle look & feel options, configurable per profile and applied live in the player. */
data class SubtitleSizeOption(
    val code: String,
    val fraction: Float,
    val labelBg: String,
    val labelEn: String
)

data class SubtitleColorOption(
    val code: String,
    /** ARGB colour value (0xAARRGGBB). */
    val argb: Long,
    val labelBg: String,
    val labelEn: String
)

val SUBTITLE_SIZE_OPTIONS: List<SubtitleSizeOption> = listOf(
    SubtitleSizeOption("small", 0.045f, "Малък", "Small"),
    SubtitleSizeOption("medium", 0.060f, "Среден", "Medium"),
    SubtitleSizeOption("large", 0.078f, "Голям", "Large"),
    SubtitleSizeOption("xlarge", 0.096f, "Много голям", "Extra large")
)

val SUBTITLE_COLOR_OPTIONS: List<SubtitleColorOption> = listOf(
    SubtitleColorOption("white", 0xFFFFFFFF, "Бял", "White"),
    SubtitleColorOption("yellow", 0xFFFFE94D, "Жълт", "Yellow"),
    SubtitleColorOption("green", 0xFF66FF8A, "Зелен", "Green"),
    SubtitleColorOption("cyan", 0xFF5CE1FF, "Циан", "Cyan"),
    SubtitleColorOption("red", 0xFFFF5A5A, "Червен", "Red"),
    SubtitleColorOption("magenta", 0xFFFF6AD5, "Магента", "Magenta")
)

fun findSubtitleSize(code: String?): SubtitleSizeOption =
    SUBTITLE_SIZE_OPTIONS.firstOrNull { it.code.equals(code, ignoreCase = true) }
        ?: SUBTITLE_SIZE_OPTIONS.first { it.code == "medium" }

fun findSubtitleColor(code: String?): SubtitleColorOption =
    SUBTITLE_COLOR_OPTIONS.firstOrNull { it.code.equals(code, ignoreCase = true) }
        ?: SUBTITLE_COLOR_OPTIONS.first { it.code == "white" }

/** Human readable subtitle delay, e.g. "+0.50 сек" / "-0.25 сек" / "0.00 сек". */
fun formatSubtitleDelay(ms: Int, uiLanguage: AppLanguage): String {
    val seconds = ms / 1000.0
    val sign = if (ms > 0) "+" else ""
    val number = String.format(java.util.Locale.US, "%s%.2f", sign, seconds)
    return if (uiLanguage == AppLanguage.BG) "$number сек" else "${number}s"
}
