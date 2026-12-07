package com.rcx.tv.ui.components

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.request.ImageRequest
import com.rcx.tv.theme.Rcx

/**
 * The one way to build an image request: always sized to what is drawn, so Coil decodes (and caches) the
 * small bitmap, never the 1080p source. [opaque] images (show art) decode as RGB_565 (half the memory);
 * logos with transparency and hero art keep ARGB_8888. No crossfade by default (grid cards); the hero passes 150.
 */
fun rcxImageRequest(ctx: Context, url: String?, widthPx: Int, heightPx: Int, opaque: Boolean = false, crossfadeMs: Int = 0): ImageRequest =
    ImageRequest.Builder(ctx).data(url).size(widthPx, heightPx).allowRgb565(opaque)
        .apply { if (crossfadeMs > 0) crossfade(crossfadeMs) else crossfade(false) }.build()

/** [rcxImageRequest] for a size in dp, remembered per url and size. */
@Composable
fun rememberRcxImageRequest(url: String?, width: Dp, height: Dp, opaque: Boolean = false, crossfadeMs: Int = 0): ImageRequest {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    return remember(url, width, height, opaque, crossfadeMs, density) {
        with(density) { rcxImageRequest(ctx, url, width.roundToPx(), height.roundToPx(), opaque, crossfadeMs) }
    }
}

/** A rotating arc, drawn in the draw phase only (no recomposition per frame). Replaces the Material3 indicator. */
@Composable
fun RcxSpinner(
    modifier: Modifier = Modifier,
    color: Color = Rcx.colors.acc,
    size: Dp = 40.dp,
    strokeWidth: Dp = 4.dp,
) {
    val angle = rememberInfiniteTransition(label = "spinner").animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "angle",
    )
    Canvas(modifier.size(size)) {
        val sw = strokeWidth.toPx()
        val inset = sw / 2
        drawArc(
            color = color.copy(alpha = 0.18f), startAngle = 0f, sweepAngle = 360f, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(this.size.width - sw, this.size.height - sw), style = Stroke(sw),
        )
        drawArc(
            color = color, startAngle = angle.value, sweepAngle = 100f, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(this.size.width - sw, this.size.height - sw),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
    }
}
