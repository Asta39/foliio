package app.folio.reader

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * How the reader behaves, set in Settings → Reading. Stored with the reader's other settings, so
 * Reset Preferences puts them back too. How the page looks (theme, font, spacing) stays in Aa.
 */
data class ReaderOptions(
    /** The screen stays on while a book is open. */
    val keepScreenOn: Boolean = false,
    /** Volume down turns forward and volume up back, unless something is playing. */
    val volumeKeys: Boolean = false,
    /** Taps on either side turn forward, for reading with one hand. */
    val tapEitherSideForward: Boolean = false,
    /** The time and battery in the top margin while the controls are hidden. */
    val showClock: Boolean = false,
    /** "12 min left in chapter" next to the progress, from your own reading speed. */
    val showTimeLeft: Boolean = true,
) {
    companion object {
        fun load(p: SharedPreferences) = ReaderOptions(
            keepScreenOn = p.getBoolean("keepScreenOn", false),
            volumeKeys = p.getBoolean("volumeKeys", false),
            tapEitherSideForward = p.getBoolean("tapEitherSideForward", false),
            showClock = p.getBoolean("showClock", false),
            showTimeLeft = p.getBoolean("showTimeLeft", true),
        )
    }

    fun save(p: SharedPreferences) = p.edit {
        putBoolean("keepScreenOn", keepScreenOn)
        putBoolean("volumeKeys", volumeKeys)
        putBoolean("tapEitherSideForward", tapEitherSideForward)
        putBoolean("showClock", showClock)
        putBoolean("showTimeLeft", showTimeLeft)
    }
}

/** Page turns as Settings offers them; the same two switches Aa sets ("curl" and "scroll"). */
enum class PageTurnStyle(val label: String) {
    Curl("Curl"), Slide("Slide"), Scroll("Scroll");

    companion object {
        fun load(p: SharedPreferences) = when {
            p.getBoolean("scroll", false) -> Scroll
            p.getBoolean("curl", true) -> Curl
            else -> Slide
        }
    }

    fun save(p: SharedPreferences) = p.edit {
        putBoolean("scroll", this@PageTurnStyle == Scroll)
        if (this@PageTurnStyle != Scroll) putBoolean("curl", this@PageTurnStyle == Curl)
    }
}
