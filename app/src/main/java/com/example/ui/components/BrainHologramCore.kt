package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalJarvisHudColors
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Static point cloud + neural links shaped like a brain (two hemispheres). */
private class BrainModel(
    val xs: FloatArray,
    val ys: FloatArray,
    val zs: FloatArray,
    val edgeA: IntArray,
    val edgeB: IntArray
)

private fun buildBrainModel(): BrainModel {
    val rnd = Random(7)
    val px = ArrayList<Float>()
    val py = ArrayList<Float>()
    val pz = ArrayList<Float>()
    val twoPi = (2.0 * PI).toFloat()
    for (side in listOf(-1f, 1f)) {
        var count = 0
        while (count < 150) {
            val u = rnd.nextFloat() * 2f - 1f
            val theta = rnd.nextFloat() * twoPi
            val r = sqrt(1f - u * u)
            val nx = r * cos(theta)
            val ny = u
            val nz = r * sin(theta)
            // leave a gap between the hemispheres (the brain's central fissure)
            if (side * nx < -0.7f) continue
            val fold = 1f + 0.10f * sin(5f * theta) * sin(4f * acos(u))
            val squash = if (ny < -0.55f) 0.82f else 1f
            px.add(side * 0.46f + nx * 0.52f * fold)
            py.add(ny * 0.68f * fold * squash)
            pz.add(nz * 0.80f * fold)
            count++
        }
    }
    val n = px.size
    val xs = FloatArray(n) { px[it] }
    val ys = FloatArray(n) { py[it] }
    val zs = FloatArray(n) { pz[it] }

    val edgeA = ArrayList<Int>()
    val edgeB = ArrayList<Int>()
    val seen = HashSet<Int>()
    for (i in 0 until n) {
        val dists = ArrayList<Pair<Float, Int>>()
        for (j in 0 until n) {
            if (i == j) continue
            val dx = xs[i] - xs[j]
            val dy = ys[i] - ys[j]
            val dz = zs[i] - zs[j]
            val d = dx * dx + dy * dy + dz * dz
            if (d < 0.11f) dists.add(Pair(d, j))
        }
        dists.sortBy { it.first }
        for (k in 0 until minOf(3, dists.size)) {
            val j = dists[k].second
            val lo = minOf(i, j)
            val hi = maxOf(i, j)
            if (seen.add(lo * n + hi)) {
                edgeA.add(lo)
                edgeB.add(hi)
            }
        }
    }
    return BrainModel(xs, ys, zs, edgeA.toIntArray(), edgeB.toIntArray())
}

