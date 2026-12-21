package com.vega.assistant.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.vega.assistant.ui.theme.NeonBlue
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonPurple
import com.vega.assistant.ui.theme.NeonViolet
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/* ------------------------------------------------------------------------------------------
 * Scene3D: the "next level" 3D background.
 *
 * Layers (back to front):
 *   1. Volumetric aurora / nebula  - AGSL GPU shader on Android 13+, soft gradient clouds below
 *   2. Parallax starfield          - 3 depth layers, twinkle + slow upward drift, tilt parallax
 *   3. Neon perspective floor      - horizon glow, fog-faded grid, light packets racing at you
 *   4. Floating glass crystals     - real 3D rotation + perspective + per-face lighting
 *
 * Every layer reads the clock / tilt ONLY inside draw lambdas, so nothing recomposes per frame.
 * lowPerformance  -> static soft clouds only.   reducedMotion -> frozen scene, no tilt.
 * ---------------------------------------------------------------------------------------- */

@Composable
internal fun Scene3DLayers(
    tilt: State<Offset>,
    reducedMotion: Boolean,
    lowPerformance: Boolean
) {
    val clock = rememberSceneClock()
    AuroraLayer(clock, tilt, reducedMotion, lowPerformance)
    if (!lowPerformance) {
        StarfieldLayer(clock, tilt, reducedMotion)
        PerspectiveFloorLayer(clock, tilt, reducedMotion)
        CrystalLayer(clock, tilt, reducedMotion)
    }
}

/** Seconds since start (wraps every hour). Read `.value` only inside draw lambdas. */
@Composable
private fun rememberSceneClock(): State<Float> {
    val tr = rememberInfiniteTransition(label = "scene_clock")
    return tr.animateFloat(
        initialValue = 0f,
        targetValue = 3600f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3_600_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scene_time"
    )
}

/* ------------------------------------------ 1. AURORA ------------------------------------------ */

private const val AURORA_AGSL = """
uniform float2 resolution;
uniform float time;
uniform float2 tilt;
uniform float3 colA;
uniform float3 colB;
uniform float3 colC;

float hash(float2 p) {
    return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash(i);
    float b = hash(i + float2(1.0, 0.0));
    float c = hash(i + float2(0.0, 1.0));
    float d = hash(i + float2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.02 + float2(17.3, 9.1);
        a *= 0.5;
    }
    return v;
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float2 p = (uv - 0.5) * float2(resolution.x / resolution.y, 1.0);
    p += tilt * 0.06;
    float t = time;

    float2 q = float2(
        fbm(p * 1.6 + float2(0.0, t * 0.05)),
        fbm(p * 1.6 + float2(5.2, 1.3) - t * 0.04)
    );
    float n = fbm(p * 1.8 + 2.2 * q + t * 0.03);

    // two drifting aurora curtains
    float c1 = 0.26 + 0.10 * sin(p.x * 3.0 + t * 0.22 + n * 3.0);
    float c2 = 0.46 + 0.08 * sin(p.x * 2.2 - t * 0.17 + n * 2.5);
    float band1 = smoothstep(0.0, 1.0, 1.0 - abs(uv.y - c1) * 3.4);
    float band2 = smoothstep(0.0, 1.0, 1.0 - abs(uv.y - c2) * 4.2);

    float3 col = mix(colA, colB, n);
    col = mix(col, colC, q.x * 0.65);

    float intensity = 0.07 + 0.30 * band1 * n + 0.18 * band2 * q.y + 0.10 * q.x;
    float vig = 1.0 - smoothstep(0.15, 1.25, length(p));
    float3 outc = col * intensity * (0.45 + 0.55 * vig);
    return half4(half3(outc), 1.0);
}
"""

