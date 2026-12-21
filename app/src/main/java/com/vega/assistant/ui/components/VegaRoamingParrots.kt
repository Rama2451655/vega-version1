package com.vega.assistant.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.remember
import androidx.compose.ui.res.imageResource
import com.vega.assistant.R
import kotlin.math.max
import androidx.compose.ui.graphics.toArgb
import kotlin.math.pow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Glowing parrots that fly in tilted elliptical loops around the centre of the area,
 * passing in front of and behind it (size/alpha change with depth) while their wings flap.
 *
 * @param orbitX  horizontal orbit radius as a fraction of the width
 * @param orbitY  vertical orbit radius as a fraction of the height
 * @param size    parrot size as a fraction of the smaller side
 */
/** Spine of each sprite in normalised coords: shoulder pivot, head, tail; body half-width in px. */
private class WingRig(val px: Float, val py: Float, val hx: Float, val hy: Float, val tx: Float, val ty: Float, val bodyHalf: Float)
private val RIG_A = WingRig(0.52f, 0.36f, 0.51f, 0.19f, 0.68f, 0.98f, 18f)
private val RIG_B = WingRig(0.65f, 0.33f, 0.72f, 0.16f, 0.34f, 0.98f, 16f)
/** WAVE = birds surge and swoop with flowing light ribbons (Vega logo look); LOOPS = old tilted orbits. */
enum class ParrotFormation { WAVE, LOOPS }

private const val MESH = 12
private const val RIBBON_STEPS = 48
private val TrailCyan = Color(0xFF35D9FF)
private val TrailViolet = Color(0xFFA855F7)

/**
 * Fills [out] with a (MESH+1)^2 warped grid: wings (pixels away from the spine) fold in toward the
 * body and sweep up/down around the shoulder, the body/tail stay rigid. Smoothstep weighting = no seams.
 */
private const val TAIL_SWING = 0.14f   // tail sway amplitude, fraction of body length

private fun wingMesh(bw: Int, bh: Int, rig: WingRig, phase: Float, tailPhase: Float, out: FloatArray) {
    val px = rig.px * bw; val py = rig.py * bh
    var dx = (rig.tx - rig.hx) * bw; var dy = (rig.ty - rig.hy) * bh
    val len = kotlin.math.hypot(dx, dy); dx /= len; dy /= len
    val nx = -dy; val ny = dx
    val fold = 0.5f + 0.5f * sin(phase)            // 0 = open, 1 = folded
    val sweep = 0.22f * sin(phase + 0.7f)          // wing beat angle (rad)
    val ramp = bw * 0.18f
    val tailLen = kotlin.math.hypot((rig.tx - rig.px) * bw, (rig.ty - rig.py) * bh)
    val tailStart = tailLen * 0.35f
    var k = 0
    for (j in 0..MESH) for (i in 0..MESH) {
        val qx = i * bw / MESH.toFloat() - px
        val qy = j * bh / MESH.toFloat() - py
        val s = qx * nx + qy * ny
        val a = qx * dx + qy * dy
        val abs = kotlin.math.abs(s)
        var w = ((abs - rig.bodyHalf) / ramp).coerceIn(0f, 1f); w = w * w * (3f - 2f * w)
        var s2 = s * (1f - 0.28f * fold * w)
        // Tail: a travelling wave down the feathers, growing toward the tip, so it swings instead of staying straight
        if (a > tailStart) {
            val u = ((a - tailStart) / (tailLen - tailStart)).coerceAtMost(1.2f)
            s2 += TAIL_SWING * tailLen * u * u * (sin(tailPhase - u * 2.4f) + 0.35f * sin(tailPhase * 2f - u * 4f)) * (1f - 0.5f * w)
        }
        val a2 = a - abs * sin(sweep) * w
        out[k++] = px + s2 * nx + a2 * dx
        out[k++] = py + s2 * ny + a2 * dy
    }
}

