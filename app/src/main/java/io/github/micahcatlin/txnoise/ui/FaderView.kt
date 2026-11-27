package io.github.micahcatlin.txnoise.ui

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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val MIN_GAIN_DB = -15f
private const val MAX_GAIN_DB = 15f

/**
 * A custom 3D parametric fader styled after the industrial design of hardware mixers.
 */
@Composable
fun FaderView(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    /** Height of the track area, including room for the knob at either end. */
    trackHeight: Dp = 180.dp,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(32.dp)
            // Lets accessibility services and tests read and set an exact gain
            .semantics(mergeDescendants = true) {
                contentDescription = "$label fader"
                progressBarRangeInfo = ProgressBarRangeInfo(value, MIN_GAIN_DB..MAX_GAIN_DB)
                setProgress { target ->
                    onValueChange(target.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB))
                    true
                }
            }
    ) {
        Text(text = label, fontSize = 8.sp, color = Color(0xFF8E8E93), modifier = Modifier.padding(bottom = 8.dp))

        Box(
            modifier = Modifier
                .height(trackHeight)
                .fillMaxWidth()
                .pointerInput(trackHeight) {
                    detectDragGestures(
                        onDrag = { change, _ ->
                            change.consume()
                            val trackH = trackHeight.toPx() - 24.dp.toPx()
                            val trackTop = 12.dp.toPx()
                            val relativeY = (change.position.y - trackTop).coerceIn(0f, trackH)
                            val normalizedPosition = 1.0f - (relativeY / trackH)
                            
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
                
                for (r in 1..5) {
                    val ridgeY = handleTop + (handleH / 6 * r)
                    drawLine(Color(0xFF3A3A3C).copy(alpha = 0.3f), Offset(handleLeft + 2.dp.toPx(), ridgeY), Offset(handleLeft + handleW - 2.dp.toPx(), ridgeY), 1.dp.toPx())
                }
                drawCircle(Color(0xFFFF5200), 2.dp.toPx(), Offset(w / 2, handleTop + handleH / 2))
            }
        }

        val dbValueText = if (value >= 0.0f) "+${"%.1f".format(value)}" else "%.1f".format(value)
        Text(dbValueText, fontSize = 10.sp, color = if (value == 0.0f) Color(0xFF8E8E93) else Color(0xFFFF5200), modifier = Modifier.padding(top = 4.dp))
    }
}