@Composable
private fun AuroraLayer(
    clock: State<Float>,
    tilt: State<Offset>,
    reducedMotion: Boolean,
    lowPerformance: Boolean
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !lowPerformance) {
        // If the shader ever fails to compile on a device, fall back instead of crashing.
        val shader = remember { runCatching { RuntimeShader(AURORA_AGSL) }.getOrNull() }
        if (shader != null) {
            val brush = remember(shader) { ShaderBrush(shader) }
            Canvas(modifier = Modifier.fillMaxSize()) {
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("time", if (reducedMotion) 12f else clock.value)
                shader.setFloatUniform("tilt", tilt.value.x, tilt.value.y)
                shader.setFloatUniform("colA", 0.10f, 0.80f, 0.82f)   // cyan
                shader.setFloatUniform("colB", 0.44f, 0.30f, 1.00f)   // violet
                shader.setFloatUniform("colC", 0.95f, 0.45f, 0.85f)   // magenta
                drawRect(brush = brush)
            }
        } else {
            NebulaFallback(clock, tilt, reducedMotion)
        }
    } else {
        NebulaFallback(clock, tilt, reducedMotion)
    }
}

@Composable
private fun NebulaFallback(clock: State<Float>, tilt: State<Offset>, reducedMotion: Boolean) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val t = tilt.value
        val time = if (reducedMotion) 8f else clock.value
        val par = 22.dp.toPx()
        val sh = 0.5f + 0.5f * sin(time * 0.09f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(NeonCyan.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(w * (0.20f + 0.18f * sh) - t.x * par * 0.4f, h * 0.16f - t.y * par * 0.4f),
                radius = size.minDimension * 0.74f
            )
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(NeonViolet.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(w * (0.84f - 0.18f * sh) - t.x * par * 0.4f, h * 0.72f - t.y * par * 0.4f),
                radius = size.minDimension * 0.80f
            )
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(NeonPurple.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(w * 0.55f, h * 0.38f),
                radius = size.minDimension * 0.55f
            )
        )
    }
}

/* ----------------------------------------- 2. STARFIELD ---------------------------------------- */

private class StarField(n: Int) {
    val x = FloatArray(n)
    val y = FloatArray(n)
    val z = FloatArray(n)
    val phase = FloatArray(n)

    init {
        val r = kotlin.random.Random(42)
        for (i in 0 until n) {
            x[i] = r.nextFloat()
            y[i] = r.nextFloat()
            z[i] = when (i % 3) {
                0 -> 0.35f
                1 -> 0.65f
                else -> 1f
            }
            phase[i] = r.nextFloat() * 6.28f
        }
    }
}

@Composable
private fun StarfieldLayer(clock: State<Float>, tilt: State<Offset>, reducedMotion: Boolean) {
    val stars = remember { StarField(72) }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val time = if (reducedMotion) 0f else clock.value
        val t = tilt.value
        val par = 28.dp.toPx()
        val drift = 2.4.dp.toPx()
        for (i in stars.x.indices) {
            val z = stars.z[i]
            var px = stars.x[i] * w + t.x * par * z
            var py = stars.y[i] * h + t.y * par * z - time * drift * z
            px = ((px % w) + w) % w
            py = ((py % h) + h) % h
            val twinkle = 0.45f + 0.55f * abs(sin(time * (0.6f + z) + stars.phase[i]))
            val base = if (i % 5 == 0) NeonCyan else Color.White
            val alpha = 0.22f + 0.55f * z * twinkle
            val radius = (0.5f + 1.1f * z).dp.toPx()
            drawCircle(color = base.copy(alpha = alpha), radius = radius, center = Offset(px, py))
            if (z >= 1f && i % 2 == 0) {
                drawCircle(color = base.copy(alpha = alpha * 0.16f), radius = radius * 4.5f, center = Offset(px, py))
            }
        }
    }
}

/* ------------------------------------------- 3. FLOOR ------------------------------------------- */

