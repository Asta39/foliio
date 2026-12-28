package app.folio.reader

import android.media.AudioManager

/**
 * Pauses Read Aloud for a phone or internet call and carries on when it ends.
 *
 * Readium 3.4.0 hears that the call has taken the phone's sound but keeps reading: its "wait"
 * command leaves the player as it was. Android mutes it, so the book moves on in silence.
 *
 * Call [step] often while reading aloud.
 */
class CallPause(private var inCall: Boolean) {
    enum class Action { Pause, Resume }

    /** This paused the reading, and the reader hasn't touched it since. */
    private var holding = false

    /** @param playing whether Read Aloud is playing now, before the action returned is taken. */
    fun step(inCall: Boolean, playing: Boolean): Action? {
        val was = this.inCall
        this.inCall = inCall
        if (inCall && !was) {
            holding = playing
            return if (playing) Action.Pause else null
        }
        // Played again by hand during the call: from here on it's the reader's to pause.
        if (playing) holding = false
        if (!inCall && holding) {
            holding = false
            return Action.Resume
        }
        return null
    }

    companion object {
        const val CHECK_MILLIS = 250L

        /** Ringing or talking, in the phone app or another. */
        fun isCall(audioMode: Int): Boolean =
            audioMode == AudioManager.MODE_RINGTONE || audioMode == AudioManager.MODE_IN_CALL || audioMode == AudioManager.MODE_IN_COMMUNICATION
    }
}
