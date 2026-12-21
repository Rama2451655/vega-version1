package com.vega.assistant.companion

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vega.assistant.ui.theme.GlassSurfaceElevated
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonViolet
import com.vega.assistant.ui.theme.TextPrimary
import com.vega.assistant.ui.theme.TextSecondary
import com.vega.assistant.ui.theme.WarmCoral

/** Where the live voice conversation is right now. */
enum class VoiceState { LISTENING, THINKING, SPEAKING, PAUSED }

/** Added to what the user said while in voice mode, so the character answers the way people talk on a call. */
const val COMPANION_VOICE_HINT =
    "This is a live voice call, not a text chat. Speak the way a real person talks on the phone: one single message of 1 to 3 short, natural sentences, " +
        "no |||, no emojis, no lists, no symbols. React first with a real sound or word when it fits (\"hmm\", \"arre\", \"oh no\", \"haha\", \"wow\"), " +
        "let your voice carry the feeling (soft and slow when they are down, bright when they are happy), and answer what they just said directly before anything else. " +
        "Do not end every turn with a question. Write numbers and times as words. " +
        "If the system says this is a group call, still start each person's line with their name and a colon. " +
        "Sound like a person, not a script: use commas and \"...\" for small natural pauses, sometimes start with a soft sound or half a thought, sometimes laugh (\"haha\") or sigh, " +
        "and now and then mention what you are doing or hear around you (\"sorry, the cooker whistle, one sec\") when it fits your day. " +
        "Never repeat their words back like a parrot, never summarise what they said, and keep any greeting or goodbye short. " +
        "The user's words came from speech recognition and may contain small mistakes, so understand what they meant; if you truly cannot, say so naturally, like \"sorry, I didn't catch that, say again?\"."

/**
 * The call hint plus the language rule. The voice reads EXACTLY what is written, so the character must write in the real
 * script of the language it speaks (Telugu in Telugu letters, Hindi in Devanagari): romanised text would be read with the
 * wrong accent or by the wrong voice.
 */
fun companionVoiceHint(languages: List<String>): String {
    val primary = languages.firstOrNull() ?: "English"
    val others = languages.drop(1)
    return COMPANION_VOICE_HINT +
        " You speak $primary" + (if (others.isNotEmpty()) " (and also " + others.joinToString(", ") + ")" else "") +
        ". Answer in the language the user just spoke, and in $primary if you cannot tell. " +
        "Write every word in the language's own script, never in English letters, because a voice reads exactly what you write " +
        "(for a language written with the Latin alphabet, just write it normally). Speak like a native person of that language, not like a translation."
}

/** For typed chat while spoken replies are switched on: the same script rule, so the voice can read it properly. */
fun companionSpokenHint(languageName: String): String =
    "Your reply will also be read aloud by a $languageName voice. If you reply in $languageName, write it in $languageName's own script, not in English letters."

/**
 * One round of listening, using the phone's speech recogniser directly (no pop-up dialog), so the conversation can
 * flow hands-free. A fresh recogniser is made for every turn because that is the most reliable way on all phones.
 * All callbacks arrive on the main thread.
 */
class CompanionRecognizer(
    private val ctx: Context,
    private val languageTag: String,
    private val otherTags: List<String>,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    /** Nothing useful was heard (silence, no match, busy, brief network problem). */
    private val onSilence: () -> Unit,
    /** Cannot work at all (no permission, no speech service on the phone). */
    private val onFatal: (String) -> Unit
) {
    private var rec: SpeechRecognizer? = null
    @Volatile private var active = false

    fun start() {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            onFatal("Voice recognition is not available on this phone. You can type instead.")
            return
        }
        val r = try { SpeechRecognizer.createSpeechRecognizer(ctx) } catch (e: Exception) { null }
        if (r == null) {
            onFatal("Voice recognition could not start. You can type instead.")
            return
        }
        rec = r
        active = true
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                if (!active) return
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank()) onPartial(t)
            }

            override fun onResults(results: Bundle?) {
                if (!active) return
                active = false
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                if (t.isBlank()) onSilence() else onFinal(t)
            }

            override fun onError(error: Int) {
                if (!active) return
                active = false
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    onFatal("Allow the microphone for this app so we can talk.")
                } else {
                    onSilence()
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // People pause to think mid-sentence: wait a little longer before deciding they have finished, so the character
            // does not answer half a sentence and talk over them.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1300L)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            if (otherTags.isNotEmpty()) putStringArrayListExtra("android.speech.extra.ADDITIONAL_LANGUAGES", ArrayList(otherTags))
        }
        try {
            r.startListening(intent)
        } catch (e: Exception) {
            active = false
            onSilence()
        }
    }

    fun stop() {
        active = false
        val r = rec ?: return
        rec = null
        try { r.cancel() } catch (e: Exception) {}
        try { r.destroy() } catch (e: Exception) {}
    }
}

