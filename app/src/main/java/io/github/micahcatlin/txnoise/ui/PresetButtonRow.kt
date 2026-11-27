package io.github.micahcatlin.txnoise.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Renders a row of 5 aluminum-styled preset selector buttons with physical depression animation
 * and neon-orange glowing indicator LEDs when active.
 */
@Composable
fun PresetButtonRow(
    activePresetIndex: Int, // -1 for Custom, 0-4 for presets
    onPresetSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 12.dp,
) {
    val presets = listOf("WHITE", "PINK", "BROWN", "BLUE", "GREY")

    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = verticalPadding)
    ) {
        presets.forEachIndexed { index, name ->
            val isActive = activePresetIndex == index
            
            // Interaction source to track physical button clicks
            val interactionSource = remember { MutableInteractionSource() }
            val isPressed by interactionSource.collectIsPressedAsState()

            // Smoothly animate scale and depth to mimic physical spring buttons
            val buttonScale by animateFloatAsState(
                targetValue = if (isPressed) 0.94f else 1.0f,
                label = "ButtonScale"
            )
            val buttonShadowElevation by animateDpAsState(
                targetValue = if (isPressed) 1.dp else 3.dp,
                label = "ButtonShadow"
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .scale(buttonScale)
                    .width(68.dp)
            ) {
                // Main Mechanical Aluminum Button
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .shadow(
                            elevation = buttonShadowElevation,
                            shape = RoundedCornerShape(4.dp),
                            clip = false
                        )
                        .clip(RoundedCornerShape(4.dp))
                        .testTag("preset_${name.lowercase()}")
                        .background(
                            brush = Brush.verticalGradient(
                                colors = if (isPressed) {
                                    listOf(Color(0xFFC7C7CC), Color(0xFFE5E5EA))
                                } else {
                                    listOf(Color(0xFFE5E5EA), Color(0xFFC7C7CC))
                                }
                            )
                        )
                        .border(
                            width = 1.dp,
                            color = Color(0xFFAEAEB2),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null, // No ripple for hardware buttons!
                            onClick = { onPresetSelected(index) }
                        )
                        .height(36.dp)
                        .fillMaxWidth()
                ) {
                    // Button bevel inner highlight
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(1.dp)
                            .border(
                                width = 0.5.dp,
                                color = Color(0xFFFFFFFF).copy(alpha = 0.5f),
                                shape = RoundedCornerShape(3.dp)
                            )
                    )

                    // Button preset label
                    Text(
                        text = name,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isActive) Color(0xFF1C1C1E) else Color(0xFF3D3D40),
                        letterSpacing = 0.5.sp
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // The glowing active orange LED dot indicator
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            color = if (isActive) Color(0xFFFF5200) else Color(0xFF2C2C2E)
                        )
                        .then(
                            if (isActive) {
                                Modifier.border(
                                    width = 1.5.dp,
                                    color = Color(0xFFFF9F0A),
                                    shape = RoundedCornerShape(3.dp)
                                )
                            } else Modifier
                        )
                )
            }
        }
    }
}
