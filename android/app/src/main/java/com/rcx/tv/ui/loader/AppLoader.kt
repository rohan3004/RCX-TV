package com.rcx.tv.ui.loader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val LoaderBackground = Color(0xFF0B0F1A)
private val LoaderAccent = Color(0xFF5B93FF)
private const val LoaderDotCount = 12
private const val LoaderCycleMs = 1600

/**
 * Full-screen opaque app-opening loader for RCX Live TV+.
 *
 * Shows a ring of 12 dots chased by a rotating sweep-gradient arc, a soft pulsing
 * glow, and a small "RCX" wordmark. When [visible] turns false the loader fades and
 * scales out in 250 ms and leaves composition (which also stops the animation).
 *
 * Performance: a single infinite transition drives a Float 0..1 (linear, 1600 ms,
 * restart). The value is read only inside draw/graphicsLayer lambdas, so there is no
 * recomposition per frame. Brushes, strokes and dot positions are built once in
 * drawWithCache. No blur, RenderEffect or layout changes. The animation is already
 * simple and does not depend on com.rcx.tv.theme, so it works before the theme loads.
 */
@Composable
fun AppLoader(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = fadeOut(tween(250)) + scaleOut(tween(250), targetScale = 1.05f),
    ) {
        val transition = rememberInfiniteTransition(label = "appLoader")
        val progress = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(LoaderCycleMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "appLoaderProgress",
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LoaderBackground),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .drawWithCache {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val ringRadius = size.minDimension * 0.36f
                        val dotRadius = size.minDimension * 0.022f
                        val glowRadius = size.minDimension * 0.5f
                        val glowBrush = Brush.radialGradient(
                            colors = listOf(LoaderAccent.copy(alpha = 0.35f), Color.Transparent),
                            center = center,
                            radius = glowRadius,
                        )
                        val sweepBrush = Brush.sweepGradient(
                            colors = listOf(Color.Transparent, LoaderAccent),
                            center = center,
                        )
                        val stroke = Stroke(width = size.minDimension * 0.03f, cap = StrokeCap.Round)
                        val arcTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
                        val arcSize = Size(ringRadius * 2f, ringRadius * 2f)
                        val dotCenters = Array(LoaderDotCount) { i ->
                            val a = 2.0 * PI * i / LoaderDotCount
                            Offset(
                                center.x + ringRadius * cos(a).toFloat(),
                                center.y + ringRadius * sin(a).toFloat(),
                            )
                        }
                        val dotStep = 360f / LoaderDotCount

                        onDrawBehind {
                            val t = progress.value
                            val pulse = 0.5f + 0.5f * sin(2.0 * PI * t).toFloat()

                            // Soft pulsing glow.
                            scale(scale = 0.85f + 0.2f * pulse, pivot = center) {
                                drawCircle(
                                    brush = glowBrush,
                                    radius = glowRadius,
                                    center = center,
                                    alpha = 0.55f + 0.45f * pulse,
                                )
                            }

                            // Rotating sweep arc.
                            val headDeg = t * 360f
                            rotate(degrees = headDeg, pivot = center) {
                                drawArc(
                                    brush = sweepBrush,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = stroke,
                                )
                            }

                            // Dots brighten as the sweep head passes over them.
                            for (i in 0 until LoaderDotCount) {
                                val behind = ((headDeg - i * dotStep) % 360f + 360f) % 360f
                                val k = 1f - behind / 360f
                                drawCircle(
                                    color = LoaderAccent.copy(alpha = 0.15f + 0.85f * k * k),
                                    radius = dotRadius * (0.8f + 0.5f * k),
                                    center = dotCenters[i],
                                )
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "RCX",
                    modifier = Modifier.graphicsLayer {
                        val p = progress.value
                        alpha = 0.75f + 0.25f * (0.5f + 0.5f * sin(2.0 * PI * p).toFloat())
                    },
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 4.sp,
                    ),
                )
            }
        }
    }
}