/** One person on the call (shown as a small tile in a group call). */
data class CallParticipant(val name: String, val emoji: String, val speaking: Boolean)

/** A round call button with a small label under it. */
@Composable
private fun CallButton(icon: ImageVector, label: String, active: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 4.dp)) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(54.dp).clip(CircleShape).background(if (active) NeonCyan.copy(alpha = 0.9f) else GlassSurfaceElevated)
        ) {
            Icon(icon, contentDescription = label, tint = if (!enabled) TextSecondary else if (active) Color(0xFF0B0F1A) else TextPrimary)
        }
        Text(label, color = if (active) NeonCyan else TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp), maxLines = 1)
    }
}

/**
 * A friendly animated face for the video call. It is an illustrated AI character, not a real person's video:
 * it blinks, sways a little, and its mouth moves while the character speaks.
 */
@Composable
fun CompanionAvatar(profile: CompanionProfile, female: Boolean, speaking: Boolean, thinking: Boolean, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "avatar")
    val sway by t.animateFloat(-1f, 1f, infiniteRepeatable(tween(3200), RepeatMode.Reverse), label = "sway")
    val blink by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(3800), RepeatMode.Restart), label = "blink"
    )
    val talkA by t.animateFloat(0.1f, 1f, infiniteRepeatable(tween(170), RepeatMode.Reverse), label = "talkA")
    val talkB by t.animateFloat(0.2f, 0.9f, infiniteRepeatable(tween(260), RepeatMode.Reverse), label = "talkB")
    val mouthOpen = if (speaking) (talkA * 0.6f + talkB * 0.4f) else 0.06f
    val eyeOpen = if (blink > 0.94f) 0.1f else 1f
    val h = profile.characterName.lowercase().hashCode()
    val skins = listOf(Color(0xFFF1C9A5), Color(0xFFE0AC83), Color(0xFFC68B63), Color(0xFFA9714B))
    val skin = skins[(h and 0x7fffffff) % skins.size]
    val hair = when (profile.type) {
        CompanionType.NANNA -> Color(0xFF8E8E93)
        CompanionType.AMMA -> Color(0xFF3B2A25)
        else -> listOf(Color(0xFF1B1B1F), Color(0xFF3A2418), Color(0xFF5A3A22))[((h shr 3) and 0x7fffffff) % 3]
    }
    val outline = Color(0xFF3B2A25)
    Canvas(modifier = modifier.graphicsLayer { translationX = sway * 6f; rotationZ = sway * 1.2f }) {
        val w = size.width
        val c = Offset(w / 2f, size.height * 0.5f)
        val r = w * 0.30f
        // hair behind the head
        if (female || profile.type == CompanionType.AMMA) {
            drawOval(hair, topLeft = Offset(c.x - r * 1.18f, c.y - r * 1.15f), size = Size(r * 2.36f, r * 3.1f))
        } else {
            drawCircle(hair, radius = r * 1.1f, center = Offset(c.x, c.y - r * 0.12f))
        }
        // neck and shoulders
        drawRect(skin, topLeft = Offset(c.x - r * 0.28f, c.y + r * 0.8f), size = Size(r * 0.56f, r * 0.55f))
        drawOval(Color(0xFF5B6CFF).copy(alpha = 0.85f), topLeft = Offset(c.x - r * 1.35f, c.y + r * 1.25f), size = Size(r * 2.7f, r * 1.4f))
        // face
        drawOval(skin, topLeft = Offset(c.x - r, c.y - r * 1.05f), size = Size(r * 2f, r * 2.1f))
        // fringe / hairline
        if (female || profile.type == CompanionType.AMMA) {
            drawArc(hair, 180f, 180f, true, topLeft = Offset(c.x - r * 1.02f, c.y - r * 1.12f), size = Size(r * 2.04f, r * 1.1f))
        } else {
            drawArc(hair, 185f, 170f, true, topLeft = Offset(c.x - r * 1.04f, c.y - r * 1.16f), size = Size(r * 2.08f, r * 0.95f))
        }
        // cheeks
        if (profile.type.romantic || female) {
            drawCircle(Color(0xFFFF7A90).copy(alpha = 0.22f), r * 0.2f, Offset(c.x - r * 0.62f, c.y + r * 0.28f))
            drawCircle(Color(0xFFFF7A90).copy(alpha = 0.22f), r * 0.2f, Offset(c.x + r * 0.62f, c.y + r * 0.28f))
        }
        // eyebrows (raised a little while it is thinking)
        val brow = if (thinking) -r * 0.06f else 0f
        drawLine(outline, Offset(c.x - r * 0.62f, c.y - r * 0.42f + brow), Offset(c.x - r * 0.22f, c.y - r * 0.46f + brow), strokeWidth = r * 0.06f, cap = StrokeCap.Round)
        drawLine(outline, Offset(c.x + r * 0.22f, c.y - r * 0.46f + brow), Offset(c.x + r * 0.62f, c.y - r * 0.42f + brow), strokeWidth = r * 0.06f, cap = StrokeCap.Round)
        // eyes
        val ey = c.y - r * 0.18f
        for (dx in listOf(-0.42f, 0.42f)) {
            val ex = c.x + r * dx
            drawOval(Color.White, topLeft = Offset(ex - r * 0.17f, ey - r * 0.12f * eyeOpen), size = Size(r * 0.34f, r * 0.24f * eyeOpen))
            drawCircle(Color(0xFF2B1B12), r * 0.075f * eyeOpen.coerceAtLeast(0.3f), Offset(ex + sway * r * 0.02f, ey))
        }
        // glasses for a father
        if (profile.type == CompanionType.NANNA) {
            for (dx in listOf(-0.42f, 0.42f)) {
                drawCircle(outline, r * 0.24f, Offset(c.x + r * dx, ey), style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.04f))
            }
            drawLine(outline, Offset(c.x - r * 0.18f, ey), Offset(c.x + r * 0.18f, ey), strokeWidth = r * 0.035f)
        }
        // nose
        drawLine(outline.copy(alpha = 0.45f), Offset(c.x, c.y - r * 0.05f), Offset(c.x - r * 0.05f, c.y + r * 0.2f), strokeWidth = r * 0.035f, cap = StrokeCap.Round)
        // mouth
        val my = c.y + r * 0.52f
        val mw = r * (0.46f + 0.1f * mouthOpen)
        val mh = r * (0.05f + 0.26f * mouthOpen)
        drawOval(Color(0xFF7A2E3A), topLeft = Offset(c.x - mw / 2f, my - mh / 2f), size = Size(mw, mh))
        if (mouthOpen > 0.35f) drawOval(Color(0xFFFF8FA0), topLeft = Offset(c.x - mw * 0.3f, my), size = Size(mw * 0.6f, mh * 0.45f))
        // a bindi for the mother
        if (profile.type == CompanionType.AMMA) drawCircle(Color(0xFFD7263D), r * 0.045f, Offset(c.x, c.y - r * 0.62f))
    }
}

