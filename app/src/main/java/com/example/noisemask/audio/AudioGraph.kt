package com.example.noisemask.audio

/**
 * Manages the processing graph of biquad filters in series.
 * Chains: Noise -> Low Shelf -> Peaking 1 -> Peaking 2 -> Peaking 3 -> High Shelf -> Output
 */
class AudioGraph(private val sampleRate: Double = 44100.0) {

    // Instantiate our 5 filter stages
    val filters = arrayOf(
        BiquadFilter(BiquadFilter.Type.LOW_SHELF, 60.0, 0.7071),  // Band 1: 60 Hz Low Shelf
        BiquadFilter(BiquadFilter.Type.PEAKING, 230.0, 1.0),      // Band 2: 230 Hz Peaking
        BiquadFilter(BiquadFilter.Type.PEAKING, 910.0, 1.0),      // Band 3: 910 Hz Peaking
        BiquadFilter(BiquadFilter.Type.PEAKING, 4000.0, 1.0),     // Band 4: 4.0 kHz Peaking
        BiquadFilter(BiquadFilter.Type.HIGH_SHELF, 14000.0, 0.7071) // Band 5: 14.0 kHz High Shelf
    )

    /**
     * Updates the gain (in dB) of a specific band and triggers coefficient re-computation.
     * @param bandIndex 0-4 matching the faders.
     * @param gainDb Target gain in range [-15.0, 15.0].
     */
    fun updateBand(bandIndex: Int, gainDb: Double) {
        if (bandIndex in filters.indices) {
            filters[bandIndex].update(gainDb.coerceIn(-15.0, 15.0), sampleRate)
        }
    }

    /**
     * Resets the history state of all filters in the chain to prevent transition clicks.
     */
    fun reset() {
        filters.forEach { it.reset() }
    }

    /**
     * Processes a block of samples. Takes a raw noise source, feeds it sequentially
     * through the 5 biquad filters, and writes the output samples.
     * 
     * @param noiseBuffer The pre-generated White Noise texture buffer.
     * @param outputBuffer The buffer to write processed samples to.
     * @param numSamples The number of samples to process in this block.
     * @param readIndex Current read pointer in the loopable noise texture.
     * @return The updated read pointer in the noise texture.
     */
    fun processBlock(
        noiseBuffer: FloatArray,
        outputBuffer: FloatArray,
        numSamples: Int,
        readIndex: Int
    ): Int {
        var currentReadIndex = readIndex
        val noiseSize = noiseBuffer.size

        for (i in 0 until numSamples) {
            // 1. Fetch raw white noise sample
            var sample = noiseBuffer[currentReadIndex]
            
            // Increment & loop read index
            currentReadIndex++
            if (currentReadIndex >= noiseSize) {
                currentReadIndex = 0
            }

            // 2. Feed sample through the 5 filters in series
            sample = filters[0].process(sample) // Low Shelf
            sample = filters[1].process(sample) // Peaking 230 Hz
            sample = filters[2].process(sample) // Peaking 910 Hz
            sample = filters[3].process(sample) // Peaking 4.0 kHz
            sample = filters[4].process(sample) // High Shelf

            // 3. Write final shaped sample to output buffer
            outputBuffer[i] = sample
        }

        return currentReadIndex
    }
}
