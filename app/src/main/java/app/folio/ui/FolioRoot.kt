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
import app.folio.ui.library.LibraryScreen
import app.folio.ui.search.SearchScreen
import app.folio.ui.search.ShelfScreen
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
}

internal fun routeFromList(saved: List<Any?>): Route? = when (saved.firstOrNull()) {
    "tabs" -> Route.Tabs
    "book" -> Route.Book(saved[1] as Int)
    "reader" -> Route.Reader(saved[1] as Long, saved[2] as String, saved[3] as String?)
    "shelf" -> Route.Shelf(saved[1] as String)
    "listen" -> Route.Listen(saved[1] as Int)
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
                    entry<Route.Reader>(metadata = ReaderTransition) { route ->
                        ReaderScreen(route.libraryBookId, route.sharedKey, route.cover, navigator)
                    }
                },
            )
        }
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
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
            when (tab) {
                Tab.Home -> HomeScreen(navigator, onBrowseLibrary = { onTab(Tab.Library) })
                Tab.Library -> LibraryScreen(navigator, onBrowse = { onTab(Tab.Home) })
                Tab.Search -> SearchScreen(navigator)
            }
        }
        // Scroll edge: content fades out under the status bar instead of colliding with the clock.
        Box(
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
