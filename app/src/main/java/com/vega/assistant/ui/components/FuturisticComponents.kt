package com.vega.assistant.ui.components

import com.vega.assistant.core.AppName
import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vega.assistant.R
import com.vega.assistant.core.AssistantState
import com.vega.assistant.ui.theme.AmoledVoid
import com.vega.assistant.ui.theme.NeonBlue
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonPurple
import com.vega.assistant.ui.theme.NeonViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * Smoothed phone tilt in roughly -1..1 (x = left/right, y = forward/back).
 * Read it ONLY inside graphicsLayer/draw lambdas so 60 Hz updates never recompose.
 * The accelerometer needs no permission and is unregistered when leaving composition.
 */
@Composable
fun rememberDeviceTilt(enabled: Boolean = true): State<Offset> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(enabled) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!enabled || sm == null || accel == null) {
            tilt.value = Offset.Zero
            onDispose { }
        } else {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    val tx = (-e.values[0] / 9.81f).coerceIn(-1f, 1f)
                    val ty = (e.values[1] / 9.81f - 0.55f).coerceIn(-1f, 1f) // 0.55 ~ held at an angle
                    val cur = tilt.value
                    tilt.value = Offset(cur.x + (tx - cur.x) * 0.14f, cur.y + (ty - cur.y) * 0.14f)
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)
            onDispose { sm.unregisterListener(listener) }
        }
    }
    return tilt
}

/**
 * Reusable 3D press-and-perspective modifier for cards, pills, and buttons across the entire app.
 */
fun Modifier.vega3DPerspectiveCard(
    reducedMotion: Boolean = false,
    tiltXDeg: Float = 2.2f,
    tiltYDeg: Float = -2.2f,
    onClick: (() -> Unit)? = null
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 520f),
        label = "vega_3d_press_scale"
    )
    val pressRotX by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 6.5f else if (reducedMotion) 0f else tiltXDeg,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 360f),
        label = "vega_3d_press_rotx"
    )

    val clickableMod = if (onClick != null) {
        this.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    } else {
        this
    }

    clickableMod.graphicsLayer {
        cameraDistance = 16f * density
        scaleX = pressScale
        scaleY = pressScale
        rotationX = pressRotX
        rotationY = if (reducedMotion) 0f else tiltYDeg
    }
}

/** One shared accelerometer feed for the whole app (provided by [FuturisticBackdrop]). */
val LocalDeviceTilt = compositionLocalOf<State<Offset>> { mutableStateOf(Offset.Zero) }

@Composable
fun FuturisticBackdrop(
    reducedMotion: Boolean,
    lowPerformance: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val tilt = rememberDeviceTilt(enabled = !reducedMotion && !lowPerformance)
    // Calm, static deep-indigo backdrop. The old aurora shader, stars, neon floor grid and floating
    // crystals were removed: only the parrots, the orb and the mic waveform animate now.
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0B0A26), Color(0xFF181050), Color(0xFF241466), Color(0xFF0A0A22))
                )
            )
    ) {
        // Static ambient light blobs (no animation) so the glass panels have colour to catch.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(NeonCyan.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(w * 0.12f, h * 0.10f), radius = w * 0.85f
                        ),
                        radius = w * 0.85f, center = Offset(w * 0.12f, h * 0.10f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(NeonViolet.copy(alpha = 0.30f), Color.Transparent),
                            center = Offset(w * 0.95f, h * 0.45f), radius = w * 0.95f
                        ),
                        radius = w * 0.95f, center = Offset(w * 0.95f, h * 0.45f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(NeonBlue.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(w * 0.20f, h * 0.92f), radius = w * 0.80f
                        ),
                        radius = w * 0.80f, center = Offset(w * 0.20f, h * 0.92f)
                    )
                }
        )
        CompositionLocalProvider(LocalDeviceTilt provides tilt) { content() }
    }
}