/**
 * The "on a call" screen: who is on the line and for how long, a living orb or (in a video call) an animated face,
 * what is being heard, and the usual call controls: mute, hold, speaker, video, add someone, show a photo, hang up.
 */
@Composable
fun CompanionVoicePanel(
    profile: CompanionProfile,
    female: Boolean,
    state: VoiceState,
    heard: String,
    lastReply: String,
    notice: String?,
    elapsed: String,
    muted: Boolean,
    onHold: Boolean,
    speakerOn: Boolean,
    video: Boolean,
    participants: List<CallParticipant>,
    canAddPerson: Boolean,
    onOrbTap: () -> Unit,
    onMute: () -> Unit,
    onHoldToggle: () -> Unit,
    onSpeaker: () -> Unit,
    onVideo: () -> Unit,
    onAddPerson: () -> Unit,
    onShowPhoto: () -> Unit,
    onChangeVoice: () -> Unit,
    onKeyboard: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val color = when {
        onHold -> TextSecondary
        state == VoiceState.LISTENING -> if (muted) WarmCoral else NeonCyan
        state == VoiceState.THINKING -> NeonViolet
        state == VoiceState.SPEAKING -> WarmCoral
        else -> TextSecondary
    }
    val amp = if (onHold) 0f else when (state) {
        VoiceState.LISTENING -> if (muted) 0f else 0.07f
        VoiceState.THINKING -> 0.035f
        VoiceState.SPEAKING -> 0.14f
        VoiceState.PAUSED -> 0f
    }
    val ms = when (state) {
        VoiceState.SPEAKING -> 520
        VoiceState.LISTENING -> 900
        else -> 1400
    }
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(ms), RepeatMode.Reverse),
        label = "pulse"
    )
    val scale = 1f + amp * pulse
    val speakerName = participants.firstOrNull { it.speaking }?.name ?: profile.characterName
    val status = when {
        onHold -> "On hold"
        state == VoiceState.LISTENING && muted -> "You are muted"
        state == VoiceState.LISTENING -> "Listening\u2026"
        state == VoiceState.THINKING -> profile.characterName + " is thinking\u2026"
        state == VoiceState.SPEAKING -> speakerName + " is speaking\u2026"
        else -> "Tap the circle to talk"
    }

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            if (participants.size > 1) participants.joinToString(", ") { it.name } else profile.characterName,
            color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(elapsed + "  \u00B7  " + status, color = color, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
        Spacer(Modifier.height(12.dp))

        if (video) {
            Box(
                modifier = Modifier.size(210.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(color.copy(alpha = 0.30f), GlassSurfaceElevated)))
                    .border(BorderStroke(2.dp, color.copy(alpha = 0.7f)), CircleShape)
                    .clickable { onOrbTap() },
                contentAlignment = Alignment.Center
            ) {
                CompanionAvatar(profile, female, speaking = state == VoiceState.SPEAKING && !onHold, thinking = state == VoiceState.THINKING, modifier = Modifier.fillMaxSize())
            }
            Text("AI character video", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        } else {
            Box(
                modifier = Modifier
                    .size(190.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.22f), Color.Transparent)))
                    .clickable { onOrbTap() },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier.size(110.dp).clip(CircleShape).background(GlassSurfaceElevated),
                    contentAlignment = Alignment.Center
                ) { Text(profile.type.emoji, fontSize = 50.sp) }
            }
        }

        if (participants.size > 1) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                participants.forEach { p ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape).background(GlassSurfaceElevated)
                                .border(BorderStroke(if (p.speaking) 2.dp else 0.dp, if (p.speaking) WarmCoral else Color.Transparent), CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Text(p.emoji, fontSize = 20.sp) }
                        Text(p.name, color = if (p.speaking) WarmCoral else TextSecondary, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        if (heard.isNotBlank() && state == VoiceState.LISTENING && !muted) {
            Text(
                "\u201C" + heard + "\u201D", color = TextPrimary, fontSize = 15.sp, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            )
        } else if (lastReply.isNotBlank()) {
            Text(
                lastReply, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            )
        }
        if (notice != null) {
            Text(
                notice, color = WarmCoral, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 12.dp, end = 12.dp)
            )
        }

        Box(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
            CallButton(if (muted) Icons.Default.MicOff else Icons.Default.Mic, if (muted) "Unmute" else "Mute", muted, onClick = onMute)
            CallButton(if (onHold) Icons.Default.PlayArrow else Icons.Default.Pause, if (onHold) "Resume" else "Hold", onHold, onClick = onHoldToggle)
            CallButton(if (speakerOn) Icons.Default.VolumeUp else Icons.Default.PhoneInTalk, if (speakerOn) "Speaker" else "Earpiece", speakerOn, onClick = onSpeaker)
            CallButton(if (video) Icons.Default.Videocam else Icons.Default.VideocamOff, "Video", video, onClick = onVideo)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
            CallButton(Icons.Default.PersonAdd, "Add", participants.size > 1, enabled = canAddPerson, onClick = onAddPerson)
            CallButton(Icons.Default.PhotoCamera, "Show", false, onClick = onShowPhoto)
            CallButton(Icons.Default.Keyboard, "Type", false, onClick = onKeyboard)
            CallButton(Icons.Default.RecordVoiceOver, "Voice", false, onClick = onChangeVoice)
        }
        Spacer(Modifier.height(14.dp))
        IconButton(onClick = onEnd, modifier = Modifier.size(68.dp).clip(CircleShape).background(Color(0xFFE53935))) {
            Icon(Icons.Default.CallEnd, contentDescription = "Hang up", tint = Color.White)
        }
        Text("Hang up", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp, bottom = 14.dp))
    }
}
