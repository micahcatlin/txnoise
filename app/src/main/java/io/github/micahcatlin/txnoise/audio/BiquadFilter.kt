package io.github.micahcatlin.txnoise.audio

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.pow

/**
 * A standard Direct Form I Biquad IIR Filter.
 * Calculations are performed in Double precision to ensure numerical stability,
 * particularly for low-frequency bands (e.g., 60 Hz).
 */
class BiquadFilter(
    val type: Type,
    val centerFrequency: Double,
    val q: Double
) {
    enum class Type {
        LOW_SHELF,
        PEAKING,
        HIGH_SHELF,
        /** Second-order low-pass; ignores the gain. */
        LOW_PASS
    }

    // Coeffs (normalized by a0)
    var b0 = 0.0
        private set
    var b1 = 0.0
        private set
    var b2 = 0.0
        private set
    var a1 = 0.0
        private set
    var a2 = 0.0
        private set

    // Delay state history
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    // Store the active gain in dB
    private var activeGainDb = 0.0

    init {
        // Initialize with flat 0 dB gain
        update(0.0, 44100.0)
    }

    /**
     * Re-calculate filter coefficients based on the target gain in dB and sample rate.
     */
    fun update(gainDb: Double, sampleRate: Double) {
        activeGainDb = gainDb

        // Calculate intermediate variables
        val aVal = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * Math.PI * centerFrequency / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q)

        var b0Raw = 0.0
        var b1Raw = 0.0
        var b2Raw = 0.0
        var a0Raw = 1.0
        var a1Raw = 0.0
        var a2Raw = 0.0

        when (type) {
            Type.LOW_SHELF -> {
                val beta = 2.0 * sqrt(aVal) * alpha
                b0Raw = aVal * ((aVal + 1.0) - (aVal - 1.0) * cosW0 + beta)
                b1Raw = 2.0 * aVal * ((aVal - 1.0) - (aVal + 1.0) * cosW0)
                b2Raw = aVal * ((aVal + 1.0) - (aVal - 1.0) * cosW0 - beta)
                a0Raw = (aVal + 1.0) + (aVal - 1.0) * cosW0 + beta
                a1Raw = -2.0 * ((aVal - 1.0) + (aVal + 1.0) * cosW0)
                a2Raw = (aVal + 1.0) + (aVal - 1.0) * cosW0 - beta
            }
            Type.PEAKING -> {
                b0Raw = 1.0 + alpha * aVal
                b1Raw = -2.0 * cosW0
                b2Raw = 1.0 - alpha * aVal
                a0Raw = 1.0 + alpha / aVal
                a1Raw = -2.0 * cosW0
                a2Raw = 1.0 - alpha / aVal
            }
            Type.HIGH_SHELF -> {
                val beta = 2.0 * sqrt(aVal) * alpha
                b0Raw = aVal * ((aVal + 1.0) + (aVal - 1.0) * cosW0 + beta)
                b1Raw = -2.0 * aVal * ((aVal - 1.0) + (aVal + 1.0) * cosW0)
                b2Raw = aVal * ((aVal + 1.0) + (aVal - 1.0) * cosW0 - beta)
                a0Raw = (aVal + 1.0) - (aVal - 1.0) * cosW0 + beta
                a1Raw = 2.0 * ((aVal - 1.0) - (aVal + 1.0) * cosW0)
                a2Raw = (aVal + 1.0) - (aVal - 1.0) * cosW0 - beta
            }
            Type.LOW_PASS -> {
                b0Raw = (1.0 - cosW0) / 2.0
                b1Raw = 1.0 - cosW0
                b2Raw = (1.0 - cosW0) / 2.0
                a0Raw = 1.0 + alpha
                a1Raw = -2.0 * cosW0
                a2Raw = 1.0 - alpha
            }
        }

        // Normalize all coefficients by a0
        b0 = b0Raw / a0Raw
        b1 = b1Raw / a0Raw
        b2 = b2Raw / a0Raw
        a1 = a1Raw / a0Raw
        a2 = a2Raw / a0Raw
    }

    /**
     * Process a single input sample through the Direct Form I filter.
     */
    fun process(x: Float): Float {
        val xDouble = x.toDouble()
        
        // Direct Form I difference equation
        val yDouble = b0 * xDouble + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        
        // Shift history states
        x2 = x1
        x1 = xDouble
        y2 = y1
        y1 = yDouble

        // Prevent numerical overflow and clamp output to dynamic limits
        return yDouble.toFloat().coerceIn(-2.0f, 2.0f)
    }

    /**
     * Clear delay history to prevent pops/clicks when restarting playback.
     */
    fun reset() {
        x1 = 0.0
        x2 = 0.0
        y1 = 0.0
        y2 = 0.0
    }
}