/**
 * A 3D glass slab: visible thickness (stacked extrusion), accent under-glow, gradient bevel border,
 * and a specular sheen that slides across the face as the phone tilts.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    accentColor: Color = NeonCyan.copy(alpha = 0.68f),
    reducedMotion: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val tilt = LocalDeviceTilt.current
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                cameraDistance = 18f * density
                val t = tilt.value
                rotationX = if (reducedMotion) 0f else 1.5f + t.y * 4f
                rotationY = if (reducedMotion) 0f else -1.5f + t.x * 5f
            }
            .vegaGlow(color = accentColor, radius = 16.dp, cornerRadius = 24.dp, alpha = 0.30f)
            .drawBehind {
                val r = CornerRadius(24.dp.toPx(), 24.dp.toPx())
                // under-glow on the "floor" below the slab
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height + 4.dp.toPx()),
                        radius = size.width * 0.45f
                    ),
                    topLeft = Offset(size.width * 0.08f, size.height - 6.dp.toPx()),
                    size = Size(size.width * 0.84f, 22.dp.toPx())
                )
                // slab thickness
                for (i in 3 downTo 1) {
                    drawRoundRect(
                        color = Color(0xFF02040A).copy(alpha = 0.30f + 0.10f * (3 - i)),
                        topLeft = Offset(i * 0.8.dp.toPx(), i * 2.6.dp.toPx()),
                        size = size,
                        cornerRadius = r
                    )
                }
                // lit edge of the slab (accent-tinted rim on the extrusion)
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.16f),
                    topLeft = Offset(0.8.dp.toPx(), 3.2.dp.toPx()),
                    size = size,
                    cornerRadius = r,
                    style = Stroke(1.2.dp.toPx())
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0xFF0B1226).copy(alpha = 0.60f))
                .background(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.05f), accentColor.copy(alpha = 0.09f))
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.50f), accentColor.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f), NeonViolet.copy(alpha = 0.50f))
                    ),
                    shape = shape
                )
                .drawWithContent {
                    drawContent()
                    val t = tilt.value
                    val cx = size.width * (0.25f + t.x * 0.30f)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.11f), Color.Transparent),
                            start = Offset(cx - size.width * 0.28f, 0f),
                            end = Offset(cx + size.width * 0.28f, size.height)
                        )
                    )
                    // accent light bleeding in from the top-left corner
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accentColor.copy(alpha = 0.20f), Color.Transparent),
                            center = Offset(0f, 0f),
                            radius = size.width * 0.55f
                        ),
                        radius = size.width * 0.55f,
                        center = Offset(0f, 0f)
                    )
                    // inner shade toward the bottom edge = depth
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.26f)),
                            startY = size.height * 0.62f,
                            endY = size.height
                        ),
                        topLeft = Offset(0f, size.height * 0.62f),
                        size = Size(size.width, size.height * 0.38f)
                    )
                    // bright top bevel edge
                    drawLine(
                        color = Color.White.copy(alpha = 0.16f),
                        start = Offset(24.dp.toPx(), 1.dp.toPx()),
                        end = Offset(size.width - 24.dp.toPx(), 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .padding(16.dp),
            content = content
        )
    }
}

/** Contact shadow + glowing rings on the "floor" under the orb, so it reads as floating in 3D space. */
@Composable
fun OrbFloor(
    modifier: Modifier = Modifier,
    color: Color = NeonCyan,
    reducedMotion: Boolean = false
) {
    val tr = rememberInfiniteTransition(label = "orb_floor")
    val p by tr.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floor_pulse"
    )
    val tilt = LocalDeviceTilt.current
    Canvas(modifier = modifier.fillMaxWidth().height(40.dp)) {
        val s = if (reducedMotion) 1f else p
        val cx = size.width / 2f - tilt.value.x * 16.dp.toPx()
        val cy = size.height / 2f
        val w = size.width
        val h = size.height
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color.Black.copy(alpha = 0.70f), Color.Transparent),
                center = Offset(cx, cy),
                radius = w * 0.30f * s
            ),
            topLeft = Offset(cx - w * 0.30f * s, cy - h * 0.30f),
            size = Size(w * 0.60f * s, h * 0.60f)
        )
        drawOval(
            color = color.copy(alpha = 0.60f),
            topLeft = Offset(cx - w * 0.22f * s, cy - h * 0.19f),
            size = Size(w * 0.44f * s, h * 0.38f),
            style = Stroke(1.6.dp.toPx())
        )
        drawOval(
            color = NeonViolet.copy(alpha = 0.40f),
            topLeft = Offset(cx - w * 0.31f * s, cy - h * 0.27f),
            size = Size(w * 0.62f * s, h * 0.54f),
            style = Stroke(1.dp.toPx())
        )
    }
}

private data class ParrotOrbitItem(
    val index: Int,
    val rad: Float,
    val curAngleDeg: Float,
    val zDepth: Float,
    val flapWave: Float
)

