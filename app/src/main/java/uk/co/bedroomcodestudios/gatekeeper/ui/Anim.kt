package uk.co.bedroomcodestudios.gatekeeper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.Text
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** A number that counts up (or down) smoothly to its new value. */
@Composable
fun AnimatedCounter(value: Int, color: Color, fontSize: TextUnit) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val shown by animateIntAsState(
        targetValue = if (started) value else 0,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "counter",
    )
    Text(shown.toString(), color = color, fontSize = fontSize, fontWeight = FontWeight.Bold)
}

/** Fades and slides its content in the first time it appears. [index] staggers lists. */
@Composable
fun Reveal(index: Int = 0, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = state,
        enter = fadeIn(tween(350, delayMillis = (index * 70).coerceAtMost(560))) +
            slideInVertically(tween(350, delayMillis = (index * 70).coerceAtMost(560))) { it / 3 },
    ) {
        content()
    }
}

/** Soft expanding rings behind the shield while protection is on. */
@Composable
fun PulseRings(active: Boolean, color: Color, size: Dp, content: @Composable () -> Unit) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseProgress",
    )
    val breathe by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe",
    )
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (active) {
            Canvas(Modifier.size(size)) {
                val maxR = this.size.minDimension / 2f
                for (i in 0 until 2) {
                    val p = (progress + i * 0.5f) % 1f
                    drawCircle(
                        color = color.copy(alpha = (1f - p) * 0.45f),
                        radius = maxR * (0.55f + 0.45f * p),
                        style = Stroke(width = 3f),
                    )
                }
            }
        }
        Box(
            Modifier.graphicsLayer {
                val s = if (active) breathe else 1f
                scaleX = s
                scaleY = s
            },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** A spinning radar sweep, shown while the tracker firewall is on. */
@Composable
fun RadarSweep(active: Boolean, color: Color, size: Dp = 56.dp) {
    val transition = rememberInfiniteTransition(label = "radar")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "radarAngle",
    )
    val blip by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "blip",
    )
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(color.copy(alpha = 0.10f), radius = r, center = c)
        drawCircle(color.copy(alpha = 0.35f), radius = r, center = c, style = Stroke(2f))
        drawCircle(color.copy(alpha = 0.25f), radius = r * 0.6f, center = c, style = Stroke(1.5f))
        drawCircle(color.copy(alpha = 0.18f), radius = r * 0.25f, center = c, style = Stroke(1.5f))
        if (active) {
            rotate(angle, pivot = c) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.8f to Color.Transparent,
                        1f to color.copy(alpha = 0.6f),
                        center = c,
                    ),
                    startAngle = -70f,
                    sweepAngle = 70f,
                    useCenter = true,
                )
            }
            drawCircle(color.copy(alpha = blip), radius = r * 0.08f, center = Offset(c.x + r * 0.45f, c.y - r * 0.3f))
            drawCircle(color.copy(alpha = 1f - blip * 0.6f), radius = r * 0.06f, center = Offset(c.x - r * 0.35f, c.y + r * 0.5f))
        }
    }
}

