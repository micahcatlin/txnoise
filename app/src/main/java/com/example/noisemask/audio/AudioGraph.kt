package com.example.noisemask.audio

/**
 * Manages the processing graph of biquad filters in series.
 * Chains: Noise -> Low Shelf -> Peaking 1 -> Peaking 2 -> Peaking 3 -> Peaking 4 -> Peaking 5 -> High Shelf -> Output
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

    fun updateBand(bandIndex: Int, gainDb: Double) {
        if (bandIndex in filters.indices) {
            filters[bandIndex].update(gainDb.coerceIn(-15.0, 15.0), sampleRate)
        }
    }

    fun reset() {
        filters.forEach { it.reset() }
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
            var sample = noiseBuffer[currentReadIndex]
            
            currentReadIndex++
            if (currentReadIndex >= noiseSize) currentReadIndex = 0

            for (filter in filters) {
                sample = filter.process(sample)
            }

            outputBuffer[i] = sample
        }

        return currentReadIndex
    }
}