@Composable
fun VegaAnimatedOrb(
    state: AssistantState,
    reducedMotion: Boolean,
    size: Dp = 320.dp,
    onClick: () -> Unit
) {
    // v15.3: small orbs (tab-bar centre button, pop-up bubble) are a perfectly round lightning orb with no text.
    if (size < 120.dp) {
        VegaRingOrb(state = state, reducedMotion = reducedMotion, size = size, onClick = onClick)   // Ring-style ring (in-app)
        return
    }
    val transition = rememberInfiniteTransition(label = "vega_3d_orb_stage")
    val orbitDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    AssistantState.THINKING -> 3400
                    AssistantState.LISTENING -> 5200
                    AssistantState.SPEAKING -> 4400
                    else -> 8800
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_orbit_deg"
    )
    val gyroDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    AssistantState.THINKING -> 2600
                    AssistantState.LISTENING -> 3800
                    AssistantState.SPEAKING -> 3200
                    else -> 7200
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_gyro_deg"
    )
    val flapPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 380, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_flap_phase"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )

    val ripple by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_ripple"
    )

    val tilt = rememberDeviceTilt(enabled = !reducedMotion)
    val sphereEnergy = when (state) {
        AssistantState.IDLE -> 0.3f
        AssistantState.LISTENING -> 1f
        AssistantState.THINKING -> 0.8f
        AssistantState.SPEAKING -> 0.9f
    }

    val coreColor = when (state) {
        AssistantState.IDLE -> NeonCyan
        AssistantState.LISTENING -> Color(0xFF00FFA3)
        AssistantState.THINKING -> NeonViolet
        AssistantState.SPEAKING -> NeonPurple
    }

    Box(
        modifier = Modifier
            .size(size)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // 1. Volumetric 3D aura backdrop (sits deepest: shifts opposite to the tilt)
        Canvas(modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = -tilt.value.x * 14f * density
                translationY = -tilt.value.y * 14f * density
            }) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val rad = this.size.minDimension * 0.48f * (if (reducedMotion) 1f else pulse)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColor.copy(alpha = 0.52f),
                        NeonViolet.copy(alpha = 0.34f),
                        NeonBlue.copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = rad
                ),
                radius = rad,
                center = c
            )
        }

        // Compute orbiting parrot specs sorted by Z depth so back parrots pass BEHIND the 3D orb
        val hasStageParrots = size >= 140.dp
        val parrotCount = 4
        val orbitRadiusDp = size * 0.35f
        val birdSizeDp = 68.dp


        val sortedParrots = if (hasStageParrots) {
            (0 until parrotCount).map { i ->
                val baseDeg = i * (360f / parrotCount)
                val curDeg = if (reducedMotion) baseDeg else (baseDeg + orbitDeg) % 360f
                val r = curDeg * (PI.toFloat() / 180f)
                val z = sin(r)
                val fw = if (reducedMotion) 0f else sin(flapPhase + i * 1.25f)
                ParrotOrbitItem(i, r, curDeg, z, fw)
            }.sortedBy { it.zDepth }
        } else {
            emptyList()
        }

        // Back-half parrots (zDepth < 0) render BEHIND the 3D orb
        sortedParrots.filter { it.zDepth < 0f }.forEach { item ->
            val dx = orbitRadiusDp * cos(item.rad)
            val dy = orbitRadiusDp * sin(item.rad) * 0.78f
            val frontNorm = (item.zDepth + 1f) * 0.5f
            val zFactor = 0.72f + 0.34f * frontNorm
            Image(
                painter = painterResource(id = R.drawable.vega_lovebirds_3d),
                contentDescription = null,
                modifier = Modifier
                    .size(birdSizeDp)
                    .graphicsLayer {
                        cameraDistance = 12f * density
                        translationX = dx.toPx()
                        translationY = dy.toPx()
                        scaleX = zFactor
                        scaleY = (0.82f + 0.26f * item.flapWave) * zFactor
                        rotationX = 18f * sin(item.rad)
                        rotationY = 30f * cos(item.rad)
                        rotationZ = item.curAngleDeg + 90f + (item.flapWave * 18f)
                        alpha = 0.74f + 0.20f * frontNorm
                    }
            )
        }

        // 3. Central sculpted 3D volumetric plasma orb with 3D perspective wobble
        val orbDp = size * 0.56f
        Box(
            modifier = Modifier
                .size(orbDp)
                .graphicsLayer {
                    val s = if (reducedMotion) 1f else pulse
                    scaleX = s
                    scaleY = s
                }
                .clip(androidx.compose.foundation.shape.CircleShape)
        ) {
            Image(
                painter = painterResource(id = R.drawable.vega_orb_3d),
                contentDescription = "${AppName.current} 3D Orb",
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.2f
                        scaleY = 1.2f
                        rotationZ = if (reducedMotion) 0f else orbitDeg * 0.25f
                    }
            )
        }

        // Glossy specular highlight that slides across the orb as the phone tilts (sells the 3D depth)
        Canvas(
            modifier = Modifier
                .size(orbDp)
        ) {
            val t = tilt.value
            val hl = Offset(
                this.size.width * (0.34f - t.x * 0.14f),
                this.size.height * (0.28f - t.y * 0.14f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.34f), Color.Transparent),
                    center = hl,
                    radius = this.size.minDimension * 0.34f
                ),
                radius = this.size.minDimension * 0.34f,
                center = hl
            )
        }

        // Bright glowing ring in the middle of the parrots (outside the orb, inside their orbit)
        if (hasStageParrots) {
            GlowRing(
                modifier = Modifier.fillMaxSize(),
                thickness = (size.value * 0.022f).coerceIn(2.5f, 6f).dp,
                reducedMotion = reducedMotion,
                spinMillis = if (state == AssistantState.IDLE) 6500 else 2800,
                fraction = 0.64f
            )
        }

        // Front-half parrots (zDepth >= 0) render IN FRONT of the 3D orb
        sortedParrots.filter { it.zDepth >= 0f }.forEach { item ->
            val dx = orbitRadiusDp * cos(item.rad)
            val dy = orbitRadiusDp * sin(item.rad) * 0.78f
            val frontNorm = (item.zDepth + 1f) * 0.5f
            val zFactor = 0.72f + 0.34f * frontNorm
            Image(
                painter = painterResource(id = R.drawable.vega_lovebirds_3d),
                contentDescription = null,
                modifier = Modifier
                    .size(birdSizeDp)
                    .graphicsLayer {
                        cameraDistance = 12f * density
                        translationX = dx.toPx()
                        translationY = dy.toPx()
                        scaleX = zFactor
                        scaleY = (0.82f + 0.26f * item.flapWave) * zFactor
                        rotationX = 18f * sin(item.rad)
                        rotationY = 30f * cos(item.rad)
                        rotationZ = item.curAngleDeg + 90f + (item.flapWave * 18f)
                        alpha = 0.88f + 0.12f * frontNorm
                    }
            )
        }

        }
    }

