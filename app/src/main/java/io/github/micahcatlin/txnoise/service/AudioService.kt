package io.github.micahcatlin.txnoise.service

import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Binder
import android.os.IBinder
import android.util.Log
import io.github.micahcatlin.txnoise.audio.AudioGraph
import io.github.micahcatlin.txnoise.audio.ModulationEngine
import io.github.micahcatlin.txnoise.audio.ModulationSettings
import io.github.micahcatlin.txnoise.audio.NoiseGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.thread

class AudioService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    private lateinit var notificationHelper: NotificationHelper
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
        notificationHelper = NotificationHelper(this)
        NoiseGenerator.initialize()
        applyPreset(0, saveToState = false)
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

    fun setPlaybackActive(active: Boolean) {
        if (isPlayingActive == active) return
        isPlayingActive = active
        _isPlaying.value = active

        if (active) {
            startPlayback()
            startForeground(NotificationHelper.NOTIFICATION_ID, notificationHelper.buildNotification(true, getActivePresetName()))
        } else {
            stopPlayback()
            notificationHelper.updateNotification(false, getActivePresetName())
            stopForeground(STOP_FOREGROUND_DETACH)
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
        stopPlayback()
        serviceJob.cancel()
        super.onDestroy()
    }
}