@Composable
private fun PerspectiveFloorLayer(clock: State<Float>, tilt: State<Offset>, reducedMotion: Boolean) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val t = tilt.value
        val time = if (reducedMotion) 0f else clock.value
        val hz = h * 0.56f + t.y * 8.dp.toPx()
        val vpX = w * 0.5f + t.x * w * 0.07f

        // horizon glow (atmosphere)
        val glowTop = hz - 80.dp.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, NeonViolet.copy(alpha = 0.10f), NeonCyan.copy(alpha = 0.20f), Color.Transparent),
                startY = glowTop,
                endY = hz + 70.dp.toPx()
            ),
            topLeft = Offset(0f, glowTop),
            size = Size(w, 150.dp.toPx())
        )
        // bright horizon line
        drawLine(
            brush = Brush.horizontalGradient(
                listOf(Color.Transparent, NeonCyan.copy(alpha = 0.75f), Color.White.copy(alpha = 0.85f), NeonViolet.copy(alpha = 0.75f), Color.Transparent)
            ),
            start = Offset(0f, hz),
            end = Offset(w, hz),
            strokeWidth = 1.5.dp.toPx()
        )

        // converging lines: brighter in the middle lanes
        for (i in -10..10) {
            val a = 0.06f + 0.12f * (1f - abs(i) / 10f)
            drawLine(
                color = NeonViolet.copy(alpha = a),
                start = Offset(vpX + i * w * 0.02f, hz),
                end = Offset(vpX + i * w * 0.26f, h),
                strokeWidth = 1.dp.toPx()
            )
        }
        // rows glide toward you; fog = faint near the horizon
        val rows = 10
        val scroll = (time * 0.30f) % 1f
        for (g in 0 until rows) {
            val f = (g + scroll) / rows
            val y = hz + (h - hz) * f * f
            drawLine(
                color = NeonCyan.copy(alpha = 0.03f + 0.24f * f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = (0.6f + 1.4f * f).dp.toPx()
            )
        }
        // light packets racing down the lanes (sells speed + depth)
        if (!reducedMotion) {
            for (k in 0 until 7) {
                val lane = ((k * 5) % 21) - 10
                val f = (time * 0.22f + k * 0.143f) % 1f
                val ff = f * f
                val sx = vpX + lane * w * 0.02f
                val ex = vpX + lane * w * 0.26f
                val px = sx + (ex - sx) * ff
                val py = hz + (h - hz) * ff
                val r = (1f + 3.2f * ff).dp.toPx()
                val c = if (k % 2 == 0) NeonCyan else NeonPurple
                drawCircle(color = c.copy(alpha = 0.10f + 0.40f * ff), radius = r * 3.2f, center = Offset(px, py))
                drawCircle(color = Color.White.copy(alpha = 0.30f + 0.50f * ff), radius = r * 0.8f, center = Offset(px, py))
            }
        }
    }
}

/* ------------------------------------------ 4. CRYSTALS ----------------------------------------- */

private class Crystal(
    val fx: Float,
    val fy: Float,
    val sizeDp: Float,
    val depth: Float,
    val color: Color,
    val stretch: Float,
    val spin: Float,
    val phase: Float
)

private val OCTA_V = floatArrayOf(
    1f, 0f, 0f,
    -1f, 0f, 0f,
    0f, 1f, 0f,
    0f, -1f, 0f,
    0f, 0f, 1f,
    0f, 0f, -1f
)
private val OCTA_F = intArrayOf(
    2, 4, 0, 2, 0, 5, 2, 5, 1, 2, 1, 4,
    3, 0, 4, 3, 5, 0, 3, 1, 5, 3, 4, 1
)

// light from upper-left, toward the viewer (normalised: length ~= 1)
private const val LX = -0.52f
private const val LY = -0.62f
private const val LZ = 0.59f

@Composable
private fun CrystalLayer(clock: State<Float>, tilt: State<Offset>, reducedMotion: Boolean) {
    val crystals = remember {
        listOf(
            Crystal(0.12f, 0.17f, 21f, 0.80f, NeonCyan, 1.55f, 0.55f, 0.0f),
            Crystal(0.89f, 0.27f, 15f, 0.50f, NeonViolet, 1.00f, -0.80f, 1.7f),
            Crystal(0.07f, 0.66f, 13f, 0.35f, NeonBlue, 1.30f, 0.70f, 3.1f),
            Crystal(0.93f, 0.74f, 25f, 1.00f, NeonPurple, 1.45f, -0.45f, 4.6f)
        )
    }
    val rx = remember { FloatArray(6) }
    val ry = remember { FloatArray(6) }
    val rz = remember { FloatArray(6) }
    val path = remember { Path() }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val t = tilt.value
        val time = if (reducedMotion) 2f else clock.value
        val par = 30.dp.toPx()
        for (c in crystals) {
            val cx = w * c.fx + t.x * par * c.depth * 1.6f + sin(time * 0.5f + c.phase) * 6.dp.toPx() * c.depth
            val cy = h * c.fy + t.y * par * c.depth * 1.6f + cos(time * 0.4f + c.phase) * 8.dp.toPx() * c.depth
            val ay = time * c.spin + c.phase + t.x * 0.6f
            val ax = 0.5f + time * c.spin * 0.6f + t.y * 0.5f
            drawCrystal(c, cx, cy, ax, ay, rx, ry, rz, path)
        }
    }
}

