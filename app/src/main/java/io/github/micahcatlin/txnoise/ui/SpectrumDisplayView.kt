package io.github.micahcatlin.txnoise.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.remember
import io.github.micahcatlin.txnoise.audio.AudioGraph
import kotlin.math.log10
import kotlin.math.pow

/**
 * Plots the combined frequency response of the EQ for [gains] (one per band, in dB).
 * Uses its own filter set, so it never reads the filters the audio thread is updating.
 */
@Composable
fun SpectrumDisplayView(
    gains: FloatArray,
    modifier: Modifier = Modifier,
    sampleRate: Double = 44100.0
) {
    val graph = remember(sampleRate) { AudioGraph(sampleRate) }
    Canvas(modifier = modifier) {
        // Reading [gains] here (each change is a new array) is also what makes Compose redraw.
        gains.forEachIndexed { i, g -> graph.updateBand(i, g.toDouble()) }
        val filters = graph.filters
        val width = size.width
        val height = size.height
        val minFreq = 60.0
        val maxFreq = 15000.0
        
        // We render a quantized path where each pixel column has one asserted point
        val path = Path()
        var first = true

        for (x in 0 until width.toInt()) {
            // Map x-coordinate (0..width) to logarithmic frequency (minFreq..maxFreq)
            val logMin = log10(minFreq)
            val logMax = log10(maxFreq)
            val freq = 10.0.pow(logMin + (x.toDouble() / width) * (logMax - logMin))
            
            // Calculate cumulative gain for this frequency
            val gainDb = SpectrumMathUtils.calculateCumulativeGain(freq, filters, sampleRate)
            
            // Map gain (-15..+15 dB) to y-coordinate (height..0)
            val normalizedGain = ((gainDb + 15.0) / 30.0).coerceIn(0.0, 1.0)
            val y = height - (normalizedGain * height)
            
            if (first) {
                path.moveTo(x.toFloat(), y.toFloat())
                first = false
            } else {
                path.lineTo(x.toFloat(), y.toFloat())
            }
        }

        drawPath(
            path = path,
            color = Color.White,
            style = Stroke(width = 2f)
        )
    }
}
