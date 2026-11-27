package io.github.micahcatlin.txnoise.audio

import kotlin.random.Random

/**
 * Pre-generates and holds a loopable 5-second white noise buffer (Stored Audio Texture).
 * This eliminates the runtime overhead of random number generation at 44.1 kHz.
 */
object NoiseGenerator {
    private const val PLAYBACK_DURATION_SECONDS = 5
    private const val SAMPLE_RATE = 44100
    private const val TOTAL_SAMPLES = PLAYBACK_DURATION_SECONDS * SAMPLE_RATE

    // The immutable noise buffer
    private lateinit var noiseBuffer: FloatArray

    /**
     * Initializes the loopable noise texture buffer.
     * This should be called once at startup (e.g., in Application class or Service initialization).
     */
    fun initialize() {
        if (::noiseBuffer.isInitialized) return
        
        val buffer = FloatArray(TOTAL_SAMPLES)
        val random = Random(42) // Fixed seed ensures consistent texture but pseudorandom character
        
        for (i in 0 until TOTAL_SAMPLES) {
            // Generate uniform noise in range [-1.0f, 1.0f]
            buffer[i] = random.nextFloat() * 2.0f - 1.0f
        }
        
        noiseBuffer = buffer
    }

    /**
     * Retrieves the pre-generated white noise buffer.
     */
    fun getBuffer(): FloatArray {
        if (!::noiseBuffer.isInitialized) {
            initialize()
        }
        return noiseBuffer
    }

    /**
     * Gets the total size of the pre-generated buffer.
     */
    fun getBufferSize(): Int = TOTAL_SAMPLES
}
