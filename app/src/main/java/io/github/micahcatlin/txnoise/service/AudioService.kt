package io.github.micahcatlin.txnoise.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Binder
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import io.github.micahcatlin.txnoise.MainActivity
import io.github.micahcatlin.txnoise.audio.AudioGraph
import io.github.micahcatlin.txnoise.audio.ModulationEngine
import io.github.micahcatlin.txnoise.audio.ModulationSettings
import io.github.micahcatlin.txnoise.audio.NoiseGenerator
import io.github.micahcatlin.txnoise.data.AudioSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

class AudioService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    /**
     * Saves the play state. Not cancelled in [onDestroy], so a save started just before the
     * service ends (for example by the notification's Close action) still completes. One
     * thread at a time, so saves reach DataStore in the order playback changed.
     */
    private val saveScope = CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())
    private val repository by lazy { AudioSettingsRepository(applicationContext) }

    private lateinit var notificationHelper: NotificationHelper
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var interruptions: PlaybackInterruptions
    private var publishedPresetName: String? = null

    /** For in-process media controllers, such as the instrumented tests. */
    val sessionToken: MediaSessionCompat.Token get() = mediaSession.sessionToken

    /** Commands from the media session: notification, lock screen, headset buttons. */
    internal val sessionCallback = object : MediaSessionCompat.Callback() {
        override fun onPlay() = setPlaybackActive(true)
        // The app has no separate pause: Pause and Stop both stop playback (§2.8).
        override fun onPause() = setPlaybackActive(false)
        override fun onStop() = setPlaybackActive(false)
    }
    val audioGraph: AudioGraph by lazy { AudioGraph(sampleRate.toDouble()) }

    private var playbackThread: Thread? = null
    @Volatile private var isPlayingActive = false
    private var audioTrack: AudioTrack? = null

    private val sampleRate = 44100
    private val blockSamples = 512

    private val binder = LocalBinder()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _activePreset = MutableStateFlow(0)
    val activePreset: StateFlow<Int> = _activePreset.asStateFlow()

    private val _faderGains = MutableStateFlow(FloatArray(7) { 0f })
    val faderGains: StateFlow<FloatArray> = _faderGains.asStateFlow()

    private val _modulation = MutableStateFlow(ModulationSettings())
    val modulation: StateFlow<ModulationSettings> = _modulation.asStateFlow()

    /**
     * Gains the audio is actually using: the fader gains plus any Modulation swing.
     * Published about 30 times a second while playing; equal to the fader gains when stopped.
     */
    private val _effectiveGains = MutableStateFlow(FloatArray(7) { 0f })
    val effectiveGains: StateFlow<FloatArray> = _effectiveGains.asStateFlow()

    private val presetConfigurations = arrayOf(
        FloatArray(7) { 0f },
        floatArrayOf(6f, 3f, 1f, 0f, -1f, -3f, -6f),
        floatArrayOf(12f, 8f, 4f, 0f, -4f, -8f, -12f),
        floatArrayOf(-6f, -3f, 0f, 3f, 6f, 9f, 12f),
        floatArrayOf(2f, 1.5f, 1f, 0f, 1f, 1.5f, 2f)
    )

    private val presetNames = arrayOf("White", "Pink", "Brown", "Blue", "Grey")

    inner class LocalBinder : Binder() {
        fun getService(): AudioService = this@AudioService
    }

    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSessionCompat(this, "TX-NOISE").apply {
            setCallback(sessionCallback)
            setSessionActivity(
                PendingIntent.getActivity(
                    this@AudioService, 0, Intent(this@AudioService, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            isActive = true
        }
        notificationHelper = NotificationHelper(this, mediaSession.sessionToken)
        interruptions = PlaybackInterruptions(this) { setPlaybackActive(false) }
        NoiseGenerator.initialize()
        applyPreset(0, saveToState = false)
        publishSessionState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            NotificationHelper.ACTION_PLAY -> setPlaybackActive(true)
            NotificationHelper.ACTION_PAUSE -> setPlaybackActive(false)
            NotificationHelper.ACTION_STOP -> {
                setPlaybackActive(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    /**
     * Starts or stops playback, whatever asked for it: the app's buttons, the media session,
     * the notification, or an interruption. Starting needs audio focus; if it is denied,
     * playback stays stopped. The resulting state is always saved (§2.8).
     */
    fun setPlaybackActive(active: Boolean) {
        if (isPlayingActive == active) {
            savePlaybackState(active)
            return
        }
        if (active && !interruptions.begin()) {
            savePlaybackState(false)
            return
        }
        isPlayingActive = active
        _isPlaying.value = active

        if (active) {
            startPlayback()
            startForeground(NotificationHelper.NOTIFICATION_ID, notificationHelper.buildNotification(true, getActivePresetName()))
        } else {
            interruptions.end()
            stopPlayback()
            notificationHelper.updateNotification(false, getActivePresetName())
            stopForeground(STOP_FOREGROUND_DETACH)
        }
        publishSessionState()
        savePlaybackState(active)
    }

    private fun savePlaybackState(playing: Boolean) {
        saveScope.launch { repository.savePlaybackState(playing) }
    }

    /** Publishes the play state, and the preset name when it has changed, to the media session. */
    private fun publishSessionState() {
        val playing = isPlayingActive
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    if (playing) 1f else 0f,
                )
                .build()
        )
        val presetName = getActivePresetName()
        if (presetName != publishedPresetName) {
            mediaSession.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, "TX-NOISE")
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, presetName)
                    .build()
            )
            publishedPresetName = presetName
        }
    }

    fun updateFader(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..6) return
        
        val currentGains = _faderGains.value.clone()
        currentGains[bandIndex] = gainDb.coerceIn(-15f, 15f)
        _faderGains.value = currentGains

        var matchesPresetIndex = -1
        for (i in presetConfigurations.indices) {
            if (presetConfigurations[i].contentEquals(currentGains)) {
                matchesPresetIndex = i
                break
            }
        }
        _activePreset.value = matchesPresetIndex
        if (::mediaSession.isInitialized && getActivePresetName() != publishedPresetName) publishSessionState()

        // While playing, the audio thread applies gains each block (with any Modulation).
        if (!isPlayingActive) {
            audioGraph.updateBand(bandIndex, gainDb.toDouble())
            _effectiveGains.value = currentGains
        }

        if (isPlayingActive) {
            notificationHelper.updateNotification(true, getActivePresetName())
        }
    }

    fun applyPreset(presetIndex: Int, saveToState: Boolean = true) {
        if (presetIndex !in presetConfigurations.indices) return
        
        _activePreset.value = presetIndex
        if (::mediaSession.isInitialized && getActivePresetName() != publishedPresetName) publishSessionState()
        val targetGains = presetConfigurations[presetIndex].clone()
        _faderGains.value = targetGains

        if (!isPlayingActive) {
            for (i in 0 until 7) {
                audioGraph.updateBand(i, targetGains[i].toDouble())
            }
            _effectiveGains.value = targetGains
        }

        if (isPlayingActive && saveToState) {
            notificationHelper.updateNotification(true, getActivePresetName())
        }
    }

    fun setModulation(settings: ModulationSettings) {
        _modulation.value = settings.sanitized()
    }

    fun setModulationEnabled(enabled: Boolean) = setModulation(_modulation.value.copy(enabled = enabled))
    fun setModulationDepth(depthDb: Float) = setModulation(_modulation.value.copy(depthDb = depthDb))
    fun setModulationPeriod(periodSeconds: Float) = setModulation(_modulation.value.copy(periodSeconds = periodSeconds))
    fun setModulationBand(band: Int, on: Boolean) = setModulation(_modulation.value.withBand(band, on))

    private fun getActivePresetName(): String {
        val index = _activePreset.value
        return if (index in presetNames.indices) presetNames[index] else "Custom"
    }

    private fun startPlayback() {
        stopPlayback()
        val minBufferSize = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val bufferSize = (minBufferSize * 2).coerceAtLeast(blockSamples * 4)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioGraph.reset()
        audioTrack?.play()

        playbackThread = thread(name = "AudioPlaybackThread", priority = Thread.MAX_PRIORITY, start = true) {
            val noiseBuffer = NoiseGenerator.getBuffer()
            val writeBuffer = FloatArray(blockSamples)
            var noiseReadIndex = 0
            val blockSeconds = blockSamples.toDouble() / sampleRate
            val modulationEngine = ModulationEngine()
            val applied = FloatArray(7) { Float.NaN }
            var blocksSincePublish = 0

            try {
                while (isPlayingActive) {
                    val track = audioTrack ?: break
                    // This thread is the only writer of filter gains while playing.
                    val gains = modulationEngine.gains(_faderGains.value, _modulation.value)
                    for (i in gains.indices) {
                        if (gains[i] != applied[i]) {
                            audioGraph.updateBand(i, gains[i].toDouble())
                            applied[i] = gains[i]
                        }
                    }
                    if (++blocksSincePublish >= 3) { // about every 35 ms
                        _effectiveGains.value = gains
                        blocksSincePublish = 0
                    }
                    modulationEngine.advance(_modulation.value, blockSeconds)
                    noiseReadIndex = audioGraph.processBlock(noiseBuffer, writeBuffer, blockSamples, noiseReadIndex)
                    track.write(writeBuffer, 0, blockSamples, AudioTrack.WRITE_BLOCKING)
                }
            } catch (e: Exception) { Log.e("AudioService", "Error in playback loop", e) }
        }
    }

    private fun stopPlayback() {
        playbackThread?.join(500)
        playbackThread = null
        audioTrack?.apply { stop(); release() }
        audioTrack = null
        // Back to the plain fader gains.
        val gains = _faderGains.value
        for (i in gains.indices) audioGraph.updateBand(i, gains[i].toDouble())
        _effectiveGains.value = gains
    }

    override fun onDestroy() {
        interruptions.end()
        stopPlayback()
        mediaSession.release()
        serviceJob.cancel()
        super.onDestroy()
    }
}
