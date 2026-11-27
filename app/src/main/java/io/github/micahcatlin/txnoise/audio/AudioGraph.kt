package io.github.micahcatlin.txnoise.audio

import kotlin.math.PI
import kotlin.math.sin

/**
 * Manages the processing graph of biquad filters in series.
 * Chains: Noise -> fixed headroom gain -> 7 peaking bands (60 Hz, 150 Hz, 400 Hz, 1 kHz, 2.5 kHz, 6 kHz, 14 kHz)
 *         -> fixed 12 kHz low-pass (hearing safety) -> Output
 */
class AudioGraph(private val sampleRate: Double = 44100.0) {

    // Instantiate our 7 filter stages
    val filters = arrayOf(
        BiquadFilter(BiquadFilter.Type.PEAKING, 60.0, 1.0),      // Band 1: 60 Hz Peaking
        BiquadFilter(BiquadFilter.Type.PEAKING, 150.0, 1.0),      // Band 2: 150 Hz
        BiquadFilter(BiquadFilter.Type.PEAKING, 400.0, 1.0),      // Band 3: 400 Hz
        BiquadFilter(BiquadFilter.Type.PEAKING, 1000.0, 1.0),     // Band 4: 1 kHz
        BiquadFilter(BiquadFilter.Type.PEAKING, 2500.0, 1.0),     // Band 5: 2.5 kHz
        BiquadFilter(BiquadFilter.Type.PEAKING, 6000.0, 1.0),     // Band 6: 6 kHz
        BiquadFilter(BiquadFilter.Type.PEAKING, 14000.0, 0.7071) // Band 7: 14 kHz
    )

    /**
     * Static hearing-safety stage after the EQ: a 6th-order Butterworth low-pass at
     * [SAFETY_CUTOFF_HZ], built from three biquads. Flat to about 10 kHz, -3 dB at 12 kHz,
     * about -24 dB at 15 kHz and -56 dB at 18 kHz. No user setting changes it. It runs last
     * so it also removes high harmonics from the per-stage clamp in [BiquadFilter.process].
     * See design/design_doc.md §2.6.
     */
    val safetyFilters: Array<BiquadFilter> = Array(SAFETY_ORDER / 2) { k ->
        // Butterworth pole pair k has Q = 1 / (2 sin((2k + 1)π / 2n)).
        val q = 1.0 / (2.0 * sin((2 * k + 1) * PI / (2 * SAFETY_ORDER)))
        BiquadFilter(BiquadFilter.Type.LOW_PASS, SAFETY_CUTOFF_HZ, q).apply { update(0.0, sampleRate) }
    }

    /** Every filter a sample passes through, in order. */
    val allStages: List<BiquadFilter> get() = filters.toList() + safetyFilters

    fun updateBand(bandIndex: Int, gainDb: Double) {
        if (bandIndex in filters.indices) {
            filters[bandIndex].update(gainDb.coerceIn(-15.0, 15.0), sampleRate)
        }
    }

    fun reset() {
        filters.forEach { it.reset() }
        safetyFilters.forEach { it.reset() }
    }

    fun processBlock(
        noiseBuffer: FloatArray,
        outputBuffer: FloatArray,
        numSamples: Int,
        readIndex: Int
    ): Int {
        var currentReadIndex = readIndex
        val noiseSize = noiseBuffer.size

        for (i in 0 until numSamples) {
            var sample = noiseBuffer[currentReadIndex] * HEADROOM_GAIN

            currentReadIndex++
            if (currentReadIndex >= noiseSize) currentReadIndex = 0

            for (filter in filters) {
                sample = filter.process(sample)
            }
            for (filter in safetyFilters) {
                sample = filter.process(sample)
            }

            outputBuffer[i] = sample
        }

        return currentReadIndex
    }

    companion object {
        /**
         * Fixed attenuation applied to the noise before the EQ, so that no fader setting can
         * push a sample past full scale (±1.0, where the device clips) or into the ±2 clamp
         * in [BiquadFilter.process]. Clipping adds harsh broadband distortion, including
         * energy above the safety low-pass. See design/design_doc.md §2.7.
         */
        const val HEADROOM_DB = 25.0
        val HEADROOM_GAIN: Float = Math.pow(10.0, -HEADROOM_DB / 20.0).toFloat()

        const val SAFETY_CUTOFF_HZ = 12000.0
        const val SAFETY_ORDER = 6
    }
}
