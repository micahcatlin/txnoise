package io.github.micahcatlin.txnoise.ui

import io.github.micahcatlin.txnoise.audio.BiquadFilter
import kotlin.math.*

/**
 * Utility class for calculating the frequency response of the DSP graph
 * for visual representation in the SpectrumDisplayView.
 */
object SpectrumMathUtils {

    /**
     * Calculates the cumulative gain (in dB) at a specific frequency for a given set of filter settings.
     * 
     * @param frequency The frequency at which to calculate gain.
     * @param filters The array of BiquadFilters in the chain.
     * @param sampleRate The system sample rate.
     * @return The cumulative gain in dB.
     */
    fun calculateCumulativeGain(
        frequency: Double,
        filters: Array<BiquadFilter>,
        sampleRate: Double
    ): Double {
        var totalGainDb = 0.0

        for (filter in filters) {
            totalGainDb += calculateFilterGainAtFrequency(filter, frequency, sampleRate)
        }

        return totalGainDb
    }

    private fun calculateFilterGainAtFrequency(
        filter: BiquadFilter,
        frequency: Double,
        sampleRate: Double
    ): Double {
        // We use the filter's coefficients to calculate the magnitude response at [frequency].
        // For a biquad filter:
        // H(z) = (b0 + b1*z^-1 + b2*z^-2) / (1 + a1*z^-1 + a2*z^-2)
        // At steady state for a sinusoid: z = e^(-j * w0)
        
        val w = 2.0 * Math.PI * frequency / sampleRate
        val cosW = cos(w)
        val sinW = sin(w)
        
        val cos2w = cos(2.0 * w)
        val sin2w = sin(2.0 * w)
        
        val dReal = 1.0 + filter.a1 * cosW + filter.a2 * cos2w
        val dImag = -filter.a1 * sinW - filter.a2 * sin2w
        
        val nReal = filter.b0 + filter.b1 * cosW + filter.b2 * cos2w
        val nImag = -filter.b1 * sinW - filter.b2 * sin2w
        
        val magnitudeSquared = (nReal * nReal + nImag * nImag) / (dReal * dReal + dImag * dImag)
        
        return 10.0 * log10(magnitudeSquared)
    }
}