private fun DrawScope.drawCrystal(
    c: Crystal,
    cx: Float,
    cy: Float,
    ax: Float,
    ay: Float,
    rx: FloatArray,
    ry: FloatArray,
    rz: FloatArray,
    path: Path
) {
    val s = c.sizeDp.dp.toPx()
    val alphaMul = 0.55f + 0.45f * c.depth
    val cosX = cos(ax); val sinX = sin(ax)
    val cosY = cos(ay); val sinY = sin(ay)

    // 1) rotate vertices (X then Y)
    for (i in 0 until 6) {
        val x = OCTA_V[i * 3]
        val y = OCTA_V[i * 3 + 1] * c.stretch
        val z = OCTA_V[i * 3 + 2]
        val y1 = y * cosX - z * sinX
        val z1 = y * sinX + z * cosX
        rx[i] = x * cosY + z1 * sinY
        ry[i] = y1
        rz[i] = -x * sinY + z1 * cosY
    }

    // soft glow behind the crystal
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(c.color.copy(alpha = 0.20f * c.depth), Color.Transparent),
            center = Offset(cx, cy),
            radius = s * 2.6f
        ),
        radius = s * 2.6f,
        center = Offset(cx, cy)
    )

    // 2) depth-sort faces back-to-front
    val faceCount = OCTA_F.size / 3
    val order = IntArray(faceCount) { it }
    val avgZ = FloatArray(faceCount)
    for (f in 0 until faceCount) {
        avgZ[f] = (rz[OCTA_F[f * 3]] + rz[OCTA_F[f * 3 + 1]] + rz[OCTA_F[f * 3 + 2]]) / 3f
    }
    for (i in 1 until faceCount) {
        val key = order[i]
        var j = i - 1
        while (j >= 0 && avgZ[order[j]] > avgZ[key]) {
            order[j + 1] = order[j]
            j--
        }
        order[j + 1] = key
    }

    // 3) draw: lit glass faces + glowing edges
    val edgeW = 1.dp.toPx()
    for (idx in 0 until faceCount) {
        val f = order[idx]
        val a = OCTA_F[f * 3]
        val b = OCTA_F[f * 3 + 1]
        val d = OCTA_F[f * 3 + 2]

        val ux = rx[b] - rx[a]; val uy = ry[b] - ry[a]; val uz = rz[b] - rz[a]
        val vx = rx[d] - rx[a]; val vy = ry[d] - ry[a]; val vz = rz[d] - rz[a]
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val mx = (rx[a] + rx[b] + rx[d]) / 3f
        val my = (ry[a] + ry[b] + ry[d]) / 3f
        val mz = (rz[a] + rz[b] + rz[d]) / 3f
        if (nx * mx + ny * my + nz * mz < 0f) { nx = -nx; ny = -ny; nz = -nz }
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.0001f)
        nx /= len; ny /= len; nz /= len

        val lum = max(0f, nx * LX + ny * LY + nz * LZ)
        val front = nz > 0f

        val pa = 1f / (1f - rz[a] * 0.22f)
        val pb = 1f / (1f - rz[b] * 0.22f)
        val pd = 1f / (1f - rz[d] * 0.22f)
        path.reset()
        path.moveTo(cx + rx[a] * s * pa, cy + ry[a] * s * pa)
        path.lineTo(cx + rx[b] * s * pb, cy + ry[b] * s * pb)
        path.lineTo(cx + rx[d] * s * pd, cy + ry[d] * s * pd)
        path.close()

        val tint = lerp(c.color, Color.White, lum * 0.55f)
        val fillAlpha = (if (front) 0.10f + 0.42f * lum else 0.05f) * alphaMul
        drawPath(path = path, color = tint.copy(alpha = fillAlpha))
        drawPath(
            path = path,
            color = lerp(c.color, Color.White, 0.35f).copy(alpha = (if (front) 0.60f else 0.18f) * alphaMul),
            style = Stroke(width = edgeW)
        )
    }
}

