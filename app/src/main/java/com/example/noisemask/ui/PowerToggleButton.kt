package com.example.noisemask.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A highly tactile 3D circular start/stop power toggle button inspired by the Teenage Engineering play/pause button.
 * Emits an intense neon orange radial glow when active and features physical depression scaling.
 */
@Composable
fun PowerToggleButton(
    isPlaying: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    // Smooth physical animation values
    val buttonScale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1.0f,
        label = "PowerButtonScale"
    )
    val buttonElevation by animateDpAsState(
        targetValue = if (isPlaying || isPressed) 1.dp else 6.dp,
        label = "PowerButtonElevation"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        // Physical Beveled Outer Ring Slot
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(72.dp)
                .shadow(
                    elevation = buttonElevation,
                    shape = CircleShape,
                    clip = false
                )
                .clip(CircleShape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF1E1E1F), Color(0xFF0F0F10)) // Recessed chassis slot
                    )
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null, // Custom tactile button - no default ripple
                    onClick = onToggle
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .scale(buttonScale),
                contentAlignment = Alignment.Center
            ) {
                // Neon glowing radial active backlight
                if (isPlaying) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xFFFF5200).copy(alpha = 0.4f),
                                        Color(0xFFFF5200).copy(alpha = 0.0f)
                                    )
                                )
                            )
                    )
                }

                // The Silicon Button Cap itself
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.verticalGradient(
                                colors = if (isPlaying) {
                                    // Deep, glowing active orange cap
                                    listOf(Color(0xFFFF5200), Color(0xFFD34000))
                                } else {
                                    // Subdued, raised orange cap
                                    listOf(Color(0xFFE55D25), Color(0xFFA53303))
                                }
                            )
                        )
                ) {
                    // Button 3D bevel top-highlight overlay
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Soft light-edge on top
                        drawCircle(
                            color = Color(0xFFFFFFFF).copy(alpha = 0.25f),
                            radius = 28.dp.toPx(),
                            center = Offset(size.width / 2, 2.dp.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                        )

                        // Draw Parallel Play/Pause vertical line indicators
                        val barW = 4.dp.toPx()
                        val barH = 14.dp.toPx()
                        val center = size.width / 2
                        val centerY = size.height / 2
                        val spacing = 5.dp.toPx()

                        val glyphColor = if (isPlaying) Color(0xFFFFFFFF) else Color(0xFFF2F2F7).copy(alpha = 0.8f)

                        if (isPlaying) {
                            // Pause Glyph: two vertical bars
                            drawRect(
                                color = glyphColor,
                                topLeft = Offset(center - spacing - barW, centerY - (barH / 2)),
                                size = androidx.compose.ui.geometry.Size(barW, barH)
                            )
                            drawRect(
                                color = glyphColor,
                                topLeft = Offset(center + spacing, centerY - (barH / 2)),
                                size = androidx.compose.ui.geometry.Size(barW, barH)
                            )
                        } else {
                            // Play Glyph: simple blocky triangle
                            val path = androidx.compose.ui.graphics.Path().apply {
                                moveTo(center - 5.dp.toPx(), centerY - 8.dp.toPx())
                                lineTo(center + 7.dp.toPx(), centerY)
                                lineTo(center - 5.dp.toPx(), centerY + 8.dp.toPx())
                                close()
                            }
                            drawPath(path, color = glyphColor)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Tactile state descriptor label
        Text(
            text = if (isPlaying) "STOP AUDIO" else "START AUDIO",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (isPlaying) Color(0xFFFF5200) else Color(0xFF8E8E93),
            letterSpacing = 0.5.sp
        )
    }
}
