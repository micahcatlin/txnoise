package io.github.micahcatlin.txnoise.service

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.micahcatlin.txnoise.data.AudioSettingsRepository
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/**
 * AudioService's handling of media session commands, interruptions and the saved play state
 * (design_doc.md §2.8). Robolectric's media controller doesn't reach the session, so this
 * calls the session callback directly; MediaSessionTest (androidTest) covers the real
 * controller path, playback state and metadata on an emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioServiceMediaSessionTest {

    private lateinit var context: Application
    private lateinit var controller: ServiceController<AudioService>
    private lateinit var service: AudioService
    private lateinit var audioManager: AudioManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "datastore").deleteRecursively()
        controller = Robolectric.buildService(AudioService::class.java).create()
        service = controller.get()
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    @After
    fun tearDown() {
        controller.destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun assertSavedIsPlaying(expected: Boolean) = runBlocking {
        withTimeout(5_000) {
            AudioSettingsRepository(context).audioSettingsFlow.first { it.isPlaying == expected }
        }
    }

    @Test
    fun sessionCommandsStartAndStopPlaybackAndAreSaved() {
        service.sessionCallback.onPlay()
        assertTrue(service.isPlaying.value)
        assertSavedIsPlaying(true)

        service.sessionCallback.onPause()
        assertFalse(service.isPlaying.value)
        assertSavedIsPlaying(false)

        service.sessionCallback.onPlay()
        service.sessionCallback.onStop()
        assertFalse(service.isPlaying.value)
        assertSavedIsPlaying(false)
    }

    @Test
    fun headphoneDisconnectStopsAndIsSaved() {
        service.setPlaybackActive(true)
        assertSavedIsPlaying(true)

        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        idle()
        assertFalse(service.isPlaying.value)
        assertSavedIsPlaying(false)
    }

    @Test
    fun focusLossStopsAndIsSaved() {
        service.setPlaybackActive(true)
        assertSavedIsPlaying(true)

        shadowOf(audioManager).lastAudioFocusRequest.listener
            .onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        idle()
        assertFalse(service.isPlaying.value)
        assertSavedIsPlaying(false)
    }

    @Test
    fun deniedFocusKeepsPlaybackStoppedAndSavesStopped() {
        service.setPlaybackActive(true)
        service.setPlaybackActive(false)
        assertSavedIsPlaying(false)

        shadowOf(audioManager).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        service.sessionCallback.onPlay()
        assertFalse(service.isPlaying.value)
        assertSavedIsPlaying(false)
    }
}