@Composable
fun AudioVisualizerBars(
    active: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "neon_spiky_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .graphicsLayer {
                cameraDistance = 16f * density
                rotationX = if (reducedMotion) 0f else 10f
            }
    ) {
        val w = size.width
        val h = size.height
        val midY = h / 2f
        val curPhase = if (reducedMotion) 0.6f else phase
        val ampScale = when {
            reducedMotion -> 0.45f
            active -> 1.0f
            else -> 0.65f
        }

        val barCount = 44
        val stepX = w / barCount.toFloat()
        val strokeW = 2.6.dp.toPx()
        val minHalf = 1.5.dp.toPx()
        for (i in 0 until barCount) {
            val normX = (i.toFloat() / (barCount - 1)) * 2f - 1f
            val bell = kotlin.math.exp(-(normX * normX) * 3.2f).toFloat()
            val mod = (0.45f + 0.55f * kotlin.math.abs(sin(curPhase * 1.4f + i * 0.55f))).toFloat()
            val halfBar = (h * 0.46f * bell * mod * ampScale).coerceAtLeast(minHalf)
            val x = i * stepX + stepX * 0.5f
            val color = if (normX < 0.25f) NeonCyan else NeonPurple
            drawLine(
                color = color,
                start = Offset(x, midY - halfBar),
                end = Offset(x, midY + halfBar),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
        drawLine(
            brush = Brush.horizontalGradient(listOf(NeonCyan, NeonBlue, NeonViolet, NeonPurple)),
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1.4.dp.toPx()
        )
    }
}

@Composable
fun RoamingParrotsAroundMic(
    active: Boolean,
    reducedMotion: Boolean,
    lowPerformance: Boolean,
    modifier: Modifier = Modifier
) {
    if (lowPerformance) return

    val transition = rememberInfiniteTransition(label = "mic_3d_parrots")
    val angleDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ParrotPrefs.ms(if (active) 3600 else 6400), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mic_orbit_deg"
    )
    val flapPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ParrotPrefs.ms(380), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mic_flap_phase"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // bright glowing ring in the middle of the parrots
        GlowRing(
            modifier = Modifier.size(78.dp),
            thickness = 3.dp,
            reducedMotion = reducedMotion,
            spinMillis = if (active) 2400 else 5200,
            fraction = 0.80f
        )
        val micCount = ParrotPrefs.count
        for (i in 0 until micCount) {
            val baseDeg = i * 360f / micCount
            val curDeg = if (reducedMotion) baseDeg else (baseDeg + angleDeg) % 360f
            val rad = curDeg * (PI.toFloat() / 180f)
            val flapWave = if (reducedMotion) 0f else sin(flapPhase + i * 1.2f)
            val wingTilt = flapWave * 22f
            val zScale = 0.82f + 0.24f * ((sin(rad) + 1f) * 0.5f)

            Image(
                painter = painterResource(id = R.drawable.vega_lovebirds_3d),
                contentDescription = null,
                modifier = Modifier
                    .size(52.dp)
                    .graphicsLayer {
                        cameraDistance = 12f * density
                        translationX = cos(rad) * 52.dp.toPx()
                        translationY = sin(rad) * 30.dp.toPx()
                        scaleX = zScale
                        scaleY = (0.80f + 0.30f * flapWave) * zScale
                        rotationY = 24f * cos(rad)
                        rotationZ = curDeg + 90f + wingTilt
                        alpha = if (active) 1f else 0.84f
                    }
            )
        }
    }
}


