package com.vega.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vega.assistant.core.AppName
import com.vega.assistant.core.AssistantState
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.vega.assistant.ui.theme.AmoledVoid
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonPurple
import com.vega.assistant.ui.theme.TextPrimary
import com.vega.assistant.ui.theme.TextSecondary
import com.vega.assistant.voice.VoiceAndSystemController.OfflineSpeechState
import com.vega.assistant.voice.VoiceAndSystemController.OfflineVoiceInfo
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.vega.assistant.ui.theme.NeonViolet
import kotlin.math.min
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import com.vega.assistant.R
import kotlinx.coroutines.delay
import kotlin.math.atan2
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.SwitchColors
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath

// --- Merged from VegaRingOrb.kt ---
/**
 * Ring-style light ring for the IN-APP button: a dark disc with a glowing cyan/blue ring.
 * Idle = thin dim ring. Listening = bright full ring with a white "direction" arc at the bottom.
 * Thinking = a short bright arc spinning round. Speaking = the ring pulses.
 */
@Composable
fun VegaRingOrb(
    state: AssistantState,
    reducedMotion: Boolean,
    size: Dp = 56.dp,
    onClick: () -> Unit
) {
    val cyan = Color(0xFF00CAFF)
    val blue = Color(0xFF0050FF)
    val t = rememberInfiniteTransition(label = "ring_ring")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(if (state == AssistantState.THINKING) 1100 else 6000, easing = LinearEasing)), label = "ring_spin")
    val pulse by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (state == AssistantState.SPEAKING) 520 else 1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ring_pulse"
    )

    Canvas(
        modifier = Modifier
            .size(size)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics { contentDescription = "Talk to ${AppName.current}"; role = Role.Button }
    ) {
        val dim = this.size.minDimension
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val p = if (reducedMotion) 0f else pulse
        val r = dim * 0.36f
        val stroke = dim * (when (state) {
            AssistantState.IDLE -> 0.045f
            AssistantState.SPEAKING -> 0.07f + 0.02f * p
            else -> 0.075f
        })
        val ringAlpha = if (state == AssistantState.IDLE) 0.55f else 1f

        // glow behind the ring
        val glowR = minOf(r * 1.5f, dim / 2f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(cyan.copy(alpha = if (state == AssistantState.IDLE) 0.14f else 0.34f + 0.1f * p), Color.Transparent),
                center = c, radius = glowR
            ),
            radius = glowR, center = c
        )
        // dark disc
        drawCircle(
            brush = Brush.radialGradient(listOf(Color(0xFF0B1B2B), Color(0xFF020609)), center = c, radius = r),
            radius = r, center = c
        )
        val tl = Offset(c.x - r, c.y - r)
        val sz = Size(r * 2, r * 2)
        // full ring
        drawArc(
            brush = Brush.sweepGradient(listOf(cyan.copy(alpha = ringAlpha), blue.copy(alpha = ringAlpha), cyan.copy(alpha = ringAlpha)), center = c),
            startAngle = 0f, sweepAngle = 360f, useCenter = false, topLeft = tl, size = sz,
            style = Stroke(width = stroke)
        )
        when (state) {
            AssistantState.LISTENING -> {
                // The white-ish arc at the bottom while she hears you
                drawArc(
                    color = Color(0xFFE6FBFF), startAngle = 60f, sweepAngle = 60f, useCenter = false,
                    topLeft = tl, size = sz, style = Stroke(width = stroke * 1.15f, cap = StrokeCap.Round)
                )
            }
            AssistantState.THINKING -> {
                rotate(if (reducedMotion) 0f else spin, pivot = c) {
                    drawArc(
                        color = Color.White, startAngle = -20f, sweepAngle = 70f, useCenter = false,
                        topLeft = tl, size = sz, style = Stroke(width = stroke * 1.1f, cap = StrokeCap.Round)
                    )
                }
            }
            else -> Unit
        }
    }
}

// --- Merged from VegaWordFormation.kt ---
private val WordCyan = Color(0xFF4DE8E0)
private val WordAqua = Color(0xFF5BC8FF)
private val WordBlue = Color(0xFF7C8CFF)
private val WordViolet = Color(0xFFB07CFF)
private const val WORD_LETTER_SPACING = 0.14f

private class WordLayout(
    val tx: FloatArray,
    val ty: FloatArray,
    val textSize: Float,
    val left: Float,
    val baseline: Float,
    val textWidth: Float
)

private fun wordHash(n: Float): Float {
    val v = sin(n) * 43758.5453f
    return v - floor(v)
}

private fun newWordPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    letterSpacing = WORD_LETTER_SPACING
}

