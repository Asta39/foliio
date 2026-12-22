package app.folio.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.folio.reader.ReaderScreen
import app.folio.ui.components.glass
import app.folio.ui.listen.ListenScreen
import app.folio.ui.listen.MiniPlayer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import app.folio.ui.book.BookDetailScreen
import app.folio.ui.components.GlassTabBar
import app.folio.ui.components.LocalSharedTransitionScope
import app.folio.ui.components.Tab
import app.folio.ui.home.HomeScreen
import app.folio.ui.home.HomeTop
import app.folio.goals.FinishedBookSheet
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.folio.ui.settings.SettingsScreen
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.WindowCompat
import app.folio.ui.library.LibraryScreen
import app.folio.ui.search.SearchScreen
import app.folio.ui.search.ShelfScreen
import app.folio.ui.settings.VoicesScreen
import app.folio.ui.sources.OnlineBookScreen
import app.folio.ui.sources.SourceScreen
import app.folio.ui.theme.Folio
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

sealed interface Route {
    data object Tabs : Route
    data class Book(val catalogId: Int) : Route
    /**
     * @param sharedKey the key of the cover the reader grows out of, so opening from a book page
     *   ("cat-…") and from the library ("book-…") both zoom from the cover that was tapped.
     * @param cover that cover's image, shown in the first frame before the book row has loaded.
     */
    data class Reader(val libraryBookId: Long, val sharedKey: String = "book-$libraryBookId", val cover: String? = null) : Route
    data class Shelf(val tag: String) : Route
    data class Listen(val catalogId: Int) : Route
    data object Settings : Route
    data object Voices : Route
    /** One of the other free libraries' lists, by [app.folio.data.sources.BookSource] id. */
    data class Source(val sourceId: String) : Route
    /** A book from another free library, carried whole as [app.folio.data.sources.OnlineBook.toJson]. */
    data class OnlineBook(val json: String) : Route
    data object Stats : Route
    data object Highlights : Route
    data object Words : Route
    data class Author(val name: String) : Route
}

/** Writes the back stack as plain values (a tag and its fields per route) for the saved state. */
internal val BackStackSaver: Saver<SnapshotStateList<Route>, Any> = listSaver(
    save = { stack -> stack.map(::routeToList) },
    restore = { saved -> mutableStateListOf<Route>().apply { saved.mapNotNullTo(this) { routeFromList(it) } }.ifEmpty { mutableStateListOf(Route.Tabs) } },
)

internal fun routeToList(route: Route): List<Any?> = when (route) {
    Route.Tabs -> listOf("tabs")
    is Route.Book -> listOf("book", route.catalogId)
    is Route.Reader -> listOf("reader", route.libraryBookId, route.sharedKey, route.cover)
    is Route.Shelf -> listOf("shelf", route.tag)
    is Route.Listen -> listOf("listen", route.catalogId)
    Route.Settings -> listOf("settings")
    Route.Voices -> listOf("voices")
    is Route.Source -> listOf("source", route.sourceId)
    is Route.OnlineBook -> listOf("online", route.json)
    Route.Stats -> listOf("stats")
    Route.Highlights -> listOf("highlights")
    Route.Words -> listOf("words")
    is Route.Author -> listOf("author", route.name)
}

internal fun routeFromList(saved: List<Any?>): Route? = when (saved.firstOrNull()) {
    "tabs" -> Route.Tabs
    "book" -> Route.Book(saved[1] as Int)
    "reader" -> Route.Reader(saved[1] as Long, saved[2] as String, saved[3] as String?)
    "shelf" -> Route.Shelf(saved[1] as String)
    "listen" -> Route.Listen(saved[1] as Int)
    "settings" -> Route.Settings
    "voices" -> Route.Voices
    "source" -> Route.Source(saved[1] as String)
    "online" -> Route.OnlineBook(saved[1] as String)
    "stats" -> Route.Stats
    "highlights" -> Route.Highlights
    "words" -> Route.Words
    "author" -> Route.Author(saved[1] as String)
    else -> null
}

/** Lets any screen push a route without passing callbacks through every layer. */
class Navigator(private val backStack: MutableList<Route>) {
    fun openCatalogBook(id: Int) { backStack += Route.Book(id) }
    fun openReader(libraryBookId: Long, sharedKey: String = "book-$libraryBookId", cover: String? = null) {
        backStack += Route.Reader(libraryBookId, sharedKey, cover)
    }
    fun openShelf(tag: String) { backStack += Route.Shelf(tag) }
    fun openListen(catalogId: Int) {
        if (backStack.lastOrNull() != Route.Listen(catalogId)) backStack += Route.Listen(catalogId)
    }
    fun openSettings() { if (backStack.lastOrNull() != Route.Settings) backStack += Route.Settings }
    fun openVoices() { if (backStack.lastOrNull() != Route.Voices) backStack += Route.Voices }
    fun openSource(source: app.folio.data.sources.BookSource) { backStack += Route.Source(source.id) }
    fun openOnlineBook(book: app.folio.data.sources.OnlineBook) { backStack += Route.OnlineBook(book.toJson()) }
    fun openStats() { backStack += Route.Stats }
    fun openHighlights() { backStack += Route.Highlights }
    fun openWords() { backStack += Route.Words }
    fun openAuthor(name: String) { if (name.isNotBlank()) backStack += Route.Author(name.trim()) }
    fun back() { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }
}

