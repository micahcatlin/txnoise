package io.github.micahcatlin.txnoise.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.micahcatlin.txnoise.audio.Modulation
import io.github.micahcatlin.txnoise.audio.ModulationSettings

private val LedOn = Color(0xFFFF5200)
private val LedOnRing = Color(0xFFFF9F0A)
private val LedOff = Color(0xFF2C2C2E)
private val LabelGrey = Color(0xFF6C6C70)

/**
 * Small round LED button under a fader that chooses whether Modulation moves that band.
 * Lit when the band is enabled; drawn dimmed while Modulation itself is off.
 */
@Composable
fun ModulationBandToggle(
    bandLabel: String,
    enabled: Boolean,
    modulationOn: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fill = when {
        !enabled -> LedOff
        modulationOn -> LedOn
        else -> LedOn.copy(alpha = 0.35f)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width = 32.dp, height = 24.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onToggle(!enabled) },
            )
            .semantics {
                role = Role.Switch
                contentDescription = "$bandLabel modulation"
                stateDescription = if (enabled) "On" else "Off"
            }
    ) {
        // Bezel
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color(0xFFAEAEB2), Color(0xFFE5E5EA))))
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .then(if (enabled && modulationOn) Modifier.border(1.dp, LedOnRing, CircleShape) else Modifier)
            )
        }
    }
}

/**
 * The Modulation panel: the MOD on/off button and the DEPTH and PERIOD sliders.
 * See design/design_doc.md §3.6.
 */
@Composable
fun ModulationPanel(
    settings: ModulationSettings,
    onEnabledChange: (Boolean) -> Unit,
    onDepthChange: (Float) -> Unit,
    onPeriodChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        ModulationButton(
            on = settings.enabled,
            onClick = { onEnabledChange(!settings.enabled) },
            modifier = Modifier.testTag("mod_toggle"),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HorizontalSlider(
                label = "DEPTH",
                description = "Modulation depth",
                position = (settings.depthDb - Modulation.MIN_DEPTH_DB) / (Modulation.MAX_DEPTH_DB - Modulation.MIN_DEPTH_DB),
                valueText = "%.1fdB".format(settings.depthDb),
                range = Modulation.MIN_DEPTH_DB..Modulation.MAX_DEPTH_DB,
                value = settings.depthDb,
                onValueChange = { onDepthChange(it.coerceIn(Modulation.MIN_DEPTH_DB, Modulation.MAX_DEPTH_DB)) },
                positionToValue = { Modulation.MIN_DEPTH_DB + it * (Modulation.MAX_DEPTH_DB - Modulation.MIN_DEPTH_DB) },
                modifier = Modifier.testTag("mod_depth"),
            )
            HorizontalSlider(
                label = "PERIOD",
                description = "Modulation period",
                position = Modulation.positionFromPeriod(settings.periodSeconds),
                valueText = "%.0fs".format(settings.periodSeconds),
                range = Modulation.MIN_PERIOD_S..Modulation.MAX_PERIOD_S,
                value = settings.periodSeconds,
                onValueChange = { onPeriodChange(it.coerceIn(Modulation.MIN_PERIOD_S, Modulation.MAX_PERIOD_S)) },
                positionToValue = Modulation::periodFromPosition,
                modifier = Modifier.testTag("mod_period"),
            )
        }
    }
}

/** Aluminum push button labeled MOD with an orange LED, matching the preset buttons. */
@Composable
private fun ModulationButton(on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.scale(if (isPressed) 0.94f else 1f)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .shadow(if (isPressed) 1.dp else 3.dp, RoundedCornerShape(4.dp), clip = false)
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.verticalGradient(if (isPressed) listOf(Color(0xFFC7C7CC), Color(0xFFE5E5EA)) else listOf(Color(0xFFE5E5EA), Color(0xFFC7C7CC))))
                .border(1.dp, Color(0xFFAEAEB2), RoundedCornerShape(4.dp))
                .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
                .semantics {
                    role = Role.Switch
                    contentDescription = "Modulation"
                    stateDescription = if (on) "On" else "Off"
                }
                .size(width = 56.dp, height = 36.dp)
        ) {
            Text("MOD", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (on) Color(0xFF1C1C1E) else Color(0xFF3D3D40), letterSpacing = 0.5.sp)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (on) LedOn else LedOff)
                .then(if (on) Modifier.border(1.5.dp, LedOnRing, CircleShape) else Modifier)
        )
    }
}

/**
 * A small horizontal fader: label on the left, recessed track with a silver knob, value on
 * the right. [position] is the knob position in [0, 1]; [positionToValue] maps a dragged
 * position back to a value. Supports the semantics setProgress action with real values.
 */
@Composable
private fun HorizontalSlider(
    label: String,
    description: String,
    position: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    value: Float,
    onValueChange: (Float) -> Unit,
    positionToValue: (Float) -> Float,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                setProgress { target -> onValueChange(target); true }
            }
    ) {
        Text(label, fontSize = 8.sp, color = LabelGrey, modifier = Modifier.width(40.dp))
        val knobW = 14.dp
        val margin = 8.dp
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    fun toPosition(x: Float): Float {
                        val m = margin.toPx()
                        return ((x - m) / (size.width - 2 * m)).coerceIn(0f, 1f)
                    }
                    detectTapGestures { onValueChange(positionToValue(toPosition(it.x))) }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val m = margin.toPx()
                        onValueChange(positionToValue(((change.position.x - m) / (size.width - 2 * m)).coerceIn(0f, 1f)))
                    }
                }
        ) {
            val m = margin.toPx()
            val trackH = 8.dp.toPx()
            val trackTop = (size.height - trackH) / 2
            val trackW = size.width - 2 * m
            drawRoundRect(Color(0xFF1E1E1F), Offset(m, trackTop), Size(trackW, trackH), CornerRadius(trackH / 2))
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFF0F0F10), Color(0xFF1E1E1F)), trackTop, trackTop + trackH / 2),
                Offset(m, trackTop), Size(trackW, trackH), CornerRadius(trackH / 2),
            )
            val kw = knobW.toPx()
            val kh = 22.dp.toPx()
            val cx = m + position.coerceIn(0f, 1f) * trackW
            val left = cx - kw / 2
            val top = (size.height - kh) / 2
            drawRoundRect(Color(0xFF0A0A0B).copy(alpha = 0.5f), Offset(left + 2f, top + 3f), Size(kw, kh), CornerRadius(3.dp.toPx()))
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFFF2F2F7), Color(0xFFD1D1D6), Color(0xFFAEAEB2)), top, top + kh),
                Offset(left, top), Size(kw, kh), CornerRadius(3.dp.toPx()),
            )
            for (r in 1..3) {
                val x = left + kw / 4 * r
                drawLine(Color(0xFF3A3A3C).copy(alpha = 0.3f), Offset(x, top + 3.dp.toPx()), Offset(x, top + kh - 3.dp.toPx()), 1.dp.toPx())
            }
            drawCircle(LedOn, 2.dp.toPx(), Offset(cx, size.height / 2))
        }
        Text(
            valueText,
            fontSize = 10.sp,
            color = LedOn,
            modifier = Modifier.width(44.dp).padding(start = 4.dp),
        )
    }
}
