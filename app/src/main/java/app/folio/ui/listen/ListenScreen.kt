package app.folio.ui.listen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.AppContainer
import app.folio.audio.AudioBookInfo
import app.folio.audio.AudioDownloads
import app.folio.audio.AudioPlayer
import app.folio.audio.DownloadStatus
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.folio.audio.LibriVoxFeed
import app.folio.audio.SleepTimer
import app.folio.data.catalog.Audiobook
import app.folio.data.user.EventType
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.BookCover
import app.folio.ui.icons.FolioIcons
import app.folio.ui.theme.Folio
import app.folio.ui.theme.SerifDisplay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class ListenViewModel(private val container: AppContainer, private val catalogId: Int) : ViewModel() {
    val info = MutableStateFlow<AudioBookInfo?>(null)
    val audiobook = MutableStateFlow<Audiobook?>(null)
    val error = MutableStateFlow<String?>(null)

    init { load() }

    fun load() = viewModelScope.launch {
        error.value = null
        val book = container.catalog.book(catalogId)
        val a = container.catalog.audiobookFor(catalogId) ?: run { error.value = "No recording found for this book."; return@launch }
        audiobook.value = a
        val rss = a.rssUrl ?: run { error.value = "This recording has no chapter list."; return@launch }
        runCatching { LibriVoxFeed.chapters(rss, container.audioCacheDir, a.id) }
            .onSuccess { chapters ->
                if (chapters.isEmpty()) error.value = "This recording has no chapters listed."
                else info.value = AudioBookInfo(a.id, catalogId, book?.title ?: a.title, book?.author ?: a.author, book?.coverUrl, chapters)
            }
            .onFailure {
                android.util.Log.w("Folio", "Chapter list failed for audiobook ${a.id}", it)
                error.value = "Couldn't load the chapters. Check your connection and try again."
            }
    }

    /** Listening counts as reading for recommendations. */
    fun recordListen() = viewModelScope.launch { container.books.record(EventType.OPENED, catalogId) }
}

