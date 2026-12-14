package app.folio

import android.app.Application
import app.folio.audio.AudioDownloads
import app.folio.audio.AudioPlayer
import app.folio.data.Http
import app.folio.data.books.BookRepository
import app.folio.data.books.ReadiumServices
import app.folio.data.catalog.CatalogStore
import app.folio.data.catalog.CatalogUpdateWorker
import app.folio.data.user.UserDatabase
import app.folio.recommend.HomeFeed
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import app.folio.data.books.LibraryRestoreWorker
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class FolioApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        CatalogUpdateWorker.schedule(this)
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
    val readerPrefs = app.getSharedPreferences("reader", Application.MODE_PRIVATE)
    /** Reading goal targets. */
    val goalPrefs = app.getSharedPreferences("goals", Application.MODE_PRIVATE)
    /** "Reset recommendations" time: the recommender ignores signals from before it. */
    val recommendPrefs = app.getSharedPreferences("recommend", Application.MODE_PRIVATE)
    val homeFeed = HomeFeed(catalog, db, resetAt = { recommendPrefs.getLong("resetAt", 0L) })
    val audioDownloads = AudioDownloads(app)
    val audio = AudioPlayer(app, audioDownloads)
    /** LibriVox chapter lists, cached so a started audiobook opens offline. */
    val audioCacheDir = java.io.File(app.filesDir, "audio")
}
