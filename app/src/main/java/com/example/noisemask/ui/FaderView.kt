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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A custom 3D parametric fader styled after Teenage Engineering's industrial design.
 */
@Composable
fun FaderView(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.width(64.dp)
    ) {
        Text(text = label, fontSize = 11.sp, color = Color(0xFF8E8E93), modifier = Modifier.padding(bottom = 8.dp))

        Box(
            modifier = Modifier
                .height(180.dp)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { change, _ ->
                            change.consume()
                            
                            // Map touch position directly to value.
                            // The track sits within the Box, with padding.
                            // Let's use the touch position relative to the Box.
                            val trackH = 180.dp.toPx() - 24.dp.toPx()
                            val trackTop = 12.dp.toPx()
                            
                            // Calculate where in the track this touch is (0 to 1)
                            val relativeY = (change.position.y - trackTop).coerceIn(0f, trackH)
                            val normalizedPosition = 1.0f - (relativeY / trackH)
                            
                            // Map 0..1 to -15..15 dB
                            val newValue = (normalizedPosition * 30.0f) - 15.0f
                            onValueChange(newValue)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val trackW = 12.dp.toPx()
                val trackH = h - 24.dp.toPx()
                val trackLeft = (w - trackW) / 2
                val trackTop = 12.dp.toPx()

                // Draw track
                val trackPath = Path().apply {
                    addRoundRect(RoundRect(Rect(Offset(trackLeft, trackTop), Size(trackW, trackH)), CornerRadius(6.dp.toPx())))
                }
                clipPath(trackPath) {
                    drawRect(Color(0xFF1E1E1F), Offset(trackLeft, trackTop), Size(trackW, trackH))
                    drawRect(Brush.verticalGradient(listOf(Color(0xFF0F0F10), Color(0xFF1E1E1F)), trackTop, trackTop + 15.dp.toPx()), Offset(trackLeft, trackTop), Size(trackW, trackH))
                }

                // Handle
                val normalizedValue = (value + 15.0f) / 30.0f
                val handleY = trackTop + trackH - (normalizedValue * trackH)
                val handleW = 22.dp.toPx()
                val handleH = 32.dp.toPx()
                val handleLeft = (w - handleW) / 2
                val handleTop = handleY - (handleH / 2)

                drawRoundRect(Color(0xFF0A0A0B).copy(alpha = 0.5f), Offset(handleLeft, handleTop + 4f), Size(handleW, handleH), CornerRadius(4.dp.toPx()))
                drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFFE5E5EA), Color(0xFFD1D1D6), Color(0xFFF2F2F7), Color(0xFFC7C7CC), Color(0xFFAEAEB2)), handleLeft, handleLeft + handleW), Offset(handleLeft, handleTop), Size(handleW, handleH), CornerRadius(4.dp.toPx()))
                
                drawCircle(Color(0xFFFF5200), 2.dp.toPx(), Offset(w / 2, handleTop + handleH / 2))
            }
        }

        val dbValueText = if (value >= 0.0f) "+${"%.1f".format(value)}" else "%.1f".format(value)
        Text(dbValueText + " dB", fontSize = 10.sp, color = if (value == 0.0f) Color(0xFF8E8E93) else Color(0xFFFF5200), modifier = Modifier.padding(top = 4.dp))
    }
}
