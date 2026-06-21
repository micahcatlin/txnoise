package com.example.noisemask.service

import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.example.noisemask.audio.AudioGraph
import com.example.noisemask.audio.NoiseGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Foreground service that runs the background audio playback thread and provides binder connections for UI.
 */
class AudioService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    private lateinit var notificationHelper: NotificationHelper
    val audioGraph: AudioGraph by lazy { AudioGraph(sampleRate.toDouble()) }

    // Playback Thread & AudioTrack variables
    private var playbackThread: Thread? = null
    private var isPlayingActive = false
    private var audioTrack: AudioTrack? = null

    // Block processing size
    private val sampleRate = 44100
    private val blockSamples = 512 // 512 samples gives ~11ms latency for quick UI updates

    // Binder for client UI connection
    private val binder = LocalBinder()

    // Service State flows shared with Bound clients
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _activePreset = MutableStateFlow(0) // Default to White (index 0)
    val activePreset: StateFlow<Int> = _activePreset.asStateFlow()

    private val _faderGains = MutableStateFlow(floatArrayOf(0f, 0f, 0f, 0f, 0f))
    val faderGains: StateFlow<FloatArray> = _faderGains.asStateFlow()

    // Real-time audio level (RMS) to drive the OLED display visualizer
    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    // Preset configurations in dB
    private val presetConfigurations = arrayOf(
        floatArrayOf(0f, 0f, 0f, 0f, 0f),        // White
        floatArrayOf(6f, 3f, 0f, -3f, -6f),      // Pink
        floatArrayOf(12f, 6f, 0f, -6f, -12f),    // Brown
        floatArrayOf(-6f, -3f, 0f, 3f, 6f),      // Blue
        floatArrayOf(2f, 1f, 0f, 1f, 2f)         // Grey
    )

    private val presetNames = arrayOf("White", "Pink", "Brown", "Blue", "Grey")

    inner class LocalBinder : Binder() {
        fun getService(): AudioService = this@AudioService
    }

    override fun onCreate() {
        super.onCreate()
        Log.d("AudioService", "onCreate called")
        
        notificationHelper = NotificationHelper(this)
        // audioGraph is now lazy-initialized
        
        // Ensure white noise texture is pre-generated
        NoiseGenerator.initialize()

        // Set default filter configuration (White noise, flat)
        applyPreset(0, saveToState = false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d("AudioService", "onStartCommand action: ${intent?.action}")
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

    override fun onBind(intent: Intent?): IBinder {
        Log.d("AudioService", "onBind called")
        return binder
    }

    /**
     * Toggles play/pause state.
     */
    fun togglePlayback() {
        setPlaybackActive(!isPlayingActive)
    }

    /**
     * Sets the playback active or inactive.
     */
    fun setPlaybackActive(active: Boolean) {
        try {
            if (isPlayingActive == active) return
            isPlayingActive = active
            _isPlaying.value = active

            if (active) {
                startPlayback()
                val presetName = getActivePresetName()
                val notification = notificationHelper.buildNotification(true, presetName)
                startForeground(NotificationHelper.NOTIFICATION_ID, notification)
            } else {
                stopPlayback()
                val presetName = getActivePresetName()
                notificationHelper.updateNotification(false, presetName)
                stopForeground(STOP_FOREGROUND_DETACH)
            }
        } catch (e: Exception) {
            println("AUDIO_SERVICE_ERROR: ${e.message}")
            e.printStackTrace()
            isPlayingActive = false
            _isPlaying.value = false
        }
    }

    /**
     * Updates an individual fader gain (index 0-4) in dB.
     */
    fun updateFader(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..4) return
        
        val currentGains = _faderGains.value.clone()
        currentGains[bandIndex] = gainDb.coerceIn(-15f, 15f)
        _faderGains.value = currentGains

        // Any custom slider movement invalidates the perfect presets (marks active preset as -1: Custom)
        var matchesPresetIndex = -1
        for (i in presetConfigurations.indices) {
            if (presetConfigurations[i].contentEquals(currentGains)) {
                matchesPresetIndex = i
                break
            }
        }
        _activePreset.value = matchesPresetIndex

        // Pass to DSP Graph
        audioGraph.updateBand(bandIndex, gainDb.toDouble())
        
        // Update service notification if running in foreground
        if (isPlayingActive) {
            notificationHelper.updateNotification(true, getActivePresetName())
        }
    }

    /**
     * Imposes a preset configuration onto the sliders and updates the DSP graph.
     */
    fun applyPreset(presetIndex: Int, saveToState: Boolean = true) {
        if (presetIndex !in presetConfigurations.indices) return
        
        _activePreset.value = presetIndex
        val targetGains = presetConfigurations[presetIndex].clone()
        _faderGains.value = targetGains

        // Update all 5 DSP bands
        for (i in 0 until 5) {
            audioGraph.updateBand(i, targetGains[i].toDouble())
        }

        if (isPlayingActive && saveToState) {
            notificationHelper.updateNotification(true, getActivePresetName())
        }
    }

    private fun getActivePresetName(): String {
        val index = _activePreset.value
        return if (index in presetNames.indices) presetNames[index] else "Custom"
    }

    private fun startPlayback() {
        stopPlayback() // Guard against double creation

        // 1. Create AudioTrack in Streaming Mode with Float PCM encoding
        val minBufferSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        val bufferSize = (minBufferSize * 2).coerceAtLeast(blockSamples * 4)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioGraph.reset()
        audioTrack?.play()

        // 2. Start high-priority audio processing thread
        playbackThread = thread(
            name = "AudioPlaybackThread",
            priority = Thread.MAX_PRIORITY,
            start = true
        ) {
            val noiseBuffer = NoiseGenerator.getBuffer()
            val writeBuffer = FloatArray(blockSamples)
            var noiseReadIndex = 0

            try {
                while (isPlayingActive) {
                    val track = audioTrack ?: break
                    
                    // Run biquad filters on a block of white noise
                    noiseReadIndex = audioGraph.processBlock(
                        noiseBuffer = noiseBuffer,
                        outputBuffer = writeBuffer,
                        numSamples = blockSamples,
                        readIndex = noiseReadIndex
                    )

                    // Calculate real-time root-mean-square (RMS) level for visualizer
                    var sumSq = 0f
                    for (i in 0 until blockSamples) {
                        val sample = writeBuffer[i]
                        sumSq += sample * sample
                    }
                    val rms = sqrt(sumSq / blockSamples)
                    _audioLevel.value = rms

                    // Write PCM float block to AudioTrack
                    track.write(writeBuffer, 0, blockSamples, AudioTrack.WRITE_BLOCKING)
                }
            } catch (e: Exception) {
                Log.e("AudioService", "Error in playback loop", e)
            }
        }
    }

    private fun stopPlayback() {
        _audioLevel.value = 0f

        playbackThread?.join(500)
        playbackThread = null

        audioTrack?.apply {
            try {
                stop()
                release()
            } catch (e: Exception) {
                Log.e("AudioService", "Error releasing AudioTrack", e)
            }
        }
        audioTrack = null
    }

    override fun onDestroy() {
        Log.d("AudioService", "onDestroy called")
        stopPlayback()
        serviceJob.cancel()
        super.onDestroy()
    }
}
