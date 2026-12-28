package app.folio.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.folio.BuildConfig
import app.folio.data.AppUpdates
import app.folio.data.UpdateState
import app.folio.goals.CoachingWorker
import app.folio.goals.GoalNotifications
import app.folio.goals.GoalSettings
import app.folio.reader.PageTurnStyle
import app.folio.reader.ReadAloud
import app.folio.reader.ReadAloudVoices
import app.folio.settings.Appearance
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.theme.Folio
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import java.io.File
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val Red @Composable get() = if (Folio.isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)

/** A question before something that can't be undone. */
private class Confirm(val title: String, val text: String, val action: String, val run: () -> Unit)

@Composable
fun SettingsScreen(navigator: Navigator) {
    val container = appContainer()
    val settings = container.settings
    val goals = container.goals
    val appearance by settings.appearance.collectAsStateWithLifecycle()
    val banner by settings.banner.collectAsStateWithLifecycle()
    val goalSettings by goals.settings.collectAsStateWithLifecycle()
    val options by container.readerOptions.collectAsStateWithLifecycle()
    val wifiOnly by settings.wifiOnly.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    /** Bumped after a reset or a clear, so values read straight from storage are read again. */
    var refresh by remember { mutableIntStateOf(0) }
    var notificationsAllowed by remember { mutableStateOf(GoalNotifications.allowed(context)) }
    /** Bumped on every return to this page, e.g. from choosing a voice. */
    var resumed by remember { mutableIntStateOf(0) }
    val update by container.updates.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsAllowed = GoalNotifications.allowed(context)
        resumed++
        // Back from Android's "install unknown apps" switch: carry on with the install if it's now on.
        if (update is UpdateState.NeedsPermission && context.packageManager.canRequestPackageInstalls()) {
            container.updates.install(context)
        }
    }

    // The system photo picker: no permission needed, and Folio only ever sees the one photo chosen.
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        preparing = true
        scope.launch {
            settings.setBanner(uri).onFailure { Toast.makeText(context, it.message ?: "Couldn't use that photo.", Toast.LENGTH_LONG).show() }
            preparing = false
        }
    }
    val choose = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    // Notifications are asked for only when a notification switch is turned on.
    var pendingGoals by remember { mutableStateOf<GoalSettings?>(null) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAllowed = GoalNotifications.allowed(context)
        val next = pendingGoals
        pendingGoals = null
        if (granted && next != null) {
            goals.setSettings(next)
        } else if (!granted) {
            Toast.makeText(context, "Notifications are off for Folio. You can allow them in Android's settings.", Toast.LENGTH_LONG).show()
        }
    }
    fun setNotificationSwitch(next: GoalSettings, turningOn: Boolean) {
        if (turningOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !GoalNotifications.allowed(context)) {
            pendingGoals = next
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            goals.setSettings(next)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Folio.colors.background)
            // Padded outside the scroll, so the page never slides under the status bar.
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 40.dp),
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
            tint = Folio.colors.accent,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp).size(44.dp).clickable(role = Role.Button) { navigator.back() }.padding(10.dp),
        )
        Text(
            "Settings",
            style = Folio.type.largeTitle,
            color = Folio.colors.label,
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
        )

        SectionTitle("Appearance")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Appearance.entries.forEach { option ->
                AppearanceChoice(option, selected = option == appearance, modifier = Modifier.weight(1f)) {
                    settings.setAppearance(option)
                }
            }
        }
        Footnote("System follows your phone's light and dark setting. The reader keeps its own page colours, set from Aa while reading.")

        SectionTitle("Home Banner")
        Group {
            BannerPreview(banner, preparing, onClick = choose)
            Divider()
            ActionRow(label = if (banner == null) "Choose Photo…" else "Change Photo…", color = Folio.colors.accent, enabled = !preparing, onClick = choose)
            if (banner != null) {
                Divider()
                ActionRow(label = "Remove Banner", color = Red, enabled = !preparing) { settings.removeBanner() }
            }
        }
        Footnote("Shown at the top of Home, fading into the page. Folio keeps its own copy of the photo, and it's included when you back up or move to a new phone.")

        SectionTitle("Reading Goals")
        Group {
            ToggleRow("Reading Goals", goalSettings.enabled) { goals.setSettings(goalSettings.copy(enabled = it)) }
            Divider()
            ToggleRow("Count Audiobook Listening", goalSettings.countListening, enabled = goalSettings.enabled) {
                goals.setSettings(goalSettings.copy(countListening = it))
            }
            Divider()
            ToggleRow("Include PDFs", goalSettings.includePdfs, enabled = goalSettings.enabled) {
                goals.setSettings(goalSettings.copy(includePdfs = it))
            }
        }
        Footnote(
            if (goalSettings.enabled) {
                "Set daily minutes, the year's books, rest days and pauses by tapping the goals card on Home."
            } else {
                "Goals are hidden from Home and the widget, and goal notifications stop. Your reading history is kept."
            },
        )

        SectionTitle("Notifications")
        Group {
            ToggleRow("Goal Completion", goalSettings.completionAlerts && notificationsAllowed, enabled = goalSettings.enabled) {
                setNotificationSwitch(goalSettings.copy(completionAlerts = it), turningOn = it)
            }
            Divider()
            ToggleRow("Coaching", goalSettings.coaching && notificationsAllowed, enabled = goalSettings.enabled) {
                setNotificationSwitch(goalSettings.copy(coaching = it), turningOn = it)
            }
            if (!notificationsAllowed && (goalSettings.completionAlerts || goalSettings.coaching)) {
                Divider()
                ActionRow("Allow Notifications in Android Settings…", color = Folio.colors.accent) {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }
        }
        Footnote(
            "Goal Completion tells you when you meet the day's goal, set a streak record or reach the year's goal while Folio is closed. " +
                "Coaching sends one reminder at ${CoachingWorker.AT.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}, " +
                "only when reading today would carry on a streak. Folio never puts a badge on its icon.",
        )
        Group {
            ActionRow("Clear Reading Goals Data", color = Red) {
                confirm = Confirm(
                    "Clear Reading Goals Data?",
                    "Time read, streaks, rest days and this year's finished books start again from now. " +
                        "Your books, places, highlights and recommendations aren't affected.",
                    "Clear",
                ) { goals.clearData() }
            }
        }

        SectionTitle("Reading")
        val turnStyle = remember(refresh) { mutableStateOf(PageTurnStyle.load(container.readerPrefs)) }
        Group {
            SegmentedRow("Page Turns", PageTurnStyle.entries.map { it.label }, turnStyle.value.ordinal) {
                val style = PageTurnStyle.entries[it]
                style.save(container.readerPrefs)
                turnStyle.value = style
            }
            Divider()
            ToggleRow("Tap Either Side to Turn Forward", options.tapEitherSideForward) { container.setReaderOptions(options.copy(tapEitherSideForward = it)) }
            Divider()
            ToggleRow("Volume Buttons Turn Pages", options.volumeKeys) { container.setReaderOptions(options.copy(volumeKeys = it)) }
            Divider()
            ToggleRow("Keep Screen On", options.keepScreenOn) { container.setReaderOptions(options.copy(keepScreenOn = it)) }
            Divider()
            ToggleRow("Show Time and Battery", options.showClock) { container.setReaderOptions(options.copy(showClock = it)) }
            Divider()
            ToggleRow("Show Time Left in Chapter", options.showTimeLeft) { container.setReaderOptions(options.copy(showTimeLeft = it)) }
        }
        Footnote(
            "Tap Either Side is for reading with one hand. Volume down turns forward and volume up back, except while something is playing. " +
                "Time and battery show at the top while the controls are hidden. Time left comes from your own pace in each book, after a few pages.",
        )

        SectionTitle("Read Aloud")
        val ttsSpeed = remember(refresh) { mutableStateOf(container.readerPrefs.getFloat("ttsSpeed", 1f).toDouble()) }
        Group {
            val speeds = ReadAloud.SPEEDS
            SegmentedRow("Speed", speeds.map(::speedLabel), speeds.indexOfFirst { kotlin.math.abs(it - ttsSpeed.value) < 0.01 }.coerceAtLeast(0)) {
                container.readerPrefs.edit { putFloat("ttsSpeed", speeds[it].toFloat()) }
                ttsSpeed.value = speeds[it]
            }
            Divider()
            val phoneLanguage = remember { java.util.Locale.getDefault().language }
            val voice = remember(refresh, resumed) { ReadAloudVoices.label(container.readerPrefs, phoneLanguage) }
            val natural by container.voices.chosen.collectAsStateWithLifecycle()
            NavRow("Voice", natural?.label ?: voice ?: "Automatic") { navigator.openVoices() }
        }
        Footnote("Read Aloud speaks in your phone's text-to-speech voices or in a natural voice you download. Hear them and choose one under Voice.")

        SectionTitle("Audiobooks and Storage")
        val audioBytes by produceState(-1L, refresh) { value = withContext(Dispatchers.IO) { container.audioDownloads.totalBytes() } }
        val coverBytes by produceState(-1L, refresh) {
            value = withContext(Dispatchers.IO) { SingletonImageLoader.get(context).diskCache?.size ?: 0L }
        }
        Group {
            ToggleRow("Download on Wi-Fi Only", wifiOnly) { settings.setWifiOnly(it) }
            Divider()
            ValueRow("Downloaded Audiobooks", if (audioBytes < 0) "…" else Formatter.formatShortFileSize(context, audioBytes))
            if (audioBytes > 0) {
                Divider()
                ActionRow("Remove All Downloads", color = Red) {
                    confirm = Confirm(
                        "Remove All Downloads?",
                        "Every downloaded audiobook is deleted from this phone. They still play over the internet, and you can download them again.",
                        "Remove",
                    ) {
                        container.audioDownloads.removeAll()
                        refresh++
                    }
                }
            }
            Divider()
            ValueRow("Cover Cache", if (coverBytes < 0) "…" else Formatter.formatShortFileSize(context, coverBytes))
            Divider()
            ActionRow("Clear Cover Cache", color = Folio.colors.accent, enabled = coverBytes > 0) {
                val loader = SingletonImageLoader.get(context)
                loader.memoryCache?.clear()
                scope.launch {
                    withContext(Dispatchers.IO) { loader.diskCache?.clear() }
                    refresh++
                }
            }
        }
        Footnote("Catalog covers download again as you browse. Your own books' covers are kept with the books.")

        BackupSection(container, onConfirm = { confirm = it })

        SectionTitle("Privacy")
        Group {
            ActionRow("Reset Recommendations", color = Red) {
                confirm = Confirm(
                    "Reset Recommendations?",
                    "For You starts afresh, as if you'd just begun. Your reading history still counts toward goals and streaks.",
                    "Reset",
                ) { container.resetRecommendations() }
            }
            Divider()
            ActionRow("Clear Reading History", color = Red) {
                confirm = Confirm(
                    "Clear Reading History?",
                    "Every record of what you've read, listened to, finished or set aside is deleted. Recommendations, goals and streaks " +
                        "start again. Your books, places, highlights, notes and collections stay. This can't be undone.",
                    "Clear",
                ) { scope.launch { container.clearReadingHistory() } }
            }
        }
        Footnote("Recommendations and goals are worked out on this phone from your reading. Nothing is sent anywhere.")

        SectionTitle("Updates")
        Group {
            ValueRow("Version", BuildConfig.VERSION_NAME)
            Divider()
            when (val u = update) {
                UpdateState.Checking -> ActionRow("Checking…", color = Folio.colors.accent, enabled = false) {}
                is UpdateState.Available -> ActionRow(
                    "Download Folio ${u.release.version}" +
                        (if (u.release.apkSize > 0) " (${Formatter.formatShortFileSize(context, u.release.apkSize)})" else ""),
                    color = Folio.colors.accent,
                ) { container.updates.download(u.release) }
                is UpdateState.Downloading -> ActionRow(
                    if (u.progress > 0f) "Downloading… ${(u.progress * 100).roundToInt()}%" else "Downloading…",
                    color = Folio.colors.accent,
                    enabled = false,
                ) {}
                is UpdateState.Ready -> ActionRow("Install Folio ${u.release.version}", color = Folio.colors.accent) { container.updates.install(context) }
                is UpdateState.NeedsPermission -> ActionRow("Install Folio ${u.release.version}", color = Folio.colors.accent) { container.updates.install(context) }
                is UpdateState.Failed -> if (u.release != null && !u.message.startsWith("This update is signed")) {
                    ActionRow("Try Again", color = Folio.colors.accent) { container.updates.download(u.release) }
                } else {
                    ActionRow("Check for Updates", color = Folio.colors.accent) { container.updates.check() }
                }
                UpdateState.Idle, UpdateState.UpToDate -> ActionRow("Check for Updates", color = Folio.colors.accent) { container.updates.check() }
            }
            val page = when (val u = update) {
                is UpdateState.Available -> u.release.pageUrl
                is UpdateState.Failed -> u.release?.pageUrl
                else -> null
            }
            if (!page.isNullOrBlank()) {
                Divider()
                ActionRow("Open Release Page", color = Folio.colors.accent) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri())) }
                }
            }
        }
        Footnote(
            when (val u = update) {
                UpdateState.Idle, UpdateState.Checking ->
                    "Folio looks for a newer version on GitHub only when you tap Check for Updates. Updates install over this copy " +
                        "and keep your books, places, highlights and settings."
                UpdateState.UpToDate -> "Folio ${BuildConfig.VERSION_NAME} is the newest version."
                is UpdateState.Available -> AppUpdates.plainNotes(u.release.notes).ifBlank { "Folio ${u.release.version} is available." }
                is UpdateState.Downloading -> "You can leave this page; the download carries on."
                is UpdateState.Ready -> "Android asks you to confirm. Your books, places, highlights and settings stay."
                is UpdateState.NeedsPermission ->
                    "Android needs your OK for Folio to install updates. Turn on Allow from this source, then come back here."
                is UpdateState.Failed -> u.message
            },
        )

        SectionTitle("Reset")
        Group {
            ActionRow("Reset Preferences", color = Red) {
                confirm = Confirm(
                    "Reset Preferences?",
                    "Appearance goes back to System, the Home banner is removed, and reading, Read Aloud, audiobook, download and goal " +
                        "settings return to their defaults.\n\nYour books, reading positions, highlights, notes, bookmarks, collections, " +
                        "downloads, reading history, streaks and rest days aren't affected.",
                    "Reset",
                ) {
                    container.resetPreferences()
                    refresh++
                }
            }
        }
        Footnote("Puts every setting on this page back to how it was. Your books, places, highlights and reading history stay.")

        Text(
            "Folio ${BuildConfig.VERSION_NAME}",
            style = Folio.type.footnote,
            color = Folio.colors.tertiaryLabel,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
        )
    }

    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(c.title) },
            text = { Text(c.text) },
            confirmButton = { TextButton(onClick = { confirm = null; c.run() }) { Text(c.action, color = Red) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

internal fun speedLabel(speed: Double): String =
    (if (speed % 1.0 == 0.0) "${speed.toInt()}" else speed.toString().trimEnd('0')) + "×"

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = Folio.type.footnote,
        color = Folio.colors.secondaryLabel,
        modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 32.dp).semantics { heading() },
    )
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        style = Folio.type.footnote,
        color = Folio.colors.secondaryLabel,
        modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 8.dp),
    )
}