/** Rasterises [word] once and samples it into a grid of target points (the particles that will form the word). */
private fun buildWordLayout(word: String, w: Int, h: Int, density: Float): WordLayout {
    val paint = newWordPaint().apply { textSize = 100f }
    val measured = paint.measureText(word).coerceAtLeast(1f)
    val ts = (100f * (w * 0.86f) / measured).coerceAtMost(h * 0.15f)
    paint.textSize = ts
    val tw = paint.measureText(word)
    val left = (w - tw) / 2f
    val fm = paint.fontMetrics
    val bmpH = ((fm.descent - fm.ascent) + 6f).toInt().coerceAtLeast(8)
    val bmp = Bitmap.createBitmap(w, bmpH, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    paint.color = android.graphics.Color.WHITE
    val baselineInBmp = -fm.ascent + 3f
    c.drawText(word, left, baselineInBmp, paint)
    val pixels = IntArray(w * bmpH)
    bmp.getPixels(pixels, 0, w, 0, 0, w, bmpH)
    bmp.recycle()
    val step = max(3, (3.4f * density).toInt())
    val top = h * 0.40f - bmpH / 2f
    val xs = ArrayList<Float>()
    val ys = ArrayList<Float>()
    var y = 0
    while (y < bmpH) {
        var x = 0
        while (x < w) {
            if ((pixels[y * w + x] ushr 24) > 128) { xs.add(x.toFloat()); ys.add(top + y) }
            x += step
        }
        y += step
    }
    return WordLayout(xs.toFloatArray(), ys.toFloatArray(), ts, left, top + baselineInBmp, tw)
}

/**
 * Glowing particles swirl in from all around the screen and settle into [word]; at the end a crisp neon
 * version of the word fades in on top. [progress] runs 0 -> 1 over the formation.
 */
@Composable
fun VegaWordFormation(
    word: String,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    val twinkleT = rememberInfiniteTransition(label = "word_twinkle")
    val twinkle by twinkleT.animateFloat(
        initialValue = 0f, targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "word_twinkle_v"
    )
    var layout by remember(word) { mutableStateOf<WordLayout?>(null) }
    val textPaint = remember { newWordPaint() }

    Canvas(
        modifier = modifier.onSizeChanged { sz ->
            if (sz.width > 0 && sz.height > 0) layout = buildWordLayout(word, sz.width, sz.height, density)
        }
    ) {
        val L = layout ?: return@Canvas
        val n = L.tx.size
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h * 0.40f
        val buckets = Array(4) { ArrayList<Offset>(n / 3 + 1) }
        val whites = ArrayList<Offset>()
        for (i in 0 until n) {
            val h1 = wordHash(i * 1.7f)
            val h2 = wordHash(i * 3.1f + 5f)
            val h3 = wordHash(i * 7.3f + 11f)
            val delay = 0.30f * h3
            val local = ((progress - delay) / 0.62f).coerceIn(0f, 1f)
            if (local <= 0f) continue
            val inv = 1f - local
            val e = 1f - inv * inv * inv
            val sa = h1 * 2f * PI.toFloat()
            val sr = max(w, h) * (0.45f + 0.5f * h2)
            val vx0 = (cx + cos(sa) * sr - L.tx[i]) * (1f - e)
            val vy0 = (cy + sin(sa) * sr - L.ty[i]) * (1f - e)
            val ang = (1f - e) * 2.4f
            val ca = cos(ang); val sn = sin(ang)
            var px = L.tx[i] + vx0 * ca - vy0 * sn
            var py = L.ty[i] + vx0 * sn + vy0 * ca
            if (e >= 1f) {
                px += sin(twinkle + h1 * 20f) * 0.8f * density
                py += cos(twinkle + h2 * 20f) * 0.8f * density
            }
            val o = Offset(px, py)
            if (h1 > 0.93f) whites.add(o)
            else buckets[((L.tx[i] / w) * 3.99f).toInt().coerceIn(0, 3)].add(o)
        }
        val colors = listOf(WordCyan, WordAqua, WordBlue, WordViolet)
        for (k in 0..3) {
            if (buckets[k].isEmpty()) continue
            drawPoints(buckets[k], PointMode.Points, colors[k].copy(alpha = 0.22f), 7f * density, StrokeCap.Round, blendMode = BlendMode.Plus)
            drawPoints(buckets[k], PointMode.Points, colors[k].copy(alpha = 0.95f), 2.6f * density, StrokeCap.Round)
        }
        if (whites.isNotEmpty()) {
            drawPoints(whites, PointMode.Points, Color.White.copy(alpha = 0.95f), 3.2f * density, StrokeCap.Round)
        }

        // Crisp neon word fades in once the particles have landed
        val fill = ((progress - 0.82f) / 0.18f).coerceIn(0f, 1f)
        if (fill > 0f) {
            textPaint.textSize = L.textSize
            textPaint.shader = LinearGradient(
                L.left, 0f, L.left + L.textWidth, 0f,
                intArrayOf(WordCyan.toArgb(), WordBlue.toArgb(), WordViolet.toArgb()),
                null, Shader.TileMode.CLAMP
            )
            textPaint.setShadowLayer(16f * density, 0f, 0f, WordCyan.copy(alpha = 0.9f).toArgb())
            textPaint.alpha = (fill * 255).toInt()
            drawContext.canvas.nativeCanvas.drawText(word, L.left, L.baseline, textPaint)
        }
    }
}

// --- Merged from OfflineVoicesCard.kt ---
internal fun Context.findLifecycleOwner(): LifecycleOwner? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is LifecycleOwner) return c
        c = c.baseContext
    }
    return null
}

/**
 * Offline voices hub, shown in Settings:
 *  1. Offline speech pack (voice commands without internet), downloaded inside the app on Android 13+.
 *  2. Offline text-to-speech voices: installed ones can be previewed and chosen right here. Android only
 *     lets the speech engine itself download voice data, so "Download" opens that engine's downloader
 *     and the list refreshes automatically when you come back.
 */