@Composable
private fun VegaRoamingParrotsOnly(
    modifier: Modifier = Modifier,
    formation: ParrotFormation = ParrotFormation.WAVE,
    count: Int = 6,
    orbitX: Float = 0.42f,
    orbitY: Float = 0.30f,
    size: Float = 0.24f,
    secondsPerLoop: Int = 16,
    reducedMotion: Boolean = false,
    glow: Float = 1f,          // 0 = off
    trailFlash: Float = 1f,    // 0 = no wave trails
    layer: Int = 0,            // 0 = all birds, 1 = only birds behind the centre, 2 = only birds in front (draw the orb between two calls)
    rings: Boolean = false,    // glowing tilted orbit rings (drawn with layer 0/1)
    speed: Float = 1f          // flap speed multiplier (Settings)
) {
    val spriteA = ImageBitmap.imageResource(R.drawable.vega_parrot_a)
    val spriteB = ImageBitmap.imageResource(R.drawable.vega_parrot_b)
    val bmpA = remember(spriteA) { spriteA.asAndroidBitmap() }
    val bmpB = remember(spriteB) { spriteB.asAndroidBitmap() }
    val verts = remember { FloatArray((MESH + 1) * (MESH + 1) * 2) }
    val violetPaint = remember {
        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = android.graphics.LightingColorFilter(0x8060FF, 0x900000) // cyan sprite -> violet
        }
    }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val transition = rememberInfiniteTransition(label = "roaming_parrots")
    val loopMs = if (reducedMotion) 60000 else secondsPerLoop * 1000
    val flapMs = if (reducedMotion) 3000 else (520 / speed).toInt().coerceAtLeast(120)
    val loopRaw = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(loopMs, easing = LinearEasing), RepeatMode.Restart),
        label = "loop"
    )
    val flapRaw = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(flapMs, easing = LinearEasing), RepeatMode.Restart),
        label = "flap"
    )
    // Draw the birds ~30 times a second, not on every display frame (60-120 Hz): the bitmap-mesh wings and glow ribbons are the
    // most expensive drawing in the app, and this halves the work without a visible difference. derivedStateOf only
    // invalidates the canvas when the rounded value changes.
    val loop by remember(loopMs) { androidx.compose.runtime.derivedStateOf { val st = (2 * PI).toFloat() / (loopMs / 33f); (loopRaw.value / st).toInt() * st } }
    val flap by remember(flapMs) { androidx.compose.runtime.derivedStateOf { val st = (2 * PI).toFloat() / (flapMs / 33f).coerceAtLeast(4f); (flapRaw.value / st).toInt() * st } }

    val ribbonGlow = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD) } }
    val ribbonPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD) } }
    val streakPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD) } }
    val cxs = remember { FloatArray(RIBBON_STEPS + 1) }; val cys = remember { FloatArray(RIBBON_STEPS + 1) }
    val nxs = remember { FloatArray(RIBBON_STEPS + 1) }; val nys = remember { FloatArray(RIBBON_STEPS + 1) }
    val ribbonPath = remember { android.graphics.Path() }; val streakPath = remember { android.graphics.Path() }

    Canvas(modifier = modifier) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val base = min(this.size.width, this.size.height) * size
        val wave = formation == ParrotFormation.WAVE
        val ringRx = this.size.width * orbitX
        val ringRy = min(this.size.height * 0.40f, ringRx * 1.25f)
        val tau = 2f * PI.toFloat()
        // Position of bird i at loop-time L (both formations are pure functions of L, so the trail = the past path).
        fun pos(i: Int, L: Float): Offset {
            if (wave) {
                val a = L + i * tau / count - 2.356f + 0.22f * sin(L * 2f + i * 1.3f)            // surges forward
                val r = 1f + 0.13f * sin(2f * a + i) + 0.05f * sin(5f * a - i)                  // breathing swoop
                return Offset(cx + ringRx * r * cos(a), cy + ringRy * r * sin(a) + this.size.height * 0.03f * sin(3f * a + i))
            }
            val dir = if (i % 2 == 0) 1f else -1f
            val ang = L * dir * (1f + (i % 3) * 0.12f) + i * tau / count
            val tilt = (-18f + (i % 3) * 18f) * (PI.toFloat() / 180f)
            val rx = this.size.width * orbitX * (0.9f + 0.1f * (i % 3))
            val ry = this.size.height * orbitY * (0.85f + 0.15f * ((i + 1) % 3))
            val ex = rx * cos(ang); val ey = ry * sin(ang)
            return Offset(cx + ex * cos(tilt) - ey * sin(tilt), cy + ex * sin(tilt) + ey * cos(tilt) + 6f * sin(ang * 3f + i))
        }
        // flash = how hard the bird is surging forward right now
        fun flashOf(i: Int): Float { val sg = max(0f, cos(loop * 2f + i * 1.3f)); return sg * kotlin.math.sqrt(sg) }
        fun depthOf(i: Int): Float =
            if (wave) 0.8f + 0.2f * max(0f, cos(loop * 2f + i * 1.3f))
            else (sin(loop * (if (i % 2 == 0) 1f else -1f) + i * tau / count) * (if (i % 2 == 0) 1f else -1f) + 1f) / 2f
        val nc = drawContext.canvas.nativeCanvas

        // 0) Orbit rings behind the orb
        if (rings && layer != 2) {
            val rr = this.size.width * orbitX
            val rv = this.size.height * orbitY
            val ringBrush = Brush.sweepGradient(
                listOf(TrailCyan.copy(alpha = 0.85f), TrailViolet.copy(alpha = 0.15f), TrailCyan.copy(alpha = 0.55f), TrailViolet.copy(alpha = 0.85f), TrailCyan.copy(alpha = 0.85f)),
                center = Offset(cx, cy)
            )
            for (k in 0..1) {
                val tiltDeg = if (k == 0) -18f else 18f
                val ry2 = rv * (if (k == 0) 1f else 0.82f)
                rotate(tiltDeg, pivot = Offset(cx, cy)) {
                    drawOval(brush = ringBrush, topLeft = Offset(cx - rr, cy - ry2), size = Size(rr * 2f, ry2 * 2f), alpha = 0.22f, style = Stroke(width = 9.dp.toPx()))
                    drawOval(brush = ringBrush, topLeft = Offset(cx - rr, cy - ry2), size = Size(rr * 2f, ry2 * 2f), alpha = 0.9f, style = Stroke(width = 1.4.dp.toPx()))
                }
            }
        }

        // 1) Flowing light ribbons: soft blurred body + fine long-exposure streaks + drifting dust
        if (trailFlash > 0f && !reducedMotion && layer != 2) for (i in 0 until count) {
            val flash = flashOf(i)
            val violet = i % 3 == 1
            val c1 = if (violet) TrailViolet else TrailCyan
            val c2 = if (violet) TrailCyan else TrailViolet
            val M = RIBBON_STEPS
            for (k in 0..M) { val p = pos(i, loop - 0.012f - k * 0.018f); cxs[k] = p.x; cys[k] = p.y }
            for (k in 0..M) {
                val a = max(0, k - 1); val b = min(M, k + 1)
                val dx = cxs[b] - cxs[a]; val dy = cys[b] - cys[a]; val l = max(0.001f, kotlin.math.hypot(dx, dy))
                nxs[k] = -dy / l; nys[k] = dx / l
            }
            fun wid(k: Int): Float { val f = 1f - k / M.toFloat(); return base * 0.24f * f.pow(0.8f) * min(1f, k / 3f + 0.25f) * (0.7f + 0.5f * flash) }
            val bright = ((0.35f + 0.65f * flash) * trailFlash).coerceIn(0f, 1.5f)
            val shader = android.graphics.LinearGradient(cxs[0], cys[0], cxs[M], cys[M],
                intArrayOf(c1.copy(alpha = min(1f, 0.45f * bright)).toArgb(), c2.copy(alpha = min(1f, 0.30f * bright)).toArgb(), android.graphics.Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f), android.graphics.Shader.TileMode.CLAMP)
            ribbonPath.reset()
            ribbonPath.moveTo(cxs[0] + nxs[0] * wid(0), cys[0] + nys[0] * wid(0))
            for (k in 1..M) ribbonPath.lineTo(cxs[k] + nxs[k] * wid(k), cys[k] + nys[k] * wid(k))
            for (k in M downTo 0) ribbonPath.lineTo(cxs[k] - nxs[k] * wid(k), cys[k] - nys[k] * wid(k))
            ribbonPath.close()
            ribbonGlow.shader = shader
            ribbonGlow.maskFilter = android.graphics.BlurMaskFilter(max(1f, base * 0.10f), android.graphics.BlurMaskFilter.Blur.NORMAL)
            nc.drawPath(ribbonPath, ribbonGlow)
            ribbonPaint.shader = shader; ribbonPaint.alpha = 140
            nc.drawPath(ribbonPath, ribbonPaint)
            // fine streaks across the ribbon, gently rippling
            for (j in 0..8) {
                streakPath.reset()
                for (k in 0..M) {
                    val o = ((j / 8f - 0.5f) * 1.7f + 0.18f * sin(k * 0.22f + j * 1.7f - flap * 0.6f)) * wid(k)
                    val px = cxs[k] + nxs[k] * o; val py = cys[k] + nys[k] * o
                    if (k == 0) streakPath.moveTo(px, py) else streakPath.lineTo(px, py)
                }
                val col = when (j % 3) { 1 -> c2; 2 -> Color(0xFFE1F5FF); else -> c1 }
                streakPaint.shader = android.graphics.LinearGradient(cxs[0], cys[0], cxs[M], cys[M],
                    col.copy(alpha = min(1f, 0.6f * bright)).toArgb(), android.graphics.Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP)
                streakPaint.strokeWidth = if (j == 4) 2.2f else 1.1f
                nc.drawPath(streakPath, streakPaint)
            }
            // dust sparks drifting off the ribbon
            for (k in 2..M step 2) for (j in 0..1) {
                val h = hash01(i * 91f + k * 12.9f + j * 4.1f)
                val f = 1f - k / M.toFloat()
                val side = if (hash01(k * 3.3f + j + i) > 0.5f) 1f else -1f
                val out = side * (wid(k) * 0.6f + (1f - f) * base * 0.25f * h)
                val tw = 0.5f + 0.5f * sin(flap * 0.3f + h * 40f)
                drawCircle((if (h > 0.5f) c1 else c2).copy(alpha = (f * h * tw * bright).coerceIn(0f, 1f)), 0.7f + 1.8f * h,
                    Offset(cxs[k] + nxs[k] * out, cys[k] + nys[k] * out), blendMode = BlendMode.Plus)
            }
        }

        // 2) Birds, far ones first, each with a coloured glow halo
        for (i in (0 until count).filter { layer == 0 || (layer == 1 && depthOf(it) < 0.5f) || (layer == 2 && depthOf(it) >= 0.5f) }.sortedBy { depthOf(it) }) {
            val p = pos(i, loop); val back = pos(i, loop - 0.004f)
            val headingDeg = Math.toDegrees(kotlin.math.atan2(p.y - back.y, p.x - back.x).toDouble()).toFloat() + 90f
            val depth = depthOf(i); val flash = flashOf(i)
            val a = 0.55f + 0.45f * depth
            val violet = i % 3 == 1
            val bmp = if (i % 2 == 0) bmpA else bmpB
            val rig = if (i % 2 == 0) RIG_A else RIG_B
            val w = base * (0.62f + 0.5f * depth)
            val h = w * bmp.height / bmp.width.toFloat()
            if (glow > 0f) {
                val gc = if (violet) TrailViolet else TrailCyan
                val gr = w * (0.75f + 0.25f * flash)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(gc.copy(alpha = (0.55f * a * glow * (0.6f + 0.6f * flash)).coerceIn(0f, 1f)), gc.copy(alpha = (0.12f * glow).coerceIn(0f, 1f)), Color.Transparent),
                        center = p, radius = gr
                    ),
                    radius = gr, center = p, blendMode = BlendMode.Plus
                )
            }
            wingMesh(bmp.width, bmp.height, rig, flap + i * 0.9f, loop * 13f + i * 1.3f, verts)  // integer multiple of loop keeps the swing seamless when the loop restarts
            val pt = if (violet) violetPaint else paint
            pt.alpha = (a * 255).toInt().coerceIn(0, 255)
            nc.save()
            nc.translate(p.x, p.y)
            nc.rotate(headingDeg)
            nc.translate(-w / 2f, -h / 2f)
            nc.scale(w / bmp.width, h / bmp.height)
            nc.drawBitmapMesh(bmp, MESH, MESH, verts, 0, null, 0, pt)
            nc.restore()
        }
    }
}

