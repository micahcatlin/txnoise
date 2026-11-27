package io.github.micahcatlin.txnoise.audio

import io.github.micahcatlin.txnoise.audio.SpectrumAnalyzer.Spectrum
import io.github.micahcatlin.txnoise.audio.SpectrumAnalyzer.db
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Measures the spectrum of what [AudioGraph] actually outputs, as a hearing-safety check.
 *
 * Every test renders real samples through the graph and analyzes them with an FFT
 * ([SpectrumAnalyzer]); nothing here reads the filter coefficients except
 * [measuredBandEnergyMatchesFilterResponse], which uses them to check the analyzer itself.
 *
 * Power is reported in dB relative to a full-scale sine (mean square 0.5), so 0 dB is the
 * loudest undistorted tone the float output can carry.
 */
class OutputSpectrumTest {

    private val fs = 44100.0
    private val nyquist = fs / 2

    private val centers = doubleArrayOf(60.0, 150.0, 400.0, 1000.0, 2500.0, 6000.0, 14000.0)
    private val labels = arrayOf("60Hz", "150Hz", "400Hz", "1kHz", "2.5kHz", "6kHz", "14kHz")

    /** Region each fader is responsible for: geometric midpoints between neighbouring centers. */
    private val bandEdges = doubleArrayOf(
        20.0,
        sqrt(60.0 * 150.0), sqrt(150.0 * 400.0), sqrt(400.0 * 1000.0),
        sqrt(1000.0 * 2500.0), sqrt(2500.0 * 6000.0), sqrt(6000.0 * 14000.0),
        HF_LIMIT_HZ,
    )