/** Round glass icon button for headers. */
@Composable
fun VegaRoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .vegaGlow(color = NeonCyan, radius = 10.dp, cornerRadius = 20.dp, alpha = 0.34f)
            .vegaGlass(shape = androidx.compose.foundation.shape.CircleShape, accent = NeonCyan)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(icon, contentDescription = description, tint = NeonCyan, modifier = Modifier.size(20.dp))
    }
}

/**
 * Pressable 3D glass tile: raised slab with bevel, glossy highlight and an accent under-glow.
 * Sinks and tilts toward the finger when pressed, springs back on release.
 */
@Composable
fun VegaTile3D(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = NeonCyan,
    reducedMotion: Boolean = false,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val depth by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "tile_depth"
    )
    val tilt = LocalDeviceTilt.current
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .height(78.dp)
            .graphicsLayer {
                cameraDistance = 14f * density
                val s = 1f - 0.06f * depth
                scaleX = s; scaleY = s
                if (!reducedMotion) {
                    rotationX = 5f * depth + tilt.value.y * 3f
                    rotationY = tilt.value.x * 4f
                }
            }
            .drawBehind {
                // ground glow + slab thickness
                drawRoundRect(
                    color = accent.copy(alpha = 0.16f * (1f - depth)),
                    topLeft = Offset(4.dp.toPx(), 7.dp.toPx()),
                    size = Size(size.width - 8.dp.toPx(), size.height),
                    cornerRadius = CornerRadius(20.dp.toPx())
                )
                drawRoundRect(
                    color = Color(0xFF02040A).copy(alpha = 0.55f),
                    topLeft = Offset(0f, (4f * (1f - depth)).dp.toPx()),
                    size = size,
                    cornerRadius = CornerRadius(20.dp.toPx())
                )
            }
            .vegaGlow(color = accent, radius = 12.dp * (1f - 0.5f * depth), cornerRadius = 20.dp, alpha = 0.34f)
            .vegaGlass(shape = shape, accent = accent, strength = 1f + 0.5f * depth)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        androidx.compose.material3.Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(26.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.height(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6ECFF), maxLines = 1)
    }
}


/**
 * v15.3 round lightning orb. Everything is drawn as true circles (no 3D tilt), so it always stays round.
 * Electric bolts crackle around the rim: faint and rare when idle, bright and constant while listening.
 */