@Composable
internal fun Group(content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Folio.colors.card),
    ) { content() }
}

@Composable
internal fun Divider() {
    Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(Folio.colors.separator))
}

@Composable
internal fun ActionRow(label: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        style = Folio.type.body,
        color = if (enabled) color else Folio.colors.tertiaryLabel,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
    )
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = Folio.type.body,
            color = if (enabled) Folio.colors.label else Folio.colors.tertiaryLabel,
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF34C759), checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent),
        )
    }
}

/** A row that opens another page, with its current value and a chevron. */
@Composable
internal fun NavRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Folio.type.body, color = Folio.colors.label)
        Text(
            value,
            style = Folio.type.body,
            color = Folio.colors.secondaryLabel,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 16.dp),
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Folio.colors.tertiaryLabel,
            modifier = Modifier.padding(start = 4.dp).size(22.dp),
        )
    }
}

@Composable
internal fun ValueRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 13.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Folio.type.body, color = Folio.colors.label, modifier = Modifier.weight(1f))
        Text(value, style = Folio.type.body, color = Folio.colors.secondaryLabel)
    }
}

/** A label above an iOS-style segmented control. */
@Composable
private fun SegmentedRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(label, style = Folio.type.body, color = Folio.colors.label)
        Spacer(Modifier.height(10.dp))
        // iOS's segmented control colours: a translucent grey track and a raised pill for the choice.
        val dark = Folio.isDark
        val track = Color(0xFF767680).copy(alpha = if (dark) 0.24f else 0.12f)
        val pill = if (dark) Color(0xFF636366) else Color.White
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(track).padding(2.dp).selectableGroup()) {
            options.forEachIndexed { i, option ->
                val on = i == selected
                Text(
                    option,
                    style = Folio.type.subheadline.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                    color = Folio.colors.label,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (on) pill else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton) { onSelect(i) }
                        .padding(vertical = 7.dp),
                )
            }
        }
    }
}

