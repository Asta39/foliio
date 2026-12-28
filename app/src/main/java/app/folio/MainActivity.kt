package app.folio

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.folio.settings.Appearance
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import app.folio.ui.FolioRoot
import app.folio.ui.theme.AdaptiveScale
import app.folio.ui.theme.FolioTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** A book opened from another app ("Open with"), imported and ready to show. */
    private var openedBook by mutableStateOf<Long?>(null)
    /** Bumped when the playback notification is tapped, so the player opens. */
    private var openPlayer by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        // Keep the same key after a rotation, so the saved back stack (and the open book) comes back.
        else openedBook = savedInstanceState.getLong(STATE_OPENED_BOOK, -1L).takeIf { it >= 0 }
        setContent {
            val appearance by (application as FolioApp).container.settings.appearance.collectAsStateWithLifecycle()
            val dark = when (appearance) {
                Appearance.Light -> false
                Appearance.Dark -> true
                Appearance.System -> isSystemInDarkTheme()
            }
            // Status and navigation bar icons follow Folio's appearance, not just the phone's.
            LaunchedEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            AdaptiveScale {
                FolioTheme(darkTheme = dark) {
                    // Re-key on an opened file so the back stack starts with the library under the book.
                    key(openedBook) { FolioRoot(pendingOpen = openedBook, openPlayer = openPlayer) }
                }
            }
        }
    }

    /**
     * Settings → Reading → Volume Buttons Turn Pages: an open book takes the volume keys, unless
     * an audiobook is playing (then they're for the volume, as usual).
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val keys = pageKeysFor(keyCode) ?: return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) keys(keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (pageKeysFor(keyCode) != null) true else super.onKeyUp(keyCode, event)

    private fun pageKeysFor(keyCode: Int): ((Boolean) -> Boolean)? {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_UP) return null
        val container = (application as FolioApp).container
        return container.pageKeys?.takeIf { !container.audio.state.value.playing }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        openedBook?.let { outState.putLong(STATE_OPENED_BOOK, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val container = (application as FolioApp).container
        if (intent?.action == ACTION_OPEN_PLAYER || intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) {
            openPlayer++
            return
        }
        // From the Continue Reading widget.
        intent?.getLongExtra(EXTRA_OPEN_BOOK, -1L)?.takeIf { it >= 0 }?.let {
            openedBook = it
            return
        }
        // App shortcut and Quick Settings tile: the book last read, or just the app if there's none.
        if (intent?.action == ACTION_CONTINUE_READING) {
            lifecycleScope.launch { container.db.library().continueReading()?.let { openedBook = it.id } }
            return
        }
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        lifecycleScope.launch {
            container.books.import(uri)
                .onSuccess { openedBook = it.book.id }
                .onFailure { Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show() }
        }
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "app.folio.OPEN_PLAYER"
        const val EXTRA_OPEN_BOOK = "app.folio.OPEN_BOOK"
        const val ACTION_CONTINUE_READING = "app.folio.CONTINUE_READING"
        const val ACTION_OPEN_PLAYER = "app.folio.OPEN_PLAYER"
        private const val STATE_OPENED_BOOK = "openedBook"
    }
}
