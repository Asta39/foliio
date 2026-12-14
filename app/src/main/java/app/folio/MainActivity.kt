package app.folio

import android.content.Intent
import android.os.Bundle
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
            AdaptiveScale {
                FolioTheme {
                    // Re-key on an opened file so the back stack starts with the library under the book.
                    key(openedBook) { FolioRoot(pendingOpen = openedBook, openPlayer = openPlayer) }
                }
            }
        }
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
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) {
            openPlayer++
            return
        }
        // From the Continue Reading widget.
        intent?.getLongExtra(EXTRA_OPEN_BOOK, -1L)?.takeIf { it >= 0 }?.let {
            openedBook = it
            return
        }
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        val container = (application as FolioApp).container
        lifecycleScope.launch {
            container.books.import(uri)
                .onSuccess { openedBook = it.book.id }
                .onFailure { Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show() }
        }
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "app.folio.OPEN_PLAYER"
        const val EXTRA_OPEN_BOOK = "app.folio.OPEN_BOOK"
        private const val STATE_OPENED_BOOK = "openedBook"
    }
}
