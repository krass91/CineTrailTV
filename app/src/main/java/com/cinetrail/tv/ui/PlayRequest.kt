package com.cinetrail.tv.ui

import com.cinetrail.tv.data.AddonStream

/** Everything the full-screen stream player needs for one VOD / Live TV playback session. */
data class StreamPlayRequest(
    val title: String,
    val addonName: String,
    val stream: AddonStream,
    val isLive: Boolean = false,
    val poster: String? = null,
    val mediaType: String = "movie",
    val mediaId: String = ""
)