/* ----------------------------------------- HOLO SPHERE ------------------------------------------ */

internal enum class SpherePart { BACK, FRONT }

private class SphereCloud(n: Int) {
    val x = FloatArray(n)
    val y = FloatArray(n)
    val z = FloatArray(n)

    init {
        val golden = (PI * (3.0 - sqrt(5.0))).toFloat()
        for (i in 0 until n) {
            val yy = 1f - 2f * (i + 0.5f) / n
            val rr = sqrt(1f - yy * yy)
            val th = golden * i
            x[i] = cos(th) * rr
            y[i] = yy
            z[i] = sin(th) * rr
        }
    }
}

/**
 * A rotating particle-globe (Fibonacci sphere) with perspective, depth-fading points and a faint
 * wireframe. Draw it twice around the orb: BACK before the orb image, FRONT after it, so particles
 * genuinely pass behind and in front of the orb.
 */
@Composable
internal fun HoloSphere(
    modifier: Modifier,
    color: Color,
    accent: Color,
    energy: Float,
    reducedMotion: Boolean,
    tilt: State<Offset>,
    part: SpherePart,
    particles: Int = 110
) {
    val cloud = remember(particles) { SphereCloud(particles) }
    val tr = rememberInfiniteTransition(label = "holo_sphere")
    val spin = tr.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_spin"
    )
    val shimmer = tr.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_shimmer"
    )

    Canvas(modifier = modifier) {
        val sh = if (reducedMotion) 0f else shimmer.value
        val r = size.minDimension * 0.5f * (1f + 0.03f * energy * sin(sh))
        val c = center
        val t = tilt.value
        val yaw = (if (reducedMotion) 0.6f else spin.value * (0.6f + 0.8f * energy)) + t.x * 0.5f
        val pitch = 0.38f + t.y * 0.4f
        val cosYaw = cos(yaw); val sinYaw = sin(yaw)
        val cosP = cos(pitch); val sinP = sin(pitch)

        if (part == SpherePart.BACK) {
            // meridians
            val wire = 0.07f + 0.09f * energy
            for (k in 0 until 4) {
                val ang = yaw + k * (PI.toFloat() / 4f)
                val ww = abs(cos(ang)) * r
                if (ww > 1f) {
                    drawOval(
                        color = color.copy(alpha = wire),
                        topLeft = Offset(c.x - ww, c.y - r),
                        size = Size(ww * 2f, r * 2f),
                        style = Stroke(0.8.dp.toPx())
                    )
                }
            }
            // latitudes
            for (lat in floatArrayOf(-0.6f, -0.3f, 0f, 0.3f, 0.6f)) {
                val rho = sqrt(1f - lat * lat) * r
                val semiH = rho * abs(sinP)
                drawOval(
                    color = accent.copy(alpha = wire * 0.9f),
                    topLeft = Offset(c.x - rho, c.y + lat * cosP * r - semiH),
                    size = Size(rho * 2f, semiH * 2f),
                    style = Stroke(0.8.dp.toPx())
                )
            }
        }

        for (i in 0 until cloud.x.size) {
            val x0 = cloud.x[i]; val y0 = cloud.y[i]; val z0 = cloud.z[i]
            val x1 = x0 * cosYaw + z0 * sinYaw
            val z1 = -x0 * sinYaw + z0 * cosYaw
            val y2 = y0 * cosP - z1 * sinP
            val z2 = y0 * sinP + z1 * cosP
            val isFront = z2 >= 0f
            if ((part == SpherePart.FRONT) != isFront) continue

            val persp = 1f / (1f - z2 * 0.25f)
            val px = c.x + x1 * r * persp
            val py = c.y + y2 * r * persp
            val depth = (z2 + 1f) * 0.5f
            val twinkle = 0.8f + 0.2f * sin(sh + i * 0.7f)
            val a = (0.10f + 0.75f * depth) * twinkle
            val dot = (0.7f + 1.8f * depth).dp.toPx()
            val col = if (i % 7 == 0) accent else color
            drawCircle(color = col.copy(alpha = a), radius = dot, center = Offset(px, py))
            if (depth > 0.8f && i % 3 == 0) {
                drawCircle(color = col.copy(alpha = a * 0.20f), radius = dot * 3.4f, center = Offset(px, py))
            }
        }
    }
}