    private val presets = linkedMapOf(
        "White" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f),
        "Pink" to floatArrayOf(6f, 3f, 1f, 0f, -1f, -3f, -6f),
        "Brown" to floatArrayOf(12f, 8f, 4f, 0f, -4f, -8f, -12f),
        "Blue" to floatArrayOf(-6f, -3f, 0f, 3f, 6f, 9f, 12f),
        "Grey" to floatArrayOf(2f, 1.5f, 1f, 0f, 1f, 1.5f, 2f),
    )

    /** Settings a user can reach that put the most energy at the top of the spectrum. */
    private val worstCases = linkedMapOf(
        "14kHz +15" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 15f),
        "6k+14k +15" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 15f, 15f),
        "All +15" to FloatArray(7) { 15f },
    )

    // ---------------------------------------------------------------------------------
    // Rendering helpers
    // ---------------------------------------------------------------------------------

    private fun graphWith(gains: FloatArray) = AudioGraph(fs).apply {
        gains.forEachIndexed { i, g -> updateBand(i, g.toDouble()) }
    }

    /**
     * Loops [input] through a graph set to [gains] twice and returns the second pass, so the
     * filters have settled. [input] is treated as periodic, as the service plays it.
     */
    private fun render(gains: FloatArray, input: FloatArray = NoiseGenerator.getBuffer()): FloatArray {
        val graph = graphWith(gains)
        val out = FloatArray(input.size)
        val next = graph.processBlock(input, out, input.size, 0)
        graph.processBlock(input, out, input.size, next)
        return out
    }

    /** What the device does to float PCM outside [-1, 1]. */
    private fun deviceClip(samples: FloatArray) = FloatArray(samples.size) { samples[it].coerceIn(-1f, 1f) }

    private fun clippedFraction(samples: FloatArray) = samples.count { abs(it) > 1f }.toDouble() / samples.size

    /** A sine that fits the FFT segment exactly, so its energy stays in one bin. */
    private fun binAlignedTone(approxHz: Double, amplitude: Double, segment: Int = 8192): Pair<Double, FloatArray> {
        val binWidth = fs / segment
        val hz = Math.round(approxHz / binWidth) * binWidth
        val n = NoiseGenerator.getBufferSize() / segment * segment
        return hz to FloatArray(n) { (amplitude * sin(2.0 * PI * hz * it / fs)).toFloat() }
    }

    private fun Spectrum.bandPowers() = DoubleArray(7) { power(bandEdges[it], bandEdges[it + 1]) }
    private fun Spectrum.hfPower() = power(HF_LIMIT_HZ, nyquist + 1)

    private fun dbfs(power: Double) = db(power / FULL_SCALE_SINE_POWER)

    // ---------------------------------------------------------------------------------
    // The analyzer is trustworthy
    // ---------------------------------------------------------------------------------

    @Test
    fun analyzerSeesTheNoiseTextureAsFlat() {
        val spectrum = SpectrumAnalyzer.welch(NoiseGenerator.getBuffer(), fs)
        // Uniform noise on [-1, 1] has mean square 1/3.
        assertEquals(1.0 / 3.0, spectrum.total, 0.003)
        // Each band holds its share of the bandwidth.
        val powers = spectrum.bandPowers()
        for (i in 0 until 7) {
            val expected = spectrum.total * (bandEdges[i + 1] - bandEdges[i]) / nyquist
            assertEquals("${labels[i]} share", 0.0, db(powers[i] / expected), 0.5)
        }
    }

    @Test
    fun measuredBandEnergyMatchesFilterResponse() {
        // Quiet input keeps every stage below its clamp, so the graph is purely linear and the
        // measured spectrum must equal input spectrum × |H(f)|² of the whole chain.
        val quiet = FloatArray(NoiseGenerator.getBufferSize()) { NoiseGenerator.getBuffer()[it] * 0.05f }
        val input = SpectrumAnalyzer.welch(quiet, fs)
        val cases = presets + worstCases + (0 until 7).associate { b ->
            "${labels[b]} +12" to FloatArray(7) { if (it == b) 12f else 0f }
        }
        val regions = (0 until 7).map { labels[it] to (bandEdges[it] to bandEdges[it + 1]) } +
            listOf(">15kHz" to (HF_LIMIT_HZ to nyquist + 1))
        val headroomPower = (AudioGraph.HEADROOM_GAIN * AudioGraph.HEADROOM_GAIN).toDouble()
        for ((name, gains) in cases) {
            val stages = graphWith(gains).allStages
            val measured = SpectrumAnalyzer.welch(render(gains, quiet), fs)
            for ((label, range) in regions) {
                var predicted = 0.0
                for (k in input.bins.indices) {
                    val f = input.frequencyOf(k)
                    if (f >= range.first && f < range.second) predicted += input.bins[k] * headroomPower * chainPowerGain(stages, f)
                }
                val m = measured.power(range.first, range.second)
                assertEquals("$name, $label (dB)", db(predicted), db(m), 0.25)
            }
        }
    }

    @Test
    fun safetyLowPassIsFlatInTheVoiceRangeAndSteepAbove15kHz() {
        // Swept with a quiet tone so the result is the measured response, not the formula.
        fun responseDb(approxHz: Double): Pair<Double, Double> {
            val (hz, tone) = binAlignedTone(approxHz, amplitude = 0.01)
            val out = SpectrumAnalyzer.welch(render(FloatArray(7), tone), fs).powerNear(hz, HARMONIC_HALF_WIDTH_BINS)
            val ref = SpectrumAnalyzer.welch(tone, fs).powerNear(hz, HARMONIC_HALF_WIDTH_BINS)
            return hz to db(out / ref) + AudioGraph.HEADROOM_DB
        }
        for (f in doubleArrayOf(100.0, 1000.0, 4000.0, 8000.0)) {
            val (hz, g) = responseDb(f)
            assertEquals("gain at %.0f Hz".format(hz), 0.0, g, 0.1)
        }
        val (hzCut, gCut) = responseDb(AudioGraph.SAFETY_CUTOFF_HZ)
        assertEquals("gain at cutoff %.0f Hz".format(hzCut), -3.0, gCut, 0.3)
        for ((f, maxDb) in listOf(15000.0 to -20.0, 16000.0 to -30.0, 18000.0 to -50.0)) {
            val (hz, g) = responseDb(f)
            assertTrue("gain at %.0f Hz is %.1f dB, want below %.0f".format(hz, g, maxDb), g < maxDb)
        }
    }

    // ---------------------------------------------------------------------------------
    // Labeled bands
    // ---------------------------------------------------------------------------------

    @Test
    fun eachFaderControlsItsLabeledBand() {
        val flat = SpectrumAnalyzer.welch(render(FloatArray(7)), fs).bandPowers()
        for (b in 0 until 7) {
            val boosted = SpectrumAnalyzer.welch(render(FloatArray(7) { if (it == b) 12f else 0f }), fs).bandPowers()
            val rise = DoubleArray(7) { db(boosted[it] / flat[it]) }
            val loudest = rise.indices.maxBy { rise[it] }
            assertEquals("+12 dB on ${labels[b]} should raise its own band most: ${rise.fmt()}", b, loudest)
            assertTrue("${labels[b]} band rose only ${"%.1f".format(rise[b])} dB", rise[b] > 6.0)
        }
    }

    // ---------------------------------------------------------------------------------
    // Harmonics
    // ---------------------------------------------------------------------------------

    @Test
    fun fullScaleTonesStayCleanAtMaximumBoost() {
        // The biquads are linear, and the headroom keeps every stage below the ±2 clamp in
        // BiquadFilter.process, so even a full-scale tone at +15 dB on every band comes out
        // without harmonics. (Without the headroom, a 5 kHz tone here was squared off by the
        // clamp, with its 3rd harmonic at 15 kHz and a THD of about -31 dB.)
        for (approx in doubleArrayOf(60.0, 150.0, 400.0, 1000.0, 2500.0, 5000.0, 6000.0)) {
            val (hz, tone) = binAlignedTone(approx, amplitude = 1.0)
            val out = render(FloatArray(7) { 15f }, tone)
            assertEquals("tone at %.0f Hz clipped".format(hz), 0.0, clippedFraction(out), 0.0)
            val spectrum = SpectrumAnalyzer.welch(out, fs)
            val fundamental = spectrum.powerNear(hz, HARMONIC_HALF_WIDTH_BINS)
            val thdDb = db(harmonicPower(spectrum, hz) / fundamental)
            assertTrue("THD at %.0f Hz is %.1f dB".format(hz, thdDb), thdDb < -100.0)
        }
    }

    // ---------------------------------------------------------------------------------
    // Energy above 15 kHz
    // ---------------------------------------------------------------------------------

    @Test
    fun energyAbove15kHzIsSuppressed() {
        val rows = mutableListOf<String>()
        rows += "%-12s %7s %7s | %s | %7s %6s | %6s %10s".format(
            "setting", "total", ">15k", labels.joinToString(" ") { "%6s".format(it) },
            "HF/band", "HF %", "clip%", ">15k clip",
        )
        val failures = mutableListOf<String>()
        for ((name, gains) in presets + worstCases) {
            val out = render(gains)
            val spectrum = SpectrumAnalyzer.welch(out, fs)
            val bands = spectrum.bandPowers()
            val hf = spectrum.hfPower()
            // Energy above 15 kHz compared with the loudest labeled band.
            val hfVsBand = db(hf / bands.max())
            val clipped = SpectrumAnalyzer.welch(deviceClip(out), fs)
            rows += "%-12s %7.1f %7.1f | %s | %7.1f %6.2f | %6.2f %10.1f".format(
                name, dbfs(spectrum.total), dbfs(hf), bands.joinToString(" ") { "%6.1f".format(dbfs(it)) },
                hfVsBand, 100 * hf / spectrum.total,
                100 * clippedFraction(out), dbfs(clipped.hfPower()),
            )
            if (hfVsBand > -MIN_HF_SUPPRESSION_DB) {
                failures += "$name: energy above 15 kHz is only %.1f dB below the loudest band".format(-hfVsBand)
            }
        }
        println("Output spectrum, dB re full-scale sine (HF/band = >15 kHz vs loudest band; clip = samples beyond ±1.0):")
        rows.forEach(::println)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    // ---------------------------------------------------------------------------------

    private fun harmonicPower(spectrum: Spectrum, hz: Double): Double {
        var sum = 0.0
        var h = 2
        while (h * hz < nyquist - HARMONIC_HALF_WIDTH_BINS * spectrum.binWidth) {
            sum += spectrum.powerNear(h * hz, HARMONIC_HALF_WIDTH_BINS)
            h++
        }
        // Harmonics past Nyquist fold back; count the aliased ones too.
        while (h <= 40) {
            var f = (h * hz) % fs
            if (f > nyquist) f = fs - f
            if (abs(f - hz) > 2 * HARMONIC_HALF_WIDTH_BINS * spectrum.binWidth) {
                sum += spectrum.powerNear(f, HARMONIC_HALF_WIDTH_BINS)
            }
            h++
        }
        return sum
    }

    private fun chainPowerGain(stages: List<BiquadFilter>, hz: Double): Double {
        val w = 2.0 * PI * hz / fs
        var g = 1.0
        for (f in stages) {
            val nRe = f.b0 + f.b1 * cos(w) + f.b2 * cos(2 * w)
            val nIm = -f.b1 * sin(w) - f.b2 * sin(2 * w)
            val dRe = 1.0 + f.a1 * cos(w) + f.a2 * cos(2 * w)
            val dIm = -f.a1 * sin(w) - f.a2 * sin(2 * w)
            g *= (nRe * nRe + nIm * nIm) / (dRe * dRe + dIm * dIm)
        }
        return g
    }

    private fun DoubleArray.fmt() = joinToString(prefix = "[", postfix = "]") { "%.1f".format(it) }

    private companion object {
        const val HF_LIMIT_HZ = 15000.0
        const val FULL_SCALE_SINE_POWER = 0.5

        /**
         * How far below the loudest labeled band the energy above 15 kHz must sit. 20 dB is a
         * hundredfold reduction in power.
         */
        const val MIN_HF_SUPPRESSION_DB = 20.0
        const val HARMONIC_HALF_WIDTH_BINS = 6
    }
}
