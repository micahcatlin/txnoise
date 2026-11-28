package io.github.micahcatlin.txnoise.service

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Audio focus and headphone-disconnect handling (design_doc.md §2.8). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackInterruptionsTest {

    private lateinit var context: Application
    private lateinit var audioManager: AudioManager
    private var interruptions = 0
    private lateinit var subject: PlaybackInterruptions

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        subject = PlaybackInterruptions(context) { interruptions++ }
    }

    private fun sendFocusChange(change: Int) {
        val request = shadowOf(audioManager).lastAudioFocusRequest
        assertNotNull("no audio focus was requested", request)
        request.listener.onAudioFocusChange(change)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun unplugHeadphones() {
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun beginRequestsMediaFocus() {
        assertTrue(subject.begin())
        assertTrue(subject.isActive)
        assertEquals(AudioManager.AUDIOFOCUS_GAIN, shadowOf(audioManager).lastAudioFocusRequest.durationHint)
    }

    @Test
    fun deniedFocusMeansDoNotPlay() {
        shadowOf(audioManager).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        assertFalse(subject.begin())
        assertFalse(subject.isActive)
        unplugHeadphones()
        assertEquals(0, interruptions)
    }

    @Test
    fun headphoneDisconnectStopsOnceAndAbandonsFocus() {
        subject.begin()
        unplugHeadphones()
        assertEquals(1, interruptions)
        assertFalse(subject.isActive)
        assertNotNull(shadowOf(audioManager).lastAbandonedAudioFocusRequest)

        // Not listening any more: a second disconnect does nothing.
        unplugHeadphones()
        assertEquals(1, interruptions)
    }

    @Test
    fun permanentFocusLossStops() {
        subject.begin()
        sendFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, interruptions)
        assertFalse(subject.isActive)
    }

    @Test
    fun transientFocusLossStopsAndRegainingDoesNotRestart() {
        subject.begin()
        sendFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(1, interruptions)
        sendFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1, interruptions)
        assertFalse(subject.isActive)
    }

    @Test
    fun duckingKeepsPlaying() {
        subject.begin()
        sendFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0, interruptions)
        assertTrue(subject.isActive)
    }

    @Test
    fun endStopsListeningWithoutReportingAnInterruption() {
        subject.begin()
        subject.end()
        assertFalse(subject.isActive)
        unplugHeadphones()
        assertEquals(0, interruptions)
    }
}
