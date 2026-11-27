package io.github.micahcatlin.txnoise.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10

/**
 * Checks that no fader setting makes the output clip.
 *
 * The device clips float PCM at ±1.0 and [BiquadFilter.process] clamps each stage at ±2.0;
 * both turn the noise into broadband distortion. The noise texture is a fixed 5 s loop, so
 * rendering it is an exact check of every sample the app can play at a given setting.
 */
class OutputHeadroomTest {

    private val fs = 44100.0

    /** Every combination of faders at -15 or +15 dB, plus all-flat. */
    private val extremeSettings: List<FloatArray> =
        (0 until (1 shl 7)).map { mask -> FloatArray(7) { if (mask and (1 shl it) != 0) 15f else -15f } } +
            listOf(FloatArray(7))

    private val presets = listOf(
        floatArrayOf(6f, 3f, 1f, 0f, -1f, -3f, -6f),
        floatArrayOf(12f, 8f, 4f, 0f, -4f, -8f, -12f),
        floatArrayOf(-6f, -3f, 0f, 3f, 6f, 9f, 12f),
        floatArrayOf(2f, 1.5f, 1f, 0f, 1f, 1.5f, 2f),
    )

    /** Settings between the extremes, in case one of them peaks higher. */
    private val randomSettings = kotlin.random.Random(7).let { rnd ->
        List(200) { FloatArray(7) { rnd.nextInt(-15, 16).toFloat() } }
    }

    /** Single bands at +15 with the rest flat: the boosts most likely to stack in one place. */
    private val singleBoosts = (0 until 7).map { b -> FloatArray(7) { if (it == b) 15f else 0f } }

    private class Peaks(val output: Double, val internal: Double)

    /** Peak at the output and the largest peak at any stage, over two passes of the loop. */
    private fun peaks(gains: FloatArray): Peaks {
        val graph = AudioGraph(fs).apply { gains.forEachIndexed { i, g -> updateBand(i, g.toDouble()) } }
        val stages = graph.allStages
        val noise = NoiseGenerator.getBuffer()
        var outPeak = 0.0
        var stagePeak = 0.0
        for (pass in 0 until 2) {
            for (x in noise) {
                var s = x * AudioGraph.HEADROOM_GAIN
                for (f in stages) {
                    s = f.process(s)
                    if (pass == 1) stagePeak = maxOf(stagePeak, abs(s.toDouble()))
                }
                if (pass == 1) outPeak = maxOf(outPeak, abs(s.toDouble()))
            }
        }
        return Peaks(outPeak, stagePeak)
    }

    @Test
    fun noFaderSettingClips() {
        var worstOut = 0.0
        var worstInternal = 0.0
        var worstGains = FloatArray(7)
        for (gains in extremeSettings + presets + singleBoosts + randomSettings) {
            val p = peaks(gains)
            if (p.output > worstOut) { worstOut = p.output; worstGains = gains }
            worstInternal = maxOf(worstInternal, p.internal)
        }
        println(
            "Headroom %.1f dB: worst output peak %.3f (%.1f dBFS) at %s; worst stage peak %.3f".format(
                AudioGraph.HEADROOM_DB, worstOut, 20 * log10(worstOut), worstGains.contentToString(), worstInternal,
            )
        )
        assertTrue("output peak %.3f reaches full scale".format(worstOut), worstOut < MAX_OUTPUT_PEAK)
        assertTrue("a stage peaks at %.3f, inside the ±2 clamp".format(worstInternal), worstInternal < 2.0)
    }

    private companion object {
        /** Keep at least 1 dB below full scale. */
        const val MAX_OUTPUT_PEAK = 0.891
    }
}
