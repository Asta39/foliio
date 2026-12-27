package app.folio.reader

import app.folio.goals.GoalMoment
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.semantics.liveRegion
import android.app.Application
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.platform.LocalWindowInfo
import org.readium.navigator.web.fixedlayout.preferences.FixedWebPreferences
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import org.readium.navigator.common.OverflowController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.components.BookCover
import app.folio.ui.components.sharedBook
import app.folio.ui.theme.Folio
import app.folio.ui.theme.SerifDisplay
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import org.readium.navigator.common.InputListener
import org.readium.navigator.common.TapContext
import org.readium.navigator.common.TapEvent
import org.readium.navigator.common.defaultInputListener
import org.readium.navigator.web.reflowable.ReflowableWebRendition
import org.readium.navigator.web.fixedlayout.FixedWebDecorationLocation
import org.readium.navigator.web.fixedlayout.FixedWebGoLocation
import org.readium.navigator.web.fixedlayout.FixedWebLocation
import org.readium.navigator.web.fixedlayout.FixedWebRendition
import kotlin.math.roundToInt
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import app.folio.data.user.Highlight
import app.folio.ui.icons.FolioIcons
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject
import org.readium.navigator.common.Decoration
import org.readium.navigator.common.DecorationListener
import org.readium.navigator.web.reflowable.ReflowableWebDecorationLocation
import org.readium.navigator.web.reflowable.ReflowableWebGoLocation
import org.readium.r2.shared.publication.Locator

