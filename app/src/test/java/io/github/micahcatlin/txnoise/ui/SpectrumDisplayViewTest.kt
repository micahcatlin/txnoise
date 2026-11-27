package io.github.micahcatlin.txnoise.ui

import io.github.micahcatlin.txnoise.audio.AudioGraph
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals

class SpectrumDisplayViewTest {

    @Test
    fun calculatePath_changesWithFaderAdjustments() {
        val sampleRate = 44100.0
        val audioGraph = AudioGraph(sampleRate)
        val width = 200
        val height = 100

        // Helper to calculate Y for a given frequency
        fun getYForFreq(freq: Double, filters: Array<io.github.micahcatlin.txnoise.audio.BiquadFilter>): Double {
            val gainDb = SpectrumMathUtils.calculateCumulativeGain(freq, filters, sampleRate)
            val normalizedGain = ((gainDb + 15.0) / 30.0).coerceIn(0.0, 1.0)
            return height - (normalizedGain * height)
        }

        // Test at a specific frequency (e.g., 60Hz - Band 1)
        val testFreq = 60.0

        // 1. Initial flat state (0 dB)
        val y1 = getYForFreq(testFreq, audioGraph.filters)

        // 2. Adjust fader 0 to 10 dB
        audioGraph.updateBand(0, 10.0)
        val y2 = getYForFreq(testFreq, audioGraph.filters)

        // 3. Verify the Y position has changed
        assertNotEquals("Y-coordinate of path should change when fader gain changes", y1, y2, 0.001)
    }
}
