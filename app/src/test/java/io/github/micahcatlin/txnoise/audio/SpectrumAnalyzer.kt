package io.github.micahcatlin.txnoise.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/**
 * Test-only power spectrum analysis of audio sample streams.
 *
 * [welch] estimates how a signal's power is spread over frequency by averaging the FFTs of
 * overlapping Hann-windowed segments (Welch's method). The estimate is scaled so the bins sum
 * to the signal's mean square, which makes [Spectrum.power] over a frequency range directly
 * comparable to the total power of the signal.
 */
object SpectrumAnalyzer {

    class Spectrum(
        /** One-sided power in each bin; bins sum to the signal's mean square. */
        val bins: DoubleArray,
        val sampleRate: Double,
        val segmentSize: Int,
    ) {
        val binWidth: Double get() = sampleRate / segmentSize

        fun frequencyOf(bin: Int): Double = bin * binWidth

        /** Power in bins whose center frequency lies in [loHz, hiHz). */
        fun power(loHz: Double, hiHz: Double): Double {
            var sum = 0.0
            for (k in bins.indices) {
                val f = frequencyOf(k)
                if (f >= loHz && f < hiHz) sum += bins[k]
            }
            return sum
        }

        val total: Double get() = bins.sum()

        /** Power within [halfWidthBins] bins either side of [hz]. */
        fun powerNear(hz: Double, halfWidthBins: Int): Double {
            val center = Math.round(hz / binWidth).toInt()
            var sum = 0.0
            for (k in (center - halfWidthBins)..(center + halfWidthBins)) {
                if (k in bins.indices) sum += bins[k]
            }
            return sum
        }
    }

    fun welch(signal: FloatArray, sampleRate: Double, segmentSize: Int = 8192): Spectrum {
        require(segmentSize > 0 && segmentSize and (segmentSize - 1) == 0) { "segmentSize must be a power of 2" }
        require(signal.size >= segmentSize) { "signal shorter than one segment" }

        val window = DoubleArray(segmentSize) { n -> 0.5 - 0.5 * cos(2.0 * PI * n / segmentSize) }
        val windowEnergy = window.sumOf { it * it }
        val half = segmentSize / 2
        val acc = DoubleArray(half + 1)
        val re = DoubleArray(segmentSize)
        val im = DoubleArray(segmentSize)

        val hop = segmentSize / 2
        var segments = 0
        var start = 0
        while (start + segmentSize <= signal.size) {
            for (n in 0 until segmentSize) {
                re[n] = signal[start + n] * window[n]
                im[n] = 0.0
            }
            fft(re, im)
            for (k in 0..half) acc[k] += re[k] * re[k] + im[k] * im[k]
            segments++
            start += hop
        }

        // Parseval: sum_k |X_k|^2 = N * sum_n |x_n w_n|^2, and E[sum_n |x_n w_n|^2] = σ² · Σw².
        val scale = 1.0 / (segments * segmentSize * windowEnergy)
        val bins = DoubleArray(half + 1) { k ->
            val oneSided = if (k == 0 || k == half) 1.0 else 2.0
            acc[k] * scale * oneSided
        }
        return Spectrum(bins, sampleRate, segmentSize)
    }

    /** In-place iterative radix-2 FFT. */
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wRe = cos(ang)
            val wIm = sin(ang)
            var i = 0
            while (i < n) {
                var curRe = 1.0
                var curIm = 0.0
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val tRe = re[b] * curRe - im[b] * curIm
                    val tIm = re[b] * curIm + im[b] * curRe
                    re[b] = re[a] - tRe
                    im[b] = im[a] - tIm
                    re[a] += tRe
                    im[a] += tIm
                    val nextRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    fun db(power: Double): Double = 10.0 * log10(power)
}