@Composable
fun ReaderScreen(libraryBookId: Long, sharedKey: String, cover: String?, navigator: Navigator) {
    val container = appContainer()
    val application = LocalContext.current.applicationContext as Application
    val vm: ReaderViewModel = viewModel(key = "reader-$libraryBookId") { ReaderViewModel(application, container, libraryBookId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val appearance by vm.appearance.collectAsStateWithLifecycle()
    val ownAppearance by vm.ownAppearance.collectAsStateWithLifecycle()
    /** PDFs only: the page's text reflowed in the reader's theme instead of the printed page. */
    var pdfTextMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var showAppearance by remember { mutableStateOf(false) }
    var pdfShown by remember { mutableStateOf(false) }
    var pdfPage by remember { mutableIntStateOf(0) }
    var showContents by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var showResults by remember { mutableStateOf(false) }
    val contents by vm.contents.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val highlights by vm.highlights.collectAsStateWithLifecycle()
    /** The highlight whose sheet is open, and whether to start typing a note in it. */
    var openHighlight by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    /** The selected word or phrase shown in the Look Up sheet. */
    var lookUp by remember { mutableStateOf<String?>(null) }
    val readAloud by vm.readAloud.collectAsStateWithLifecycle()
    val options by container.readerOptions.collectAsStateWithLifecycle()
    val timeLeft by vm.timeLeftInChapter.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Settings → Reading → Keep Screen On, for as long as the book is open.
    val rootView = LocalView.current
    DisposableEffect(rootView, options.keepScreenOn) {
        rootView.keepScreenOn = options.keepScreenOn
        onDispose { rootView.keepScreenOn = false }
    }
    val scope = rememberCoroutineScope()
    val pdfDocument = (state as? ReaderUiState.PdfReady)?.document
    val pdfList = remember(pdfDocument) { LazyListState((state as? ReaderUiState.PdfReady)?.startPage ?: 0) }
    BackHandler(enabled = searching) { searching = false; showResults = false; vm.endSearch() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.resume() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.pause() }
    val systemDark = Folio.isDark
    val shown = appearance.resolved(systemDark)
    LaunchedEffect(systemDark) { vm.applyPreferences() }
    ImmersiveSystemBars(hidden = !chromeVisible, darkContent = !shown.theme.isDark)

    val pageColor = Color(shown.theme.background)
    // A page curl copies the screen, so the controls go first, at once rather than fading, so
    // no trace of them is caught in the copy. A tap still fades them as usual.
    var chromeCut by remember { mutableStateOf(false) }
    val chromeExit = if (chromeCut) ExitTransition.None else fadeOut()
    LaunchedEffect(chromeVisible) { if (chromeVisible) chromeCut = false }
    val hideChromeForTurn: suspend () -> Unit = {
        if (chromeVisible) {
            chromeCut = true
            chromeVisible = false
            withFrameNanos { } // recomposed without them
            withFrameNanos { } // and drawn
        }
    }
    val inkColor = Color(shown.theme.text)

    Box(
        Modifier
            .fillMaxSize()
            .sharedBook(sharedKey, SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop))
            .background(pageColor),
    ) {
        when (val s = state) {
            is ReaderUiState.Ready -> Rendition(
                s,
                highlights = highlights,
                searchHit = search.current?.locator,
                speaking = readAloud?.sentence,
                speakingMark = readAloud?.mark,
                turns = PageTurns(
                    curl = appearance.curl && !appearance.scroll,
                    paper = pageColor,
                    hideChrome = hideChromeForTurn,
                    scroll = appearance.scroll,
                    eitherSideForward = options.tapEitherSideForward,
                    volumeKeys = options.volumeKeys && readAloud == null,
                ),
                onToggleChrome = { chromeVisible = !chromeVisible },
                onLocation = vm::onLocation,
                onSelection = { action, text, locator ->
                    when (action) {
                        SelectionAction.Highlight -> vm.addHighlight(locator, text)
                        SelectionAction.Note -> vm.addHighlight(locator, text) { id -> openHighlight = id to true }
                        SelectionAction.LookUp -> lookUp = text
                        SelectionAction.Copy -> copyText(context, text)
                        SelectionAction.Share -> shareText(context, text)
                    }
                },
                onHighlightTapped = { openHighlight = it to false },
            )
            is ReaderUiState.FixedReady -> FixedRendition(
                s,
                highlights = highlights,
                searchHit = search.current?.locator,
                background = pageColor,
                turns = PageTurns(
                    curl = appearance.curl,
                    paper = pageColor,
                    hideChrome = hideChromeForTurn,
                    eitherSideForward = options.tapEitherSideForward,
                    volumeKeys = options.volumeKeys,
                ),
                onToggleChrome = { chromeVisible = !chromeVisible },
                onLocation = vm::onFixedLocation,
                onSelection = { action, text, locator ->
                    when (action) {
                        SelectionAction.Highlight -> vm.addHighlight(locator, text)
                        SelectionAction.Note -> vm.addHighlight(locator, text) { id -> openHighlight = id to true }
                        SelectionAction.LookUp -> lookUp = text
                        SelectionAction.Copy -> copyText(context, text)
                        SelectionAction.Share -> shareText(context, text)
                    }
                },
                onHighlightTapped = { openHighlight = it to false },
            )
            is ReaderUiState.Failed -> Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.message, color = inkColor, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Text("Close", color = Folio.colors.accent, modifier = Modifier.clickable { navigator.back() }.padding(12.dp))
            }
            is ReaderUiState.PdfReady -> if (pdfTextMode && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                LaunchedEffect(Unit) { pdfShown = true }
                PdfTextPages(
                    document = s.document,
                    startPage = pdfPage,
                    theme = shown.theme,
                    font = appearance.font,
                    fontScale = appearance.fontScale,
                    onPageChanged = { pdfPage = it; vm.onPdfPage(it) },
                    onToggleChrome = { chromeVisible = !chromeVisible },
                )
            } else PdfPages(
                document = s.document,
                listState = pdfList,
                startPage = s.startPage,
                highlight = search.current?.pdf,
                marks = remember(highlights) { pdfMarks(highlights) },
                // Pages stay white like paper; the gaps between them follow the theme.
                background = if (shown.theme.isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA), // same as pdfGap below
                onToggleChrome = { chromeVisible = !chromeVisible },
                onPageChanged = { pdfPage = it },
                onSettledPage = vm::onPdfPage,
                onFirstPageShown = { pdfShown = true },
                onHighlightTapped = { openHighlight = it to false },
                onSelectionAction = { action, selection ->
                    when (action) {
                        SelectionAction.Highlight -> vm.addPdfHighlight(selection)
                        SelectionAction.Note -> vm.addPdfHighlight(selection) { id -> openHighlight = id to true }
                        SelectionAction.LookUp -> lookUp = selection.text
                        SelectionAction.Copy -> copyText(context, selection.text)
                        SelectionAction.Share -> shareText(context, selection.text)
                    }
                },
            )
            is ReaderUiState.Loading -> Unit
        }

        // The cover fills the screen while the book opens, so it reads as the cover growing into
        // the page. It stays on top until the page has actually been laid out (the first location
        // arrives), then fades: fading it as soon as the page exists leaves a blank frame.
        val coverBook = when (val s = state) {
            is ReaderUiState.Loading -> s.book
            is ReaderUiState.Ready -> s.book
            is ReaderUiState.FixedReady -> s.book
            is ReaderUiState.PdfReady -> s.book
            is ReaderUiState.Failed -> null
        }
        val pageShown = when (val s = state) {
            is ReaderUiState.Ready -> s.rendition.controller?.location != null
            is ReaderUiState.FixedReady -> s.rendition.controller?.location != null
            is ReaderUiState.PdfReady -> pdfShown
            else -> false
        }
        AnimatedVisibility(
            visible = state !is ReaderUiState.Failed && !pageShown,
            enter = EnterTransition.None,
            exit = fadeOut(tween(300)),
        ) {
            val model = coverBook?.coverPath ?: cover
            if (model != null || coverBook != null) {
                BookCover(model, coverBook?.title.orEmpty(), coverBook?.author.orEmpty(), Modifier.fillMaxSize(), elevation = 0.dp, corner = 0.dp)
            }
        }

        val ready = state as? ReaderUiState.Ready
        val fixed = state as? ReaderUiState.FixedReady
        val pdf = state as? ReaderUiState.PdfReady
        val opened = ready != null || fixed != null || pdf != null
        val isPdf = pdf != null || coverBook?.isPdf == true
        // PDF pages are white whatever the theme, so the controls need their own backing to stay legible.
        val pdfGap = if (shown.theme.isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA)
        // In Scroll mode the text runs up behind the controls, so they need a backing of their own.
        val chromeBacking = if (isPdf) Modifier.background(pdfGap.copy(alpha = 0.94f)) else Modifier.background(pageColor)
        val epubLocation = ready?.rendition?.controller?.location
        val fixedLocation = fixed?.rendition?.controller?.location
        val epubLocator = epubLocation?.toLocator() ?: fixedLocation?.toLocator()
        val epubProgression = epubLocation?.totalProgression?.value ?: fixedLocation?.totalProgression?.value ?: 0.0
        // Bookmarks on the page now: the PDF page, or any EPUB place inside the visible text.
        val bookmarksHere = when {
            pdf != null -> bookmarks.filter { runCatching { JSONObject(it.locatorJson).optInt("page", -1) }.getOrNull() == pdfPage }
            epubLocation != null -> {
                val viewport = ready.rendition.controller?.viewport
                bookmarks.filter { b ->
                    val loc = runCatching { Locator.fromJSON(JSONObject(b.locatorJson)) }.getOrNull() ?: return@filter false
                    val range = viewport?.progressions?.entries?.firstOrNull { it.key.toString() == loc.href.toString() }?.value
                    val p = loc.locations.progression ?: return@filter false
                    range != null && p >= range.start.value - 0.0001 && p <= range.endInclusive.value + 0.0001
                }
            }
            // A fixed-layout page is a whole file: a bookmark is on it when it points at that file.
            fixedLocation != null -> bookmarks.filter { b ->
                runCatching { Locator.fromJSON(JSONObject(b.locatorJson)) }.getOrNull()?.href?.toString() == fixedLocation.href.toString()
            }
            else -> emptyList()
        }
        // A ribbon in the corner, like a real bookmark, while the controls are hidden (the
        // bookmark button shows it otherwise, and the ribbon would sit under the status bar).
        if (bookmarksHere.isNotEmpty() && !chromeVisible) {
            Icon(
                FolioIcons.BookmarkFilled,
                contentDescription = "This page is bookmarked",
                tint = Folio.colors.accent,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 22.dp).size(width = 22.dp, height = 34.dp),
            )
        }
        if (searching && showResults) {
            val resultsBackground = if (isPdf) pdfGap else pageColor
            // Covers the page from the very top, so no text shows above the list or around the bar.
            Box(Modifier.fillMaxSize().background(resultsBackground)) {
                PdfSearchResults(
                    search = search,
                    ink = inkColor,
                    background = resultsBackground,
                    onPick = { vm.selectResult(it); showResults = false },
                    modifier = Modifier.padding(top = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() } + 52.dp),
                )
            }
        }
        AnimatedVisibility(chromeVisible && searching, enter = fadeIn(), exit = chromeExit, modifier = Modifier.align(Alignment.TopCenter)) {
            PdfSearchBar(
                query = search.query,
                placeholder = if (isPdf) "Search this PDF" else "Search this book",
                onQuery = { vm.search(it); showResults = true },
                onFocus = { showResults = true },
                onDone = { searching = false; showResults = false; vm.endSearch() },
                ink = inkColor,
                field = inkColor.copy(alpha = 0.1f),
                modifier = Modifier.then(chromeBacking).statusBarsPadding(),
            )
        }
        AnimatedVisibility(chromeVisible && !searching, enter = fadeIn(), exit = chromeExit, modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth().then(chromeBacking).statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChromeButton(onClick = { navigator.back() }, description = "Close book", page = pageColor, ink = inkColor) {
                    Icon(Icons.Filled.Close, contentDescription = null, tint = inkColor, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                ChromeButton(onClick = { showContents = true }, description = "Contents", page = pageColor, ink = inkColor) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = inkColor, modifier = Modifier.size(20.dp))
                }
                Text(
                    ready?.book?.title ?: fixed?.book?.title ?: pdf?.book?.title ?: "",
                    color = inkColor.copy(alpha = 0.6f),
                    style = Folio.type.footnote,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                if (opened && vm.canReadAloud) {
                    ChromeButton(onClick = vm::startReadAloud, description = "Read aloud", page = pageColor, ink = inkColor) {
                        Icon(FolioIcons.Speaker, contentDescription = null, tint = if (readAloud != null) Folio.colors.accent else inkColor, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                if (opened && vm.canSearch) {
                    ChromeButton(onClick = { searching = true; showResults = true }, description = "Search this book", page = pageColor, ink = inkColor) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = inkColor, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                if (opened) {
                    val marked = bookmarksHere.isNotEmpty()
                    ChromeButton(
                        onClick = { vm.toggleBookmark(bookmarksHere, epubLocator, epubProgression, if (pdf != null) pdfPage else null) },
                        description = if (marked) "Remove bookmark" else "Bookmark this page",
                        page = pageColor,
                        ink = inkColor,
                    ) {
                        Icon(
                            if (marked) FolioIcons.BookmarkFilled else FolioIcons.Bookmark,
                            contentDescription = null,
                            tint = if (marked) Folio.colors.accent else inkColor,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                // PDFs: switch between the pages as printed and their text, reflowed to fit.
                if (isPdf && opened && app.folio.data.books.PdfDocument.canSelect) {
                    ChromeButton(
                        onClick = { pdfTextMode = !pdfTextMode },
                        description = if (pdfTextMode) "Show pages" else "Show as text",
                        page = pageColor,
                        ink = inkColor,
                    ) {
                        Text(if (pdfTextMode) "Pg" else "Tt", color = if (pdfTextMode) Folio.colors.accent else inkColor, fontFamily = SerifDisplay, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                }
                // Fixed-layout pages keep the publisher's type, so there's nothing to adjust.
                if (!isPdf && fixed == null) {
                    ChromeButton(onClick = { showAppearance = true }, description = "Text and appearance", page = pageColor, ink = inkColor) {
                        Text("Aa", color = inkColor, fontFamily = SerifDisplay, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
            }
        }

        readAloud?.let { r ->
            ReadAloudBar(
                state = r,
                ink = inkColor,
                page = pageColor,
                onToggle = vm::toggleReadAloud,
                onPrevious = vm::previousSentence,
                onNext = vm::nextSentence,
                onSpeed = vm::cycleReadAloudSpeed,
                onClose = vm::stopReadAloud,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp),
            )
        }

        val stepping = searching && !showResults && search.current != null
        if (stepping) {
            ResultStepper(
                search = search,
                ink = inkColor,
                backing = pdfGap.copy(alpha = 0.94f),
                onStep = vm::selectResult,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp),
            )
        }
        AnimatedVisibility(chromeVisible && !stepping && opened, enter = fadeIn(), exit = chromeExit, modifier = Modifier.align(Alignment.BottomCenter)) {
            val progress = epubProgression
            val left = timeLeft?.takeIf { options.showTimeLeft && ready != null }?.let {
                " · " + if (it <= 1) "1 min left in chapter" else "$it min left in chapter"
            }.orEmpty()
            // In Scroll mode the text runs on behind the progress line, so a band of page colour
            // fades in above it and covers it down to the screen's edge, like the top controls.
            Box(
                Modifier
                    .then(if (isPdf) Modifier else Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to pageColor.copy(alpha = 0f), 0.42f to pageColor, 1f to pageColor))),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    if (pdf != null) "${pdfPage + 1} of ${pdf.document.pageCount}" else "${(progress * 100).roundToInt()}%$left",
                    color = inkColor.copy(alpha = 0.6f),
                    style = Folio.type.footnote,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(top = if (isPdf) 0.dp else 40.dp, bottom = 12.dp)
                        .then(if (isPdf) Modifier.clip(CircleShape).background(pdfGap.copy(alpha = 0.94f)).padding(horizontal = 14.dp, vertical = 6.dp) else Modifier),
                )
            }
        }

        // Settings → Reading → Show Time and Battery: in the top margin while the controls are away.
        if (options.showClock && opened && !chromeVisible && !searching) {
            ReadingClock(
                ink = inkColor.copy(alpha = 0.5f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
                    .padding(top = 14.dp)
                    .then(if (isPdf) Modifier.clip(CircleShape).background(pdfGap.copy(alpha = 0.94f)).padding(horizontal = 12.dp, vertical = 4.dp) else Modifier),
            )
        }

        // A met goal or a record, said once and quietly: a small note and a light tap, no confetti.
        var goalNote by remember { mutableStateOf<String?>(null) }
        var lastNote by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            container.goals.moments.collect { moment ->
                lastNote = when (moment) {
                    is GoalMoment.DailyGoal -> when {
                        moment.record -> "New record: ${moment.streak} days in a row"
                        moment.streak > 1 -> "Daily goal met · ${moment.streak}-day streak"
                        else -> "Daily goal met"
                    }
                    is GoalMoment.YearGoal -> "${moment.books} books in ${moment.year} · goal reached"
                }
                goalNote = lastNote
                rootView.performHapticFeedback(
                    if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.CONTEXT_CLICK,
                )
                delay(4_000)
                goalNote = null
            }
        }
        AnimatedVisibility(
            goalNote != null,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Text(
                lastNote,
                color = pageColor,
                style = Folio.type.footnote.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = if (chromeVisible) 60.dp else 12.dp)
                    .clip(CircleShape)
                    .background(inkColor.copy(alpha = 0.88f))
                    .padding(horizontal = 16.dp, vertical = 9.dp)
                    .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
            )
        }
    }

    // Volume buttons in a PDF scroll a page at a time (EPUBs turn in TurnablePages).
    val pdfCount = pdfDocument?.pageCount ?: 0
    DisposableEffect(pdfDocument, options.volumeKeys) {
        val keys: ((Boolean) -> Boolean)? = if (pdfDocument != null && options.volumeKeys) { forward ->
            scope.launch {
                val next = (pdfList.firstVisibleItemIndex + if (forward) 1 else -1).coerceIn(0, (pdfCount - 1).coerceAtLeast(0))
                pdfList.animateScrollToItem(next)
            }
            true
        } else null
        if (keys != null) container.pageKeys = keys
        onDispose { if (keys != null && container.pageKeys === keys) container.pageKeys = null }
    }

    if (showContents) {
        ContentsSheet(
            entries = contents,
            document = pdfDocument,
            currentPage = pdfPage,
            currentHref = ((state as? ReaderUiState.Ready)?.rendition?.controller?.location?.href
                ?: (state as? ReaderUiState.FixedReady)?.rendition?.controller?.location?.href)?.toString(),
            bookmarks = bookmarks,
            highlights = highlights,
            bookTitle = vm.book?.title.orEmpty(),
            bookAuthor = vm.book?.author,
            onPick = { entry ->
                showContents = false
                scope.launch {
                    entry.page?.let { pdfList.scrollToItem(it) }
                    entry.link?.let { link ->
                        (state as? ReaderUiState.Ready)?.rendition?.controller?.goTo(link.url())
                        (state as? ReaderUiState.FixedReady)?.rendition?.controller?.goTo(link.url())
                    }
                }
            },
            onPickBookmark = { b ->
                showContents = false
                scope.launch { goToSaved(state, pdfList, b.locatorJson) }
            },
            onDeleteBookmark = { vm.deleteBookmark(it) },
            onPickHighlight = { h ->
                showContents = false
                scope.launch { goToSaved(state, pdfList, h.locatorJson) }
            },
            onDismiss = { showContents = false },
        )
    }

    // A search hit in an EPUB: turn to its page. (PDF pages scroll themselves; see PdfPages.)
    val hitLocator = search.current?.locator
    LaunchedEffect(hitLocator) {
        hitLocator?.let {
            (state as? ReaderUiState.Ready)?.rendition?.controller?.goTo(ReflowableWebGoLocation(it))
            (state as? ReaderUiState.FixedReady)?.rendition?.controller?.goTo(FixedWebGoLocation(it))
        }
    }

    lookUp?.let { LookUpSheet(it, onDismiss = { lookUp = null }, onFound = vm::saveWord) }
    openHighlight?.let { (id, editNote) ->
        val h = highlights.firstOrNull { it.id == id }
        if (h != null) {
            HighlightSheet(
                highlight = h,
                editNote = editNote,
                onColor = { vm.setColor(h.id, it) },
                onNote = { vm.setNote(h.id, it) },
                onDelete = { vm.deleteHighlight(h.id); openHighlight = null },
                onDismiss = { openHighlight = null },
            )
        }
    }

    if (showAppearance) {
        AppearanceSheet(
            appearance,
            onChange = vm::updateAppearance,
            ownAppearance = ownAppearance,
            onOwnAppearance = vm::setOwnAppearance,
            onDismiss = { showAppearance = false },
        )
    }
}

/** Goes to a saved place: {"page": n} in a PDF, a Readium Locator in an EPUB. */
private suspend fun goToSaved(state: ReaderUiState, pdfList: LazyListState, json: String) {
    when (state) {
        is ReaderUiState.PdfReady -> runCatching { JSONObject(json).getInt("page") }.getOrNull()?.let { pdfList.scrollToItem(it) }
        is ReaderUiState.Ready -> runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()?.let {
            state.rendition.controller?.goTo(ReflowableWebGoLocation(it))
        }
        is ReaderUiState.FixedReady -> runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()?.let {
            state.rendition.controller?.goTo(FixedWebGoLocation(it))
        }
        else -> Unit
    }
}

enum class SelectionAction(val label: String) { Highlight("Highlight"), Note("Note"), LookUp("Look Up"), Copy("Copy"), Share("Share") }

@OptIn(FlowPreview::class)
@Composable
private fun Rendition(
    ready: ReaderUiState.Ready,
    highlights: List<Highlight>,
    searchHit: Locator?,
    speaking: Locator?,
    speakingMark: Locator?,
    turns: PageTurns,
    onToggleChrome: () -> Unit,
    onLocation: (org.readium.navigator.web.reflowable.ReflowableWebLocation) -> Unit,
    onSelection: (SelectionAction, String, Locator) -> Unit,
    onHighlightTapped: (Long) -> Unit,
) {
    val controller = ready.rendition.controller
    val scope = rememberCoroutineScope()

    // Selecting text offers Highlight, Note, Copy and Share in the floating toolbar.
    val selectionCallback = remember(controller) {
        controller?.let { c ->
            selectionActionMode(scope, { c.currentSelection()?.let { it.text to it.location.toLocator() } }, c::clearSelection, onSelection)
        }
    }

    // Highlights, plus the current search hit, drawn into the page.
    LaunchedEffect(controller, highlights, searchHit, speakingMark) {
        if (controller == null) return@LaunchedEffect
        val marks = highlights.mapNotNull { h ->
            val loc = runCatching { Locator.fromJSON(JSONObject(h.locatorJson)) }.getOrNull() ?: return@mapNotNull null
            ReflowableWebDecorationLocation(loc)?.let { Decoration(Decoration.Id("h${h.id}"), it, Decoration.Style.Highlight(tint = h.color)) }
        }.toPersistentList()
        val hit = searchHit?.let { ReflowableWebDecorationLocation(it) }
            ?.let { persistentListOf(Decoration(Decoration.Id("search"), it, Decoration.Style.Highlight(tint = 0xFFFF9F0A.toInt(), isActive = true))) }
            ?: persistentListOf()
        // The sentence being read aloud: a soft wash, like Apple's spoken-content highlight.
        val voice = speakingMark?.let { ReflowableWebDecorationLocation(it) }
            ?.let { persistentListOf(Decoration(Decoration.Id("tts"), it, Decoration.Style.Highlight(tint = 0xFF64A8FF.toInt()))) }
            ?: persistentListOf()
        controller.decorations = persistentMapOf("highlights" to marks, "search" to hit, "tts" to voice)
    }
    // Keep the sentence being read on screen, turning the page when the voice reaches the next one.
    LaunchedEffect(controller, speaking) {
        if (controller != null && speaking != null) controller.goTo(ReflowableWebGoLocation(speaking))
    }
    val decorationListener = remember {
        object : DecorationListener<ReflowableWebDecorationLocation> {
            override fun onDecorationActivated(event: DecorationListener.OnActivatedEvent<ReflowableWebDecorationLocation>) {
                if (event.group == "highlights") event.decoration.id.value.removePrefix("h").toLongOrNull()?.let(onHighlightTapped)
            }
        }
    }
    LaunchedEffect(controller) {
        if (controller == null) return@LaunchedEffect
        snapshotFlow { controller.location }.filterNotNull().debounce(400).collect { onLocation(it) }
    }

    // Fixed bands above and below the text for the title and progress, so the page never
    // reflows when the controls or system bars come and go.
    val insets = WindowInsets.displayCutout.union(WindowInsets(top = 104.dp, bottom = 56.dp))
    TurnablePages(controller, turns, onToggleChrome) { inputListener ->
        ReflowableWebRendition(
            state = ready.rendition,
            modifier = Modifier.fillMaxSize(),
            windowInsets = insets,
            inputListener = inputListener,
            decorationListener = decorationListener,
            textSelectionActionModeCallback = selectionCallback,
        )
    }
}

/**
 * How pages turn: [curl] or Readium's slide, the [paper] colour for the back of a curling page.
 * [eitherSideForward]: a tap on the left turns forward too (one-handed reading). [volumeKeys]: the
 * volume buttons turn pages.
 */
private class PageTurns(
    val curl: Boolean,
    val paper: Color,
    val hideChrome: suspend () -> Unit,
    val scroll: Boolean = false,
    val eitherSideForward: Boolean = false,
    val volumeKeys: Boolean = false,
)

/** The time and battery, small, for reading with the status bar hidden. */
@Composable
private fun ReadingClock(ink: Color, modifier: Modifier) {
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val format = android.text.format.DateFormat.getTimeFormat(context) // the phone's 12- or 24-hour setting
        while (true) {
            time = format.format(java.util.Date())
            delay(10_000)
        }
    }
    var battery by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, intent: android.content.Intent) {
                val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
                battery = if (level >= 0 && scale > 0) level * 100 / scale else null
            }
        }
        val filter = android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
        androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.let { receiver.onReceive(context, it) }
        onDispose { context.unregisterReceiver(receiver) }
    }
    Text(
        listOfNotNull(time.takeIf { it.isNotEmpty() }, battery?.let { "$it%" }).joinToString("  ·  "),
        color = ink,
        style = Folio.type.caption,
        modifier = modifier.semantics { contentDescription = "Time $time" + (battery?.let { ", battery $it percent" } ?: "") },
    )
}

