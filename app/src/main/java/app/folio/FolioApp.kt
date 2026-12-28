package app.folio

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.core.content.edit
import androidx.work.ExistingWorkPolicy
import app.folio.audio.AudioDownloads
import app.folio.audio.AudioPlayer
import app.folio.data.AppUpdates
import app.folio.data.voice.FolioVoices
import app.folio.data.Http
import app.folio.data.books.BookRepository
import app.folio.data.books.LibraryRestoreWorker
import app.folio.data.books.ReadiumServices
import app.folio.data.catalog.CatalogStore
import app.folio.data.catalog.CatalogUpdateWorker
import app.folio.data.sources.OnlineSources
import app.folio.data.user.EventType
import app.folio.data.user.ReadingEvent
import app.folio.data.user.UserDatabase
import app.folio.goals.CoachingWorker
import app.folio.goals.Goals
import app.folio.reader.ReaderOptions
import app.folio.data.Backup
import app.folio.recommend.HomeFeed
import app.folio.settings.AppSettings
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class FolioApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(container.foregroundTracker)
        CatalogUpdateWorker.schedule(this)
        container.goals.settings.value.let { if (it.enabled && it.coaching) CoachingWorker.schedule(this, on = true, ExistingWorkPolicy.KEEP) }
        container.appScope.launch { LibraryRestoreWorker.scheduleIfNeeded(this@FolioApp) }
    }

    /** Covers come from Project Gutenberg's cache; send the same identifying User-Agent. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = {
                            OkHttpClient.Builder()
                                .addInterceptor { chain ->
                                    chain.proceed(chain.request().newBuilder().header("User-Agent", Http.userAgent).build())
                                }
                                .build()
                        },
                    ),
                )
            }
            .build()
}

/** Hand-wired dependencies. Small enough that a DI framework isn't worth it yet. */
class AppContainer(app: Application) {
    /** For work that must finish even when the screen that started it goes away (saving a reading session). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = UserDatabase.create(app)
    val catalog = CatalogStore(app)
    val readium = ReadiumServices(app)
    val books = BookRepository(app, db, readium)
    val backup = Backup(app, db)
    /** The free libraries besides Project Gutenberg: Standard Ebooks, Wikisource, Unglue.it, OAPEN. */
    val sources = OnlineSources()
    val readerPrefs = app.getSharedPreferences("reader", Application.MODE_PRIVATE)
    /** "Reset recommendations" time: the recommender ignores signals from before it. */
    val recommendPrefs = app.getSharedPreferences("recommend", Application.MODE_PRIVATE)
    val homeFeed = HomeFeed(catalog, db, resetAt = { recommendPrefs.getLong("resetAt", 0L) })
    val audioDownloads = AudioDownloads(app)
    val audio = AudioPlayer(app, audioDownloads)
    /** LibriVox chapter lists, cached so a started audiobook opens offline. */
    val audioCacheDir = java.io.File(app.filesDir, "audio")
    /** Appearance, the Home banner and downloads. */
    val settings = AppSettings(app)
    /** Settings → Updates: checks GitHub for a newer Folio and hands it to Android's installer. */
    val updates = AppUpdates(app, appScope)
    /** Read Aloud's natural voices: downloaded once, then spoken on the phone. */
    val voices = FolioVoices(app, appScope, readerPrefs)

    /** Started activities; while any is, Folio is on screen. */
    private var started = 0
    val isForeground: Boolean get() = started > 0
    val foregroundTracker = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) { started++ }
        override fun onActivityStopped(activity: Activity) { started = (started - 1).coerceAtLeast(0) }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    val goals = Goals(app, db, appScope, isForeground = { isForeground })

    private val _readerOptions = MutableStateFlow(ReaderOptions.load(readerPrefs))
    /** Settings → Reading. */
    val readerOptions: StateFlow<ReaderOptions> = _readerOptions.asStateFlow()

    fun setReaderOptions(options: ReaderOptions) {
        options.save(readerPrefs)
        _readerOptions.value = options
    }

    /**
     * Set by the open book while "Volume Buttons Turn Pages" is on; MainActivity sends the keys here.
     * Returns whether the key was used.
     */
    @Volatile var pageKeys: ((forward: Boolean) -> Boolean)? = null

    init {
        // Listening counts toward goals as it plays, and is saved like a reading sitting.
        audio.onListened = { book, minutes, saved ->
            if (saved) {
                goals.setLiveListening(0.0)
                appScope.launch { books.record(EventType.LISTEN_MINUTES, book.catalogId, value = minutes) }
            } else {
                goals.setLiveListening(minutes)
            }
        }
        // A recording played to its end counts as a finished book, as in Apple Books.
        audio.onFinished = { book ->
            appScope.launch {
                db.events().insert(ReadingEvent(catalogId = book.catalogId, libraryBookId = null, type = EventType.FINISHED, at = System.currentTimeMillis()))
            }
        }
    }

    /**
     * Settings → Reset Preferences: appearance, Home banner, download and reader settings (theme,
     * font, size, spacing, margins, justification, page turns, taps, volume buttons, screen),
     * Read Aloud and audiobook speeds, and goal targets and switches go back to how they were on
     * first launch. Books, reading positions, highlights, notes, bookmarks, collections,
     * downloads, reading history, streaks and rest days are untouched.
     */
    fun resetPreferences() {
        settings.reset()
        readerPrefs.edit { clear() }
        // Back to the phone's voice. Downloaded voices stay on the phone, ready to choose again.
        voices.choose(null)
        _readerOptions.value = ReaderOptions()
        goals.resetSettings()
        audio.setSpeed(1f)
    }

    /** Settings → Reset Recommendations: start afresh without deleting history (goals keep it). */
    fun resetRecommendations() {
        val now = System.currentTimeMillis()
        recommendPrefs.edit { putLong("resetAt", now) }
        _recommendationsResetAt.value = now
    }

    private val _recommendationsResetAt = MutableStateFlow(recommendPrefs.getLong("resetAt", 0L))
    /** Home rebuilds its shelves when this changes. */
    val recommendationsResetAt: StateFlow<Long> = _recommendationsResetAt.asStateFlow()

    /** Settings → Clear Reading History: every reading and listening record, for goals and recommendations alike. */
    suspend fun clearReadingHistory() {
        db.events().clear()
        goals.clearData()
    }
}