@Composable
fun OfflineVoicesCard(
    languageTag: String,
    selectedVoiceName: String,
    voices: List<OfflineVoiceInfo>,
    speech: OfflineSpeechState,
    onRefresh: () -> Unit,
    onCheckSpeech: () -> Unit,
    onDownloadSpeech: () -> Unit,
    onOpenDownloader: () -> Unit,
    onPreview: (String) -> Unit,
    onUse: (String) -> Unit
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        onRefresh()
        onCheckSpeech()
        val owner = context.findLifecycleOwner()
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) onRefresh() }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }

    var showAll by remember { mutableStateOf(false) }
    var showDownloadable by remember { mutableStateOf(false) }
    val installed = voices.filter { it.installed }
    val downloadable = voices.filter { !it.installed }
    val shownInstalled = if (showAll) installed else installed.take(6)
    val shownDownloadable = downloadable.take(if (showDownloadable) 40 else 5)

    GlassCard(accentColor = NeonCyan, reducedMotion = false) {
        Text("Offline Voices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonPurple)
        Text(
            "Download voices once, then ${AppName.current} speaks and listens without internet.",
            style = MaterialTheme.typography.bodySmall, color = TextSecondary
        )

        // ---- 1. Offline speech recognition pack ----
        Spacer(Modifier.height(12.dp))
        Text("Voice commands (listening)", color = TextPrimary, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(
            "Language: $languageTag" + if (speech.message.isNotBlank()) "  \u2022  ${speech.message}" else "",
            style = MaterialTheme.typography.bodySmall,
            color = if (speech.installed) NeonCyan else TextSecondary
        )
        if (speech.downloading) {
            Spacer(Modifier.height(6.dp))
            if (speech.progress in 0..100) {
                LinearProgressIndicator(progress = { speech.progress / 100f }, modifier = Modifier.fillMaxWidth(), color = NeonCyan, trackColor = Color.White.copy(alpha = 0.12f))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NeonCyan, trackColor = Color.White.copy(alpha = 0.12f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onDownloadSpeech,
                enabled = speech.supported && !speech.installed && !speech.downloading,
                modifier = Modifier.vegaGlow(NeonCyan, 10.dp, 20.dp, 0.45f),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid)
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (speech.installed) "Installed" else "Download")
            }
            OutlinedButton(onClick = onCheckSpeech) { Text("Check", color = NeonCyan) }
        }

        // ---- 2. Offline speaking voices ----
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Speaking voices", color = TextPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Refresh voices", tint = NeonCyan) }
        }
        if (installed.isEmpty()) {
            Text("No offline voices found yet. Download one below.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        shownInstalled.forEach { v ->
            val selected = v.name == selectedVoiceName
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .vegaGlassGlow(cornerRadius = 14.dp, accent = if (selected) NeonCyan else NeonPurple, glowRadius = 8.dp, glowAlpha = if (selected) 0.34f else 0.10f)
                    .clickable { onUse(v.name) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(v.label, color = TextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(if (v.highQuality) "High quality \u2022 works offline" else "Works offline", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = { onPreview(v.name) }) { Icon(Icons.Default.PlayArrow, contentDescription = "Preview voice", tint = NeonCyan) }
                if (selected) Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = NeonCyan)
                else TextButton(onClick = { onUse(v.name) }) { Text("Use", color = NeonCyan) }
            }
        }
        if (installed.size > 6) {
            TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show fewer" else "Show all ${installed.size}", color = NeonCyan) }
        }

        // ---- Voices that can still be downloaded ----
        Spacer(Modifier.height(12.dp))
        Text("Available to download", color = TextPrimary, fontWeight = FontWeight.SemiBold)
        shownDownloadable.forEach { v ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clickable { onOpenDownloader() }
                    .vegaGlass(shape = RoundedCornerShape(14.dp), accent = NeonPurple, strength = 0.7f)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(v.label, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    Text("Not downloaded", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                Icon(Icons.Default.CloudDownload, contentDescription = "Download voice", tint = NeonCyan)
            }
        }
        if (downloadable.size > 5) {
            TextButton(onClick = { showDownloadable = !showDownloadable }) {
                Text(if (showDownloadable) "Show fewer" else "Show more (${downloadable.size - 5})", color = NeonCyan)
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onOpenDownloader,
            modifier = Modifier.fillMaxWidth().vegaGlow(NeonCyan, 12.dp, 20.dp, 0.45f),
            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = AmoledVoid)
        ) {
            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Download more voices")
        }
        Text(
            "Tap a voice to download it in the speech engine's screen, then come back. New voices appear here automatically.",
            style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.padding(top = 6.dp)
        )
    }
}

// --- Merged from GlassBubbleOrb.kt ---
/**
 * Pop-up orb, "glass bubble" style: a shiny glass sphere with a soft glow, a bright specular highlight, a light rim and a
 * slow inner swirl. It breathes while idle, pulses with ripples while listening / speaking and swirls faster while thinking.
 * Colour follows the assistant state. Tap behaves like the old orb.
 */