/**
 * Page turning for both kinds of EPUB. Taps on the left and right fifths turn the page, a tap in
 * the middle shows or hides the controls; with the curl on, edge taps and sideways swipes curl.
 */
@Composable
private fun TurnablePages(
    controller: OverflowController?,
    turns: PageTurns,
    onToggleChrome: () -> Unit,
    content: @Composable (InputListener) -> Unit,
) {
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window }
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val curl = rememberPageCurlState(
        window = window,
        move = { d -> if (d == TurnDirection.Forward) controller?.moveForward() else controller?.moveBackward() },
        prepare = turns.hideChrome,
    )
    val fallback = remember {
        object : InputListener {
            override fun onTap(event: TapEvent, context: TapContext) = onToggleChrome()
        }
    }
    val slide = controller?.let { defaultInputListener(controller = it, fallbackListener = fallback) } ?: fallback
    val curling = turns.curl && controller != null
    fun canTurn(d: TurnDirection) = if (d == TurnDirection.Forward) controller?.canMoveForward == true else controller?.canMoveBackward == true
    fun turn(d: TurnDirection) {
        if (!canTurn(d)) return
        if (curling) curl.turn(d) else scope.launch { if (d == TurnDirection.Forward) controller?.moveForward() else controller?.moveBackward() }
    }
    val leftTap = if (turns.eitherSideForward) TurnDirection.Forward else TurnDirection.Backward
    val listener = when {
        curling || (turns.eitherSideForward && !turns.scroll && controller != null) -> object : InputListener by slide {
            override fun onTap(event: TapEvent, context: TapContext) {
                val x = event.offset.x
                val width = context.viewport.width
                when {
                    x < width * 0.2f -> turn(leftTap)
                    x > width * 0.8f -> turn(TurnDirection.Forward)
                    else -> onToggleChrome()
                }
            }
        }
        else -> slide
    }
    // Settings → Reading → Volume Buttons Turn Pages: down goes forward, up goes back.
    DisposableEffect(controller, curling, turns.volumeKeys, turns.scroll) {
        val keys: ((Boolean) -> Boolean)? = if (turns.volumeKeys && controller != null && !turns.scroll) { forward ->
            turn(if (forward) TurnDirection.Forward else TurnDirection.Backward)
            true
        } else null
        if (keys != null) container.pageKeys = keys
        onDispose { if (keys != null && container.pageKeys === keys) container.pageKeys = null }
    }
    PageCurlHost(
        state = curl.takeIf { curling },
        paper = turns.paper,
        canTurn = { d -> if (d == TurnDirection.Forward) controller?.canMoveForward == true else controller?.canMoveBackward == true },
    ) { content(listener) }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** The floating toolbar for selected text: Highlight, Note, Copy, Share. */
