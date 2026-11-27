package io.github.micahcatlin.txnoise.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class ModulationTest {

    private val flat = FloatArray(7)
    private val on = ModulationSettings(enabled = true, depthDb = 6f, periodSeconds = 7f)

    @Test
    fun offLeavesFaderGainsUnchanged() {
        val gains = floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, 7f)
        assertArrayEquals(gains, Modulation.effectiveGainsAt(gains, on.copy(enabled = false), 3.0), 0f)
    }

    @Test
    fun bandsFormARollingWave() {
        // With a 7 s period each band lags its lower neighbor by 1 s, so band i peaks at
        // t = (i + 1.75) s (sin peaks at a quarter cycle).
        for (band in 0 until 7) {
            val g = Modulation.effectiveGainsAt(flat, on, band + 1.75)
            assertEquals("band $band at its peak", 6f, g[band], 1e-4f)
        }
    }

    @Test
    fun disabledBandStaysPut() {
        val settings = on.withBand(2, false)
        assertFalse(settings.isBandEnabled(2))
        val g = Modulation.effectiveGainsAt(flat, settings, 1.0)
        assertEquals(0f, g[2], 0f)
        assertTrue(abs(g[0]) > 0.1f)
    }

    @Test
    fun swingIsClampedToFaderRange() {
        val high = FloatArray(7) { 14f }
        for (t in 0 until 70) {
            Modulation.effectiveGainsAt(high, on, t / 10.0).forEach { assertTrue(it <= 15f) }
        }
    }

    @Test
    fun engineFadesInOverOneSecond() {
        val engine = ModulationEngine()
        assertFalse(engine.isActive)
        engine.advance(on, 0.5)
        assertEquals(0.5f, engine.weights[0], 1e-6f)
        engine.advance(on, 0.75)
        assertEquals(1f, engine.weights[0], 0f)
        engine.advance(on.copy(enabled = false), 1.0)
        assertFalse(engine.isActive)
    }

    @Test
    fun periodChangeKeepsPhase() {
        val engine = ModulationEngine()
        engine.advance(on, 1.75) // a quarter of the 7 s cycle
        assertEquals(PI / 2, engine.phase, 1e-9)
        engine.advance(on.copy(periodSeconds = 120f), 0.0)
        assertEquals(PI / 2, engine.phase, 1e-9)
    }

    @Test
    fun periodSliderIsLogarithmicAndInvertible() {
        assertEquals(4f, Modulation.periodFromPosition(0f), 1e-4f)
        assertEquals(120f, Modulation.periodFromPosition(1f), 1e-3f)
        // Geometric mean of 4 and 120 sits at the middle.
        assertEquals(kotlin.math.sqrt(480f), Modulation.periodFromPosition(0.5f), 1e-3f)
        assertEquals(0.3f, Modulation.positionFromPeriod(Modulation.periodFromPosition(0.3f)), 1e-5f)
    }

    @Test
    fun sanitizedLimitsStoredValues() {
        val s = ModulationSettings(depthDb = 40f, periodSeconds = 1f, bandMask = 0xFFFF).sanitized()
        assertEquals(6f, s.depthDb, 0f)
        assertEquals(4f, s.periodSeconds, 0f)
        assertEquals(Modulation.ALL_BANDS, s.bandMask)
    }
}