private fun hash01(n: Float): Float { val v = sin(n) * 43758.5453f; return v - kotlin.math.floor(v) }


/**
 * The glowing parrots, now with a bright round glowing ring in the middle of them.
 * The ring sits inside the parrots' flight path ([ringScale] = ring radius as a fraction of the smaller orbit radius).
 */
@Composable
fun VegaRoamingParrots(
    modifier: Modifier = Modifier,
    formation: ParrotFormation = ParrotFormation.WAVE,
    count: Int = 6,
    orbitX: Float = 0.42f,
    orbitY: Float = 0.30f,
    size: Float = 0.24f,
    secondsPerLoop: Int = 16,
    reducedMotion: Boolean = false,
    glow: Float = 1f,
    trailFlash: Float = 1f,
    layer: Int = 0,
    rings: Boolean = false,
    ringInMiddle: Boolean = true,
    ringScale: Float = 0.8f
) {
    // Settings: parrot count and speed override the per-screen defaults.
    val userCount = ParrotPrefs.count
    val userSpeed = ParrotPrefs.speed
    val loopSeconds = (secondsPerLoop / userSpeed).roundToInt().coerceAtLeast(2)
    BoxWithConstraints(modifier = modifier) {
        if (ringInMiddle && layer != 2) {
            val orbitR = minOf(maxWidth * orbitX, maxHeight * orbitY)
            val half = minOf(maxWidth, maxHeight) / 2f
            GlowRing(
                modifier = Modifier.fillMaxSize(),
                thickness = 4.dp,
                intensity = glow.coerceIn(0.3f, 1f),
                spinMillis = (loopSeconds * 280).coerceIn(2400, 9000),
                reducedMotion = reducedMotion,
                fraction = ((orbitR * ringScale) / half).coerceIn(0.2f, 0.85f)
            )
        }
        VegaRoamingParrotsOnly(
            modifier = Modifier.fillMaxSize(),
            formation = formation, count = userCount, orbitX = orbitX, orbitY = orbitY, size = size,
            secondsPerLoop = loopSeconds, reducedMotion = reducedMotion, glow = glow,
            trailFlash = trailFlash, layer = layer, rings = rings, speed = userSpeed
        )
    }
}
