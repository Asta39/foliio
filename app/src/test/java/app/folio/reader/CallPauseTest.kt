package app.folio.reader

import android.media.AudioManager
import app.folio.reader.CallPause.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPauseTest {
    @Test fun pausesOnceForACallAndCarriesOnAfterIt() {
        val calls = CallPause(inCall = false)
        assertNull(calls.step(inCall = false, playing = true))
        assertEquals(Action.Pause, calls.step(inCall = true, playing = true))
        assertNull(calls.step(inCall = true, playing = false))
        assertEquals(Action.Resume, calls.step(inCall = false, playing = false))
        assertNull(calls.step(inCall = false, playing = true))
        assertEquals(Action.Pause, calls.step(inCall = true, playing = true))
    }

    @Test fun staysPausedAfterACallIfItWasPausedBefore() {
        val calls = CallPause(inCall = false)
        assertNull(calls.step(inCall = true, playing = false))
        assertNull(calls.step(inCall = false, playing = false))
    }

    @Test fun leavesTheReadersOwnChoiceDuringACallAlone() {
        val calls = CallPause(inCall = false)
        assertEquals(Action.Pause, calls.step(inCall = true, playing = true))
        assertNull(calls.step(inCall = true, playing = false))
        assertNull(calls.step(inCall = true, playing = true)) // played by hand
        assertNull(calls.step(inCall = true, playing = false)) // and paused by hand
        assertNull(calls.step(inCall = false, playing = false))
    }

    @Test fun startingDuringACallIsAllowed() {
        val calls = CallPause(inCall = true)
        assertNull(calls.step(inCall = true, playing = true))
        assertNull(calls.step(inCall = false, playing = true))
    }

    @Test fun ringingAndInternetCallsCount() {
        assertTrue(CallPause.isCall(AudioManager.MODE_RINGTONE))
        assertTrue(CallPause.isCall(AudioManager.MODE_IN_CALL))
        assertTrue(CallPause.isCall(AudioManager.MODE_IN_COMMUNICATION))
        assertFalse(CallPause.isCall(AudioManager.MODE_NORMAL))
    }
}
