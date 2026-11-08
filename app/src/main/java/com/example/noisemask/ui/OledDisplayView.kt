package com.example.noisemask.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.random.Random

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * Renders an onscreen simulation of a retro monochrome OLED display with a virtual
 * resolution of 200x100 pixels. Displays pixelated text and a real-time reactive waveform oscilloscope.
 */
@Composable
fun OledDisplayView(
    isPlaying: Boolean,
    presetName: String,
    audioLevel: Float, // Current RMS level, range [0.0, 1.0]
    modifier: Modifier = Modifier
) {
    val statusText = if (isPlaying) "STATE: RUNNING" else "STATE: STANDBY"
    val deterministic = LocalDeterministicUi.current
    // Retain a running pixel history of the waveform for the visualizer
    val waveformPoints = remember { mutableStateListOf<Float>().apply {
        // Initialize with zeroes
        repeat(80) { add(0f) }
    }}

    // Telemetry time counter
    var elapsedSeconds by remember { mutableStateOf(0) }

    // Screenshot mode: fixed waveform and clock instead of live audio and ticking time
    if (deterministic) {
        LaunchedEffect(isPlaying) {
            val frozen = if (isPlaying) DeterministicUi.frozenWaveform(waveformPoints.size) else List(waveformPoints.size) { 0f }
            frozen.forEachIndexed { i, v -> waveformPoints[i] = v }
            elapsedSeconds = if (isPlaying) DeterministicUi.FROZEN_ELAPSED_SECONDS else 0
        }
    }

    // Waveform evolution logic
    if (!deterministic) LaunchedEffect(audioLevel, isPlaying) {
        if (isPlaying) {
            // Shift points and append a dynamic value based on current RMS audio level + tiny random fluctuations
            waveformPoints.removeAt(0)
            val fluctuation = (Random.nextFloat() * 0.15f - 0.075f)
            val targetLevel = (audioLevel * 1.5f + fluctuation).coerceIn(-1.0f, 1.0f)
            waveformPoints.add(targetLevel)
        } else {
            // Return visualizer to a flat center line when playback is stopped
            if (waveformPoints.any { it != 0f }) {
                repeat(waveformPoints.size) { i ->
                    waveformPoints[i] = waveformPoints[i] * 0.8f // Decay to 0
                    if (kotlin.math.abs(waveformPoints[i]) < 0.01f) {
                        waveformPoints[i] = 0f
                    }
                }
            }
        }
    }

    // Tick clock when playing
    if (!deterministic) LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                delay(1000)
                elapsedSeconds++
            }
        } else {
            elapsedSeconds = 0
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(110.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = statusText
            }
    ) {
        val w = size.width
        val h = size.height

        // Virtual Pixel Ratio
        val virtualW = 200
        val virtualH = 100
        val pxSize = w / virtualW

        // 1. Draw Background (Dark Blue/Gray OLED phosphor plate)
        drawRect(
            color = Color(0xFF0F1012),
            topLeft = Offset.Zero,
            size = Size(w, h)
        )

        // Draw pixel grid background details (faint pixels to simulate physical LCD structure)
        val phosphorGridColor = Color(0xFFFFFFFF).copy(alpha = 0.015f)
        for (x in 0 until virtualW step 2) {
            for (y in 0 until virtualH step 2) {
                drawPixel(x, y, pxSize, phosphorGridColor)
            }
        }

        // Active glowing pixel color (White-Blue Retro OLED hue)
        val oledGlowColor = Color(0xFFE4F0FF)
        val oledDimGlowColor = Color(0xFF6F89A5)

        // 2. Draw Pixel-Art border
        drawPixelRect(0, 0, virtualW - 1, virtualH - 1, pxSize, oledDimGlowColor)
        drawPixelRect(2, 2, virtualW - 3, virtualH - 3, pxSize, phosphorGridColor)

        // 3. Render Pixel Text Elements (using manual pixel drawing for perfect retro styling)
        // Draw logo "TX-NOISE"
        drawPixelText("TX-NOISE", 10, 10, pxSize, oledGlowColor)
        
        // Horizontal divider line
        for (x in 10 until 100) {
            drawPixel(x, 22, pxSize, oledDimGlowColor)
        }

        // Telemetry block
        drawPixelText("PRESET: ${presetName.uppercase()}", 10, 32, pxSize, oledGlowColor)
        
        drawPixelText(statusText, 10, 48, pxSize, if (isPlaying) Color(0xFFFF5200) else oledDimGlowColor)
        
//        drawPixelText("RATE: 44.1KHZ", 10, 64, pxSize, oledDimGlowColor)

        // Format elapsed time MM:SS
        val minutes = elapsedSeconds / 60
        val seconds = elapsedSeconds % 60
        val timeString = "TIME: %02d:%02d".format(minutes, seconds)
        drawPixelText(timeString, 10, 80, pxSize, oledGlowColor)

        // 4. Draw Oscilloscope Area
        // Draw oscilloscope boundary box
        drawPixelRect(110, 10, 190, 90, pxSize, oledDimGlowColor)
        drawPixelText("DSP OUTPUT", 115, 14, pxSize, oledDimGlowColor)

        // Draw dotted zero line inside oscilloscope
        for (x in 112 until 188 step 4) {
            drawPixel(x, 50, pxSize, oledDimGlowColor.copy(alpha = 0.5f))
        }

        // Draw the reactive rolling waveform in real time!
        val oscXStart = 112
        val oscXWidth = 76
        val centerY = 50

        for (i in 0 until waveformPoints.size - 1) {
            val ptA = waveformPoints[i]
            val ptB = waveformPoints[i + 1]

            val xA = oscXStart + ((i.toFloat() / waveformPoints.size) * oscXWidth).toInt()
            val xB = oscXStart + (((i + 1).toFloat() / waveformPoints.size) * oscXWidth).toInt()

            val yA = centerY + (ptA * 28f).toInt()
            val yB = centerY + (ptB * 28f).toInt()

            // Draw pixel line between points
            drawPixelLine(xA, yA, xB, yB, pxSize, oledGlowColor)
        }
    }
}