private fun selectionActionMode(
    scope: kotlinx.coroutines.CoroutineScope,
    current: suspend () -> Pair<String, Locator>?,
    clear: () -> Unit,
    onSelection: (SelectionAction, String, Locator) -> Unit,
) = object : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        SelectionAction.entries.forEachIndexed { i, a -> menu.add(Menu.NONE, i, i, a.label) }
        return true
    }
    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        val action = SelectionAction.entries.getOrNull(item.itemId) ?: return false
        scope.launch {
            // Readium can fail to decode a selection its script reports without a bounding box
            // (seen on WebView 13x); dropping that one action beats closing the book.
            val picked = runCatching { current() }
                .onFailure { android.util.Log.w("Folio", "Could not read the selection", it) }
                .getOrNull()
            picked?.let { (text, locator) -> onSelection(action, text, locator) }
            clear()
            mode.finish()
        }
        return true
    }
    override fun onDestroyActionMode(mode: ActionMode) = Unit
}

/**
 * A fixed-layout EPUB: each page is drawn as the publisher laid it out and swiped like a picture
 * book. Highlights, notes, bookmarks and search work as in reflowable books.
 */
@OptIn(FlowPreview::class)
@Composable
private fun FixedRendition(
    ready: ReaderUiState.FixedReady,
    highlights: List<Highlight>,
    searchHit: Locator?,
    background: Color,
    turns: PageTurns,
    onToggleChrome: () -> Unit,
    onLocation: (FixedWebLocation) -> Unit,
    onSelection: (SelectionAction, String, Locator) -> Unit,
    onHighlightTapped: (Long) -> Unit,
) {
    val controller = ready.rendition.controller
    val scope = rememberCoroutineScope()
    val selectionCallback = remember(controller) {
        controller?.let { c ->
            selectionActionMode(scope, { c.currentSelection()?.let { it.text to it.location.toLocator() } }, c::clearSelection, onSelection)
        }
    }
    LaunchedEffect(controller, highlights, searchHit) {
        if (controller == null) return@LaunchedEffect
        val marks = highlights.mapNotNull { h ->
            val loc = runCatching { Locator.fromJSON(JSONObject(h.locatorJson)) }.getOrNull() ?: return@mapNotNull null
            runCatching { FixedWebDecorationLocation(loc) }.getOrNull()
                ?.let { Decoration(Decoration.Id("h${h.id}"), it, Decoration.Style.Highlight(tint = h.color)) }
        }.toPersistentList()
        val hit = searchHit?.let { runCatching { FixedWebDecorationLocation(it) }.getOrNull() }
            ?.let { persistentListOf(Decoration(Decoration.Id("search"), it, Decoration.Style.Highlight(tint = 0xFFFF9F0A.toInt(), isActive = true))) }
            ?: persistentListOf()
        controller.decorations = persistentMapOf("highlights" to marks, "search" to hit)
    }
    val decorationListener = remember {
        object : DecorationListener<FixedWebDecorationLocation> {
            override fun onDecorationActivated(event: DecorationListener.OnActivatedEvent<FixedWebDecorationLocation>) {
                if (event.group == "highlights") event.decoration.id.value.removePrefix("h").toLongOrNull()?.let(onHighlightTapped)
            }
        }
    }
    LaunchedEffect(controller) {
        if (controller == null) return@LaunchedEffect
        snapshotFlow { controller.location }.filterNotNull().debounce(400).collect { onLocation(it) }
    }
    // Two pages side by side, like an open book, when the window is wider than it is tall
    // (a phone turned sideways, a tablet, an unfolded foldable); one page otherwise.
    val window = LocalWindowInfo.current.containerSize
    val spreads = window.width > window.height
    LaunchedEffect(controller, spreads) {
        controller?.preferences = FixedWebPreferences(spreads = spreads)
    }
    TurnablePages(controller, turns, onToggleChrome) { inputListener ->
        FixedWebRendition(
            state = ready.rendition,
            modifier = Modifier.fillMaxSize(),
            backgroundColor = background,
            windowInsets = WindowInsets.displayCutout.union(WindowInsets(top = 96.dp, bottom = 48.dp)),
            inputListener = inputListener,
            decorationListener = decorationListener,
            textSelectionActionModeCallback = selectionCallback,
        )
    }
}