@Composable
fun GlassBubbleOrb(
    state: AssistantState,
    reducedMotion: Boolean,
    size: Dp = 56.dp,
    fill: Float = 0.42f,   // sphere radius as a fraction of the box; the rest is room for glow and ripple
    onClick: () -> Unit
) {
    val coreTarget: Color
    val deepTarget: Color
    when (state) {
        AssistantState.LISTENING -> { coreTarget = Color(0xFF4DFFD2); deepTarget = Color(0xFF006064) }
        AssistantState.THINKING -> { coreTarget = Color(0xFFB388FF); deepTarget = Color(0xFF311B92) }
        AssistantState.SPEAKING -> { coreTarget = Color(0xFFFF8AD8); deepTarget = Color(0xFF880E4F) }
        else -> { coreTarget = Color(0xFF4FC3F7); deepTarget = Color(0xFF1A237E) }
    }
    val core by animateColorAsState(coreTarget, tween(450), label = "glass_core")
    val deep by animateColorAsState(deepTarget, tween(450), label = "glass_deep")

    val transition = rememberInfiniteTransition(label = "glass_orb")
    val breathMs = when (state) {
        AssistantState.LISTENING -> 900
        AssistantState.SPEAKING -> 600
        AssistantState.THINKING -> 1500
        else -> 3200
    }
    val amp = when (state) {
        AssistantState.LISTENING -> 0.07f
        AssistantState.SPEAKING -> 0.10f
        AssistantState.THINKING -> 0.03f
        else -> 0.025f
    }
    val breath by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(breathMs, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glass_breath"
    )
    val swirl by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (state == AssistantState.THINKING) 2600 else 9000, easing = LinearEasing)),
        label = "glass_swirl"
    )
    val ripple by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "glass_ripple"
    )
    val rippleOn = state == AssistantState.LISTENING || state == AssistantState.SPEAKING

    Canvas(
        modifier = Modifier
            .size(size)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics { contentDescription = "Talk to ${AppName.current}"; role = Role.Button }
    ) {
        val dim = this.size.minDimension
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val b = if (reducedMotion) 0f else breath
        val r = dim * fill * (1f + amp * b)
        val light = lerp(core, Color.White, 0.55f)

        // 1. soft outer glow
        drawCircle(
            brush = Brush.radialGradient(listOf(core.copy(alpha = 0.38f), Color.Transparent), center = c, radius = minOf(r * 1.55f, dim / 2f)),
            radius = minOf(r * 1.55f, dim / 2f), center = c
        )
        // 2. ripple ring (listening / speaking)
        if (rippleOn && !reducedMotion) {
            drawCircle(
                color = core.copy(alpha = (1f - ripple) * 0.55f),
                radius = r + (dim / 2f - r - dim * 0.01f).coerceAtLeast(0f) * ripple, center = c,
                style = Stroke(width = dim * 0.02f)
            )
        }
        // 3. glass body: light upper-left, deep lower-right
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(lerp(core, Color.White, 0.35f), core, deep),
                center = Offset(c.x - r * 0.30f, c.y - r * 0.35f), radius = r * 1.5f
            ),
            radius = r, center = c
        )
        // 4. inner swirl of light
        rotate(degrees = if (reducedMotion) 0f else swirl, pivot = c) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(light.copy(alpha = 0.50f), Color.Transparent),
                    center = Offset(c.x + r * 0.38f, c.y + r * 0.22f), radius = r * 0.75f
                ),
                radius = r, center = c
            )
        }
        // 5. bottom caustic glow (light passing through the glass)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(light.copy(alpha = 0.55f), Color.Transparent),
                center = Offset(c.x, c.y + r * 0.78f), radius = r * 0.62f
            ),
            radius = r, center = c
        )
        // 6. glass rim
        drawCircle(
            brush = Brush.sweepGradient(
                listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.15f)),
                center = c
            ),
            radius = r, center = c, style = Stroke(width = dim * 0.018f)
        )
        // 7. main specular highlight (tilted oval, upper left)
        val hlTop = c.y - r * 0.80f
        val hlLeft = c.x - r * 0.62f
        rotate(degrees = -25f, pivot = Offset(hlLeft + r * 0.39f, hlTop + r * 0.23f)) {
            drawOval(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.05f)),
                    startY = hlTop, endY = hlTop + r * 0.46f
                ),
                topLeft = Offset(hlLeft, hlTop), size = Size(r * 0.78f, r * 0.46f)
            )
        }
        // 8. small sparkle, lower right
        drawCircle(color = Color.White.copy(alpha = 0.65f), radius = r * 0.07f, center = Offset(c.x + r * 0.50f, c.y + r * 0.50f))
    }
}

// --- Merged from GeminiOverlay.kt ---
/** Vega palette used by the pill border and the screen-edge glow. */
private val glowPalette = listOf(
    NeonCyan, Color(0xFF34D399), NeonViolet, NeonPurple, Color(0xFFFF7AD9), NeonCyan
)

private fun paletteAt(x: Float): Color {
    val n = glowPalette.size - 1               // last == first, so the loop is seamless
    val f = ((x % 1f) + 1f) % 1f * n
    val i = f.toInt().coerceIn(0, n - 1)
    return lerp(glowPalette[i], glowPalette[i + 1], f - i)
}

/**
 * Gemini-style assistant pill, docked at the bottom (our neon look): orb on the left, live "You" words,
 * her answer, a flowing colour border. Tap the orb to interrupt her / stop listening.
 */
