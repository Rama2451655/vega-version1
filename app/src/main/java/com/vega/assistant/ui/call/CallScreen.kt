package com.vega.assistant.ui.call

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vega.assistant.core.AssistantState
import com.vega.assistant.service.CallActions
import com.vega.assistant.service.CallHub
import com.vega.assistant.service.CallPhase
import com.vega.assistant.ui.components.SiriOrb
import com.vega.assistant.ui.theme.AmoledVoid
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonViolet
import com.vega.assistant.ui.theme.NeonBlue
import com.vega.assistant.ui.theme.TextPrimary
import com.vega.assistant.ui.theme.TextSecondary
import com.vega.assistant.ui.theme.WarmCoral
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private val AnswerGreen = Color(0xFF2FD36B)
private val DeclineRed = Color(0xFFFF4D5E)

private fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun initials(name: String): String =
    name.split(Regex("\\s+")).filter { it.isNotBlank() && it.first().isLetter() }.take(2)
        .joinToString("") { it.first().uppercase() }

@Composable
fun CallScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val ui by CallHub.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    LaunchedEffect(ui.phase) {
        when (ui.phase) {
            CallPhase.NONE -> onClose()
            CallPhase.ENDED -> { delay(1600); onClose() }
            else -> {}
        }
    }

    val status = when (ui.phase) {
        CallPhase.RINGING -> "Incoming call"
        CallPhase.DIALING -> "Calling…  ${clock(now - ui.startedAt)}"
        CallPhase.ACTIVE -> clock(now - ui.connectedAt)
        CallPhase.HOLDING -> "On hold"
        CallPhase.ENDED -> if (ui.durationMs > 0) "Call ended · ${clock(ui.durationMs)}" else "Call ended"
        CallPhase.NONE -> ""
    }
    var needPhoneApp by remember { mutableStateOf(false) }
    val roleLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { needPhoneApp = false }
    val showEnable = (needPhoneApp || !ui.hasService) && ui.phase != CallPhase.NONE && ui.phase != CallPhase.ENDED && !CallActions.isDefaultPhone(ctx)
    val title = ui.name.ifBlank { ui.number.ifBlank { "Unknown caller" } }
    val ringing = ui.phase == CallPhase.RINGING
    val pulsing = ringing || ui.phase == CallPhase.DIALING

    Box(Modifier.fillMaxSize().background(AmoledVoid)) {
        Aurora(calm = ui.phase == CallPhase.ACTIVE || ui.phase == CallPhase.HOLDING)

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(28.dp))
            // status pill
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) { Text(status, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp) }

            Spacer(Modifier.height(54.dp))
            Avatar(name = ui.name, pulsing = pulsing, ended = ui.phase == CallPhase.ENDED)
            Spacer(Modifier.height(30.dp))

            Text(
                title, color = TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (ui.name.isNotBlank() && ui.number.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(ui.number, color = TextSecondary, fontSize = 16.sp, letterSpacing = 1.sp)
            }
            if (ui.otherNames.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Also saved as " + ui.otherNames.take(2).joinToString(" · "),
                    color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.weight(1f))

            if (showEnable) {
                Text(
                    "Enable all call controls", color = NeonCyan, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(NeonCyan.copy(alpha = 0.12f))
                        .clickable { CallActions.defaultPhoneIntent(ctx)?.let { roleLauncher.launch(it) } }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
                if (needPhoneApp) Text(
                    "Hold, conference and video need ${com.vega.assistant.core.AppName.current} as your phone app.",
                    color = TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)
                )
                Spacer(Modifier.height(18.dp))
            }

            when (ui.phase) {
                CallPhase.RINGING -> IncomingControls(
                    onAnswer = { CallActions.answer(ctx) },
                    onDecline = { CallActions.hangUp(ctx) }
                )
                CallPhase.NONE, CallPhase.ENDED -> Spacer(Modifier.height(120.dp))
                else -> ActiveControls(
                    ui = ui,
                    onMute = { CallActions.setMute(ctx, !ui.muted) },
                    onSpeaker = { CallActions.setSpeaker(ctx, !ui.speaker) },
                    onHold = {
                        val ok = if (ui.phase == CallPhase.HOLDING) CallActions.unhold() else CallActions.hold()
                        if (!ok) needPhoneApp = true
                    },
                    onAddCall = {
                        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    },
                    onMerge = { if (!CallActions.merge()) needPhoneApp = true },
                    onSwap = { if (!CallActions.swap()) needPhoneApp = true },
                    onVideo = { if (!CallActions.video(ctx, ui.number)) android.widget.Toast.makeText(ctx, "I need the person's number and WhatsApp for a video call", android.widget.Toast.LENGTH_SHORT).show() },
                    onEnd = { CallActions.hangUp(ctx) }
                )
            }
            // Voice commands during a call (hang up, mute, hold...) are only possible while Accessibility is on: Android lets only the
            // call and Accessibility services use the microphone during a call.
            if (ui.phase == CallPhase.ACTIVE || ui.phase == CallPhase.HOLDING || ui.phase == CallPhase.DIALING) {
                if (com.vega.assistant.service.VegaAccessibilityService.instance == null) {
                    Text(
                        "Turn on Accessibility for this app to use voice commands during calls",
                        color = TextSecondary, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, start = 24.dp, end = 24.dp)
                    )
                }
            }
            Spacer(Modifier.height(36.dp))
        }
    }
}

