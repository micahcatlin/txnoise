package io.github.micahcatlin.txnoise.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.micahcatlin.txnoise.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives AudioService through a real MediaController, the way the notification, lock screen
 * and headset buttons do (design_doc.md §2.8).
 */
@RunWith(AndroidJUnit4::class)
class MediaSessionTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var service: AudioService
    private lateinit var media: MediaControllerCompat
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as AudioService.LocalBinder).getService()
            bound.countDown()
        }
        override fun onServiceDisconnected(name: ComponentName?) = Unit
    }
    private val bound = CountDownLatch(1)

    @Before
    fun setUp() {
        // The activity starts the service in the foreground, as in normal use.
        scenario = ActivityScenario.launch(MainActivity::class.java)
        context.bindService(Intent(context, AudioService::class.java), connection, Context.BIND_AUTO_CREATE)
        assertTrue("service did not bind", bound.await(10, TimeUnit.SECONDS))
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            service.setPlaybackActive(false)
            service.applyPreset(1)
            media = MediaControllerCompat(context, service.sessionToken)
        }
    }

    @After
    fun tearDown() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { service.setPlaybackActive(false) }
        context.unbindService(connection)
        scenario.close()
    }

    private fun waitFor(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        throw AssertionError("timed out waiting for $description")
    }

    private fun state() = media.playbackState?.state

    private fun pressHeadsetButton(keyCode: Int) {
        media.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        media.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    @Test
    fun transportControlsStartAndStopPlayback() {
        waitFor("paused state") { state() == PlaybackStateCompat.STATE_PAUSED }

        media.transportControls.play()
        waitFor("playing") { service.isPlaying.value && state() == PlaybackStateCompat.STATE_PLAYING }

        media.transportControls.pause()
        waitFor("stopped by pause") { !service.isPlaying.value && state() == PlaybackStateCompat.STATE_PAUSED }

        media.transportControls.play()
        waitFor("playing again") { service.isPlaying.value }
        media.transportControls.stop()
        waitFor("stopped by stop") { !service.isPlaying.value && state() == PlaybackStateCompat.STATE_PAUSED }
    }

    @Test
    fun headsetPlayPauseButtonToggles() {
        pressHeadsetButton(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        waitFor("playing") { service.isPlaying.value }
        pressHeadsetButton(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        waitFor("stopped") { !service.isPlaying.value }
    }

    @Test
    fun metadataShowsAppAndPresetName() {
        waitFor("metadata") { media.metadata != null }
        assertEquals("TX-NOISE", media.metadata.getString(MediaMetadataCompat.METADATA_KEY_TITLE))
        waitFor("Pink preset") { media.metadata.getString(MediaMetadataCompat.METADATA_KEY_ARTIST) == "Pink" }

        InstrumentationRegistry.getInstrumentation().runOnMainSync { service.updateFader(0, 1f) }
        waitFor("Custom") { media.metadata.getString(MediaMetadataCompat.METADATA_KEY_ARTIST) == "Custom" }
    }
}
