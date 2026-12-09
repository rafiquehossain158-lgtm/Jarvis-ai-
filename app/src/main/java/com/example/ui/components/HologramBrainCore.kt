package com.example.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun HologramBrainCore(
    isListening: Boolean,
    isSpeaking: Boolean,
    statusLabel: String,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "jarvis_holo_core")

    val outerScannerAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSpeaking) 2200 else 5600, easing = LinearEasing)
        ),
        label = "outer_scanner"
    )

    val innerScannerAngle by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isListening) 2500 else 7800, easing = LinearEasing)
        ),
        label = "inner_scanner"
    )

    val brainPulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = if (isSpeaking || isListening) 1.16f else 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSpeaking) 380 else 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "brain_pulse"
    )

    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSpeaking || isListening) 500 else 1500, easing = LinearEasing)
        ),
        label = "voice_wave_phase"
    )

    val cyan = Color(0xFF00F3FF)
    val purple = Color(0xFF9D4EDD)
    val listeningPink = Color(0xFFFF007F)
    val activeAccent = if (isListening) listeningPink else cyan

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(270.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val coreRadius = size.minDimension * 0.23f * brainPulse

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeAccent.copy(alpha = 0.25f),
                            purple.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.minDimension * 0.49f
                    ),
                    radius = size.minDimension * 0.49f,
                    center = center
                )

                rotate(degrees = outerScannerAngle, pivot = center) {
                    val r1 = coreRadius * 1.52f
                    drawArc(
                        color = activeAccent,
                        startAngle = 0f,
                        sweepAngle = 115f,
                        useCenter = false,
                        topLeft = Offset(center.x - r1, center.y - r1),
                        size = Size(r1 * 2f, r1 * 2f),
                        style = Stroke(width = 4f, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = activeAccent.copy(alpha = 0.35f),
                        startAngle = 145f,
                        sweepAngle = 160f,
                        useCenter = false,
                        topLeft = Offset(center.x - r1, center.y - r1),
                        size = Size(r1 * 2f, r1 * 2f),
                        style = Stroke(width = 2f)
                    )
                }

                rotate(degrees = innerScannerAngle, pivot = center) {
                    val r2 = coreRadius * 1.76f
                    drawArc(
                        color = purple,
                        startAngle = 25f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(center.x - r2, center.y - r2),
                        size = Size(r2 * 2f, r2 * 2f),
                        style = Stroke(width = 3f, cap = StrokeCap.Round)
                    )
                }

                val nodes = mutableListOf<Offset>()
                val nodeCount = 20
                for (i in 0 until nodeCount) {
                    val theta = (2.0 * PI * i / nodeCount) + (outerScannerAngle * PI / 180.0) * 0.25
                    val phi = (PI * ((i % 5) + 1)) / 6.0
                    val x = center.x + (coreRadius * sin(phi) * cos(theta)).toFloat()
                    val y = center.y + (coreRadius * cos(phi) * 0.85f).toFloat()
                    nodes.add(Offset(x, y))
                }

                for (i in nodes.indices) {
                    for (j in i + 1 until nodes.size) {
                        val dist = hypot(nodes[i].x - nodes[j].x, nodes[i].y - nodes[j].y)
                        if (dist < coreRadius * 0.92f) {
                            drawLine(
                                color = cyan.copy(alpha = 0.32f),
                                start = nodes[i],
                                end = nodes[j],
                                strokeWidth = 1.5f
                            )
                        }
                    }
                }

                nodes.forEachIndexed { idx, pt ->
                    drawCircle(
                        color = if (idx % 3 == 0) purple else cyan,
                        radius = if (isSpeaking || isListening) 4.5f else 3f,
                        center = pt
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(38.dp)
        ) {
            val path = Path()
            val midY = size.height / 2f
            val amp = if (isSpeaking || isListening) size.height * 0.38f else size.height * 0.08f
            val steps = 64
            for (s in 0..steps) {
                val frac = s.toFloat() / steps
                val x = frac * size.width
                val env = sin(frac * PI).toFloat()
                val y = midY + sin(frac * 12f + wavePhase) * amp * env
                if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = activeAccent,
                style = Stroke(width = 3f, cap = StrokeCap.Round)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = statusLabel,
            color = activeAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
