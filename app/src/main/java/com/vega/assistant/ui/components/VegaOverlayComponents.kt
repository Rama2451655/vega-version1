package com.vega.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vega.assistant.R
import com.vega.assistant.core.AssistantState
import com.vega.assistant.ui.theme.NeonBlue
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonPurple
import com.vega.assistant.ui.theme.NeonViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class VegaQuickChip(
    val label: String,
    val command: String,
    val icon: ImageVector,
    val tint: Color
)

/**
 * Gemini-style compact floating 3D circle bubble shown while touching/using the phone and speaking.
 */
@Composable
fun VegaMini3DCircleBubble(
    state: AssistantState,
    reducedMotion: Boolean,
    onTapBubble: () -> Unit,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "mini_3d_circle_bubble")
    val spinDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    AssistantState.THINKING -> 2200
                    AssistantState.LISTENING -> 3200
                    AssistantState.SPEAKING -> 2800
                    else -> 6400
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "mini_bubble_spin"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mini_bubble_pulse"
    )

    val ringColor = when (state) {
        AssistantState.LISTENING -> NeonCyan
        AssistantState.THINKING -> Color(0xFFC084FC)
        AssistantState.SPEAKING -> Color(0xFF34D399)
        else -> NeonBlue
    }

    // Same glass bubble as the tab bar: no dark disc, no spinning ring.
    Box(modifier = modifier.size(72.dp), contentAlignment = Alignment.Center) {
        SiriOrb(
            state = state,
            reducedMotion = reducedMotion,
            size = 72.dp,
            onClick = onTapBubble
        )
    }
}