@Composable
fun ListenScreen(catalogId: Int, navigator: Navigator) {
    val container = appContainer()
    val vm: ListenViewModel = viewModel(key = "listen-$catalogId") { ListenViewModel(container, catalogId) }
    val info by vm.info.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val audiobook by vm.audiobook.collectAsStateWithLifecycle()
    val player = container.audio
    val audio by player.state.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    val density = LocalDensity.current
    // Where the playback controls start, from the top of the screen: the cover wash ends there.
    var screenTop by remember { mutableFloatStateOf(0f) }
    var controlsTop by remember { mutableFloatStateOf(0f) }
    var textTop by remember { mutableFloatStateOf(0f) }

    Box(Modifier.fillMaxSize().background(Folio.colors.background).onGloballyPositioned { screenTop = it.positionInWindow().y }) {
    if (controlsTop > screenTop) {
        CoverWash(
            info?.coverUrl,
            textTop = with(density) { (textTop - screenTop).coerceAtLeast(0f).toDp() },
            modifier = Modifier.fillMaxWidth().height(with(density) { (controlsTop - screenTop).toDp() }),
        )
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Filled.KeyboardArrowDown, "Close player") { navigator.back() }
            Spacer(Modifier.weight(1f))
            val ready = info
            val a = audiobook
            if (ready != null && a?.rssUrl != null) {
                DownloadControl(ready, a.rssUrl, container.audioDownloads, player)
            }
        }

        val book = info
        if (book == null) {
            Spacer(Modifier.weight(1f))
            if (error == null) {
                CircularProgressIndicator(color = Folio.colors.accent)
                Spacer(Modifier.height(12.dp))
                Text("Loading chapters…", style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
            } else {
                Text(error!!, style = Folio.type.body, color = Folio.colors.label, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                Spacer(Modifier.height(16.dp))
                Text("Try Again", style = Folio.type.headline, color = Folio.colors.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.load() }.padding(12.dp))
                audiobook?.let { a ->
                    Text("Open on LibriVox", style = Folio.type.body, color = Folio.colors.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { uri.openUri(a.librivoxUrl) }.padding(12.dp))
                }
            }
            Spacer(Modifier.weight(1.3f))
            return@Column
        }

        val live = audio.book?.audiobookId == book.audiobookId
        val saved = remember(book.audiobookId, live) { player.savedPosition(book.audiobookId) }
        val index = if (live) audio.index else saved?.first?.coerceIn(0, book.chapters.lastIndex) ?: 0
        val chapter = book.chapters[index]
        val position = if (live) audio.positionMs else saved?.takeIf { it.first == index }?.second ?: 0L
        val duration = (if (live) audio.durationMs else 0L).takeIf { it > 0 } ?: (chapter.seconds * 1000L)
        val start = { vm.recordListen(); player.play(book) }

        // Cover
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 40.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
            BookCover(
                book.coverUrl,
                book.title,
                book.author,
                modifier = Modifier.fillMaxHeight().aspectRatio(0.68f, matchHeightConstraintsFirst = true).widthIn(max = 320.dp),
                elevation = 16.dp,
                corner = 8.dp,
            )
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp).onGloballyPositioned { textTop = it.positionInWindow().y }) {
            Text(book.title, style = Folio.type.title3.copy(fontFamily = SerifDisplay), color = Folio.colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(book.author, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, maxLines = 1)
            val downloads = container.audioDownloads
            val status by remember(book.audiobookId) { downloads.status(book.audiobookId, book.chapters) }
                .collectAsStateWithLifecycle(DownloadStatus(total = book.chapters.size))
            // A part finished downloading: play the rest of the queue from the phone.
            LaunchedEffect(status.downloaded.size) { player.refreshSources(book.audiobookId, keepCurrent = true) }
            downloadLine(status)?.let {
                Text(it, style = Folio.type.footnote, color = Folio.colors.accent, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                chapter.title,
                style = Folio.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = Folio.colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Chapter ${index + 1} of ${book.chapters.size} · ${bookLeft(book, index, position)} left",
                style = Folio.type.footnote,
                color = Folio.colors.secondaryLabel,
            )

            // Scrubber: moves freely while dragged, seeks on release.
            var dragging by remember { mutableStateOf<Float?>(null) }
            val fraction = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            Slider(
                value = fraction,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    val target = ((dragging ?: 0f) * duration).toLong()
                    dragging = null
                    if (live) player.seekTo(target) else { vm.recordListen(); player.play(book, index, target) }
                },
                colors = SliderDefaults.colors(
                    thumbColor = Folio.colors.label,
                    activeTrackColor = Folio.colors.label,
                    inactiveTrackColor = Folio.colors.label.copy(alpha = 0.18f),
                ),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Position in chapter" },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(clock((fraction * duration).toLong()), style = Folio.type.caption, color = Folio.colors.secondaryLabel)
                Spacer(Modifier.weight(1f))
                Text("-" + clock(duration - (fraction * duration).toLong()), style = Folio.type.caption, color = Folio.colors.secondaryLabel)
            }
            audio.error?.takeIf { live }?.let {
                Text(it, style = Folio.type.footnote, color = Color(0xFFFF453A), modifier = Modifier.padding(top = 4.dp))
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).onGloballyPositioned { controlsTop = it.positionInWindow().y },
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(FolioIcons.PreviousTrack, "Previous chapter", 26) { if (live) player.previous() else player.play(book, (index - 1).coerceAtLeast(0), 0) }
            SkipButton(FolioIcons.Rewind, "15", "Back 15 seconds") { if (live) player.back() else start() }
            Box(
                Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(Folio.colors.label)
                    .clickable(role = Role.Button) { if (live) player.toggle() else start() }
                    .semantics { contentDescription = if (live && audio.playing) "Pause" else "Play" },
                contentAlignment = Alignment.Center,
            ) {
                if (live && audio.buffering && audio.playing.not()) {
                    CircularProgressIndicator(color = Folio.colors.background, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                } else {
                    Icon(
                        if (live && audio.playing) FolioIcons.Pause else FolioIcons.Play,
                        contentDescription = null,
                        tint = Folio.colors.background,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            SkipButton(FolioIcons.Forward, "30", "Forward 30 seconds") { if (live) player.forward() else start() }
            ControlButton(FolioIcons.NextTrack, "Next chapter", 26) { if (live) player.next() else player.play(book, (index + 1).coerceAtMost(book.chapters.lastIndex), 0) }
        }

        Spacer(Modifier.height(12.dp))
        var chaptersOpen by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            SpeedMenu(audio.speed, player::setSpeed)
            Spacer(Modifier.weight(1f))
            SleepMenu(audio.sleep, player::setSleep)
            Spacer(Modifier.weight(1f))
            ToolButton("Chapters", "Chapters", icon = Icons.AutoMirrored.Filled.List) { chaptersOpen = true }
        }
        val savedHere by remember(book.audiobookId) { container.audioDownloads.status(book.audiobookId, book.chapters) }
            .collectAsStateWithLifecycle(DownloadStatus(total = book.chapters.size))
        Text(
            "Read by LibriVox volunteers · public domain · " +
                if (savedHere.complete) "saved on this phone" else "streams from the Internet Archive",
            style = Folio.type.caption,
            color = Folio.colors.tertiaryLabel,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
        )

        if (chaptersOpen) {
            ChapterSheet(book, index, savedHere.downloaded, onPick = { i -> chaptersOpen = false; vm.recordListen(); if (live) player.goToChapter(i) else player.play(book, i, 0) }, onDismiss = { chaptersOpen = false })
        }
    }
    }
}

/** The line under the author while a download is queued, running or done. */
private fun downloadLine(s: DownloadStatus): String? = when {
    s.complete -> "Downloaded · plays offline"
    s.running -> "Downloading part ${(s.downloaded.size + 1).coerceAtMost(s.total)} of ${s.total} · ${(s.fraction * 100).toInt()}%"
    s.waiting -> "Download queued · starts when the network allows"
    s.failed -> "Download stopped. Tap the download button to try again."
    s.downloaded.isNotEmpty() -> "${s.downloaded.size} of ${s.total} parts downloaded"
    else -> null
}

/** "1 part", "12 parts", or "3 of 12 parts" when some are already saved. */
private fun partsLine(left: Int, total: Int) = when {
    total == 1 -> "1 part"
    left == total -> "$total parts"
    else -> "$left of $total parts"
}

private fun megabytes(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${(bytes / 1_000_000).coerceAtLeast(1)} MB"

/**
 * The download button in the player's top bar: a download arrow, a progress ring while
 * downloading (tap to cancel), or a tick once the whole recording is on the phone (tap to remove).
 */
@Composable
private fun DownloadControl(book: AudioBookInfo, rssUrl: String, downloads: AudioDownloads, player: AudioPlayer) {
    // Settings → Audiobooks and Storage → Download on Wi-Fi Only.
    val wifiOnlyDefault by appContainer().settings.wifiOnly.collectAsStateWithLifecycle()
    val status by remember(book.audiobookId) { downloads.status(book.audiobookId, book.chapters) }
        .collectAsStateWithLifecycle(DownloadStatus(total = book.chapters.size))
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Ask once for notifications so the download's progress shows; it runs either way.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val busy = status.running || status.waiting
    Box {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Folio.colors.card)
                .clickable(role = Role.Button) { if (busy || status.complete) menu = true else confirm = true }
                .semantics {
                    contentDescription = when {
                        status.complete -> "Downloaded. Remove download"
                        busy -> "Downloading, ${(status.fraction * 100).toInt()} percent. Cancel download"
                        else -> "Download for offline listening"
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when {
                status.complete -> Icon(FolioIcons.Downloaded, contentDescription = null, tint = Folio.colors.accent, modifier = Modifier.size(24.dp))
                busy -> {
                    CircularProgressIndicator(
                        progress = { status.fraction.coerceAtLeast(0.02f) },
                        color = Folio.colors.accent,
                        trackColor = Folio.colors.label.copy(alpha = 0.15f),
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(26.dp),
                    )
                    Box(Modifier.size(8.dp).background(Folio.colors.accent))
                }
                else -> Icon(FolioIcons.Download, contentDescription = null, tint = Folio.colors.label, modifier = Modifier.size(22.dp))
            }
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            if (busy) {
                DropdownMenuItem(text = { Text("Pause Download") }, onClick = { menu = false; downloads.cancel(book.audiobookId) })
            }
            if (status.downloaded.isNotEmpty() || busy) {
                DropdownMenuItem(
                    text = { Text("Remove Download (${megabytes(status.bytesOnPhone)})", color = Color(0xFFFF453A)) },
                    onClick = {
                        menu = false
                        downloads.remove(book.audiobookId)
                        player.refreshSources(book.audiobookId, keepCurrent = false)
                    },
                )
            }
        }
    }

    if (confirm) {
        var wifiOnly by remember { mutableStateOf(wifiOnlyDefault) }
        val left = book.chapters.filterIndexed { i, _ -> i !in status.downloaded }
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Folio.colors.groupedBackground,
            title = { Text("Download for offline listening?", style = Folio.type.headline, color = Folio.colors.label) },
            text = {
                Column {
                    Text(
                        partsLine(left.size, book.chapters.size) + ", about ${megabytes(AudioDownloads.estimateBytes(left))}. " +
                            "It keeps going if you leave the app.",
                        style = Folio.type.body,
                        color = Folio.colors.secondaryLabel,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Only over Wi-Fi", style = Folio.type.body, color = Folio.colors.label, modifier = Modifier.weight(1f))
                        Switch(
                            checked = wifiOnly,
                            onCheckedChange = { wifiOnly = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF34C759), checkedThumbColor = Color.White),
                        )
                    }
                }
            },
            confirmButton = {
                Text(
                    "Download",
                    style = Folio.type.headline,
                    color = Folio.colors.accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        confirm = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        downloads.start(book.audiobookId, book.title, rssUrl, wifiOnly)
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            },
            dismissButton = {
                Text(
                    "Cancel",
                    style = Folio.type.body,
                    color = Folio.colors.accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { confirm = false }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            },
        )
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private fun bookLeft(book: AudioBookInfo, index: Int, positionMs: Long): String {
    val seconds = book.chapters.drop(index).sumOf { it.seconds } - positionMs / 1000
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    return if (h > 0) "$h h $m min" else "$m min"
}

@Composable
private fun RoundButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Folio.colors.card).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Folio.colors.label, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun ControlButton(icon: ImageVector, description: String, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Folio.colors.label, modifier = Modifier.size(size.dp)) }
}

/** A circular arrow with the number of seconds inside, like a podcast player. */
@Composable
private fun SkipButton(icon: ImageVector, seconds: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(56.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Folio.colors.label, modifier = Modifier.size(40.dp))
        Text(seconds, color = Folio.colors.label, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun ToolButton(label: String, description: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Folio.colors.card).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }.padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            Icon(it, contentDescription = null, tint = Folio.colors.label, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = Folio.type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Folio.colors.label)
    }
}

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private fun speedLabel(s: Float) = (if (s % 1f == 0f) s.toInt().toString() else s.toString().trimEnd('0')) + "×"

