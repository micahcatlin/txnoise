package io.github.micahcatlin.txnoise.ui

import io.github.micahcatlin.txnoise.audio.BiquadFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumMathUtilsTest {

    @Test
    fun testWhiteNoisePreset_UniformZeroAttenuation() {
        // Setup: System sample rate
        val sampleRate = 44100.0
        
        // Setup filters matching the "White Noise" preset (all faders at 0 dB)
        val filters = arrayOf(
            BiquadFilter(BiquadFilter.Type.LOW_SHELF, 60.0, 0.7071).apply { update(0.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.PEAKING, 230.0, 1.0).apply { update(0.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.PEAKING, 910.0, 1.0).apply { update(0.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.PEAKING, 4000.0, 1.0).apply { update(0.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.HIGH_SHELF, 14000.0, 0.7071).apply { update(0.0, sampleRate) }
        )

        // Test across a wide range of frequencies
        val testFrequencies = listOf(20.0, 60.0, 230.0, 1000.0, 4000.0, 14000.0, 20000.0)
        
        // Tolerance for floating point math inaccuracies
        val tolerance = 1e-6

        for (freq in testFrequencies) {
            val gain = SpectrumMathUtils.calculateCumulativeGain(freq, filters, sampleRate)
            
            // Assert that the cumulative gain is uniformly 0.0 dB
            assertEquals(
                "Gain at $freq Hz should be 0.0 dB for the White Noise preset", 
                0.0, 
                gain, 
                tolerance
            )
        }
    }

    @Test
    fun testPinkNoisePreset_DescendingGain() {
        val sampleRate = 44100.0
        
        // Setup filters matching the "Pink Noise" preset:
        // [6.0, 3.0, 0.0, -3.0, -6.0] dB
        val filters = arrayOf(
            BiquadFilter(BiquadFilter.Type.LOW_SHELF, 60.0, 0.7071).apply { update(6.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.PEAKING, 230.0, 1.0).apply { update(3.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.PEAKING, 910.0, 1.0).apply { update(0.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.PEAKING, 4000.0, 1.0).apply { update(-3.0, sampleRate) },
            BiquadFilter(BiquadFilter.Type.HIGH_SHELF, 14000.0, 0.7071).apply { update(-6.0, sampleRate) }
        )

        // Test frequencies corresponding roughly to our bands
        val testFrequencies = listOf(60.0, 230.0, 910.0, 4000.0, 14000.0)
        
        // Calculate gains
        val gains = testFrequencies.map { freq -> 
            SpectrumMathUtils.calculateCumulativeGain(freq, filters, sampleRate) 
        }

        // Verify that the gain decreases as frequency increases
        for (i in 0 until gains.size - 1) {
            assertTrue(
                "Gain at ${testFrequencies[i]} Hz (${gains[i]} dB) should be greater than gain at ${testFrequencies[i+1]} Hz (${gains[i+1]} dB)",
                gains[i] > gains[i+1]
            )
        }
    }
}
