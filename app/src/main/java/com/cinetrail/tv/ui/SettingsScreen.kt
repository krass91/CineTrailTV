package com.cinetrail.tv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinetrail.tv.AddonViewModel
import com.cinetrail.tv.BuildConfig
import com.cinetrail.tv.data.AddonMetaPreview
import com.cinetrail.tv.data.AppLanguage
import com.cinetrail.tv.data.INTERFACE_LANGUAGES
import com.cinetrail.tv.data.RECOMMENDED_ADDONS
import com.cinetrail.tv.data.RecommendedAddon
import com.cinetrail.tv.data.SUBTITLE_COLOR_OPTIONS
import com.cinetrail.tv.data.SUBTITLE_LANGUAGES
import com.cinetrail.tv.data.SUBTITLE_SIZE_OPTIONS
import com.cinetrail.tv.data.StremioAddon
import com.cinetrail.tv.data.StremioAuthException
import com.cinetrail.tv.data.StremioImportSummary
import com.cinetrail.tv.data.StremioLinkCode
import com.cinetrail.tv.data.UserProfile
import com.cinetrail.tv.data.findSubtitleColor
import com.cinetrail.tv.data.findSubtitleSize
import com.cinetrail.tv.data.formatSubtitleDelay
import com.cinetrail.tv.data.languageDisplayName
import com.cinetrail.tv.data.resolveLanguageCode
import com.cinetrail.tv.data.subtitlePreferenceLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface SettingsDialog {
    data class NewProfile(val suggestedName: String) : SettingsDialog
    data class RenameProfile(val id: String, val currentName: String) : SettingsDialog
    data class DeleteProfile(val id: String, val name: String) : SettingsDialog
    data object AddAddonUrl : SettingsDialog
    data object StremioLogin : SettingsDialog
    data object LanguagePicker : SettingsDialog
    data object SubtitlePicker : SettingsDialog
}

private fun stremioErrorText(s: Strings, error: Throwable): String {
    if (error is StremioAuthException) {
        val message = error.message.orEmpty()
        val lower = message.lowercase()
        return when {
            error.code == 37 -> s.t(
                "Stremio отказа входа (код 37). Провери имейла и паролата; ако паролата е стара, смени я на stremio.com и опитай отново.",
                "Stremio rejected the sign-in (code 37). Check your email and password; if the password is old, reset it at stremio.com and try again."
            )
            lower.contains("session") || lower.contains("auth") || lower.contains("token") || lower.contains("expired") ->
                s.t("Stremio сесията е изтекла. Излез и влез отново.", "Your Stremio session has expired. Sign out and sign in again.")
            lower.contains("password") || lower.contains("credential") || lower.contains("user") || lower.contains("email") || lower.contains("not found") ->
                s.t("Грешни имейл или парола за Stremio.", "Incorrect Stremio email or password.")
            else -> message.ifBlank { s.t("Stremio отказа входа.", "Stremio rejected the sign-in.") }
        }
    }
    val message = error.message.orEmpty()
    val lower = message.lowercase()
    return when {
        lower.contains("timeout") || lower.contains("timed out") ->
            s.t("Връзката със Stremio се забави. Опитай отново.", "The Stremio connection timed out. Please try again.")
        error is java.net.UnknownHostException || lower.contains("unable to resolve host") || lower.contains("failed to connect") ->
            s.t("Няма връзка със Stremio. Провери интернет връзката.", "Cannot reach Stremio. Check the internet connection.")
        message.isNotBlank() -> message
        else -> s.t("Възникна грешка при връзката със Stremio.", "Something went wrong while talking to Stremio.")
    }
}