@Composable
fun BrainHologramCore(
    mode: CoreVisualMode,
    rmsLevel: Float,
    statusLabel: String,
    highIntensity: Boolean,
    modifier: Modifier = Modifier,
    coreSize: Dp = 152.dp
) {
    val hud = LocalJarvisHudColors.current
    val primary = hud.glowPrimary
    val secondary = hud.glowSecondary
    val accent = Color(0xFFA06BFF)

    val brain = remember { buildBrainModel() }
    val count = brain.xs.size
    val screenX = remember { FloatArray(count) }
    val screenY = remember { FloatArray(count) }
    val depth = remember { FloatArray(count) }
    val scale = remember { FloatArray(count) }

    val transition = rememberInfiniteTransition(label = "brain_core")
    val twoPi = (2.0 * PI).toFloat()

    val yaw by transition.animateFloat(
        initialValue = 0f,
        targetValue = twoPi,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mode == CoreVisualMode.IDLE) 20000 else 10000,
                easing = LinearEasing
            )
        ),
        label = "brain_yaw"
    )
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = twoPi,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing)
        ),
        label = "brain_phase"
    )
    val scan by transition.animateFloat(
        initialValue = 0f,
        targetValue = twoPi,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mode == CoreVisualMode.THINKING) 1800 else 3600,
                easing = LinearEasing
            )
        ),
        label = "brain_scan"
    )
    val ringA by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = LinearEasing)
        ),
        label = "brain_ring_a"
    )
    val ringB by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing)
        ),
        label = "brain_ring_b"
    )

    val energy by animateFloatAsState(
        targetValue = when (mode) {
            CoreVisualMode.LISTENING -> rmsLevel.coerceIn(0.15f, 1f)
            CoreVisualMode.SPEAKING -> 0.75f
            CoreVisualMode.THINKING -> 0.5f
            CoreVisualMode.IDLE -> 0.08f
        },
        animationSpec = spring(stiffness = 380f),
        label = "brain_energy"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(coreSize)
                .semantics { contentDescription = "Jarvis AI Brain: $statusLabel" },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxRadius = size.minDimension / 2f
                val toRad = (PI / 180.0).toFloat()

                // Ambient halo
                val haloR = maxRadius * (0.85f + energy * 0.15f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primary.copy(alpha = if (highIntensity) 0.26f else 0.14f),
                            accent.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = haloR
                    ),
                    radius = haloR,
                    center = center
                )

                // Rotating tick ring
                val tickCount = 60
                val tickRot = ringA * toRad * 0.3f
                for (i in 0 until tickCount) {
                    val ang = (i.toFloat() / tickCount) * twoPi + tickRot
                    val isLong = i % 5 == 0
                    val r1 = maxRadius * 0.97f
                    val r2 = r1 - maxRadius * (if (isLong) 0.06f else 0.03f)
                    drawLine(
                        color = primary.copy(alpha = if (isLong) 0.7f else 0.3f),
                        start = Offset(center.x + cos(ang) * r1, center.y + sin(ang) * r1),
                        end = Offset(center.x + cos(ang) * r2, center.y + sin(ang) * r2),
                        strokeWidth = 1.5f
                    )
                }

                // Scanner arcs
                val arcStroke = Stroke(width = maxRadius * 0.028f, cap = StrokeCap.Round)
                val r1 = maxRadius * 0.88f
                drawArc(
                    color = primary.copy(alpha = 0.85f),
                    startAngle = ringA,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(center.x - r1, center.y - r1),
                    size = Size(2f * r1, 2f * r1),
                    style = arcStroke
                )
                drawArc(
                    color = primary.copy(alpha = 0.55f),
                    startAngle = ringA + 180f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(center.x - r1, center.y - r1),
                    size = Size(2f * r1, 2f * r1),
                    style = arcStroke
                )
                val r2 = maxRadius * 0.80f
                drawArc(
                    color = accent.copy(alpha = 0.8f),
                    startAngle = ringB,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(center.x - r2, center.y - r2),
                    size = Size(2f * r2, 2f * r2),
                    style = arcStroke
                )
                val r3 = maxRadius * 0.72f
                drawArc(
                    color = secondary.copy(alpha = 0.7f),
                    startAngle = ringA * 1.5f,
                    sweepAngle = 40f,
                    useCenter = false,
                    topLeft = Offset(center.x - r3, center.y - r3),
                    size = Size(2f * r3, 2f * r3),
                    style = arcStroke
                )

                // 3D brain: rotate + project every point
                val tilt = 0.22f
                val cosY = cos(yaw)
                val sinY = sin(yaw)
                val cosT = cos(tilt)
                val sinT = sin(tilt)
                val brainR = maxRadius * 0.58f * (1f + energy * 0.06f)
                for (i in 0 until count) {
                    val x = brain.xs[i]
                    val y = brain.ys[i]
                    val z = brain.zs[i]
                    val x1 = x * cosY + z * sinY
                    val z1 = -x * sinY + z * cosY
                    val y2 = y * cosT - z1 * sinT
                    val z2 = y * sinT + z1 * cosT
                    val d = 1.6f / (1.6f - 0.5f * z2)
                    screenX[i] = center.x + x1 * d * brainR
                    screenY[i] = center.y - y2 * d * brainR
                    depth[i] = z2
                    scale[i] = d
                }

                // Brain glow core
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.10f + energy * 0.25f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = brainR * 1.1f
                    ),
                    radius = brainR * 1.1f,
                    center = center
                )

                // Neural links
                for (e in brain.edgeA.indices) {
                    val a = brain.edgeA[e]
                    val b = brain.edgeB[e]
                    val front = (((depth[a] + depth[b]) * 0.5f + 1f) * 0.5f).coerceIn(0f, 1f)
                    val alpha = (0.07f + 0.30f * front) * (0.7f + energy * 0.6f)
                    drawLine(
                        color = if (e % 4 == 0) accent.copy(alpha = alpha) else primary.copy(alpha = alpha),
                        start = Offset(screenX[a], screenY[a]),
                        end = Offset(screenX[b], screenY[b]),
                        strokeWidth = 1.1f
                    )
                }

                // Neurons (pulse harder when listening / speaking)
                for (i in 0 until count) {
                    val front = ((depth[i] + 1f) * 0.5f).coerceIn(0f, 1f)
                    val pulse = 0.5f + 0.5f * sin(phase + i * 0.37f)
                    val radius = (1.2f + 1.8f * pulse * (0.35f + energy)) * scale[i] * (maxRadius / 80f)
                    val baseColor = if (i % 5 == 0) accent else primary
                    drawCircle(
                        color = baseColor.copy(alpha = (0.25f + 0.65f * front) * (0.55f + 0.45f * pulse)),
                        radius = radius,
                        center = Offset(screenX[i], screenY[i])
                    )
                }

                // Horizontal scanner sweep
                val scanY = center.y + sin(scan) * brainR * 0.95f
                val halfW = brainR * 1.2f
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, primary.copy(alpha = 0.9f), Color.Transparent),
                        startX = center.x - halfW,
                        endX = center.x + halfW
                    ),
                    start = Offset(center.x - halfW, scanY),
                    end = Offset(center.x + halfW, scanY),
                    strokeWidth = 3f
                )
            }
        }

        // Live voice wave
        Canvas(
            modifier = Modifier
                .width(coreSize * 0.9f)
                .height(26.dp)
        ) {
            val bars = 31
            val gap = size.width / bars
            val midY = size.height / 2f
            for (i in 0 until bars) {
                val norm = i / (bars - 1f)
                val envelope = sin(norm * PI.toFloat())
                val wobble = 0.5f + 0.5f * sin(phase * 2f + i * 0.55f)
                val amp = if (mode == CoreVisualMode.IDLE) 0.06f else (0.15f + 0.85f * energy * wobble)
                val h = (size.height * 0.12f + size.height * 0.85f * amp * envelope)
                    .coerceAtMost(size.height)
                drawLine(
                    color = primary.copy(alpha = 0.35f + 0.55f * amp),
                    start = Offset(gap * (i + 0.5f), midY - h / 2f),
                    end = Offset(gap * (i + 0.5f), midY + h / 2f),
                    strokeWidth = gap * 0.45f,
                    cap = StrokeCap.Round
                )
            }
        }

        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelMedium,
            color = primary,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