/** Slow drifting colour behind everything. */
@Composable
private fun Aurora(calm: Boolean) {
    val t = rememberInfiniteTransition(label = "aurora")
    val phase by t.animateFloat(
        0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(if (calm) 26000 else 14000, easing = LinearEasing), RepeatMode.Restart), label = "p"
    )
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        fun blob(color: Color, cx: Float, cy: Float, r: Float) =
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.34f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
        blob(NeonViolet, w * (0.25f + 0.12f * sin(phase)), h * (0.22f + 0.05f * cos(phase)), w * 0.9f)
        blob(NeonCyan, w * (0.82f + 0.10f * cos(phase * 1f)), h * (0.42f + 0.06f * sin(phase)), w * 0.75f)
        blob(WarmCoral, w * (0.35f + 0.15f * cos(phase + 2f)), h * (0.80f + 0.04f * sin(phase + 1f)), w * 0.85f)
        blob(NeonBlue, w * (0.70f + 0.1f * sin(phase + 3f)), h * (0.10f), w * 0.6f)
    }
}

@Composable
private fun Avatar(name: String, pulsing: Boolean, ended: Boolean) {
    val t = rememberInfiniteTransition(label = "pulse")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "ring")
    Box(Modifier.size(260.dp).alpha(if (ended) 0.5f else 1f), contentAlignment = Alignment.Center) {
        if (pulsing) {
            Canvas(Modifier.fillMaxSize()) {
                for (i in 0..2) {
                    val f = (p + i / 3f) % 1f
                    drawCircle(
                        NeonCyan.copy(alpha = (1f - f) * 0.45f),
                        radius = size.minDimension / 2f * (0.55f + 0.45f * f),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }
        Box(
            Modifier.size(150.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(NeonViolet, NeonBlue, NeonCyan)))
                .padding(3.dp).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color(0xFF1B2440), Color(0xFF0B1020)))),
            contentAlignment = Alignment.Center
        ) {
            val letters = initials(name)
            if (letters.isNotEmpty()) Text(letters, color = TextPrimary, fontSize = 52.sp, fontWeight = FontWeight.Light)
            else Icon(Icons.Default.Person, null, tint = TextSecondary, modifier = Modifier.size(70.dp))
        }
    }
}

@Composable
private fun IncomingControls(onAnswer: () -> Unit, onDecline: () -> Unit) {
    val t = rememberInfiniteTransition(label = "answer")
    val bounce by t.animateFloat(1f, 1.09f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "b")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RoundAction(DeclineRed, Icons.Default.CallEnd, "Decline", onDecline)
            RoundAction(AnswerGreen, Icons.Default.Call, "Answer", onAnswer, Modifier.scale(bounce))
        }
        Spacer(Modifier.height(26.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SiriOrb(state = AssistantState.LISTENING, reducedMotion = false, size = 34.dp, onClick = {})
            Spacer(Modifier.size(10.dp))
            Text("Say “answer” or “decline”", color = TextSecondary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun ActiveControls(
    ui: com.vega.assistant.service.CallUi,
    onMute: () -> Unit, onSpeaker: () -> Unit, onHold: () -> Unit,
    onAddCall: () -> Unit, onMerge: () -> Unit, onSwap: () -> Unit, onVideo: () -> Unit, onEnd: () -> Unit
) {
    val held = ui.phase == CallPhase.HOLDING
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            GlassToggle(if (ui.muted) Icons.Default.MicOff else Icons.Default.Mic, if (ui.muted) "Unmute" else "Mute", ui.muted, onMute)
            GlassToggle(if (held) Icons.Default.PlayArrow else Icons.Default.Pause, if (held) "Unhold" else "Hold", held, onHold)
            GlassToggle(if (ui.speaker) Icons.Default.VolumeUp else Icons.Default.VolumeOff, "Speaker", ui.speaker, onSpeaker)
        }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            GlassToggle(Icons.Default.PersonAdd, "Add call", false, onAddCall)
            GlassToggle(Icons.Default.SwapCalls, "Swap", false, onSwap, enabled = ui.callCount >= 2)
            GlassToggle(Icons.Default.CallMerge, "Conference", false, onMerge, enabled = ui.callCount < 2 || ui.canMerge)
            GlassToggle(Icons.Default.Videocam, "Video", false, onVideo)
        }
        Spacer(Modifier.height(28.dp))
        RoundAction(DeclineRed, Icons.Default.CallEnd, "Hang up", onEnd)
    }
}

@Composable
private fun RoundAction(color: Color, icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(78.dp)
                .background(Brush.radialGradient(listOf(color.copy(alpha = 0.40f), Color.Transparent)), CircleShape)
                .padding(5.dp).clip(CircleShape).background(color).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(34.dp)) }
        Spacer(Modifier.height(8.dp))
        Text(label, color = TextPrimary, fontSize = 13.sp)
    }
}

@Composable
private fun GlassToggle(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    Column(Modifier.alpha(if (enabled) 1f else 0.4f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(64.dp).clip(CircleShape)
                .background(if (on) Color.White else Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = if (on) AmoledVoid else TextPrimary, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.height(8.dp))
        Text(label, color = TextPrimary, fontSize = 13.sp)
    }
}