@Composable
fun GeminiStylePill(
    state: AssistantState,
    headlineText: String,
    heardText: String,
    replyText: String,
    onOrbClick: () -> Unit,
    onMinimize: () -> Unit,
    onOpenApp: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tr = rememberInfiniteTransition(label = "pill_border")
    val flow by tr.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart),
        label = "pill_flow"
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
    val shape = RoundedCornerShape(30.dp)

    Box(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xF2141C3A), Color(0xF20A1024))))
                .drawBehind {
                    val w = size.width
                    val shift = flow * w * 2f
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = glowPalette,
                            start = Offset(-w + shift, 0f),
                            end = Offset(shift, size.height),
                            tileMode = TileMode.Mirror
                        ),
                        cornerRadius = CornerRadius(30.dp.toPx()),
                        style = Stroke(width = 2.2.dp.toPx())
                    )
                }
                .padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            SiriOrb(state = state, reducedMotion = false, size = 52.dp, onClick = onOrbClick)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f).animateContentSize()) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.4.sp,
                    color = statusColor
                )
                if (heardText.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "\u201C$heardText\u201D",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NeonCyan,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (replyText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = replyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFEAF2FF),
                        maxLines = 7,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (heardText.isBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = headlineText.ifBlank { "Yes" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state == AssistantState.SPEAKING) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Tap the orb or say \u201C${AppName.current}\u201D to interrupt",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8FA0BF)
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PillIcon(onClick = onDismiss) { Icon(Icons.Default.Close, "Close", tint = Color(0xFFFF8FA3), modifier = Modifier.size(15.dp)) }
                PillIcon(onClick = onMinimize) { Icon(Icons.Default.Compress, "Shrink to circle", tint = NeonCyan, modifier = Modifier.size(15.dp)) }
                PillIcon(onClick = onOpenApp) { Icon(Icons.Default.OpenInFull, "Open ${AppName.current}", tint = NeonCyan, modifier = Modifier.size(15.dp)) }
            }
        }
    }
}

@Composable
private fun PillIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color(0xFF1A2447))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

/**
 * Gemini-style glowing screen edge in the Vega colours. Drawn in a full-screen, touch-through window,
 * so it never blocks what you are doing. Strong while listening, calmer while thinking/speaking, off when idle.
 */
@Composable
fun GeminiEdgeGlow(state: AssistantState, modifier: Modifier = Modifier) {
    val target = when (state) {
        AssistantState.LISTENING -> 1f
        AssistantState.THINKING -> 0.8f
        AssistantState.SPEAKING -> 0.55f
        else -> 0f
    }
    val alpha by animateFloatAsState(target, tween(450, easing = FastOutSlowInEasing), label = "edge_alpha")
    val tr = rememberInfiniteTransition(label = "edge_glow")
    val spinMs = if (state == AssistantState.THINKING) 1600 else if (state == AssistantState.SPEAKING) 5200 else 3400
    val spinRaw = tr.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(spinMs, easing = LinearEasing), RepeatMode.Restart),
        label = "edge_spin"
    )
    val breatheRaw = tr.animateFloat(
        initialValue = 0.82f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "edge_breathe"
    )
    // This glow covers the whole screen over other apps: redraw it ~30 times a second instead of 60-120 (half the GPU work,
    // the eye cannot tell on a slow colour sweep). derivedStateOf only invalidates the drawing when the rounded value changes.
    val spin by remember(spinMs) { androidx.compose.runtime.derivedStateOf { (spinRaw.value * spinMs / 33f).toInt() * 33f / spinMs } }
    val breathe by remember { androidx.compose.runtime.derivedStateOf { (breatheRaw.value * 30f).toInt() / 30f } }
    Canvas(modifier.fillMaxSize()) {
        if (alpha < 0.01f) return@Canvas
        val c = Offset(size.width / 2f, size.height / 2f)
        // colours slide around the screen edge; sampled afresh each frame so the loop is smooth
        val stops = 8
        val colors = List(stops + 1) { i -> paletteAt(i / stops.toFloat() + spin) }
        val corner = CornerRadius(44.dp.toPx())
        // 3 layers instead of 5: same look (soft halo + bright edge), 40% less full-screen fill work
        val widths = floatArrayOf(40f, 14f, 3f)
        val alphas = floatArrayOf(0.09f, 0.28f, 0.95f)
        val brush = Brush.sweepGradient(colors, center = c)
        for (k in widths.indices) {
            drawRoundRect(
                brush = brush,
                cornerRadius = corner,
                style = Stroke(width = widths[k].dp.toPx()),
                alpha = (alphas[k] * alpha * breathe).coerceIn(0f, 1f)
            )
        }
    }
}

// --- Merged from GlowRing.kt ---
/** Colours that slowly travel around every Vega ring. */
val GlowRingColors: List<Color> = listOf(
    NeonCyan, Color(0xFF34D399), Color(0xFFFFFFFF), NeonViolet, Color(0xFFFF7AD9), NeonCyan
)

/**
 * The bright, glowing, perfectly round ring that replaces the old parrots everywhere
 * (pop-up, voice screen, splash, mic button). Colours travel around it; it breathes softly.
 *
 * @param fraction ring radius as a fraction of half the smaller side (the glow needs the rest of the room)
 */