/** Pulsing status pill: a breathing dot + label, tinted by assistant state. */
@Composable
fun VegaStatusPill(label: String, color: Color, active: Boolean, reducedMotion: Boolean, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "status_pill")
    val pulse by t.animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (reducedMotion) 2400 else 900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    val dotAlpha = if (active) pulse else 0.8f
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(7.dp)
                .graphicsLayer { alpha = dotAlpha; scaleX = 0.8f + 0.3f * dotAlpha; scaleY = scaleX }
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun VegaOverlayCardBody(
    assistantName: String,
    state: AssistantState,
    headlineText: String,
    subText: String,
    heardText: String = "",
    replyText: String = "",
    reducedMotion: Boolean,
    lowPerformance: Boolean,
    onOrbClick: () -> Unit,
    onShrinkToCircle: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onExpandFullApp: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chips = listOf(
        VegaQuickChip("NEXT", "next song", Icons.Default.KeyboardDoubleArrowRight, NeonCyan),
        VegaQuickChip("CALL", "call ", Icons.Default.Call, Color(0xFF34D399)),
        VegaQuickChip("WHATSAPP", "whatsapp ", Icons.Default.Chat, Color(0xFF4ADE80)),
        VegaQuickChip("UPI PAY", "pay 100 to ", Icons.Default.Payments, Color(0xFFC084FC))
    )

    val statusLabel = when (state) {
        AssistantState.LISTENING -> "LISTENING"
        AssistantState.THINKING -> "THINKING"
        AssistantState.SPEAKING -> "SPEAKING"
        else -> "READY"
    }

    val statusColor = when (state) {
        AssistantState.LISTENING -> NeonCyan
        AssistantState.THINKING -> Color(0xFFC084FC)
        AssistantState.SPEAKING -> Color(0xFF34D399)
        else -> Color(0xFF94A3B8)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .graphicsLayer {
                cameraDistance = 18f * density
                rotationX = if (reducedMotion) 0f else 2.5f
            },
        shape = RoundedCornerShape(26.dp),
        color = Color(0xF2080D1C),
        border = BorderStroke(
            width = 1.2.dp,
            brush = Brush.horizontalGradient(
                listOf(
                    statusColor.copy(alpha = 0.85f),
                    NeonViolet.copy(alpha = 0.75f),
                    statusColor.copy(alpha = 0.85f)
                )
            )
        ),
        shadowElevation = 20.dp
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF101933).copy(alpha = 0.78f),
                            Color(0xFF070B17).copy(alpha = 0.96f)
                        )
                    )
                )
                .androidxDrawGlassDepth(statusColor)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SiriOrb(
                    state = state,
                    reducedMotion = reducedMotion,
                    size = 48.dp,
                    onClick = onOrbClick
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = assistantName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                        Spacer(Modifier.width(8.dp))
                        VegaStatusPill(
                            label = statusLabel,
                            color = statusColor,
                            active = state != AssistantState.IDLE,
                            reducedMotion = reducedMotion
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    // v15.4: show what you said and what Vega answers
                    if (heardText.isNotBlank()) {
                        Text(
                            text = "You: \u201C$heardText\u201D",
                            style = MaterialTheme.typography.bodySmall,
                            color = NeonCyan,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    if (replyText.isNotBlank()) {
                        Text(
                            text = "$assistantName: $replyText",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFE2E8F0),
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (heardText.isBlank()) {
                        Text(
                            text = headlineText.ifBlank { "Listening… speak now" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFE2E8F0),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = headlineText,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                // Shrink to compact 3D floating circle button
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF141E38))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                        .clickable { onShrinkToCircle() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Compress,
                        contentDescription = "Minimize to 3D Circle",
                        tint = NeonCyan,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF141E38))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                        .clickable { onExpandFullApp() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.OpenInFull,
                        contentDescription = "Open Full App",
                        tint = NeonCyan,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF231524))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Close Popup",
                        tint = Color(0xFFFCA5A5),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            if (!lowPerformance) {
                Spacer(Modifier.height(10.dp))
                VegaFluidWaveRibbon(
                    active = state == AssistantState.LISTENING || state == AssistantState.SPEAKING || state == AssistantState.THINKING,
                    reducedMotion = reducedMotion,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                chips.forEach { chip ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .vega3DPerspectiveCard(
                                reducedMotion = reducedMotion,
                                tiltXDeg = 2f,
                                tiltYDeg = -2f,
                                onClick = { onQuickCommand(chip.command) }
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.verticalGradient(listOf(chip.tint.copy(alpha = 0.16f), Color(0xFF0E1530))))
                            .border(1.dp, chip.tint.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(vertical = 9.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            chip.icon,
                            contentDescription = chip.label,
                            tint = chip.tint,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = chip.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFF1F5F9),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VegaPerchedParrot(
    res: Int,
    sizeDp: Dp,
    bob: Float,
    flap: Float,
    tiltDeg: Float,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val ringBrush = Brush.sweepGradient(listOf(NeonCyan.copy(alpha = 0.9f), NeonViolet.copy(alpha = 0.2f), NeonCyan.copy(alpha = 0.6f), NeonViolet.copy(alpha = 0.9f), NeonCyan.copy(alpha = 0.9f)))
            rotate(-20f) {
                drawOval(brush = ringBrush, topLeft = Offset(-size.width * 0.12f, size.height * 0.30f), size = Size(size.width * 1.24f, size.height * 0.46f), alpha = 0.9f, style = Stroke(width = 1.4.dp.toPx()))
            }
        }
        Image(
            painter = painterResource(id = res),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = if (reducedMotion) 0f else bob * 5.dp.toPx()
                    rotationZ = tiltDeg + (if (reducedMotion) 0f else bob * 3f)
                    scaleY = if (reducedMotion) 1f else 0.95f + 0.07f * flap
                    scaleX = if (reducedMotion) 1f else 1.02f - 0.04f * flap
                }
        )
    }
}

/** Compact assistant card with big glowing parrots perched on its corners and flapping while the card is open. */
@Composable
fun VegaGoogleStyleOverlayCard(
    assistantName: String,
    state: AssistantState,
    headlineText: String,
    subText: String,
    heardText: String = "",
    replyText: String = "",
    reducedMotion: Boolean,
    lowPerformance: Boolean,
    onOrbClick: () -> Unit,
    onShrinkToCircle: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onExpandFullApp: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val t = rememberInfiniteTransition(label = "card_parrots")
    val bob by t.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "card_bob"
    )
    val flap by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "card_flap"
    )
    Box(modifier = modifier.fillMaxWidth().padding(top = if (lowPerformance) 0.dp else 52.dp, bottom = if (lowPerformance) 0.dp else 40.dp)) {
        VegaOverlayCardBody(
            assistantName = assistantName, state = state, headlineText = headlineText, subText = subText,
            heardText = heardText, replyText = replyText,
            reducedMotion = reducedMotion, lowPerformance = lowPerformance, onOrbClick = onOrbClick,
            onShrinkToCircle = onShrinkToCircle, onQuickCommand = onQuickCommand,
            onExpandFullApp = onExpandFullApp, onDismiss = onDismiss
        )
        if (!lowPerformance) {
            VegaPerchedParrot(
                res = R.drawable.vega_parrot_a, sizeDp = 96.dp, bob = bob, flap = flap, tiltDeg = -6f,
                reducedMotion = reducedMotion,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = (-46).dp)
            )
            VegaPerchedParrot(
                res = R.drawable.vega_parrot_b, sizeDp = 90.dp, bob = -bob, flap = 1f - flap, tiltDeg = 8f,
                reducedMotion = reducedMotion,
                modifier = Modifier.align(Alignment.BottomStart).offset(x = (-2).dp, y = 34.dp)
            )
        }
    }
}

/**
 * Text strip shown at the very bottom of the screen while the pop-up is the tiny orb:
 * what you said (dim) and what she answers (bright), so nothing is lost when the card is minimised.
 */
@Composable
fun VegaBottomCaption(
    heard: String,
    reply: String,
    state: AssistantState,
    modifier: Modifier = Modifier
) {
    val main = when {
        reply.isNotBlank() -> reply
        else -> heard
    }
    if (main.isBlank()) return
    Box(modifier = modifier.fillMaxWidth().padding(start = 14.dp, end = 126.dp)) {   // end gap keeps the tiny orb clear
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color(0xE60B1220), RoundedCornerShape(18.dp))
                .border(1.dp, NeonCyan.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (reply.isNotBlank() && heard.isNotBlank()) {
                Text(
                    text = heard, color = Color(0xFF94A3B8), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = main, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                maxLines = 5, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Wraps any popup content with exactly two glowing parrots: one perched on the TOP-RIGHT corner
 * and one on the BOTTOM-LEFT corner, flapping while the popup is open.
 */
@Composable
fun VegaParrotPerchedFrame(
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val t = rememberInfiniteTransition(label = "frame_parrots")
    val bob by t.animateFloat(
        initialValue = -1f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "frame_bob"
    )
    val flap by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "frame_flap"
    )
    Box(modifier = modifier.fillMaxWidth().padding(top = 52.dp, bottom = 40.dp)) {
        content()
        VegaPerchedParrot(
            res = R.drawable.vega_parrot_a, sizeDp = 96.dp, bob = bob, flap = flap, tiltDeg = -6f,
            reducedMotion = reducedMotion,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = (-46).dp)
        )
        VegaPerchedParrot(
            res = R.drawable.vega_parrot_b, sizeDp = 90.dp, bob = -bob, flap = 1f - flap, tiltDeg = 8f,
            reducedMotion = reducedMotion,
            modifier = Modifier.align(Alignment.BottomStart).offset(x = (-2).dp, y = 34.dp)
        )
    }
}

@Composable
fun VegaFluidWaveRibbon(
    active: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "vega_wave_ribbon")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (active) 1000 else 2500,
                easing = if (active) FastOutSlowInEasing else LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val midY = h / 2f
        val amp = when {
            reducedMotion -> h * 0.22f
            !active -> h * 0.16f
            else -> h * 0.44f
        }
        val currentPhase = if (reducedMotion) 0.4f else phase

        val steps = 64
        val topWave = Path().apply {
            moveTo(0f, midY)
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val x = t * w
                val env = sin(t * PI).toFloat()
                val y = midY - env * amp * (0.6f + 0.4f * sin(currentPhase + t * 7.0).toFloat())
                lineTo(x, y)
            }
        }
        val bottomWave = Path().apply {
            moveTo(0f, midY)
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val x = t * w
                val env = sin(t * PI).toFloat()
                val y = midY + env * amp * (0.6f + 0.4f * cos(currentPhase - t * 7.0).toFloat())
                lineTo(x, y)
            }
        }

        drawLine(
            brush = Brush.horizontalGradient(
                listOf(Color.Transparent, NeonCyan.copy(alpha = 0.35f), NeonPurple.copy(alpha = 0.35f), Color.Transparent)
            ),
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1.dp.toPx()
        )
        // depth: a dimmer wave "behind" the two main ribbons
        val backWave = Path().apply {
            moveTo(0f, midY)
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val env = sin(t * PI).toFloat()
                val y = midY - env * amp * 0.7f * (0.6f + 0.4f * sin(currentPhase * 0.7 + t * 5.0 + 1.3).toFloat())
                lineTo(t * w, y)
            }
        }
        drawPath(
            backWave,
            brush = Brush.horizontalGradient(listOf(Color.Transparent, NeonViolet.copy(alpha = 0.55f), NeonPurple.copy(alpha = 0.55f), Color.Transparent)),
            style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
        )
        // soft neon glow under each main ribbon
        drawPath(
            topWave,
            brush = Brush.horizontalGradient(listOf(Color.Transparent, NeonCyan, NeonBlue, Color.Transparent)),
            alpha = 0.16f,
            style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            bottomWave,
            brush = Brush.horizontalGradient(listOf(Color.Transparent, NeonViolet, NeonCyan, Color.Transparent)),
            alpha = 0.16f,
            style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            topWave,
            brush = Brush.horizontalGradient(listOf(Color.Transparent, NeonCyan, Color.White, NeonBlue, Color.Transparent)),
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            bottomWave,
            brush = Brush.horizontalGradient(listOf(Color.Transparent, NeonViolet, NeonPurple, NeonCyan, Color.Transparent)),
            style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun VegaRoamingParrotsAroundPopup(
    reducedMotion: Boolean,
    lowPerformance: Boolean,
    modifier: Modifier = Modifier,
    parrotSize: Dp = 36.dp,
    orbit: Float = 0.34f,   // orbit radius as a fraction of the smaller side
    @Suppress("UNUSED_PARAMETER") count: Int = 2
) {
    if (lowPerformance) return
    val userCount = ParrotPrefs.count   // Settings: parrot count

    val transition = rememberInfiniteTransition(label = "popup_3d_parrots")
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ParrotPrefs.ms(4800), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "popup_3d_orbit"
    )
    val wingPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ParrotPrefs.ms(360), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "popup_3d_wings"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // bright glowing ring in the middle of the parrots (inside their flight path)
        GlowRing(
            modifier = Modifier.fillMaxSize(),
            thickness = 3.dp,
            reducedMotion = reducedMotion,
            spinMillis = 3000,
            fraction = (orbit * 2f * 0.80f).coerceIn(0.3f, 0.85f)
        )
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val centerX = wPx * 0.5f
        val centerY = hPx * 0.5f
        val rx = (minOf(wPx, hPx) * orbit).coerceAtLeast(16f)
        val ry = rx
        val parrotDp = parrotSize
        val halfPx = with(LocalDensity.current) { parrotDp.toPx() * 0.5f }

        for (i in 0 until userCount) {
            val phaseOffset = i * ((2.0 * PI).toFloat() / userCount)
            val theta = if (reducedMotion) phaseOffset else orbitAngle + phaseOffset
            val px = centerX + cos(theta) * rx - halfPx
            val py = centerY + sin(theta) * ry - halfPx
            val depthFront = (sin(theta) + 1f) * 0.5f // 0 = back, 1 = front
            val zScale = 0.78f + 0.32f * depthFront
            val flap = if (reducedMotion) 0.25f else sin(wingPhase + phaseOffset)
            val headingDeg = (theta * (180.0 / PI)).toFloat() + 90f

            Image(
                // Only the parrot itself roams: transparent, background-free sprites (no logo/orb/text)
                painter = painterResource(id = if (i % 2 == 0) R.drawable.vega_parrot_a else R.drawable.vega_parrot_b),
                contentDescription = "Roaming parrot",
                modifier = Modifier
                    .size(parrotDp)
                    .graphicsLayer {
                        cameraDistance = 12f * density
                        translationX = px
                        translationY = py
                        rotationX = 16f * sin(theta)
                        rotationY = 28f * cos(theta)
                        rotationZ = headingDeg + 14f * flap
                        scaleX = zScale
                        scaleY = (0.84f + 0.24f * flap) * zScale
                        alpha = (0.76f + 0.24f * depthFront).coerceIn(0.65f, 1f)
                    }
            )
        }
    }
}


/**
 * Glass depth for the pop-up card: diagonal sheen, accent light bleeding in from the top-left corner,
 * a darker bottom edge and a bright top bevel line.
 */
private fun Modifier.androidxDrawGlassDepth(accent: Color): Modifier =
    this.drawWithContent {
        drawContent()
        val w = size.width
        val h = size.height
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(0f, 0f),
                radius = w * 0.55f
            ),
            radius = w * 0.55f,
            center = Offset(0f, 0f)
        )
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.07f), Color.Transparent),
                start = Offset(w * 0.1f, 0f),
                end = Offset(w * 0.6f, h)
            )
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.25f)),
                startY = h * 0.65f,
                endY = h
            ),
            topLeft = Offset(0f, h * 0.65f),
            size = androidx.compose.ui.geometry.Size(w, h * 0.35f)
        )
        drawLine(
            color = Color.White.copy(alpha = 0.18f),
            start = Offset(22.dp.toPx(), 1.dp.toPx()),
            end = Offset(w - 22.dp.toPx(), 1.dp.toPx()),
            strokeWidth = 1.dp.toPx()
        )
    }