// Utility extension to draw a single simulated OLED pixel
private fun DrawScope.drawPixel(x: Int, y: Int, pxSize: Float, color: Color) {
    drawRect(
        color = color,
        topLeft = Offset(x * pxSize, y * pxSize),
        size = Size(pxSize, pxSize)
    )
}

// Utility extension to draw a rectangle of simulated OLED pixels
private fun DrawScope.drawPixelRect(x1: Int, y1: Int, x2: Int, y2: Int, pxSize: Float, color: Color) {
    for (x in x1..x2) {
        drawPixel(x, y1, pxSize, color)
        drawPixel(x, y2, pxSize, color)
    }
    for (y in y1..y2) {
        drawPixel(x1, y, pxSize, color)
        drawPixel(x2, y, pxSize, color)
    }
}

// Bresenham's line algorithm mapped to virtual pixels
private fun DrawScope.drawPixelLine(x1: Int, y1: Int, x2: Int, y2: Int, pxSize: Float, color: Color) {
    var curX = x1
    var curY = y1
    val dx = kotlin.math.abs(x2 - x1)
    val dy = kotlin.math.abs(y2 - y1)
    val sx = if (x1 < x2) 1 else -1
    val sy = if (y1 < y2) 1 else -1
    var err = dx - dy

    while (true) {
        drawPixel(curX, curY, pxSize, color)
        if (curX == x2 && curY == y2) break
        val e2 = 2 * err
        if (e2 > -dy) {
            err -= dy
            curX += sx
        }
        if (e2 < dx) {
            err += dx
            curY += sy
        }
    }
}