@Composable
private fun SpeedMenu(speed: Float, onSpeed: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(speedLabel(speed), "Playback speed ${speedLabel(speed)}") { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            SPEEDS.forEach { s ->
                DropdownMenuItem(text = { Text((if (s == speed) "✓  " else "     ") + speedLabel(s)) }, onClick = { open = false; onSpeed(s) })
            }
        }
    }
}

@Composable
private fun SleepMenu(sleep: SleepTimer?, onSleep: (Int?, Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = when (sleep) {
        null -> "Sleep"
        SleepTimer.EndOfChapter -> "End of chapter"
        is SleepTimer.At -> "${((sleep.endsAt - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} min"
    }
    Box {
        ToolButton(label, "Sleep timer: $label", icon = FolioIcons.Moon) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Off") }, onClick = { open = false; onSleep(null, false) })
            listOf(15, 30, 45, 60).forEach { m ->
                DropdownMenuItem(text = { Text(if (m == 60) "1 hour" else "$m minutes") }, onClick = { open = false; onSleep(m, false) })
            }
            DropdownMenuItem(text = { Text("End of chapter") }, onClick = { open = false; onSleep(null, true) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterSheet(book: AudioBookInfo, current: Int, saved: Set<Int>, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 20.dp)) {
            Text("Chapters", style = Folio.type.headline, color = Folio.colors.label)
            Spacer(Modifier.height(8.dp))
            val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0))
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(book.chapters) { i, ch ->
                    val isCurrent = i == current
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(i) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}", style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, modifier = Modifier.width(36.dp))
                        Text(
                            ch.title,
                            style = Folio.type.body.copy(fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal),
                            color = if (isCurrent) Folio.colors.accent else Folio.colors.label,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (i in saved) {
                            Icon(FolioIcons.Downloaded, contentDescription = "Downloaded", tint = Folio.colors.secondaryLabel, modifier = Modifier.padding(start = 12.dp).size(16.dp))
                        }
                        if (ch.seconds > 0) Text(clock(ch.seconds * 1000L), style = Folio.type.subheadline, color = Folio.colors.secondaryLabel, modifier = Modifier.padding(start = 8.dp))
                    }
                    Box(Modifier.fillMaxWidth().padding(start = 36.dp).height(0.5.dp).background(Folio.colors.separator))
                }
            }
        }
    }
}

/** The bar above the tabs while a book is loaded: cover, chapter, play/pause. Tap for the full player. */
@Composable
fun MiniPlayer(player: AudioPlayer, onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val audio by player.state.collectAsStateWithLifecycle()
    val book = audio.book ?: return
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { book.catalogId?.let(onOpen) }
            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book.coverUrl, book.title, book.author, Modifier.width(34.dp).aspectRatio(0.68f), elevation = 2.dp, corner = 3.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, style = Folio.type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Folio.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(audio.chapter?.title.orEmpty(), style = Folio.type.caption, color = Folio.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { player.toggle() }
                .semantics { contentDescription = if (audio.playing) "Pause" else "Play" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (audio.playing) FolioIcons.Pause else FolioIcons.Play, contentDescription = null, tint = Folio.colors.label, modifier = Modifier.size(22.dp))
        }
        SkipButtonSmall { player.forward() }
    }
}

@Composable
private fun SkipButtonSmall(onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Forward 30 seconds" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(FolioIcons.Forward, contentDescription = null, tint = Folio.colors.label, modifier = Modifier.size(28.dp))
        Text("30", color = Folio.colors.label, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
    }
}
