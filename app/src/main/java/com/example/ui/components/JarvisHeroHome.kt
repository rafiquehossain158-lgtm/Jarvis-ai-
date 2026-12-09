package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

private const val HERO_W = 632f
private const val HERO_H = 756f
private const val HERO_FOCUS_X = 0.52f

/** Full-screen themed portrait that breathes, and whose eyes glow, while Jarvis talks. */
@Composable
fun JarvisHeroBackground(
    mode: CoreVisualMode,
    rmsLevel: Float,
    modifier: Modifier = Modifier
) {
    val teal = Color(0xFF27E6D0)
    val night = Color(0xFF04060F)

    val transition = rememberInfiniteTransition(label = "hero_bg")
    val breathe by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_breathe"
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_pulse"
    )
    val slow by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_slow"
    )
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = LinearEasing)
        ),
        label = "hero_sweep"
    )
    val speak by animateFloatAsState(
        targetValue = when (mode) {
            CoreVisualMode.SPEAKING -> 1f
            CoreVisualMode.LISTENING -> 0.55f
            CoreVisualMode.THINKING -> 0.35f
            CoreVisualMode.IDLE -> 0f
        },
        animationSpec = tween(450),
        label = "hero_speak"
    )
    val listenBoost = if (mode == CoreVisualMode.LISTENING) rmsLevel.coerceIn(0f, 1f) * 0.3f else 0f

    Box(modifier = modifier.fillMaxSize().background(night)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val amp = 0.012f + 0.03f * speak
                    scaleX = 1.02f + amp * breathe
                    scaleY = 1.02f + amp * breathe
                    translationY = -(2.dp.toPx() + 4.dp.toPx() * speak) * breathe
                    transformOrigin = TransformOrigin(0.5f, 0.15f)
                }
        ) {
            Image(
                painter = painterResource(id = R.drawable.jarvis_theme),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxWidth()
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                val scale = size.width / HERO_W
                val drawnW = HERO_W * scale
                val drawnH = HERO_H * scale
                val alpha = ((0.25f + 0.2f * slow) * (1f - speak) +
                    (0.3f + 0.7f * pulse) * speak + listenBoost).coerceIn(0f, 1f)
                val radius = drawnW * (0.03f + 0.012f * speak)
                val eyes = listOf(
                    Offset(drawnW * 0.498f, drawnH * 0.128f),
                    Offset(drawnW * 0.566f, drawnH * 0.122f)
                )
                for (c in eyes) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(teal.copy(alpha = alpha), Color.Transparent),
                            center = c,
                            radius = radius
                        ),
                        radius = radius,
                        center = c
                    )
                }
            }
        }

        // Darken the lower part so chat text stays readable.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to night.copy(alpha = 0.30f),
                        0.10f to night.copy(alpha = 0f),
                        0.50f to night.copy(alpha = 0f),
                        0.66f to night.copy(alpha = 0.80f),
                        0.78f to night
                    )
                )
        )

        // Slow scanner light sweeping down the screen.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val band = 70.dp.toPx()
            val y = -band + (size.height + band) * sweep
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, teal.copy(alpha = 0.15f), Color.Transparent),
                    startY = y,
                    endY = y + band
                ),
                topLeft = Offset(0f, y),
                size = Size(size.width, band)
            )
        }
    }
}

/**
 * Status pill with a live voice wave. Same name and signature as the old core, so the
 * chat screen keeps working; the empty space above it lets the portrait show through.
 */
@Composable
fun ArcReactorCore(
    mode: CoreVisualMode,
    rmsLevel: Float,
    statusLabel: String,
    highIntensity: Boolean,
    modifier: Modifier = Modifier,
    coreSize: Dp = 152.dp
) {
    val teal = Color(0xFF27E6D0)
    val rose = Color(0xFFFF3B5C)

    val transition = rememberInfiniteTransition(label = "hero_strip")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing)
        ),
        label = "hero_wave"
    )
    val energy by animateFloatAsState(
        targetValue = when (mode) {
            CoreVisualMode.LISTENING -> rmsLevel.coerceIn(0.2f, 1f)
            CoreVisualMode.SPEAKING -> 0.8f
            CoreVisualMode.THINKING -> 0.5f
            CoreVisualMode.IDLE -> 0.08f
        },
        animationSpec = tween(250),
        label = "hero_energy"
    )
    val topSpace = 0.dp

    Column(
        modifier = modifier
            .width(220.dp)
            .semantics { contentDescription = "Jarvis status: $statusLabel" },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(topSpace))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0x990A0F22))
                .border(1.dp, teal.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                color = teal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Canvas(modifier = Modifier.size(width = 64.dp, height = 22.dp)) {
                val bars = 8
                val gap = size.width / bars
                for (i in 0 until bars) {
                    val wobble = 0.5f + 0.5f * sin(phase * 2f + i * 0.9f)
                    val amp = 0.15f + 0.85f * energy * wobble
                    val h = size.height * amp
                    val x = gap * (i + 0.5f)
                    drawLine(
                        color = if (i % 3 == 2) rose else teal,
                        start = Offset(x, size.height / 2f - h / 2f),
                        end = Offset(x, size.height / 2f + h / 2f),
                        strokeWidth = gap * 0.45f,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}
