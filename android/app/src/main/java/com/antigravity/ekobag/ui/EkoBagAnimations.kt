package com.antigravity.ekobag.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object EkoPalette {
    val Bg = Color(0xFF080A11)
    val Card = Color(0xFF111522)
    val Pill = Color(0xFF181D2E)
    val Border = Color(0x1DFFFFFF)
    val BorderStrong = Color(0x30FFFFFF)
    val TextPrimary = Color(0xFFF1F4FB)
    val TextSecondary = Color(0xFFA0A9C2)
    val TextMuted = Color(0xFF6B758C)
    val Amber = Color(0xFFE9AA4C)
    val Indigo = Color(0xFF6E8FFF)
    val Mint = Color(0xFF34D399)
    val Coral = Color(0xFFF87171)
}

@Composable
fun Modifier.pressBounce(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.93f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMediumLow),
        label = "ekoBounce"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun LivingAuraBackdrop(connected: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "ekoAura")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(20_000, easing = LinearEasing), RepeatMode.Restart),
        label = "auraPhase"
    )
    val orb1Color by animateColorAsState(
        targetValue = if (connected) EkoPalette.Mint else EkoPalette.Amber,
        animationSpec = tween(420),
        label = "o1"
    )
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val w = size.width
                val h = size.height
                val c1 = Offset(w * 0.85f + cos(phase) * w * 0.08f, h * 0.12f + sin(phase) * h * 0.05f)
                val r1 = maxOf(w, h) * 0.55f
                drawCircle(
                    brush = Brush.radialGradient(listOf(orb1Color.copy(alpha = 0.15f), Color.Transparent), c1, r1),
                    radius = r1,
                    center = c1
                )
                val c2 = Offset(w * 0.12f + sin(phase) * w * 0.08f, h * 0.86f + cos(phase) * h * 0.05f)
                val r2 = maxOf(w, h) * 0.52f
                drawCircle(
                    brush = Brush.radialGradient(listOf(EkoPalette.Indigo.copy(alpha = 0.16f), Color.Transparent), c2, r2),
                    radius = r2,
                    center = c2
                )
            }
    )
}

@Composable
fun ConnectionOrb(connected: Boolean, modifier: Modifier = Modifier) {
    val color by animateColorAsState(
        targetValue = if (connected) EkoPalette.Mint else EkoPalette.Amber,
        animationSpec = tween(300),
        label = "orbCol"
    )
    val t = rememberInfiniteTransition(label = "connOrb")
    val spin by t.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "orbSpin"
    )
    val pulse by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "orbPulse"
    )
    Spacer(
        modifier = modifier
            .size(44.dp)
            .drawBehind {
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(listOf(color.copy(alpha = 0.36f), Color.Transparent), c, r * (0.76f + pulse * 0.2f)),
                    radius = r * (0.76f + pulse * 0.2f),
                    center = c
                )
                val inset = 4.dp.toPx()
                drawArc(
                    color = color.copy(alpha = if (connected) 0.92f else 0.5f),
                    startAngle = spin,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2f, size.height - inset * 2f),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                )
                drawCircle(
                    color = color,
                    radius = r * (0.22f + pulse * 0.06f),
                    center = c
                )
            }
    )
}
