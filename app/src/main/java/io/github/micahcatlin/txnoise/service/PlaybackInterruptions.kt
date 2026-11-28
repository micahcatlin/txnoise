package io.github.micahcatlin.txnoise.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat

/**
 * Stops playback when something else needs the audio output: another app or a call takes
 * audio focus, or headphones are disconnected. It never restarts playback.
 * See design/design_doc.md §2.8.
 *
 * Call [begin] before playback starts and [end] when it stops. [onInterrupted] runs on the
 * main thread, after this object has already ended.
 */
class PlaybackInterruptions(
    private val context: Context,
    private val onInterrupted: () -> Unit,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val focusRequest = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributesCompat.Builder()
                .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                .setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC)
                .build()
        )
        // Let the system lower the volume for short sounds instead of telling us to stop.
        .setWillPauseWhenDucked(false)
        .setOnAudioFocusChangeListener(::onAudioFocusChange, Handler(Looper.getMainLooper()))
        .build()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) interrupt()
        }
    }

    /** True between a successful [begin] and the next [end] or interruption. */
    var isActive = false
        private set

    /**
     * Requests audio focus and starts listening for headphone disconnects. Returns false,
     * and playback must not start, if focus is denied (for example during a phone call).
     */
    fun begin(): Boolean {
        if (isActive) return true
        val result = AudioManagerCompat.requestAudioFocus(audioManager, focusRequest)
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        ContextCompat.registerReceiver(
            context,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            // The system can still deliver its own broadcasts to a non-exported receiver.
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        isActive = true
        return true
    }

    /** Stops listening and gives up audio focus. Safe to call when not active. */
    fun end() {
        if (!isActive) return
        isActive = false
        context.unregisterReceiver(noisyReceiver)
        AudioManagerCompat.abandonAudioFocusRequest(audioManager, focusRequest)
    }

    private fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> interrupt()
            // AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: the system ducks us; keep playing.
            // AUDIOFOCUS_GAIN: we never restart playback on our own.
        }
    }

    private fun interrupt() {
        if (!isActive) return
        end()
        onInterrupted()
    }
}