// Draw a letter on the virtual pixel grid
private fun DrawScope.drawPixelLetter(char: Char, x: Int, y: Int, pxSize: Float, color: Color) {
    // 5x7 Pixel Font Definitions represented as simple binary grids (1 bit = glow)
    val fontMap = mapOf(
        'A' to intArrayOf(0x4, 0xA, 0x11, 0x1F, 0x11, 0x11, 0x11),
        'B' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E),
        'C' to intArrayOf(0xE, 0x11, 0x10, 0x10, 0x10, 0x11, 0xE),
        'D' to intArrayOf(0x1C, 0x12, 0x11, 0x11, 0x11, 0x12, 0x1C),
        'E' to intArrayOf(0x1F, 0x10, 0x10, 0x1F, 0x10, 0x10, 0x1F),
        'F' to intArrayOf(0x1F, 0x10, 0x10, 0x1F, 0x10, 0x10, 0x10),
        'G' to intArrayOf(0xE, 0x11, 0x10, 0x17, 0x11, 0x11, 0xF),
        'H' to intArrayOf(0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11),
        'I' to intArrayOf(0xE, 0x4, 0x4, 0x4, 0x4, 0x4, 0xE),
        'J' to intArrayOf(0x1F, 0x2, 0x2, 0x2, 0x2, 0x12, 0xC),
        'K' to intArrayOf(0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11),
        'L' to intArrayOf(0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F),
        'M' to intArrayOf(0x11, 0x1B, 0x15, 0x11, 0x11, 0x11, 0x11),
        'N' to intArrayOf(0x11, 0x19, 0x15, 0x13, 0x11, 0x11, 0x11),
        'O' to intArrayOf(0xE, 0x11, 0x11, 0x11, 0x11, 0x11, 0xE),
        'P' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10),
        'Q' to intArrayOf(0xE, 0x11, 0x11, 0x11, 0x15, 0x12, 0xD),
        'R' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11),
        'S' to intArrayOf(0xF, 0x10, 0x10, 0xE, 0x1, 0x1, 0x1E),
        'T' to intArrayOf(0x1F, 0x4, 0x4, 0x4, 0x4, 0x4, 0x4),
        'U' to intArrayOf(0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0xE),
        'V' to intArrayOf(0x11, 0x11, 0x11, 0x11, 0xA, 0xA, 0x4),
        'W' to intArrayOf(0x11, 0x11, 0x11, 0x15, 0x15, 0x1B, 0x11),
        'X' to intArrayOf(0x11, 0x11, 0xA, 0x4, 0xA, 0x11, 0x11),
        'Y' to intArrayOf(0x11, 0x11, 0xA, 0x4, 0x4, 0x4, 0x4),
        'Z' to intArrayOf(0x1F, 0x2, 0x4, 0x8, 0x10, 0x10, 0x1F),
        '0' to intArrayOf(0xE, 0x11, 0x13, 0x15, 0x19, 0x11, 0xE),
        '1' to intArrayOf(0x4, 0xC, 0x4, 0x4, 0x4, 0x4, 0xE),
        '2' to intArrayOf(0xE, 0x11, 0x1, 0x2, 0x4, 0x8, 0x1F),
        '3' to intArrayOf(0x1F, 0x2, 0x4, 0x2, 0x1, 0x11, 0xE),
        '4' to intArrayOf(0x2, 0x6, 0xA, 0x12, 0x1F, 0x2, 0x2),
        '5' to intArrayOf(0x1F, 0x10, 0x1E, 0x1, 0x1, 0x11, 0xE),
        '6' to intArrayOf(0x6, 0x8, 0x10, 0x1E, 0x11, 0x11, 0xE),
        '7' to intArrayOf(0x1F, 0x1, 0x2, 0x4, 0x8, 0x8, 0x8),
        '8' to intArrayOf(0xE, 0x11, 0x11, 0xE, 0x11, 0x11, 0xE),
        '9' to intArrayOf(0xE, 0x11, 0x11, 0xF, 0x1, 0x2, 0xC),
        ':' to intArrayOf(0x0, 0x4, 0x0, 0x0, 0x0, 0x4, 0x0),
        ' ' to intArrayOf(0x0, 0x0, 0x0, 0x0, 0x0, 0x0, 0x0),
        '-' to intArrayOf(0x0, 0x0, 0x0, 0x1F, 0x0, 0x0, 0x0),
        '.' to intArrayOf(0x0, 0x0, 0x0, 0x0, 0x0, 0x0, 0x4)
    )

    val pattern = fontMap[char.uppercaseChar()] ?: intArrayOf(0x1F, 0x15, 0x15, 0x1F, 0x15, 0x15, 0x15) // Block error backup
    for (row in 0 until 7) {
        val bits = pattern[row]
        for (col in 0 until 5) {
            val bit = (bits shr (4 - col)) and 1
            if (bit == 1) {
                drawPixel(x + col, y + row, pxSize, color)
            }
        }
    }
}

// Draws a full string on the virtual pixel grid
private fun DrawScope.drawPixelText(text: String, x: Int, y: Int, pxSize: Float, color: Color) {
    var curX = x
    for (char in text) {
        drawPixelLetter(char, curX, y, pxSize, color)
        curX += 6 // 5 pixels letter + 1 space spacing
    }
}