/** The Read Aloud controls: back a sentence, play or pause, forward a sentence, speed, stop. */
@Composable
private fun ReadAloudBar(
    state: ReadAloud,
    ink: Color,
    page: Color,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSpeed: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .shadow(12.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(ink.copy(alpha = 0.06f).compositeOver(page))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.failed != null) {
            Text(state.failed, color = ink, style = Folio.type.footnote, modifier = Modifier.widthIn(max = 260.dp).padding(horizontal = 12.dp, vertical = 10.dp))
        } else {
            BarButton("Previous sentence", onPrevious) { Icon(FolioIcons.Play, null, tint = ink, modifier = Modifier.size(16.dp).graphicsLayer { scaleX = -1f }) }
            BarButton(if (state.playing) "Pause reading" else "Resume reading", onToggle) {
                Icon(if (state.playing) FolioIcons.Pause else FolioIcons.Play, null, tint = ink, modifier = Modifier.size(24.dp))
            }
            BarButton("Next sentence", onNext) { Icon(FolioIcons.Play, null, tint = ink, modifier = Modifier.size(16.dp)) }
            val speed = state.speed.let { if (it % 1.0 == 0.0) "${it.toInt()}\u00D7" else "${it}\u00D7" }
            BarButton("Reading speed $speed", onSpeed) { Text(speed, color = ink, style = Folio.type.subheadline.copy(fontWeight = FontWeight.SemiBold)) }
        }
        BarButton("Stop reading aloud", onClose) { Icon(Icons.Filled.Close, null, tint = ink.copy(alpha = 0.6f), modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun BarButton(description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun ChromeButton(onClick: () -> Unit, description: String, page: Color, ink: Color, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.08f).compositeOver(page))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

private fun Color.compositeOver(background: Color): Color {
    val a = alpha
    return Color(red * a + background.red * (1 - a), green * a + background.green * (1 - a), blue * a + background.blue * (1 - a), 1f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceSheet(
    appearance: ReaderAppearance,
    onChange: ((ReaderAppearance) -> ReaderAppearance) -> Unit,
    ownAppearance: Boolean,
    onOwnAppearance: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("Themes & Settings", style = Folio.type.headline, color = Folio.colors.label)
            Spacer(Modifier.height(16.dp))

            // Text size: A- / A+
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.background),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SizeButton("A", 14, "Smaller text", Modifier.weight(1f)) { onChange { it.copy(fontScale = (it.fontScale - 0.1).coerceAtLeast(0.7)) } }
                Box(Modifier.width(0.5.dp).height(28.dp).background(Folio.colors.separator))
                SizeButton("A", 22, "Larger text", Modifier.weight(1f)) { onChange { it.copy(fontScale = (it.fontScale + 0.1).coerceAtMost(2.5)) } }
            }
            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReaderTheme.entries.forEach { theme ->
                    ThemeSwatch(theme, selected = theme == appearance.theme, modifier = Modifier.weight(1f)) {
                        onChange { it.copy(theme = theme) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // Each name is set in its own font. "Source Serif" is the long one, so it gets more room.
            Segmented(
                ReaderFont.entries,
                appearance.font,
                { it.label },
                family = { it.composeFamily() },
                weight = { if (it == ReaderFont.SourceSerif) 1.5f else 1f },
            ) { font -> onChange { it.copy(font = font) } }
            Spacer(Modifier.height(20.dp))

            SettingLabel("Line Spacing")
            Segmented(LineSpacing.entries, appearance.lineSpacing, { it.label }) { s -> onChange { it.copy(lineSpacing = s) } }
            Spacer(Modifier.height(14.dp))
            SettingLabel("Margins")
            Segmented(Margins.entries, appearance.margins, { it.label }) { m -> onChange { it.copy(margins = m) } }
            Spacer(Modifier.height(16.dp))

            SwitchRow("Justify Text", appearance.justify) { on -> onChange { it.copy(justify = on) } }
            Spacer(Modifier.height(10.dp))
            SwitchRow("Keep for This Book Only", ownAppearance, onOwnAppearance)
            Text(
                if (ownAppearance) "Changes here apply to this book. Turn off to go back to your usual settings."
                else "Changes here apply to every book.",
                style = Folio.type.footnote,
                color = Folio.colors.secondaryLabel,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
            Spacer(Modifier.height(10.dp))

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.background).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Scrolling View", style = Folio.type.body, color = Folio.colors.label, modifier = Modifier.weight(1f))
                Switch(
                    checked = appearance.scroll,
                    onCheckedChange = { checked -> onChange { it.copy(scroll = checked) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF34C759), checkedThumbColor = Color.White),
                )
            }
            // Page turns only apply to paged reading.
            AnimatedVisibility(!appearance.scroll) {
                Row(
                    Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.background).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Page Curl", style = Folio.type.body, color = Folio.colors.label, modifier = Modifier.weight(1f))
                    Switch(
                        checked = appearance.curl,
                        onCheckedChange = { checked -> onChange { it.copy(curl = checked) } },
                        colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF34C759), checkedThumbColor = Color.White),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(text.uppercase(), style = Folio.type.footnote, color = Folio.colors.secondaryLabel, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
}

/** A segmented control: one of [options], the chosen one raised on a card. */
@Composable
private fun <T> Segmented(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    family: @Composable (T) -> FontFamily? = { null },
    weight: (T) -> Float = { 1f },
    onSelect: (T) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.background).padding(4.dp),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Text(
                label(option),
                style = Folio.type.subheadline.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal),
                fontFamily = family(option) ?: Folio.type.subheadline.fontFamily,
                color = Folio.colors.label,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .weight(weight(option))
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isSelected) Folio.colors.card else Color.Transparent)
                    .selectable(isSelected, role = Role.Tab) { onSelect(option) }
                    .padding(vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.background).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Folio.type.body, color = Folio.colors.label, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF34C759), checkedThumbColor = Color.White),
        )
    }
}

@Composable
private fun SizeButton(label: String, size: Int, description: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(48.dp).clickable(onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = size.sp, color = Folio.colors.label, fontFamily = SerifDisplay)
    }
}

@Composable
private fun ThemeSwatch(theme: ReaderTheme, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(theme.background))
            .border(if (selected) 2.dp else 0.5.dp, if (selected) Folio.colors.accent else Folio.colors.separator, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Aa", color = Color(theme.text), fontFamily = SerifDisplay, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            theme.label,
            color = Color(theme.text).copy(alpha = 0.7f),
            style = Folio.type.caption.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
        )
        Spacer(Modifier.height(4.dp))
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (selected) Folio.colors.accent else Color.Transparent))
    }
}

/** Hide the status and navigation bars while reading; swipe from the edge brings them back. */
@Composable
private fun ImmersiveSystemBars(hidden: Boolean, darkContent: Boolean) {
    val activity = LocalActivity.current ?: return
    val appIsLight = !Folio.isDark
    DisposableEffect(hidden, darkContent) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = darkContent
        controller.isAppearanceLightNavigationBars = darkContent
        if (hidden) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = appIsLight
            controller.isAppearanceLightNavigationBars = appIsLight
        }
    }
}