@Composable
fun FolioRoot(pendingOpen: Long? = null, openPlayer: Int = 0) {
    // Saveable, so turning the phone, switching dark mode or unfolding keeps you where you were
    // instead of dropping you back on Home.
    val backStack = rememberSaveable(saver = BackStackSaver) {
        mutableStateListOf<Route>(Route.Tabs).apply { pendingOpen?.let { add(Route.Reader(it)) } }
    }
    val navigator = remember { Navigator(backStack) }
    val audio = appContainer().audio
    // Tapping the playback notification brings up the player.
    LaunchedEffect(openPlayer) {
        if (openPlayer > 0) audio.state.value.book?.catalogId?.let(navigator::openListen)
    }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }

    SharedTransitionLayout(Modifier.fillMaxSize().background(Folio.colors.background)) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavDisplay(
                backStack = backStack,
                onBack = { navigator.back() },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                // Pushes slide in from the right like a navigation stack; the reader overrides this.
                transitionSpec = { slideInHorizontally(tween(350)) { it } togetherWith slideOutHorizontally(tween(350)) { -it / 4 } },
                popTransitionSpec = { slideInHorizontally(tween(350)) { -it / 4 } togetherWith slideOutHorizontally(tween(350)) { it } },
                predictivePopTransitionSpec = { slideInHorizontally { -it / 4 } togetherWith slideOutHorizontally { it } },
                entryProvider = entryProvider {
                    entry<Route.Tabs> {
                        TabsScreen(tab, { tab = it }, navigator)
                    }
                    entry<Route.Book> { route ->
                        BookDetailScreen(route.catalogId, navigator)
                    }
                    entry<Route.Shelf> { route ->
                        ShelfScreen(route.tag, navigator)
                    }
                    entry<Route.Listen> { route ->
                        ListenScreen(route.catalogId, navigator)
                    }
                    entry<Route.Settings> {
                        SettingsScreen(navigator)
                    }
                    entry<Route.Voices> {
                        VoicesScreen(navigator)
                    }
                    entry<Route.Source> { route ->
                        SourceScreen(route.sourceId, navigator)
                    }
                    entry<Route.OnlineBook> { route ->
                        OnlineBookScreen(route.json, navigator)
                    }
                    entry<Route.Stats> { app.folio.ui.insights.StatsScreen(navigator) }
                    entry<Route.Highlights> { app.folio.ui.insights.HighlightsScreen(navigator) }
                    entry<Route.Words> { app.folio.ui.insights.WordsScreen(navigator) }
                    entry<Route.Author> { route -> app.folio.ui.insights.AuthorScreen(route.name, navigator) }
                    entry<Route.Reader>(metadata = ReaderTransition) { route ->
                        ReaderScreen(route.libraryBookId, route.sharedKey, route.cover, navigator)
                    }
                },
            )
        }
    }

    // "You finished": once the book is closed, never over its last page.
    val goals = appContainer().goals
    val finished by goals.finished.collectAsStateWithLifecycle()
    val goalSummary by goals.summary.collectAsStateWithLifecycle()
    val book = finished
    if (book != null && backStack.lastOrNull() !is Route.Reader) {
        FinishedBookSheet(book, goalSummary, onDismiss = goals::dismissFinished)
    }
}

/**
 * Opening a book: the cover grows into the page (shared bounds) while the library stays put
 * underneath until the zoom lands. Closing reverses it.
 */
private val ReaderTransition: Map<String, Any> = run {
    val open: () -> ContentTransform = { EnterTransition.None togetherWith fadeOut(tween(durationMillis = 1, delayMillis = 500)) }
    val close: () -> ContentTransform = { EnterTransition.None togetherWith fadeOut(tween(250, delayMillis = 150)) }
    NavDisplay.transitionSpec { open() } +
        NavDisplay.popTransitionSpec { close() } +
        NavDisplay.predictivePopTransitionSpec { close() }
}

@Composable
private fun TabsScreen(tab: Tab, onTab: (Tab) -> Unit, navigator: Navigator) {
    val hazeState = rememberHazeState()
    var homeTop by remember { mutableStateOf(HomeTop()) }
    val top = if (tab == Tab.Home) homeTop else HomeTop()
    // Light status icons while the Home banner's photo is behind them; otherwise the theme's own.
    val activity = LocalActivity.current
    val dark = Folio.isDark
    DisposableEffect(activity, top.photoUnderBar, dark) {
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, it.window.decorView) }
        controller?.isAppearanceLightStatusBars = !dark && !top.photoUnderBar
        onDispose { controller?.isAppearanceLightStatusBars = !dark }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
            when (tab) {
                Tab.Home -> HomeScreen(navigator, onBrowseLibrary = { onTab(Tab.Library) }, onTopChange = { homeTop = it })
                Tab.Library -> LibraryScreen(navigator, onBrowse = { onTab(Tab.Home) })
                Tab.Search -> SearchScreen(navigator)
            }
        }
        // Scroll edge: content fades out under the status bar instead of colliding with the clock.
        // Not over the Home banner, which is meant to run up behind it.
        if (!top.bannerUnderBar) Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(Brush.verticalGradient(listOf(Folio.colors.background, Folio.colors.background.copy(alpha = 0.85f)))),
        )
        Column(Modifier.align(Alignment.BottomCenter)) {
            MiniPlayer(
                player = appContainer().audio,
                onOpen = navigator::openListen,
                modifier = Modifier.padding(horizontal = 20.dp).glass(hazeState, RoundedCornerShape(18.dp)),
            )
            GlassTabBar(selected = tab, onSelect = onTab, hazeState = hazeState)
        }
    }
}