/** The banner as Home shows it: the photo fading into the page. */
@Composable
private fun BannerPreview(path: String?, preparing: Boolean, onClick: () -> Unit) {
    val page = Folio.colors.background
    Box(
        Modifier
            .padding(12.dp)
            .fillMaxWidth()
            .aspectRatio(2.4f)
            .clip(RoundedCornerShape(8.dp))
            .background(page)
            .clickable(enabled = !preparing, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (path != null) {
            AsyncImage(File(path), contentDescription = "Current Home banner", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.38f to page.copy(alpha = 0f), 0.7f to page.copy(alpha = 0.72f), 1f to page),
                ),
            )
            Text(
                "Home",
                style = Folio.type.title2.copy(fontWeight = FontWeight.Bold),
                color = Folio.colors.label,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            )
        } else if (!preparing) {
            Text("No banner", style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
        }
        if (preparing) CircularProgressIndicator(color = Folio.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
    }
}

/** A small picture of the app in each appearance, with a check circle under it, like iOS's Display settings. */
@Composable
private fun AppearanceChoice(option: Appearance, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppearanceThumbnail(option, Modifier.width(72.dp).aspectRatio(0.5f))
        Spacer(Modifier.height(8.dp))
        Text(option.label, style = Folio.type.subheadline, color = Folio.colors.label)
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .then(
                    if (selected) Modifier.background(Folio.colors.accent)
                    else Modifier.border(1.5.dp, Folio.colors.tertiaryLabel, CircleShape),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun AppearanceThumbnail(option: Appearance, modifier: Modifier) {
    val accent = Folio.colors.accent
    val edge = Folio.colors.separator
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, edge, RoundedCornerShape(10.dp))) {
        fun page(light: Boolean) {
            val paper = if (light) Color.White else Color.Black
            val card = if (light) Color(0xFFF2F2F7) else Color(0xFF1C1C1E)
            val ink = if (light) Color(0xFF000000) else Color.White
            val w = size.width
            drawRect(paper)
            // A title, a card and two little covers: Home in miniature.
            drawRoundRect(ink, topLeft = Offset(w * 0.14f, size.height * 0.12f), size = Size(w * 0.46f, w * 0.09f), cornerRadius = CornerRadius(w * 0.04f))
            drawRoundRect(card, topLeft = Offset(w * 0.1f, size.height * 0.24f), size = Size(w * 0.8f, size.height * 0.2f), cornerRadius = CornerRadius(w * 0.06f))
            drawRoundRect(accent, topLeft = Offset(w * 0.18f, size.height * 0.27f), size = Size(w * 0.18f, size.height * 0.14f), cornerRadius = CornerRadius(w * 0.02f))
            listOf(0.1f, 0.54f).forEach { x ->
                drawRoundRect(card, topLeft = Offset(w * x, size.height * 0.52f), size = Size(w * 0.36f, size.height * 0.26f), cornerRadius = CornerRadius(w * 0.03f))
            }
        }
        when (option) {
            Appearance.Light -> page(light = true)
            Appearance.Dark -> page(light = false)
            Appearance.System -> {
                page(light = true)
                // Dark on the lower-right half, split on the diagonal.
                val half = Path().apply {
                    moveTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                clipPath(half) { page(light = false) }
            }
        }
    }
}

/** Back Up Library and Restore From Backup: one file the reader keeps wherever they like. */
@Composable
private fun BackupSection(container: app.folio.AppContainer, onConfirm: (Confirm) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            val result = container.backup.export(uri)
            working = false
            val message = result.fold(
                { "Backed up ${it.books} ${if (it.books == 1) "book" else "books"} (${Formatter.formatShortFileSize(context, it.bytes)})." },
                { "Couldn't back up: ${it.message}" },
            )
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        onConfirm(
            Confirm(
                "Restore From Backup?",
                "Your library, places, highlights, notes, word list and settings on this phone are replaced by the backup's. Folio restarts when it's done.",
                "Restore",
            ) {
                working = true
                scope.launch {
                    container.backup.restore(uri, context).onFailure {
                        working = false
                        android.widget.Toast.makeText(context, it.message ?: "Couldn't restore this backup.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            },
        )
    }
    SectionTitle("Backup")
    Group {
        ActionRow(if (working) "Working…" else "Back Up Library…", color = Folio.colors.accent, enabled = !working) {
            exporter.launch("Folio backup ${java.time.LocalDate.now()}.folio")
        }
        Divider()
        ActionRow("Restore From Backup…", color = Folio.colors.accent, enabled = !working) {
            importer.launch(arrayOf("application/zip", "application/octet-stream"))
        }
    }
    Footnote("Saves your books, covers, places, highlights, notes, collections, word list, goals and settings to one file. Downloaded audiobooks aren't included.")
}
