package com.cinetrail.tv

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import com.cinetrail.tv.ui.CineTrailApp
import com.cinetrail.tv.ui.CineTrailTheme
import com.cinetrail.tv.ui.UiTranslations

class MainActivity : ComponentActivity() {

    private lateinit var channelViewModel: ChannelViewModel
    private lateinit var addonViewModel: AddonViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        UiTranslations.load(applicationContext)

        channelViewModel = ViewModelProvider(this)[ChannelViewModel::class.java]
        addonViewModel = ViewModelProvider(this)[AddonViewModel::class.java]

        setContent {
            CineTrailTheme {
                CineTrailApp(
                    channelViewModel = channelViewModel,
                    addonViewModel = addonViewModel,
                    onExit = { finish() }
                )
            }
        }
        if (BuildConfig.DEBUG) handleDebugIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (BuildConfig.DEBUG) handleDebugIntent(intent)
    }

    /** Debug-only ADB helpers used while testing network calls; never active in release builds. */
    private fun handleDebugIntent(intent: Intent?) {
        val action = intent?.getStringExtra("debugAction") ?: return
        lifecycleScope.launch {
            runCatching {
                when (action) {
                    "qr" -> addonViewModel.stremioCreateQrLink().also { result ->
                        Log.i("CineTrailDebug", "QR create result: $result")
                        result.exceptionOrNull()?.printStackTrace()
                    }
                    "install_os" -> addonViewModel.installAddon("https://opensubtitles-v3.strem.io/manifest.json").also { result ->
                        Log.i("CineTrailDebug", "Install OpenSubtitles result: $result")
                        result.exceptionOrNull()?.printStackTrace()
                    }
                    "install_cm" -> addonViewModel.installAddon("https://v3-cinemeta.strem.io/manifest.json").also { result ->
                        Log.i("CineTrailDebug", "Install Cinemeta result: $result")
                        result.exceptionOrNull()?.printStackTrace()
                    }
                    "install_torrentio" -> addonViewModel.installAddon("https://torrentio.strem.fun/manifest.json").also { result ->
                        Log.i("CineTrailDebug", "Install Torrentio result: $result")
                        result.exceptionOrNull()?.printStackTrace()
                    }
                    "install_url" -> {
                        val url = intent.getStringExtra("url").orEmpty()
                        addonViewModel.installAddon(url).also { result ->
                            Log.i("CineTrailDebug", "Install $url result: $result")
                            result.exceptionOrNull()?.printStackTrace()
                        }
                    }
                    "torrent_test" -> {
                        val hash = intent.getStringExtra("hash") ?: "dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c"
                        addonViewModel.debugStartTorrent(hash)
                        repeat(12) {
                            kotlinx.coroutines.delay(2000)
                            Log.i("CineTrailDebug", "Torrent state: ${addonViewModel.torrentState.value}")
                        }
                        addonViewModel.debugStopTorrent()
                        Log.i("CineTrailDebug", "Torrent test stopped")
                    }
                    else -> Log.i("CineTrailDebug", "Unknown debug action $action")
                }
            }.onFailure { Log.e("CineTrailDebug", "debug action failed", it) }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