/* ----------------------------------------- SPLASH WARP ------------------------------------------ */

private class WarpStars(n: Int) {
    val x = FloatArray(n)
    val y = FloatArray(n)
    val z0 = FloatArray(n)
    val hue = IntArray(n)

    init {
        val r = kotlin.random.Random(7)
        for (i in 0 until n) {
            val ang = r.nextFloat() * (2f * PI.toFloat())
            val rad = 0.08f + r.nextFloat() * 0.92f
            x[i] = cos(ang) * rad
            y[i] = sin(ang) * rad
            z0[i] = r.nextFloat()
            hue[i] = i % 3
        }
    }
}

/**
 * Hyperspace tunnel for the splash: stars rush out of the vanishing point as streaks, then calm down
 * as [progress] reaches 1, finishing with a shockwave ring where the logo locks in.
 * [progress] is read inside the draw lambda only.
 */
@Composable
internal fun SplashWarpField(
    progress: () -> Float,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val stars = remember { WarpStars(110) }
    Canvas(modifier = modifier.fillMaxSize()) {
        val p = if (reducedMotion) 1f else progress().coerceIn(0f, 1f)
        val w = size.width
        val h = size.height
        val c = Offset(w * 0.5f, h * 0.45f)
        val reach = max(w, h) * 0.42f

        // continuous, decelerating travel distance (ease-out): fast at start, calm at the end
        val travel = 2.2f * p * (2f - p)
        val streak = 0.16f * (1f - p) + 0.012f
        for (i in stars.x.indices) {
            val zz = (((stars.z0[i] - travel) % 1f) + 1f) % 1f
            val zPrev = (zz + streak).coerceAtMost(1f)
            val k = 1f / (zz + 0.06f)
            val kPrev = 1f / (zPrev + 0.06f)
            val cur = Offset(c.x + stars.x[i] * reach * k * 0.22f, c.y + stars.y[i] * reach * k * 0.22f)
            val prev = Offset(c.x + stars.x[i] * reach * kPrev * 0.22f, c.y + stars.y[i] * reach * kPrev * 0.22f)
            val col = when (stars.hue[i]) {
                0 -> NeonCyan
                1 -> NeonViolet
                else -> Color.White
            }
            val a = ((1f - zz) * (0.25f + 0.75f * (1f - p * 0.6f))).coerceIn(0f, 1f)
            drawLine(
                color = col.copy(alpha = a),
                start = prev,
                end = cur,
                strokeWidth = (0.6f + 1.9f * (1f - zz)).dp.toPx()
            )
        }

        // shockwave when the logo locks in
        if (p > 0.82f) {
            val f = ((p - 0.82f) / 0.18f).coerceIn(0f, 1f)
            drawCircle(
                color = NeonCyan.copy(alpha = (1f - f) * 0.55f),
                radius = f * w * 0.85f,
                center = c,
                style = Stroke(width = (3f * (1f - f) + 0.5f).dp.toPx())
            )
            drawCircle(
                color = NeonViolet.copy(alpha = (1f - f) * 0.35f),
                radius = f * w * 0.62f,
                center = c,
                style = Stroke(width = (2f * (1f - f) + 0.5f).dp.toPx())
            )
        }
    }
}
