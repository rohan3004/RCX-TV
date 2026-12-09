package com.rcx.tv.ui.loader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.rcx.tv.R

private val LoaderBackground = Color(0xFF0F1115)
private val LoaderMark = Color(0xFFEEF0F4)
private val LoaderTrack = Color(0xFF1F242D)
private val LoaderAccent = Color(0xFF5B93FF)

/**
 * Minimal app-opening loader: the app mark fades in, with a thin line underneath where a short accent
 * segment glides back and forth. When [visible] turns false it fades out (200 ms) and leaves composition.
 *
 * Cheap at any refresh rate (60/120 Hz): animated values are read only in graphicsLayer/draw lambdas, so
 * nothing recomposes per frame; it's one image and two rounded rects.
 */
@Composable
fun AppLoader(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = fadeOut(tween(200)),
    ) {
        val intro = remember { Animatable(0f) }
        LaunchedEffect(Unit) { intro.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
        val glide = rememberInfiniteTransition(label = "loader").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "loaderGlide",
        )

        Box(Modifier.fillMaxSize().background(LoaderBackground), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    val p = intro.value
                    alpha = p
                    translationY = (1f - p) * 12.dp.toPx()
                },
            ) {
                Image(
                    painter = painterResource(R.drawable.rcx_mark),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(LoaderMark),
                    modifier = Modifier.size(56.dp),
                )
                Spacer(Modifier.height(28.dp))
                Box(
                    Modifier.width(96.dp).height(3.dp).drawBehind {
                        val r = CornerRadius(size.height / 2f)
                        drawRoundRect(LoaderTrack, cornerRadius = r)
                        val seg = size.width * 0.32f
                        val x = (size.width - seg) * glide.value
                        drawRoundRect(LoaderAccent, topLeft = Offset(x, 0f), size = Size(seg, size.height), cornerRadius = r)
                    },
                )
            }
        }
    }
}
