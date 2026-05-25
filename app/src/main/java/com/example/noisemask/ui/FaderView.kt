package com.example.noisemask.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * A custom 3D parametric fader styled after Teenage Engineering's industrial design.
 * Features a recessed fader slot, a brushed aluminum cylindrical cap, tick marks, and 0 dB haptic feedback.
 */
@Composable
fun FaderView(
    label: String,
    value: Float, // Current gain value, range: -15.0f to +15.0f
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    
    // Track detent trigger state
    var hasTriggeredDetent by remember { mutableStateOf(false) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.width(64.dp)
    ) {
        // Label at the top (e.g., "60Hz")
        Text(
            text = label,
            fontSize = 11.sp,
            color = Color(0xFF8E8E93),
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Custom drawn interactive fader track and fader cap
        Box(
            modifier = Modifier
                .height(180.dp)
                .fillMaxWidth()
                .pointerInput(value) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        
                        // Drag value mapping based on track height
                        val trackHeightPx = size.height.toFloat()
                        // 180dp height, so scaling the dragAmount relative to overall height
                        // Dragging upwards (negative dragAmount.y) increases the dB gain
                        val deltaDb = -(dragAmount.y / trackHeightPx) * 30.0f
                        val targetValue = (value + deltaDb).coerceIn(-15.0f, 15.0f)
                        
                        // Trigger sharp haptic tick as the fader crosses the 0 dB center line
                        val isNearZero = abs(targetValue) < 0.4f
                        if (isNearZero) {
                            if (!hasTriggeredDetent) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                hasTriggeredDetent = true
                            }
                            // Snap to exactly 0 dB when drag is very close to detent
                            onValueChange(0.0f)
                        } else {
                            hasTriggeredDetent = false
                            onValueChange(targetValue)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                val trackW = 12.dp.toPx()
                val trackH = h - 24.dp.toPx()
                val trackLeft = (w - trackW) / 2
                val trackTop = 12.dp.toPx()

                // 1. Draw recessed 3D slider track
                val trackPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(
                                offset = Offset(trackLeft, trackTop),
                                size = Size(trackW, trackH)
                            ),
                            cornerRadius = CornerRadius(6.dp.toPx())
                        )
                    )
                }

                // Inner drop shadow for track
                clipPath(trackPath) {
                    // Dark background inside slot
                    drawRect(
                        color = Color(0xFF1E1E1F),
                        topLeft = Offset(trackLeft, trackTop),
                        size = Size(trackW, trackH)
                    )
                    
                    // Top-shadow and side-shadows to emphasize depth
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFF0F0F10), Color(0xFF1E1E1F)),
                            startY = trackTop,
                            endY = trackTop + 15.dp.toPx()
                        ),
                        topLeft = Offset(trackLeft, trackTop),
                        size = Size(trackW, trackH)
                    )
                }

                // Track subtle outer bevel highlights
                drawRoundRect(
                    color = Color(0xFFFFFFFF).copy(alpha = 0.08f),
                    topLeft = Offset(trackLeft - 0.5f, trackTop - 0.5f),
                    size = Size(trackW + 1f, trackH + 1f),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )

                // 2. Center detent reference line & label
                val centerLineY = trackTop + (trackH / 2)
                
                // Draw 0 dB center tick mark
                drawLine(
                    color = Color(0xFF8E8E93).copy(alpha = 0.5f),
                    start = Offset(trackLeft - 8.dp.toPx(), centerLineY),
                    end = Offset(trackLeft - 2.dp.toPx(), centerLineY),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = Color(0xFF8E8E93).copy(alpha = 0.5f),
                    start = Offset(trackLeft + trackW + 2.dp.toPx(), centerLineY),
                    end = Offset(trackLeft + trackW + 8.dp.toPx(), centerLineY),
                    strokeWidth = 1.dp.toPx()
                )

                // 3. Draw Fader Handle Cap
                // Map current value (-15 to 15) to physical track coordinates (inverse: -15 is bottom, +15 is top)
                val normalizedValue = (value + 15.0f) / 30.0f
                val handleY = trackTop + trackH - (normalizedValue * trackH)

                val handleW = 22.dp.toPx()
                val handleH = 32.dp.toPx()
                val handleLeft = (w - handleW) / 2
                val handleTop = handleY - (handleH / 2)

                // Draw handle base drop shadow on the aluminum plate
                drawRoundRect(
                    color = Color(0xFF0A0A0B).copy(alpha = 0.5f),
                    topLeft = Offset(handleLeft, handleTop + 4f),
                    size = Size(handleW, handleH),
                    cornerRadius = CornerRadius(4.dp.toPx())
                )

                // Draw main metallic fader cap using linear gradient (creates vertical cylinder illumination)
                val faderCapGradient = Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFFE5E5EA), // Light edge
                        Color(0xFFD1D1D6), // Shadow
                        Color(0xFFF2F2F7), // Central specular highlight
                        Color(0xFFC7C7CC), // Shadow
                        Color(0xFFAEAEB2)  // Dark edge
                    ),
                    startX = handleLeft,
                    endX = handleLeft + handleW
                )

                drawRoundRect(
                    brush = faderCapGradient,
                    topLeft = Offset(handleLeft, handleTop),
                    size = Size(handleW, handleH),
                    cornerRadius = CornerRadius(4.dp.toPx())
                )

                // Bevel highlights on fader cap
                drawRoundRect(
                    color = Color(0xFFFFFFFF).copy(alpha = 0.3f),
                    topLeft = Offset(handleLeft + 0.5f, handleTop + 0.5f),
                    size = Size(handleW - 1f, handleH - 1f),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(width = 0.5.dp.toPx())
                )

                // Horizontal fader cap knurling lines (physical ridges)
                val numRidges = 5
                val ridgeSpacing = handleH / (numRidges + 1)
                for (r in 1..numRidges) {
                    val ridgeY = handleTop + (r * ridgeSpacing)
                    drawLine(
                        color = Color(0xFF3A3A3C).copy(alpha = 0.3f),
                        start = Offset(handleLeft + 2.dp.toPx(), ridgeY),
                        end = Offset(handleLeft + handleW - 2.dp.toPx(), ridgeY),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = Color(0xFFFFFFFF).copy(alpha = 0.6f),
                        start = Offset(handleLeft + 2.dp.toPx(), ridgeY + 1f),
                        end = Offset(handleLeft + handleW - 2.dp.toPx(), ridgeY + 1f),
                        strokeWidth = 0.5.dp.toPx()
                    )
                }

                // Orange position indicator dot on fader center
                drawCircle(
                    color = Color(0xFFFF5200), // TE Neon Orange
                    radius = 2.dp.toPx(),
                    center = Offset(w / 2, handleTop + handleH / 2)
                )
            }
        }

        // Active DB Text value under slider
        val dbValueText = if (value >= 0.0f) "+${"%.1f".format(value)}" else "%.1f".format(value)
        Text(
            text = "$dbValueText dB",
            fontSize = 10.sp,
            color = if (value == 0.0f) Color(0xFF8E8E93) else Color(0xFFFF5200),
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}