@Composable
fun GlowRing(
    modifier: Modifier = Modifier,
    colors: List<Color> = GlowRingColors,
    thickness: Dp = 4.dp,
    intensity: Float = 1f,
    spinMillis: Int = 3600,
    reducedMotion: Boolean = false,
    fraction: Float = 0.78f
) {
    val tr = rememberInfiniteTransition(label = "glow_ring")
    val spin by tr.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(spinMillis, easing = LinearEasing), RepeatMode.Restart),
        label = "glow_ring_spin"
    )
    val breathe by tr.animateFloat(
        initialValue = 0.80f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow_ring_breathe"
    )
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = min(size.width, size.height) / 2f * fraction
        val t = thickness.toPx()
        val b = if (reducedMotion) 1f else breathe
        val widths = floatArrayOf(3.6f, 2.4f, 1.6f, 1.0f)
        val alphas = floatArrayOf(0.10f, 0.20f, 0.45f, 1.0f)
        rotate(if (reducedMotion) 0f else spin, pivot = c) {
            val brush = Brush.sweepGradient(colors, center = c)
            for (k in widths.indices) {
                drawCircle(
                    brush = brush,
                    radius = r,
                    center = c,
                    alpha = (alphas[k] * intensity * b).coerceIn(0f, 1f),
                    style = Stroke(width = t * widths[k], cap = StrokeCap.Round)
                )
            }
        }
        // bright white-hot inner edge, so the ring reads as "lit"
        drawCircle(
            color = Color.White.copy(alpha = (0.55f * intensity * b).coerceIn(0f, 1f)),
            radius = r,
            center = c,
            style = Stroke(width = (t * 0.28f).coerceAtLeast(1f))
        )
    }
}

// --- Merged from VegaParrotFormationSplash.kt ---
private data class ParrotAgent(
    val startNormX: Float,
    val startNormY: Float,
    val letterIndex: Int,
    val targetLocalX: Float,
    val targetLocalY: Float,
    val phaseOffset: Float,
    val wingSpeedMult: Float,
    val isCyanPrimary: Boolean
)

@Composable
fun VegaParrotFormationSplash(
    assistantName: String,
    reducedMotion: Boolean,
    onFinished: () -> Unit
) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        started = true
        delay(if (reducedMotion) 1100L else 2800L)
        onFinished()
    }

    val assemblyProgress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 500 else 1900,
            easing = FastOutSlowInEasing
        ),
        label = "vega_parrot_assembly"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "parrot_wings_and_aura")
    val wingFlapPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 380, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wing_flap"
    )

    val parrots = remember {
        listOf(
            ParrotAgent(-0.16f, -0.08f, 0, -0.8f, -0.9f, 0.0f, 1.08f, true),
            ParrotAgent(-0.22f, 0.52f, 0, -0.8f, 0.0f, 0.7f, 0.96f, false),
            ParrotAgent(-0.14f, 1.14f, 0, -0.8f, 0.9f, 1.4f, 1.12f, true),
            ParrotAgent(0.24f, -0.16f, 0, 0.0f, 0.0f, 2.1f, 1.02f, false),
            ParrotAgent(0.36f, 1.16f, 0, 0.8f, -0.9f, 2.8f, 1.09f, true),
            ParrotAgent(0.12f, -0.18f, 1, -0.75f, -0.9f, 0.4f, 1.14f, false),
            ParrotAgent(0.46f, -0.15f, 1, 0.75f, -0.9f, 1.1f, 0.98f, true),
            ParrotAgent(0.18f, 1.16f, 1, -0.35f, 0.0f, 1.9f, 1.05f, true),
            ParrotAgent(0.42f, 1.18f, 1, -0.75f, 0.9f, 2.5f, 0.94f, false),
            ParrotAgent(0.56f, -0.12f, 1, 0.75f, 0.9f, 3.1f, 1.07f, true),
            ParrotAgent(0.66f, -0.16f, 2, -0.8f, -0.9f, 0.2f, 1.04f, true),
            ParrotAgent(1.14f, 0.14f, 2, 0.8f, -0.9f, 0.9f, 1.15f, false),
            ParrotAgent(0.72f, 1.14f, 2, 0.0f, 0.0f, 1.7f, 1.00f, true),
            ParrotAgent(1.18f, 0.86f, 2, -0.8f, 0.9f, 2.4f, 1.06f, false),
            ParrotAgent(0.86f, 1.18f, 2, 0.8f, 0.9f, 3.0f, 0.95f, true),
            ParrotAgent(0.96f, -0.16f, 3, 0.0f, -0.95f, 0.5f, 1.10f, false),
            ParrotAgent(1.20f, 0.34f, 3, -0.55f, 0.1f, 1.2f, 0.98f, true),
            ParrotAgent(1.16f, 0.66f, 3, 0.55f, 0.1f, 2.0f, 1.12f, false),
            ParrotAgent(1.22f, 1.06f, 3, -0.85f, 0.9f, 2.7f, 1.02f, true),
            ParrotAgent(1.06f, 1.16f, 3, 0.85f, 0.9f, 3.3f, 1.06f, false)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledVoid)
            .clickable { onFinished() },
        contentAlignment = Alignment.Center
    ) {
        // 3D warp tunnel + shockwave (stars stream out of the logo point, then calm down)
        SplashWarpField(progress = { assemblyProgress }, reducedMotion = reducedMotion)

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonCyan.copy(alpha = 0.22f),
                        NeonViolet.copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.45f),
                    radius = size.width * 0.75f
                ),
                radius = size.width * 0.75f,
                center = Offset(size.width * 0.5f, size.height * 0.45f)
            )
        }

        Image(
            painter = painterResource(id = R.drawable.vega_orb_3d),
            contentDescription = "${AppName.current} Orb",
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier
                .size(160.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .graphicsLayer {
                    translationY = 130.dp.toPx()
                    val s = 0.4f + 0.6f * assemblyProgress
                    scaleX = s
                    scaleY = s
                }
        )

        val t = assemblyProgress
        val easeT = 1f - (1f - t) * (1f - t) * (1f - t)

        parrots.forEach { p ->
            val startNormX = p.startNormX
            val startNormY = p.startNormY
            val targetLocalX = p.targetLocalX
            val targetLocalY = p.targetLocalY
            val flap = if (reducedMotion) 0f else sin(wingFlapPhase * p.wingSpeedMult + p.phaseOffset)

            Image(
                painter = painterResource(id = R.drawable.vega_lovebirds_3d),
                contentDescription = null,
                modifier = Modifier
                    .size(72.dp)
                    .graphicsLayer {
                        val w = size.width
                        val h = size.height
                        val sx = startNormX * w
                        val sy = startNormY * h
                        val wordLeft = w * 0.10f
                        val slotW = (w * 0.80f) / 4f
                        val lx = slotW * 0.35f
                        val ly = slotW * 0.50f
                        val tx = wordLeft + slotW * (p.letterIndex + 0.5f) + targetLocalX * lx
                        val ty = h * 0.45f + targetLocalY * ly
                        val curX = sx + (tx - sx) * easeT
                        val curY = sy + (ty - sy) * easeT
                        val dx = tx - curX
                        val dy = ty - curY
                        val headingDeg = (atan2(dy, dx) * (180.0 / PI)).toFloat() + 90f

                        translationX = curX - w * 0.5f
                        translationY = curY - h * 0.5f
                        scaleY = 0.85f + 0.22f * flap
                        rotationZ = if (t < 0.9f) headingDeg else flap * 12f
                    }
            )
        }
    }
}

