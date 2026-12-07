package com.rcx.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import com.rcx.tv.theme.LocalReduceMotion
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxDimens
import com.rcx.tv.theme.RcxMotion
import com.rcx.tv.theme.Surface
import kotlinx.coroutines.launch

/**
 * Scale / lift / press maths of the focus effect, kept free of Compose types so it is unit-tested.
 * [focus] and [press] are 0..1 animation progress values.
 */
object RcxFocusMath {
    const val CardScale = 1.08f
    const val PanelScale = 1.04f
    /** Dense grids (Live TV tiles, guide cells) scale less so neighbours are not covered. */
    const val GridScale = 1.05f
    const val PressedShrink = 0.03f

    fun scale(focus: Float, press: Float, focusedScale: Float): Float =
        1f + (focusedScale - 1f) * focus - PressedShrink * press * focus.coerceAtLeast(0.5f)

    fun lift(focus: Float, liftPx: Float): Float = -liftPx * focus

    /** True when the soft shadow / specular layers need drawing at all (skips a draw call at rest). */
    fun visible(focus: Float): Boolean = focus > 0.01f
}

/**
 * tvOS-style focusable card, the one card primitive for shelves and grids.
 *
 * Focus: the card scales to [focusedScale] (1.08), lifts [lift] and gains a soft shadow below and a
 * diagonal specular highlight. There is no border. Press shrinks it slightly. All of it runs in
 * `graphicsLayer` / draw lambdas that read an [Animatable], so a focus change never recomposes the content.
 *
 * [content] receives `focus: () -> Float` (0..1) for further deferred reads (alpha, offsets) inside
 * `graphicsLayer {}` or `drawBehind {}`; do not read it in composition.
 * Click, long-click (hold OK), mouse hover-to-focus and touch come from the shared [Surface].
 * The caller keeps clipping/overscroll room around the card (`RcxDimens.shelfBleed`), because the
 * lazy lists clip to their bounds.
 */
@Composable
fun RcxCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(RcxDimens.radiusCard),
    container: Color = Rcx.colors.s1,
    focusedScale: Float = RcxFocusMath.CardScale,
    lift: Dp = 6.dp,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.(focus: () -> Float) -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val focus = remember { Animatable(0f) }
    val press = remember { Animatable(0f) }
    LaunchedEffect(interactionSource, reduce) {
        interactionSource.interactions.collect { i ->
            when (i) {
                is FocusInteraction.Focus -> launch { focus.animateTo(1f, RcxMotion.focusSpec(true, reduce)) }
                is FocusInteraction.Unfocus -> launch { focus.animateTo(0f, RcxMotion.focusSpec(false, reduce)) }
                is PressInteraction.Press -> launch { press.animateTo(1f, RcxMotion.pressSpec(reduce)) }
                is PressInteraction.Release, is PressInteraction.Cancel -> launch { press.animateTo(0f, RcxMotion.pressSpec(reduce)) }
            }
        }
    }
    val c = Rcx.colors
    val density = LocalDensity.current
    val liftPx = remember(lift, density) { with(density) { lift.toPx() } }
    val radiusPx = remember(density) { with(density) { RcxDimens.radiusCard.toPx() } }
    val shadowDrop = remember(density) { with(density) { 28.dp.toPx() } }
    val shadowBleed = remember(density) { with(density) { 6.dp.toPx() } }
    val shadowBrush = remember { Brush.verticalGradient(listOf(Color.Black, Color.Transparent)) }
    val specBrush = remember(c.focusHighlight) {
        Brush.linearGradient(0f to c.focusHighlight.copy(alpha = 0.18f), 0.6f to Color.Transparent)
    }
    val focusFn = remember(focus) { { focus.value } }
    val surfaceColors = ClickableSurfaceDefaults.colors(
        containerColor = container, focusedContainerColor = container, pressedContainerColor = container,
        contentColor = c.tx, focusedContentColor = c.tx, pressedContentColor = c.tx,
    )
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .graphicsLayer {
                val f = focus.value
                val s = RcxFocusMath.scale(f, press.value, focusedScale)
                scaleX = s
                scaleY = s
                translationY = RcxFocusMath.lift(f, liftPx)
            }
            .drawBehind {
                val f = focus.value
                if (RcxFocusMath.visible(f)) {
                    drawRoundRect(
                        brush = shadowBrush,
                        topLeft = Offset(-shadowBleed, size.height * 0.55f),
                        size = Size(size.width + shadowBleed * 2, size.height * 0.45f + shadowDrop),
                        cornerRadius = CornerRadius(radiusPx),
                        alpha = 0.45f * f,
                    )
                }
            },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = surfaceColors,
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        border = ClickableSurfaceDefaults.border(),
        glow = ClickableSurfaceDefaults.glow(),
        interactionSource = interactionSource,
    ) {
        Box(
            Modifier.drawWithContent {
                drawContent()
                val f = focus.value
                if (RcxFocusMath.visible(f)) drawRect(specBrush, alpha = f)
            },
        ) { content(focusFn) }
    }
}