@Composable
fun SettingsScreen(
    viewModel: AddonViewModel,
    onBack: () -> Unit,
    onOpenLiveTv: () -> Unit,
    onOpenImdbCatalog: () -> Unit
) {
    val s = LocalStrings.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val addons by viewModel.addons.collectAsStateWithLifecycle()
    val stremioSession by viewModel.stremioSession.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    var installingKey by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var stremioBusy by remember { mutableStateOf(false) }
    var stremioError by remember { mutableStateOf<String?>(null) }
    var lastStremioImport by remember { mutableStateOf<StremioImportSummary?>(null) }
    val initialFocus = remember { FocusRequester() }

    BackHandler {
        if (dialog != null) dialog = null else onBack()
    }

    LaunchedEffect(Unit) {
        delay(160)
        runCatching { initialFocus.requestFocus() }
    }

    LaunchedEffect(statusMessage) {
        if (statusMessage != null) {
            delay(4500L)
            statusMessage = null
        }
    }

    fun install(url: String, key: String, label: String) {
        if (installingKey != null) return
        installingKey = key
        scope.launch {
            val result = viewModel.installAddon(url)
            installingKey = null
            result.onSuccess { addon ->
                statusIsError = false
                statusMessage = s.t("Добавката „${addon.name}“ е инсталирана.", "Addon \"${addon.name}\" installed.")
            }.onFailure { error ->
                statusIsError = true
                statusMessage = s.t("Неуспешна инсталация: ${error.message ?: "грешка"}", "Installation failed: ${error.message ?: "error"}")
            }
        }
    }

    fun importFromStremio() {
        if (stremioBusy) return
        stremioBusy = true
        stremioError = null
        scope.launch {
            val result = viewModel.stremioImportAddons()
            stremioBusy = false
            result.onSuccess { summary ->
                lastStremioImport = summary
                statusIsError = summary.failed > 0 && summary.added == 0 && summary.updated == 0
                statusMessage = if (summary.total == 0) {
                    s.t("В Stremio профила няма добавки за импортиране.", "This Stremio profile has no addons to import.")
                } else {
                    s.t(
                        "Импортирани от Stremio: +${summary.added} нови, ${summary.updated} обновени" + if (summary.failed > 0) ", ${summary.failed} неуспешни." else ".",
                        "Imported from Stremio: +${summary.added} new, ${summary.updated} updated" + if (summary.failed > 0) ", ${summary.failed} failed." else "."
                    )
                }
            }.onFailure { error ->
                val message = stremioErrorText(s, error)
                stremioError = message
                statusIsError = true
                statusMessage = message
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
    ) {
        val compact = maxHeight < 600.dp
        val side = if (compact) 34.dp else 52.dp
        val top = if (compact) 18.dp else 30.dp
        val activeProfile = settings.activeProfile

        Column(modifier = Modifier.fillMaxSize()) {
            // Header.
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
                    text = s.t("НАСТРОЙКИ", "SETTINGS"),
                    color = Palette.Gold,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    letterSpacing = 1.7.sp
                )
                Spacer(Modifier.weight(1f))
                GlassPill(
                    background = Color(0xD90D0F17),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Palette.Gold))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = s.t("Профил: ${activeProfile.name}", "Profile: ${activeProfile.name}"),
                        color = Palette.TextPrimary,
                        fontFamily = Onest,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = side, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
            ) {
                // ---------------------------------------------------------------- profiles
                item(key = "profiles-title") {
                    SectionTitle(s.t("ПРОФИЛИ", "PROFILES"), s.t("Всеки профил има свой език, субтитри и включени добавки.", "Each profile has its own language, subtitles and enabled addons."))
                }
                items(settings.profiles, key = { "profile-${it.id}" }) { profile ->
                    ProfileRow(
                        profile = profile,
                        active = profile.id == activeProfile.id,
                        compact = compact,
                        strings = s,
                        focusRequester = if (profile.id == activeProfile.id) initialFocus else null,
                        onClick = { viewModel.selectProfile(profile.id) }
                    )
                }
                item(key = "profile-new") {
                    SettingsButton(
                        text = s.t("+ НОВ ПРОФИЛ", "+ NEW PROFILE"),
                        primary = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val bg = activeProfile.language == AppLanguage.BG
                            val name = if (bg) "Профил ${settings.profiles.size + 1}" else "Profile ${settings.profiles.size + 1}"
                            dialog = SettingsDialog.NewProfile(name)
                        }
                    )
                }
                item(key = "profile-rename") {
                    SettingsButton(
                        text = s.t("ПРЕИМЕНУВАЙ АКТИВНИЯ ПРОФИЛ", "RENAME ACTIVE PROFILE"),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { dialog = SettingsDialog.RenameProfile(activeProfile.id, activeProfile.name) }
                    )
                }
                if (settings.profiles.size > 1) {
                    item(key = "profile-delete") {
                        SettingsButton(
                            text = s.t("ИЗТРИЙ АКТИВНИЯ ПРОФИЛ", "DELETE ACTIVE PROFILE"),
                            danger = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { dialog = SettingsDialog.DeleteProfile(activeProfile.id, activeProfile.name) }
                        )
                    }
                }

                // ---------------------------------------------------------------- language
                item(key = "language-title") {
                    SectionTitle(
                        s.t("ЕЗИК НА ИНТЕРФЕЙСА", "INTERFACE LANGUAGE"),
                        s.t("Всички езици на интерфейса, подобно на Stremio.", "All interface languages, just like Stremio.")
                    )
                }
                item(key = "language-options") {
                    ValueRow(
                        label = s.t("Език", "Language"),
                        value = languageDisplayName(activeProfile.language.code),
                        onClick = { dialog = SettingsDialog.LanguagePicker }
                    )
                }

                // ---------------------------------------------------------------- subtitles
                item(key = "subtitles-title") {
                    SectionTitle(
                        s.t("СУБТИТРИ", "SUBTITLES"),
                        s.t("Всички езици на OpenSubtitles. Автоматичният режим търси субтитри на езика на интерфейса.", "All OpenSubtitles languages. Automatic mode looks for subtitles in the interface language.")
                    )
                }
                item(key = "subtitles-options") {
                    ValueRow(
                        label = s.t("Режим", "Mode"),
                        value = subtitlePreferenceLabel(activeProfile.subtitlePref, activeProfile.language),
                        onClick = { dialog = SettingsDialog.SubtitlePicker }
                    )
                }
                item(key = "subtitles-size") {
                    val size = findSubtitleSize(activeProfile.subtitleSize)
                    val sizeIndex = SUBTITLE_SIZE_OPTIONS.indexOf(size).coerceAtLeast(0)
                    val cycleSize = { delta: Int ->
                        val next = SUBTITLE_SIZE_OPTIONS[(sizeIndex + delta + SUBTITLE_SIZE_OPTIONS.size) % SUBTITLE_SIZE_OPTIONS.size]
                        viewModel.setSubtitleSize(next.code)
                    }
                    CycleOptionRow(
                        label = s.t("Размер на шрифта", "Subtitle font size"),
                        options = listOf(s.t(size.labelBg, size.labelEn).uppercase() to true),
                        onLeft = { cycleSize(-1) },
                        onRight = { cycleSize(1) },
                        onClick = { cycleSize(1) }
                    )
                }
                item(key = "subtitles-color") {
                    val color = findSubtitleColor(activeProfile.subtitleColor)
                    val colorIndex = SUBTITLE_COLOR_OPTIONS.indexOf(color).coerceAtLeast(0)
                    val cycleColor = { delta: Int ->
                        val next = SUBTITLE_COLOR_OPTIONS[(colorIndex + delta + SUBTITLE_COLOR_OPTIONS.size) % SUBTITLE_COLOR_OPTIONS.size]
                        viewModel.setSubtitleColor(next.code)
                    }
                    CycleOptionRow(
                        label = s.t("Цвят на субтитрите", "Subtitle color"),
                        options = listOf(s.t(color.labelBg, color.labelEn).uppercase() to true),
                        onLeft = { cycleColor(-1) },
                        onRight = { cycleColor(1) },
                        onClick = { cycleColor(1) }
                    )
                }
                item(key = "subtitles-delay") {
                    val delay = activeProfile.subtitleDelayMs
                    val step = 250
                    CycleOptionRow(
                        label = s.t("Закъснение на субтитрите", "Subtitle delay"),
                        options = listOf(formatSubtitleDelay(delay, activeProfile.language).uppercase() to true),
                        onLeft = { viewModel.adjustSubtitleDelay(-step) },
                        onRight = { viewModel.adjustSubtitleDelay(step) },
                        onClick = { viewModel.adjustSubtitleDelay(step) }
                    )
                }

                // ---------------------------------------------------------------- Stremio account
                item(key = "stremio-title") {
                    SectionTitle(
                        s.t("STREMIO АКАУНТ", "STREMIO ACCOUNT"),
                        s.t(
                            "Влез със своя Stremio профил и импортирай всички негови добавки – каталози, потоци, субтитри и Live TV.",
                            "Sign in with your Stremio profile and import all of its addons – catalogs, streams, subtitles and Live TV."
                        )
                    )
                }
                item(key = "stremio-account") {
                    val session = stremioSession
                    if (session == null) {
                        StremioLoggedOutCard(
                            strings = s,
                            busy = stremioBusy,
                            error = stremioError,
                            onLogin = {
                                stremioError = null
                                dialog = SettingsDialog.StremioLogin
                            }
                        )
                    } else {
                        StremioLoggedInCard(
                            email = session.email,
                            busy = stremioBusy,
                            summary = lastStremioImport,
                            error = stremioError,
                            strings = s,
                            onImport = { importFromStremio() },
                            onLogout = {
                                if (!stremioBusy) {
                                    stremioBusy = true
                                    scope.launch {
                                        viewModel.stremioLogout()
                                        stremioBusy = false
                                        stremioError = null
                                        lastStremioImport = null
                                        statusIsError = false
                                        statusMessage = s.t(
                                            "Излязохте от Stremio. Инсталираните добавки остават в приложението.",
                                            "Signed out of Stremio. Installed addons stay in the app."
                                        )
                                    }
                                }
                            }
                        )
                    }
                }

                // ---------------------------------------------------------------- addons
                item(key = "addons-title") {
                    SectionTitle(
                        s.t("ДОБАВКИ (STREMIO / NUVIO)", "ADDONS (STREMIO / NUVIO)"),
                        s.t("Манифест, каталози, метаданни, потоци, субтитри и Live TV. Включването важи за активния профил.", "Manifest, catalogs, metadata, streams, subtitles and Live TV. The switch applies to the active profile.")
                    )
                }
                item(key = "addons-actions") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsButton(
                            text = s.t("+ ДОБАВИ ПО URL", "+ ADD BY URL"),
                            primary = true,
                            onClick = { dialog = SettingsDialog.AddAddonUrl },
                            modifier = Modifier.weight(1f)
                        )
                        SettingsButton(
                            text = "LIVE TV",
                            onClick = onOpenLiveTv,
                            modifier = Modifier.weight(1f)
                        )
                        SettingsButton(
                            text = s.t("IMDb КАТАЛОГ", "IMDb CATALOG"),
                            onClick = onOpenImdbCatalog,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (addons.isEmpty()) {
                    item(key = "no-addons") {
                        InfoCard(
                            s.t(
                                "Няма инсталирани добавки. Използвай бутона „+ ДОБАВИ ПО URL“ или избери от готовите добавки по-долу.",
                                "No addons installed. Use \"+ ADD BY URL\" or pick one of the ready-made addons below."
                            )
                        )
                    }
                }
                items(addons, key = { "addon-${it.id}" }) { addon ->
                    val enabled = addon.id !in activeProfile.disabledAddonIds
                    AddonRow(
                        addon = addon,
                        enabled = enabled,
                        strings = s,
                        onToggle = { viewModel.setAddonEnabled(addon.id, !enabled) },
                        onRemove = { viewModel.removeAddon(addon.id) }
                    )
                }

                // ---------------------------------------------------------------- presets
                item(key = "presets-title") {
                    SectionTitle(
                        s.t("ГОТОВИ ДОБАВКИ", "READY-MADE ADDONS"),
                        s.t("Инсталират се с едно натискане на OK – без въвеждане на URL.", "Install with a single OK press – no URL typing needed.")
                    )
                }
                items(RECOMMENDED_ADDONS, key = { "preset-${it.key}" }) { preset ->
                    val installed = addons.any { it.manifestUrl == preset.manifestUrl }
                    PresetRow(
                        preset = preset,
                        installed = installed,
                        installing = installingKey == preset.key,
                        busy = installingKey != null,
                        strings = s,
                        onClick = { install(preset.manifestUrl, preset.key, preset.name) }
                    )
                }

                // ---------------------------------------------------------------- about
                item(key = "about") {
                    Column(modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)) {
                        SectionTitle(s.t("ЗА ПРИЛОЖЕНИЕТО", "ABOUT"))
                        InfoCard(
                            s.t(
                                "CineTrail TV ${BuildConfig.VERSION_NAME} • Вграден ТВ канал с трейлъри, библиотека и поддръжка на Stremio/Nuvio добавки. Данни и трейлъри: IMDb. Torrent engine: libtorrent4j. Приложението е лично и некомерсиално.",
                                "CineTrail TV ${BuildConfig.VERSION_NAME} • Built-in trailer TV channel, library and Stremio/Nuvio addon support. Data and trailers: IMDb. Torrent engine: libtorrent4j. Personal, non-commercial app."
                            )
                        )
                    }
                }
            }

            HintBar(
                items = listOf(
                    "▲ ▼ ◀ ▶" to s.t("Навигация", "Navigate"),
                    "OK" to s.t("Избор / промяна", "Select / change"),
                    "BACK" to s.t("Назад", "Back")
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF07080C))
                    .padding(horizontal = side, vertical = if (compact) 8.dp else 11.dp)
            )
        }

        // Status banner after installing an addon.
        statusMessage?.let { message ->
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (compact) 50.dp else 62.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xF21A1D29))
                    .border(1.dp, if (statusIsError) Palette.Live.copy(alpha = 0.7f) else Palette.Gold.copy(alpha = 0.7f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (statusIsError) Palette.Live else Palette.Green)
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    text = message,
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Dialogs.
        when (val currentDialog = dialog) {
            is SettingsDialog.NewProfile -> InputDialog(
                title = s.t("Нов профил", "New profile"),
                message = s.t("Въведи име на профила. Можеш да го промениш по всяко време.", "Enter a profile name. You can rename it at any time."),
                initial = currentDialog.suggestedName,
                placeholder = s.t("Име на профил", "Profile name"),
                confirmLabel = s.t("СЪЗДАЙ", "CREATE"),
                cancelLabel = s.t("ОТКАЗ", "CANCEL"),
                onConfirm = { name ->
                    viewModel.addProfile(name)
                    dialog = null
                },
                onCancel = { dialog = null }
            )

            is SettingsDialog.RenameProfile -> InputDialog(
                title = s.t("Преименувай профила", "Rename profile"),
                message = s.t("Въведи ново име за профила.", "Enter a new name for the profile."),
                initial = currentDialog.currentName,
                placeholder = s.t("Име на профил", "Profile name"),
                confirmLabel = s.t("ЗАПАЗИ", "SAVE"),
                cancelLabel = s.t("ОТКАЗ", "CANCEL"),
                onConfirm = { name ->
                    viewModel.renameProfile(currentDialog.id, name)
                    dialog = null
                },
                onCancel = { dialog = null }
            )

            is SettingsDialog.DeleteProfile -> ConfirmDialog(
                title = s.t("Да изтрием ли профила?", "Delete this profile?"),
                message = s.t(
                    "Профил „${currentDialog.name}“ ще бъде изтрит завинаги. Добавките остават инсталирани.",
                    "The profile \"${currentDialog.name}\" will be permanently deleted. Installed addons are kept."
                ),
                confirmLabel = s.t("ИЗТРИЙ", "DELETE"),
                cancelLabel = s.t("ОТКАЗ", "CANCEL"),
                onConfirm = {
                    viewModel.deleteProfile(currentDialog.id)
                    dialog = null
                },
                onCancel = { dialog = null }
            )

            SettingsDialog.StremioLogin -> StremioQrLoginDialog(
                strings = s,
                viewModel = viewModel,
                onAuthenticated = {
                    dialog = null
                    stremioError = null
                    importFromStremio()
                },
                onCancel = {
                    if (!stremioBusy) {
                        dialog = null
                        stremioError = null
                    }
                }
            )

            SettingsDialog.AddAddonUrl -> InputDialog(
                title = s.t("Инсталирай добавка", "Install addon"),
                message = s.t(
                    "Постави URL на manifest.json (stremio:// или https://). Поддържат се Stremio и Nuvio добавки: каталози, метаданни, потоци, субтитри и Live TV.",
                    "Paste the manifest.json URL (stremio:// or https://). Stremio and Nuvio addons are supported: catalogs, metadata, streams, subtitles and Live TV."
                ),
                initial = "",
                placeholder = "https://example.com/manifest.json",
                confirmLabel = s.t("ИНСТАЛИРАЙ", "INSTALL"),
                cancelLabel = s.t("ОТКАЗ", "CANCEL"),
                onConfirm = { url ->
                    dialog = null
                    install(url, "url", url)
                },
                onCancel = { dialog = null }
            )

            SettingsDialog.LanguagePicker -> OptionPickerDialog(
                title = s.t("Език на интерфейса", "Interface language"),
                subtitle = s.t(
                    "Избери език за менютата и съобщенията в приложението (${INTERFACE_LANGUAGES.size} езика).",
                    "Choose the language for the app menus and messages (${INTERFACE_LANGUAGES.size} languages)."
                ),
                options = INTERFACE_LANGUAGES.map { option ->
                    PickerOption(
                        id = option.code,
                        title = option.nativeName,
                        subtitle = option.englishName.takeIf { it != option.nativeName }.orEmpty(),
                        selected = activeProfile.language.code == option.code
                    )
                },
                onSelect = { code ->
                    viewModel.setLanguage(AppLanguage.fromCode(code))
                    dialog = null
                },
                onCancel = { dialog = null }
            )

            SettingsDialog.SubtitlePicker -> OptionPickerDialog(
                title = s.t("Език на субтитрите", "Subtitle language"),
                subtitle = s.t(
                    "Всички езици на OpenSubtitles (${SUBTITLE_LANGUAGES.size} езика). Автоматично търси на езика на интерфейса.",
                    "All OpenSubtitles languages (${SUBTITLE_LANGUAGES.size} languages). Automatic searches in the interface language."
                ),
                options = buildList {
                    val pref = activeProfile.subtitlePref.lowercase()
                    add(
                        PickerOption(
                            id = "auto",
                            title = s.t("Автоматично", "Automatic"),
                            subtitle = languageDisplayName(activeProfile.language.code),
                            selected = pref == "auto" || pref.isBlank()
                        )
                    )
                    add(
                        PickerOption(
                            id = "off",
                            title = s.t("Изключени", "Off"),
                            subtitle = s.t("без субтитри", "no subtitles"),
                            selected = pref == "off"
                        )
                    )
                    SUBTITLE_LANGUAGES.forEach { option ->
                        add(
                            PickerOption(
                                id = option.code,
                                title = option.nativeName,
                                subtitle = option.englishName.takeIf { it != option.nativeName }.orEmpty(),
                                selected = pref != "auto" && pref != "off" && pref.isNotBlank() && resolveLanguageCode(pref) == option.code
                            )
                        )
                    }
                },
                onSelect = { code ->
                    viewModel.setSubtitlePref(code)
                    dialog = null
                },
                onCancel = { dialog = null }
            )

            null -> Unit
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Reusable settings widgets
// ---------------------------------------------------------------------------------------------

@Composable
private fun SectionTitle(title: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(top = 6.dp, bottom = 0.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Palette.Gold)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                color = Palette.TextPrimary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
                lineHeight = 24.sp,
                letterSpacing = 0.2.sp
            )
        }
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = Palette.TextTertiary,
                fontFamily = Onest,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun InfoCard(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0D0F16))
            .border(1.dp, Palette.StrokeSoft, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = text,
            color = Palette.TextSecondary,
            fontFamily = Onest,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
private fun SettingsButton(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    dense: Boolean = false,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val background by animateColorAsState(
        targetValue = when {
            primary && focused -> Palette.Gold
            primary -> Color(0xFF1B160A)
            danger && focused -> Palette.Live.copy(alpha = 0.85f)
            focused -> Palette.SurfaceHigh
            else -> Color(0xB30B0D13)
        },
        animationSpec = tween(120),
        label = "settings-btn-bg"
    )
    val border by animateColorAsState(
        targetValue = when {
            primary && focused -> Palette.GoldLight
            primary -> Palette.Gold.copy(alpha = 0.55f)
            danger && focused -> Palette.Live
            focused -> Palette.Gold
            else -> Color.White.copy(alpha = 0.14f)
        },
        animationSpec = tween(120),
        label = "settings-btn-border"
    )
    val foreground = when {
        primary && focused -> Color(0xFF1B1300)
        primary -> Palette.GoldLight
        danger && focused -> Color.White
        else -> Palette.TextPrimary
    }
    Row(
        modifier = Modifier
            .then(modifier)
            .height(if (dense) 40.dp else 46.dp)
            .clip(shape)
            .background(background)
            .border(if (focused) 2.dp else 1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (dense) 13.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = if (enabled) foreground else Palette.TextTertiary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = if (dense) 11.sp else 13.sp,
            lineHeight = 17.sp,
            letterSpacing = 0.7.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val background by animateColorAsState(
        targetValue = if (selected) Palette.Gold else if (focused) Palette.SurfaceHigh else Color(0xFF0D0F16),
        animationSpec = tween(120),
        label = "option-bg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) Palette.GoldLight else if (focused) Palette.Gold else Color(0xFF242836),
        animationSpec = tween(120),
        label = "option-border"
    )
    Row(
        modifier = Modifier
            .height(46.dp)
            .clip(shape)
            .background(background)
            .border(if (focused || selected) 2.dp else 1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF1B1300)))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            color = if (selected) Color(0xFF1B1300) else Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun CycleOptionRow(
    label: String,
    options: List<Pair<String, Boolean>>,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color(0xFF1A1D2A) else Color(0xFF0D0F16))
            .border(if (focused) 2.dp else 1.dp, if (focused) Palette.Gold else Color(0xFF20232F), shape)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (focused && native.action == AndroidKeyEvent.ACTION_DOWN) {
                    when (native.keyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                            onLeft()
                            true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                            onRight()
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (focused) Palette.GoldLight else Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEach { (text, selected) ->
                OptionPill(text = text, selected = selected)
            }
        }
    }
}

@Composable
private fun OptionPill(text: String, selected: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Palette.Gold else Color(0xFF151823))
            .border(1.dp, if (selected) Palette.GoldLight else Color(0xFF2A2E3C), RoundedCornerShape(50))
            .padding(horizontal = 11.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            color = if (selected) Color(0xFF1B1300) else Palette.TextSecondary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.4.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun ProfileRow(
    profile: UserProfile,
    active: Boolean,
    compact: Boolean,
    strings: Strings,
    focusRequester: FocusRequester?,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val background by animateColorAsState(
        targetValue = if (focused) Color(0xFF1A1D2A) else if (active) Color(0xFF12141D) else Color(0xFF0B0D13),
        animationSpec = tween(120),
        label = "profile-bg"
    )
    val border by animateColorAsState(
        targetValue = if (focused) Palette.Gold else if (active) Palette.Gold.copy(alpha = 0.45f) else Color(0xFF20232F),
        animationSpec = tween(120),
        label = "profile-border"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(background)
            .border(if (focused) 2.dp else 1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (active) Palette.Gold else Palette.SurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = profile.name.take(1).uppercase(),
                color = if (active) Color(0xFF1B1300) else Palette.TextSecondary,
                fontFamily = Montserrat,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = profile.name,
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (active) {
                    Spacer(Modifier.width(10.dp))
                    GlassPill(
                        background = Palette.Gold.copy(alpha = 0.14f),
                        borderColor = Palette.Gold.copy(alpha = 0.45f),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = strings.t("АКТИВЕН", "ACTIVE"),
                            color = Palette.GoldLight,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.9.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(3.dp))
            val langLabel = languageDisplayName(profile.language.code)
            val subPref = profile.subtitlePref.lowercase()
            val subLabel = when {
                subPref == "auto" || subPref.isBlank() || subPref == "off" ->
                    subtitlePreferenceLabel(subPref, strings.language).lowercase()
                else -> strings.t(
                    "субтитри: ${languageDisplayName(subPref)}",
                    "subtitles: ${languageDisplayName(subPref)}"
                )
            }
            Text(
                text = "$langLabel  •  $subLabel  •  ${strings.t("изключени добавки", "disabled addons")}: ${profile.disabledAddonIds.size}",
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (active) strings.t("ТЕКУЩ", "CURRENT") else strings.t("OK ЗА ИЗБОР", "OK TO SELECT"),
            color = if (active) Palette.Gold else Palette.TextTertiary,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.7.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun AddonRow(
    addon: StremioAddon,
    enabled: Boolean,
    strings: Strings,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .clip(RoundedCornerShape(16.dp))
                .background(if (focused) Color(0xFF1A1D2A) else Color(0xFF0D0F16))
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused) Palette.Gold else Color(0xFF20232F),
                    RoundedCornerShape(16.dp)
                )
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF090A10)),
                contentAlignment = Alignment.Center
            ) {
                if (!addon.logo.isNullOrBlank()) {
                    NetworkImage(
                        url = addon.logo,
                        contentDescription = addon.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        width = 160,
                        placeholderMarkSize = 22.dp
                    )
                } else {
                    BrandMark(size = 30.dp)
                }
            }
            Spacer(Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = addon.name,
                        color = Palette.TextPrimary,
                        fontFamily = Onest,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "v${addon.version}",
                        color = Palette.TextTertiary,
                        fontFamily = Onest,
                        fontSize = 11.sp
                    )
                }
                val resources = addon.resourceNames.joinToString(" • ")
                val types = addon.types.joinToString(", ")
                Text(
                    text = "$resources  |  $types",
                    color = Palette.Gold.copy(alpha = 0.9f),
                    fontFamily = Onest,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!addon.description.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = addon.description,
                        color = Palette.TextSecondary,
                        fontFamily = Onest,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                GlassPill(
                    background = if (enabled) Palette.Green.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.06f),
                    borderColor = if (enabled) Palette.Green.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.15f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (enabled) strings.t("ВКЛЮЧЕНА", "ENABLED") else strings.t("ИЗКЛЮЧЕНА", "DISABLED"),
                        color = if (enabled) Palette.Green else Palette.TextSecondary,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 0.8.sp
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = if (enabled) strings.t("OK за изключване", "OK to disable") else strings.t("OK за включване", "OK to enable"),
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 10.sp
                )
            }
        }
        SettingsButton(
            text = strings.t("ПРЕМАХНИ", "REMOVE"),
            danger = true,
            dense = true,
            onClick = onRemove
        )
    }
}