@Composable
fun LightningOrbButton(
    state: AssistantState,
    reducedMotion: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tr = rememberInfiniteTransition(label = "lightning_orb")
    val spin by tr.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (state == AssistantState.IDLE) 9000 else 3200, easing = LinearEasing), RepeatMode.Restart),
        label = "lo_spin"
    )
    val pulse by tr.animateFloat(
        initialValue = 0.94f, targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(if (state == AssistantState.LISTENING) 520 else 1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "lo_pulse"
    )
    // "tick" changes ~11 times a second; each tick re-seeds the bolt shapes so they flicker like real sparks
    val tickF by tr.animateFloat(
        initialValue = 0f, targetValue = 1000f,
        animationSpec = infiniteRepeatable(tween(90_000, easing = LinearEasing), RepeatMode.Restart),
        label = "lo_tick"
    )
    val tick = tickF.toInt()

    val bolt = when (state) {
        AssistantState.LISTENING -> Color(0xFF7DF9FF)
        AssistantState.THINKING -> Color(0xFFC9A7FF)
        AssistantState.SPEAKING -> Color(0xFFFF9BEA)
        else -> NeonCyan
    }
    val glow = when (state) {
        AssistantState.LISTENING -> Color(0xFF00FFA3)
        AssistantState.THINKING -> NeonViolet
        AssistantState.SPEAKING -> NeonPurple
        else -> NeonCyan
    }
    val boltCount = when {
        reducedMotion -> 0
        state == AssistantState.LISTENING -> 5
        state == AssistantState.IDLE -> if (tick % 3 == 0) 1 else 0
        else -> 3
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = onClick)
            .then(Modifier.semantics { contentDescription = "Talk to ${AppName.current}"; role = Role.Button }),
        contentAlignment = Alignment.Center
    ) {
        // Halo + spinning electric rim + bolts, all inside one square canvas -> always perfectly round
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val rad = this.size.minDimension / 2f
            val p = if (reducedMotion) 1f else pulse

            drawCircle(
                brush = Brush.radialGradient(
                    listOf(glow.copy(alpha = 0.55f), NeonViolet.copy(alpha = 0.22f), Color.Transparent),
                    center = c, radius = rad
                ),
                radius = rad, center = c
            )
            // spinning sweep-gradient rim (a circle rotated around its own centre stays a circle)
            rotate(if (reducedMotion) 0f else spin, pivot = c) {
                drawCircle(
                    brush = Brush.sweepGradient(listOf(glow, Color.White, NeonViolet, Color.Transparent, glow), center = c),
                    radius = rad * 0.80f * p, center = c,
                    style = Stroke(width = (rad * 0.07f).coerceAtLeast(1.5f), cap = StrokeCap.Round)
                )
            }

            // Lightning: jagged arcs that hug the rim and jump outward, with a soft glow + white-hot core
            val rnd = java.util.Random(tick * 7919L + state.ordinal)
            repeat(boltCount) {
                val startA = rnd.nextFloat() * 2f * PI.toFloat()
                val sweep = (0.6f + rnd.nextFloat() * 0.9f) * (if (rnd.nextBoolean()) 1f else -1f)
                val segs = 7
                val path = Path()
                for (k in 0..segs) {
                    val t = k / segs.toFloat()
                    val ang = startA + sweep * t
                    val rr = rad * (0.70f + 0.24f * rnd.nextFloat()) // between the orb edge and the halo
                    val x = c.x + rr * cos(ang)
                    val y = c.y + rr * sin(ang)
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val alpha = 0.55f + 0.45f * rnd.nextFloat()
                drawPath(path, glow.copy(alpha = alpha * 0.45f), style = Stroke(width = rad * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, bolt.copy(alpha = alpha), style = Stroke(width = rad * 0.035f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, Color.White.copy(alpha = alpha * 0.9f), style = Stroke(width = (rad * 0.014f).coerceAtLeast(0.8f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        // Core orb image, clipped to a circle and only scaled evenly (never tilted), so it is always round
        val coreSize = size * 0.62f
        Image(
            painter = painterResource(id = R.drawable.vega_orb_3d),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier
                .size(coreSize)
                .graphicsLayer {
                    val sc = if (reducedMotion) 1f else pulse
                    scaleX = sc; scaleY = sc
                }
                .clip(androidx.compose.foundation.shape.CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
        )
        // glossy highlight + an inner flash when a bolt fires
        Canvas(Modifier.size(coreSize)) {
            val rr = this.size.minDimension / 2f
            val hl = Offset(this.size.width * 0.36f, this.size.height * 0.30f)
            drawCircle(
                brush = Brush.radialGradient(listOf(Color.White.copy(alpha = 0.38f), Color.Transparent), center = hl, radius = rr * 0.55f),
                radius = rr * 0.55f, center = hl
            )
            if (boltCount > 0) {
                val flash = java.util.Random(tick * 31L).nextFloat() * (if (state == AssistantState.LISTENING) 0.30f else 0.15f)
                drawCircle(color = bolt.copy(alpha = flash), radius = rr)
            }
        }
    }
}
