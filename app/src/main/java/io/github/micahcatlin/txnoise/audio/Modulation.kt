package io.github.micahcatlin.txnoise.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

/**
 * Modulation settings. See design/design_doc.md §2.5.
 *
 * @param enabled whether Modulation is on.
 * @param depthDb how far each band swings above and below its fader setting.
 * @param periodSeconds time for one full cycle.
 * @param bandMask which bands Modulation moves; bit 0 is the 60 Hz band.
 */
data class ModulationSettings(
    val enabled: Boolean = false,
    val depthDb: Float = Modulation.DEFAULT_DEPTH_DB,
    val periodSeconds: Float = Modulation.DEFAULT_PERIOD_S,
    val bandMask: Int = Modulation.ALL_BANDS,
) {
    fun isBandEnabled(band: Int): Boolean = bandMask and (1 shl band) != 0

    fun withBand(band: Int, on: Boolean): ModulationSettings =
        copy(bandMask = if (on) bandMask or (1 shl band) else bandMask and (1 shl band).inv())

    /** Values limited to the allowed ranges, for settings read from storage. */
    fun sanitized(): ModulationSettings = copy(
        depthDb = depthDb.coerceIn(Modulation.MIN_DEPTH_DB, Modulation.MAX_DEPTH_DB),
        periodSeconds = periodSeconds.coerceIn(Modulation.MIN_PERIOD_S, Modulation.MAX_PERIOD_S),
        bandMask = bandMask and Modulation.ALL_BANDS,
    )
}

object Modulation {
    const val BAND_COUNT = 7
    const val ALL_BANDS = (1 shl BAND_COUNT) - 1

    const val MIN_DEPTH_DB = 0f
    const val MAX_DEPTH_DB = 6f
    const val DEFAULT_DEPTH_DB = 3f

    const val MIN_PERIOD_S = 4f
    const val MAX_PERIOD_S = 120f
    const val DEFAULT_PERIOD_S = 20f

    /** Time for a band's swing to fade fully in or out. */
    const val RAMP_SECONDS = 1.0

    private const val MIN_GAIN_DB = -15f
    private const val MAX_GAIN_DB = 15f

    /** Maps a slider position in [0, 1] to a period, on a logarithmic scale. */
    fun periodFromPosition(position: Float): Float {
        val p = position.coerceIn(0f, 1f).toDouble()
        return exp(ln(MIN_PERIOD_S.toDouble()) + p * (ln(MAX_PERIOD_S.toDouble()) - ln(MIN_PERIOD_S.toDouble()))).toFloat()
    }

    /** Inverse of [periodFromPosition]. */
    fun positionFromPeriod(periodSeconds: Float): Float {
        val t = periodSeconds.coerceIn(MIN_PERIOD_S, MAX_PERIOD_S).toDouble()
        return ((ln(t) - ln(MIN_PERIOD_S.toDouble())) / (ln(MAX_PERIOD_S.toDouble()) - ln(MIN_PERIOD_S.toDouble()))).toFloat()
    }

    /**
     * Effective gains: each band's fader gain plus `depth × weight × sin(phase − 2πi/7)`,
     * clamped to the fader range. [weights] (0–1 per band) fade each band's swing in and out.
     */
    fun effectiveGains(faderGains: FloatArray, depthDb: Float, phase: Double, weights: FloatArray): FloatArray =
        FloatArray(faderGains.size) { i ->
            val w = weights.getOrElse(i) { 0f }
            if (w == 0f) faderGains[i]
            else (faderGains[i] + depthDb * w * sin(phase - 2.0 * PI * i / BAND_COUNT).toFloat())
                .coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        }

    /** Effective gains at playback time [tSeconds] with every enabled band at full depth. */
    fun effectiveGainsAt(faderGains: FloatArray, settings: ModulationSettings, tSeconds: Double): FloatArray {
        val weights = FloatArray(faderGains.size) { i -> if (settings.enabled && settings.isBandEnabled(i)) 1f else 0f }
        return effectiveGains(faderGains, settings.depthDb, 2.0 * PI * tSeconds / settings.periodSeconds, weights)
    }
}

/**
 * Running state of the Modulation oscillator, advanced by the audio thread once per block.
 * Not thread safe: use from one thread only.
 */
class ModulationEngine(bandCount: Int = Modulation.BAND_COUNT) {
    /** Oscillator phase in radians, in [0, 2π). */
    var phase = 0.0
        private set

    /** How much of each band's swing is applied, ramped between 0 and 1. */
    val weights = FloatArray(bandCount)

    /** Back to the start of a cycle with every band's swing faded out, as when playback starts. */
    fun reset() {
        phase = 0.0
        weights.fill(0f)
    }

    /** True while any band is swinging or fading. */
    val isActive: Boolean get() = weights.any { it > 0f }

    /** Gains to apply now, for the current phase and weights. */
    fun gains(faderGains: FloatArray, settings: ModulationSettings): FloatArray =
        Modulation.effectiveGains(faderGains, settings.depthDb, phase, weights)

    /** Moves time forward by [seconds]: advances the phase and ramps each band toward its target. */
    fun advance(settings: ModulationSettings, seconds: Double) {
        val step = (seconds / Modulation.RAMP_SECONDS).toFloat()
        for (i in weights.indices) {
            val target = if (settings.enabled && settings.isBandEnabled(i)) 1f else 0f
            weights[i] = if (weights[i] < target) (weights[i] + step).coerceAtMost(target)
            else (weights[i] - step).coerceAtLeast(target)
        }
        // Advancing the phase (rather than computing it from elapsed time) keeps the wave
        // continuous when the period changes.
        phase = (phase + 2.0 * PI * seconds / settings.periodSeconds) % (2.0 * PI)
    }
}