@Composable
private fun PresetRow(
    preset: RecommendedAddon,
    installed: Boolean,
    installing: Boolean,
    busy: Boolean,
    strings: Strings,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(16.dp))
            .background(if (focused) Color(0xFF1A1D2A) else Color(0xFF0D0F16))
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) Palette.Gold else Color(0xFF20232F),
                RoundedCornerShape(16.dp)
            )
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Palette.Gold.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            if (installing) {
                CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            } else {
                Text(
                    text = preset.name.take(1).uppercase(),
                    color = Palette.GoldLight,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
        }
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = preset.name,
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    text = preset.resourcesLabel.uppercase(),
                    color = Palette.Gold.copy(alpha = 0.9f),
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = strings.t(preset.descriptionBg, preset.descriptionEn),
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        GlassPill(
            background = if (installed) Palette.Green.copy(alpha = 0.12f) else Palette.Gold.copy(alpha = 0.12f),
            borderColor = if (installed) Palette.Green.copy(alpha = 0.45f) else Palette.Gold.copy(alpha = 0.45f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = when {
                    installing -> strings.t("ИНСТАЛИРА…", "INSTALLING…")
                    installed -> strings.t("ИНСТАЛИРАНА • ОБНОВИ", "INSTALLED • UPDATE")
                    else -> strings.t("ИНСТАЛИРАЙ", "INSTALL")
                },
                color = if (installed) Palette.Green else Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.7.sp,
                maxLines = 1
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Stremio account cards and login dialog
// ---------------------------------------------------------------------------------------------

@Composable
private fun StremioLoggedOutCard(
    strings: Strings,
    busy: Boolean,
    error: String?,
    onLogin: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0D0F16))
            .border(1.dp, Palette.StrokeSoft, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Palette.Gold.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "S+",
                    color = Palette.GoldLight,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
            Spacer(Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.t("Не си влязъл в Stremio", "Not signed in to Stremio"),
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = strings.t(
                        "Влез със Stremio акаунта си чрез QR код и код от link.stremio.com. След потвърждението добавките от профила ти се импортират автоматично. Парола не се въвежда и не се запазва.",
                        "Sign in with your Stremio account using a QR code and the code from link.stremio.com. Once approved, the addons from your profile are imported automatically. No password is typed or stored."
                    ),
                    color = Palette.TextSecondary,
                    fontFamily = Onest,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }
        Spacer(Modifier.height(11.dp))
        SettingsButton(
            text = if (busy) strings.t("ВЛИЗАМ…", "SIGNING IN…") else strings.t("ВЛЕЗ С QR КОД", "SIGN IN WITH QR CODE"),
            primary = true,
            enabled = !busy,
            onClick = onLogin,
            modifier = Modifier.fillMaxWidth()
        )
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = error,
                color = Palette.Live,
                fontFamily = Onest,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun StremioLoggedInCard(
    email: String,
    busy: Boolean,
    summary: StremioImportSummary?,
    error: String?,
    strings: Strings,
    onImport: () -> Unit,
    onLogout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF10131C))
            .border(1.dp, Palette.Gold.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Palette.Gold),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = email.take(1).uppercase().ifBlank { "S" },
                    color = Color(0xFF1B1300),
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
            Spacer(Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = email,
                        color = Palette.TextPrimary,
                        fontFamily = Onest,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(10.dp))
                    GlassPill(
                        background = Palette.Green.copy(alpha = 0.13f),
                        borderColor = Palette.Green.copy(alpha = 0.5f),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = strings.t("СВЪРЗАН С STREMIO", "CONNECTED TO STREMIO"),
                            color = Palette.Green,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = strings.t(
                        "Натисни „Импортирай“, за да докараш актуалните добавки от този Stremio профил.",
                        "Press \"Import\" to pull the current addons from this Stremio profile."
                    ),
                    color = Palette.TextSecondary,
                    fontFamily = Onest,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }
        Spacer(Modifier.height(11.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            }
            SettingsButton(
                text = if (busy) strings.t("ИМПОРТИРА…", "IMPORTING…") else strings.t("ИМПОРТИРАЙ ДОБАВКИТЕ", "IMPORT ADDONS"),
                primary = true,
                enabled = !busy,
                onClick = onImport,
                modifier = Modifier.weight(1f)
            )
            SettingsButton(
                text = strings.t("ИЗХОД", "SIGN OUT"),
                danger = true,
                dense = true,
                enabled = !busy,
                onClick = onLogout,
                modifier = Modifier.weight(1f)
            )
        }
        if (summary != null) {
            Spacer(Modifier.height(9.dp))
            val summaryText = strings.t(
                "Последен импорт: общо ${summary.total} в Stremio • +${summary.added} нови • ${summary.updated} обновени" +
                    if (summary.failed > 0) " • ${summary.failed} неуспешни" else "",
                "Last import: ${summary.total} total in Stremio • +${summary.added} new • ${summary.updated} updated" +
                    if (summary.failed > 0) " • ${summary.failed} failed" else ""
            )
            Text(
                text = summaryText,
                color = if (summary.failed > 0 && summary.added == 0 && summary.updated == 0) Palette.Live else Palette.GoldLight,
                fontFamily = Onest,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp
            )
        }
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(7.dp))
            Text(
                text = error,
                color = Palette.Live,
                fontFamily = Onest,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun StremioQrLoginDialog(
    strings: Strings,
    viewModel: AddonViewModel,
    onAuthenticated: () -> Unit,
    onCancel: () -> Unit
) {
    var generation by remember { mutableStateOf(0) }
    var linkCode by remember { mutableStateOf<StremioLinkCode?>(null) }
    var creating by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var expired by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableStateOf(300) }
    var completing by remember { mutableStateOf(false) }
    val newCodeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(220)
        runCatching { newCodeFocus.requestFocus() }
    }

    LaunchedEffect(generation) {
        creating = true
        error = null
        expired = false
        linkCode = null
        secondsLeft = 300
        completing = false
        val result = viewModel.stremioCreateQrLink()
        creating = false
        result.onSuccess { linkCode = it }.onFailure { error = stremioErrorText(strings, it) }
    }

    LaunchedEffect(linkCode?.code, generation) {
        val code = linkCode?.code ?: return@LaunchedEffect
        var remaining = 300
        while (remaining > 0) {
            delay(3000L)
            remaining -= 3
            secondsLeft = remaining.coerceAtLeast(0)
            val poll = viewModel.stremioPollQrLink(code)
            if (!poll.authKey.isNullOrBlank()) {
                completing = true
                val result = runCatching { viewModel.stremioCompleteQrLogin(poll.authKey) }
                completing = false
                result.onSuccess { onAuthenticated() }
                    .onFailure { error = stremioErrorText(strings, it); expired = true }
                return@LaunchedEffect
            }
            if (poll.expired) {
                expired = true
                return@LaunchedEffect
            }
            if (!poll.pending && poll.error != null) error = poll.error
            if (remaining <= 0) {
                expired = true
                return@LaunchedEffect
            }
        }
        expired = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 1100.dp)
                .fillMaxWidth(0.96f)
                .clip(RoundedCornerShape(26.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(26.dp))
                .padding(horizontal = 34.dp, vertical = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 34.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = strings.t("Вход в Stremio с QR код", "Sign in to Stremio with a QR code"),
                    color = Palette.TextPrimary,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 25.sp,
                    lineHeight = 31.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = strings.t(
                    "Отвори link.stremio.com на телефона или компютъра, сканирай QR кода или въведи кода по-долу и потвърди влизането в Stremio профила си. След това добавките от профила се импортират автоматично.",
                    "Open link.stremio.com on your phone or computer, scan the QR code or enter the code below and approve the sign-in in your Stremio profile. The addons from the profile are then imported automatically."
                ),
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                // QR code (PNG served by link.stremio.com).
                Box(
                    modifier = Modifier
                        .width(246.dp)
                        .height(246.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val code = linkCode
                    when {
                        creating -> CircularProgressIndicator(
                            color = Color(0xFF1B1300),
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp)
                        )
                        code != null && !expired -> NetworkImage(
                            url = code.qrImageUrl,
                            contentDescription = "Stremio QR",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            width = 560,
                            placeholderMarkSize = null
                        )
                        else -> BrandMark(size = 62.dp)
                    }
                }
                Spacer(Modifier.width(28.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.t("КОД ЗА ВЛИЗАНЕ", "SIGN-IN CODE"),
                        color = Palette.Gold,
                        fontFamily = Onest,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.6.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    val code = linkCode
                    if (code != null) {
                        Text(
                            text = code.code,
                            color = Palette.GoldLight,
                            fontFamily = Montserrat,
                            fontWeight = FontWeight.Bold,
                            fontSize = 46.sp,
                            lineHeight = 54.sp,
                            letterSpacing = 8.sp
                        )
                        Text(
                            text = code.link,
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp
                        )
                    } else {
                        Text(
                            text = if (creating) strings.t("Създаваме код…", "Creating code…") else strings.t("Кодът не е наличен", "Code unavailable"),
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 20.sp,
                            lineHeight = 26.sp
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    when {
                        expired -> Text(
                            text = strings.t(
                                "Кодът изтече или вече не е валиден. Натисни „Нов код“ за нов QR код.",
                                "This code has expired or is no longer valid. Press \"New code\" for a fresh QR code."
                            ),
                            color = Palette.Live,
                            fontFamily = Onest,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        code != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = Palette.Gold, strokeWidth = 2.dp, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = if (completing) strings.t("Влизаме в Stremio…", "Signing in to Stremio…") else strings.t("Чакаме потвърждение…", "Waiting for approval…"),
                                color = Palette.TextPrimary,
                                fontFamily = Onest,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "~${secondsLeft / 60}:${(secondsLeft % 60).toString().padStart(2, '0')}",
                                color = Palette.TextSecondary,
                                fontFamily = Onest,
                                fontSize = 12.sp
                            )
                        }
                    }
                    if (!error.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = error.orEmpty(),
                            color = Palette.Live,
                            fontFamily = Onest,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = strings.t(
                            "1. Сканирай QR кода с телефона или отвори link.stremio.com\n2. Въведи кода и потвърди влизането в Stremio\n3. Изчакай – добавките от профила се добавят автоматично",
                            "1. Scan the QR code with your phone or open link.stremio.com\n2. Enter the code and approve the sign-in in Stremio\n3. Wait – the addons from the profile are added automatically"
                        ),
                        color = Palette.TextTertiary,
                        fontFamily = Onest,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsButton(
                    text = strings.t("НОВ КОД", "NEW CODE"),
                    enabled = !creating && !completing,
                    onClick = { generation++ },
                    modifier = Modifier.focusRequester(newCodeFocus)
                )
                SettingsButton(
                    text = strings.t("ОТКАЗ", "CANCEL"),
                    primary = true,
                    enabled = !completing,
                    onClick = onCancel
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = strings.t("Кодът е валиден 5 минути", "The code is valid for 5 minutes"),
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Dialogs
// ---------------------------------------------------------------------------------------------

@Composable
internal fun InputDialog(
    title: String,
    message: String,
    initial: String,
    placeholder: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit,
    allowEmpty: Boolean = false
) {
    var value by remember { mutableStateOf(initial) }
    val fieldFocus = remember { FocusRequester() }
    val s = LocalStrings.current

    LaunchedEffect(Unit) {
        delay(160)
        runCatching { fieldFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(24.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
                .padding(horizontal = 32.dp, vertical = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 34.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    color = Palette.TextPrimary,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    lineHeight = 30.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = message,
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(16.dp))

            BasicTextField(
                value = value,
                onValueChange = { if (it.length <= 300) value = it.replace("\n", "") },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = Palette.TextPrimary,
                    fontFamily = Onest,
                    fontSize = 17.sp,
                    lineHeight = 22.sp
                ),
                cursorBrush = SolidColor(Palette.Gold),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (allowEmpty || value.isNotBlank()) onConfirm(value.trim()) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .focusRequester(fieldFocus),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF090B11))
                            .border(1.5.dp, Palette.Gold.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                color = Palette.TextTertiary,
                                fontFamily = Onest,
                                fontSize = 16.sp
                            )
                        }
                        innerTextField()
                    }
                }
            )
            Spacer(Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsButton(
                    text = confirmLabel,
                    primary = true,
                    enabled = allowEmpty || value.isNotBlank(),
                    onClick = { if (allowEmpty || value.isNotBlank()) onConfirm(value.trim()) }
                )
                // Focusable cancel button without a built-in focus requester; the row is reached with ▼ from the field.
                SettingsButton(
                    text = cancelLabel,
                    onClick = onCancel
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = s.t("OK за потвърждение • BACK за отказ", "OK to confirm • BACK to cancel"),
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth(0.9f)
                .clip(RoundedCornerShape(24.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
                .padding(horizontal = 32.dp, vertical = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 34.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    color = Palette.TextPrimary,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    lineHeight = 30.sp
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = message,
                color = Palette.TextSecondary,
                fontFamily = Onest,
                fontSize = 14.sp,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsButton(text = confirmLabel, danger = true, onClick = onConfirm)
                SettingsButton(text = cancelLabel, onClick = onCancel)
            }
        }
    }
}

@Composable
private fun ValueRow(
    label: String,
    value: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color(0xFF1A1D2A) else Color(0xFF0D0F16))
            .border(if (focused) 2.dp else 1.dp, if (focused) Palette.Gold else Color(0xFF20232F), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (focused) Palette.GoldLight else Palette.TextPrimary,
            fontFamily = Onest,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            color = Palette.GoldLight,
            fontFamily = Onest,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = "›",
            color = if (focused) Palette.Gold else Palette.TextTertiary,
            fontFamily = Montserrat,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp
        )
    }
}

private data class PickerOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean
)

@Composable
private fun PickerRow(
    option: PickerOption,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    highlighted -> Palette.SurfaceHigh
                    option.selected -> Palette.Gold.copy(alpha = 0.16f)
                    else -> Color(0xFF0D0F16)
                }
            )
            .border(
                if (highlighted) 2.dp else 1.dp,
                when {
                    highlighted -> Palette.Gold
                    option.selected -> Palette.Gold.copy(alpha = 0.55f)
                    else -> Color(0xFF20232F)
                },
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = option.title,
                color = if (highlighted || option.selected) Palette.GoldLight else Palette.TextPrimary,
                fontFamily = Onest,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (option.subtitle.isNotBlank()) {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = option.subtitle,
                    color = Palette.TextTertiary,
                    fontFamily = Onest,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (option.selected) {
            Spacer(Modifier.width(10.dp))
            GlassPill(
                background = Palette.Gold.copy(alpha = 0.16f),
                borderColor = Palette.Gold.copy(alpha = 0.5f),
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = LocalStrings.current.t("ИЗБРАН", "SELECTED"),
                    color = Palette.GoldLight,
                    fontFamily = Onest,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}

@Composable
private fun OptionPickerDialog(
    title: String,
    subtitle: String,
    options: List<PickerOption>,
    onSelect: (String) -> Unit,
    onCancel: () -> Unit
) {
    val initialIndex = options.indexOfFirst { it.selected }.coerceAtLeast(0)
    var highlighted by remember { mutableIntStateOf(initialIndex) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (initialIndex - 2).coerceAtLeast(0))
    val rootFocus = remember { FocusRequester() }
    val strings = LocalStrings.current

    LaunchedEffect(Unit) {
        delay(160)
        runCatching { rootFocus.requestFocus() }
    }
    LaunchedEffect(highlighted) {
        if (options.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(highlighted.coerceIn(0, options.lastIndex)) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != AndroidKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent true
                when (native.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        if (highlighted > 0) highlighted--
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (highlighted < options.lastIndex) highlighted++
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                    AndroidKeyEvent.KEYCODE_BUTTON_A -> {
                        if (native.repeatCount == 0) options.getOrNull(highlighted)?.let { onSelect(it.id) }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_BACK, AndroidKeyEvent.KEYCODE_ESCAPE -> {
                        onCancel()
                        true
                    }
                    else -> true
                }
            }
            .padding(horizontal = 32.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 900.dp)
                .fillMaxWidth(0.94f)
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
                .padding(horizontal = 26.dp, vertical = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 30.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = Palette.TextPrimary,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        lineHeight = 28.sp
                    )
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = subtitle,
                            color = Palette.TextSecondary,
                            fontFamily = Onest,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                SettingsButton(
                    text = strings.t("ОТКАЗ", "CANCEL"),
                    dense = true,
                    onClick = onCancel
                )
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(options, key = { _, option -> option.id }) { index, option ->
                    PickerRow(
                        option = option,
                        highlighted = index == highlighted,
                        onClick = { onSelect(option.id) }
                    )
                }
            }
        }
    }
}
