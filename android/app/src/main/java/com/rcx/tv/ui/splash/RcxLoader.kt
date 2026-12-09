package com.rcx.tv.ui.splash

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * App-start loader: three comet arcs orbit a pulsing core. Built to stay smooth at 120 Hz:
 *
 * - Every animated value is a Compose infinite-transition float. The transition is driven by the
 *   choreographer, so it ticks once per display refresh (60, 90 or 120 Hz) with no fixed frame rate
 *   or timer in the code.
 * - The values are read only inside the [Canvas] draw lambda, so a frame redraws the canvas without
 *   recomposing anything.
 * - No per-frame allocation except the small Brush/Offset values the draw scope needs; no bitmaps,
 *   no blur, no layers.
 *
 * Colours are parameters so the theme owner can pass brand colours.
 */
@Composable
fun RcxLoader(
    modifier: Modifier = Modifier,
    size: Dp = 160.dp,
    background: Color = Color(0xFF0B0D12),
    primary: Color = Color(0xFF4F8CFF),
    secondary: Color = Color(0xFFB04CFF),
    accent: Color = Color(0xFF22D3EE),
) {
    val t = rememberInfiniteTransition(label = "rcxLoader")
    // Orbit angles in degrees: different periods so the arcs drift apart and never look mechanical.
    val a1 = t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "a1")
    val a2 = t.animateFloat(360f, 0f, infiniteRepeatable(tween(2100, easing = LinearEasing)), label = "a2")
    val a3 = t.animateFloat(0f, 360f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "a3")
    // Sweep length breathes with an ease so the arcs stretch and contract.
    val sweep = t.animateFloat(
        50f, 120f,
        infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "sweep",
    )
    val pulse = t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )

    Box(modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val stroke = this.size.minDimension * 0.045f
            fun ring(scale: Float): Pair<Offset, Size> {
                val d = this.size.minDimension * scale
                return Offset(c.x - d / 2f, c.y - d / 2f) to Size(d, d)
            }

            // Faint tracks.
            for (s in floatArrayOf(1f, 0.74f, 0.48f)) {
                val (tl, sz) = ring(s - 0.04f)
                drawArc(Color.White.copy(alpha = 0.06f), 0f, 360f, false, tl, sz, style = Stroke(stroke * 0.5f))
            }
            // Comet arcs: the head is opaque, the tail fades because of the sweep gradient.
            val arcs = arrayOf(
                Triple(0.96f, a1.value, primary),
                Triple(0.70f, a2.value, secondary),
                Triple(0.44f, a3.value, accent),
            )
            for ((scale, angle, color) in arcs) {
                val (tl, sz) = ring(scale)
                val len = sweep.value
                val brush = Brush.sweepGradient(
                    0f to Color.Transparent, 0.6f to Color.Transparent, 1f to color, center = c,
                )
                // Rotate the canvas, not the geometry, so the gradient head tracks the arc end.
                androidx.compose.ui.graphics.drawscope.rotate(angle, c) {
                    drawArc(
                        brush = brush, startAngle = -len, sweepAngle = len, useCenter = false,
                        topLeft = tl, size = sz, style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            }
            // Core.
            val coreR = this.size.minDimension * (0.075f + 0.02f * pulse.value)
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.White, primary.copy(alpha = 0.0f)), center = c, radius = coreR * 2.4f,
                ),
                radius = coreR * 2.4f, center = c, alpha = 0.35f + 0.25f * pulse.value,
            )
            drawCircle(Color.White, radius = coreR, center = c)
        }
    }
}
