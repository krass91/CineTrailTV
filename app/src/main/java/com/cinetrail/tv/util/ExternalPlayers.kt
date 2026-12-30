package com.cinetrail.tv.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

data class ExternalPlayerApp(
    val packageName: String,
    val label: String
)

/** Discovers installed video players (Kodi, VLC, MX Player, ...) and hands them a stream URL. */
object ExternalPlayers {

    @Suppress("DEPRECATION")
    fun installedPlayers(context: Context): List<ExternalPlayerApp> {
        val pm = context.packageManager
        val probe = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("http://127.0.0.1/video.mp4"), "video/*")
        }
        val resolved = runCatching {
            pm.queryIntentActivities(probe, PackageManager.MATCH_ALL)
        }.getOrElse { emptyList() }
        val apps = ArrayList<ExternalPlayerApp>()
        resolved.forEach { info ->
            val pkg = info.activityInfo?.packageName ?: return@forEach
            if (pkg == context.packageName) return@forEach
            val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg
            apps.add(ExternalPlayerApp(pkg, label))
        }
        return apps.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    /** Launches [packageName] (or the system chooser when null) with the stream [url]. */
    fun launch(context: Context, packageName: String?, url: String, mime: String, title: String?): Boolean {
        val uri = Uri.parse(url)
        val mimes = listOf(mime, "video/*").distinct()
        for (candidateMime in mimes) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, candidateMime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!title.isNullOrBlank()) {
                    putExtra("title", title)
                    putExtra("filename", title)
                    putExtra("display_name", title)
                }
                if (packageName != null) setPackage(packageName)
            }
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }
}
