package io.github.micahcatlin.txnoise.ui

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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TactileButton(
        text = "PLAY",
        isActive = isPlaying,
        activeColor = Color(0xFFFF5200), // Intense TP-7 Neon Orange
        inactiveColor = Color(0xFFC44300),
        glyphDraw = {
            val center = size.width / 2
            val centerY = size.height / 2
            val path = Path().apply {
                moveTo(center - 4.dp.toPx(), centerY - 7.dp.toPx())
                lineTo(center + 8.dp.toPx(), centerY)
                lineTo(center - 4.dp.toPx(), centerY + 7.dp.toPx())
                close()
            }
            drawPath(path, color = Color(0xFFFFFFFF))
        },
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
fun StopButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TactileButton(
        text = "STOP",
        isActive = !isPlaying,
        activeColor = Color(0xFFE5E5EA), // Soft metallic grey when stopped
        inactiveColor = Color(0xFF8E8E93), // Darker grey when playing
        textColor = if (!isPlaying) Color(0xFFE5E5EA) else Color(0xFF8E8E93),
        glyphDraw = {
            val center = size.width / 2
            val centerY = size.height / 2
            val rectSize = 12.dp.toPx()
            drawRect(
                color = Color(0xFF1E1E1F), // Dark glyph against metallic button
                topLeft = Offset(center - rectSize / 2, centerY - rectSize / 2),
                size = Size(rectSize, rectSize)
            )
        },
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
private fun TactileButton(
    text: String,
    isActive: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    textColor: Color? = null,
    glyphDraw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val buttonScale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1.0f,
        label = "Scale"
    )
    val buttonElevation by animateDpAsState(
        targetValue = if (isActive || isPressed) 1.dp else 6.dp,
        label = "Elevation"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.semantics(mergeDescendants = true) { role = Role.Button }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(72.dp)
                .shadow(elevation = buttonElevation, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF1E1E1F), Color(0xFF0F0F10))
                    )
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
        ) {
            Box(
                modifier = Modifier.fillMaxSize().scale(buttonScale),
                contentAlignment = Alignment.Center
            ) {
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        activeColor.copy(alpha = 0.3f),
                                        activeColor.copy(alpha = 0.0f)
                                    )
                                )
                            )
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.verticalGradient(
                                colors = if (isActive) {
                                    listOf(activeColor, activeColor.copy(alpha = 0.7f))
                                } else {
                                    listOf(inactiveColor, inactiveColor.copy(alpha = 0.7f))
                                }
                            )
                        )
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = Color(0xFFFFFFFF).copy(alpha = 0.25f),
                            radius = 28.dp.toPx(),
                            center = Offset(size.width / 2, 2.dp.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                        )
                        glyphDraw()
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = textColor ?: if (isActive) activeColor else Color(0xFF8E8E93),
            letterSpacing = 0.5.sp
        )
    }
}