// --- Merged from GlassGlow.kt ---
/**
 * Soft outer glow drawn BEHIND the element (outside its bounds only), built from fading rings so it
 * needs no blur/RenderEffect and works on every API level. Static: it never animates or recomposes.
 */
fun Modifier.vegaGlow(
    color: Color = NeonCyan,
    radius: Dp = 18.dp,
    cornerRadius: Dp = 24.dp,
    alpha: Float = 0.38f
): Modifier = drawBehind {
    val steps = 7
    val r = radius.toPx()
    val ring = r / steps
    for (i in 1..steps) {
        val t = i / steps.toFloat()
        val grow = r * t
        val a = alpha * (1f - t) * (1f - t)
        drawRoundRect(
            color = color.copy(alpha = a),
            topLeft = Offset(-grow, -grow),
            size = Size(size.width + grow * 2f, size.height + grow * 2f),
            cornerRadius = CornerRadius(cornerRadius.toPx() + grow),
            style = Stroke(width = ring + 1f)
        )
    }
}

/**
 * Frosted-glass surface: dark translucent base, white tint, diagonal sheen, bright top highlight,
 * and a gradient rim that catches the accent colour.
 */
fun Modifier.vegaGlass(
    shape: Shape = RoundedCornerShape(20.dp),
    accent: Color = NeonCyan,
    strength: Float = 1f
): Modifier = this
    .clip(shape)
    .background(Color(0xFF0B1226).copy(alpha = 0.58f))
    .background(
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.16f * strength),
                Color.White.copy(alpha = 0.05f * strength),
                accent.copy(alpha = 0.08f * strength)
            )
        )
    )
    .border(
        width = 1.dp,
        brush = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.50f),
                accent.copy(alpha = 0.28f),
                Color.White.copy(alpha = 0.06f),
                accent.copy(alpha = 0.38f)
            )
        ),
        shape = shape
    )
    .drawBehind {
        // glossy top sheen
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.14f * strength), Color.Transparent),
                endY = size.height * 0.45f
            ),
            size = Size(size.width, size.height * 0.45f)
        )
        // accent light leaking in from the top-left corner
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.18f * strength), Color.Transparent),
                center = Offset.Zero,
                radius = size.width * 0.55f
            ),
            radius = size.width * 0.55f,
            center = Offset.Zero
        )
    }

/** Glass surface with an outer accent glow, the standard look for panels, rows, chips and bars. */
fun Modifier.vegaGlassGlow(
    cornerRadius: Dp = 20.dp,
    accent: Color = NeonCyan,
    glowRadius: Dp = 14.dp,
    glowAlpha: Float = 0.28f,
    strength: Float = 1f
): Modifier = this
    .vegaGlow(color = accent, radius = glowRadius, cornerRadius = cornerRadius, alpha = glowAlpha)
    .vegaGlass(shape = RoundedCornerShape(cornerRadius), accent = accent, strength = strength)

/** Translucent glass text-field colours with a glowing focus border. */
@Composable
fun vegaGlassTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = NeonCyan,
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
    focusedContainerColor = Color.White.copy(alpha = 0.09f),
    unfocusedContainerColor = Color.White.copy(alpha = 0.05f),
    focusedPlaceholderColor = TextSecondary,
    unfocusedPlaceholderColor = TextSecondary,
    focusedLabelColor = NeonCyan,
    unfocusedLabelColor = TextSecondary
)

/** Glowing neon switch. */
@Composable
fun vegaSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = NeonCyan.copy(alpha = 0.80f),
    checkedBorderColor = NeonCyan,
    uncheckedThumbColor = TextSecondary,
    uncheckedTrackColor = Color.White.copy(alpha = 0.08f),
    uncheckedBorderColor = Color.White.copy(alpha = 0.25f)
)

internal val GlassViolet = NeonViolet

// --- Merged from ParrotPrefs.kt ---
/**
 * User-chosen parrot count and speed (Settings). Backed by Compose state, so every parrot animation
 * (main screens and the floating overlay) updates the moment the value changes.
 */
object ParrotPrefs {
    const val MIN_COUNT = 1
    const val MAX_COUNT = 8
    const val MIN_SPEED = 0.5f
    const val MAX_SPEED = 2.0f

    var count by mutableIntStateOf(2)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    fun set(newCount: Int, newSpeed: Float) {
        count = newCount.coerceIn(MIN_COUNT, MAX_COUNT)
        speed = newSpeed.coerceIn(MIN_SPEED, MAX_SPEED)
    }

    /** Duration in ms for one animation cycle, shortened when speed is higher. */
    fun ms(baseMs: Int): Int = (baseMs / speed).toInt().coerceAtLeast(200)
}

// --- Merged from SiriOrb.kt ---
/**
 * Glass-orb-style orb for the POP-UP: a dark glass sphere filled with soft, flowing blobs of
 * magenta / blue / cyan / violet / orange light that drift and blend, with a thin light rim and a glow.
 * Flows faster and wider while listening or speaking, calmer when idle.
 */
@Composable
fun SiriOrb(
    state: AssistantState,
    reducedMotion: Boolean,
    size: Dp = 56.dp,
    fill: Float = 0.42f,
    onClick: () -> Unit
) {
    val t = rememberInfiniteTransition(label = "siri_orb")
    val flowMs = when (state) {
        AssistantState.LISTENING -> 3500
        AssistantState.SPEAKING -> 2600
        AssistantState.THINKING -> 2200
        else -> 9000
    }
    val amp = when (state) {
        AssistantState.LISTENING -> 0.34f
        AssistantState.SPEAKING -> 0.42f
        AssistantState.THINKING -> 0.26f
        else -> 0.18f
    }
    val flow by t.animateFloat(0f, 360f, infiniteRepeatable(tween(flowMs, easing = LinearEasing)), label = "siri_flow")
    val breath by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (state == AssistantState.IDLE) 3000 else 800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "siri_breath"
    )
    val blobs = remember {
        listOf(
            Color(0xFFFF2D9B), // magenta-pink
            Color(0xFF2F6BFF), // blue
            Color(0xFF22D3EE), // cyan
            Color(0xFF9B5CFF), // violet
            Color(0xFFFF9A3C)  // orange
        )
    }

    Canvas(
        modifier = Modifier
            .size(size)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics { contentDescription = "Talk to ${AppName.current}"; role = Role.Button }
    ) {
        val dim = this.size.minDimension
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val b = if (reducedMotion) 0f else breath
        val r = dim * fill * (1f + 0.05f * b * (if (state == AssistantState.IDLE) 0.5f else 1f))
        val ang = if (reducedMotion) 0f else flow

        // outer glow
        val glowR = minOf(r * 1.6f, dim / 2f)
        drawCircle(
            brush = Brush.radialGradient(listOf(Color(0xFF7C5CFF).copy(alpha = 0.40f), Color.Transparent), center = c, radius = glowR),
            radius = glowR, center = c
        )
        // dark glass body
        drawCircle(
            brush = Brush.radialGradient(listOf(Color(0xFF1B1530), Color(0xFF05030C)), center = c, radius = r),
            radius = r, center = c
        )
        // flowing colour blobs, clipped to the sphere
        val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
        clipPath(clip) {
            blobs.forEachIndexed { i, col ->
                val phase = Math.toRadians((ang * (1f + i * 0.23f) + i * 72f).toDouble())
                val orbit = r * amp * (1.2f + 0.25f * i % 3)
                val bc = Offset(
                    c.x + (cos(phase) * orbit).toFloat(),
                    c.y + (sin(phase * (1.0 + i * 0.17)) * orbit).toFloat()
                )
                val br = r * (0.78f + 0.08f * i % 3 + 0.06f * b)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(col.copy(alpha = 0.92f), col.copy(alpha = 0.45f), Color.Transparent),
                        center = bc, radius = br
                    ),
                    radius = br, center = bc
                )
            }
            // soft white core so the colours look like they glow from inside
            drawCircle(
                brush = Brush.radialGradient(listOf(Color.White.copy(alpha = 0.30f), Color.Transparent), center = c, radius = r * 0.55f),
                radius = r * 0.55f, center = c
            )
            // glass highlight, top-left
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(c.x - r * 0.38f, c.y - r * 0.42f), radius = r * 0.45f
                ),
                radius = r * 0.45f, center = Offset(c.x - r * 0.38f, c.y - r * 0.42f)
            )
        }
        // thin light rim
        drawCircle(
            brush = Brush.sweepGradient(
                listOf(Color.White.copy(alpha = 0.85f), Color(0xFF9BE7FF).copy(alpha = 0.25f), Color(0xFFFF9BE0).copy(alpha = 0.5f), Color.White.copy(alpha = 0.85f)),
                center = c
            ),
            radius = r, center = c, style = Stroke(width = maxOf(1.2f, dim * 0.018f))
        )
    }
}
