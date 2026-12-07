package com.rcx.tv.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Motion tokens. Only transform and alpha are ever animated (graphicsLayer), never size, padding or blur.
 * With [LocalReduceMotion] on (system animation scale 0) every duration is 0 and parallax is off.
 */
object RcxMotion {
    const val FocusIn = 140
    const val FocusOut = 110
    const val Press = 90
    const val TabChange = 180
    const val ScreenChange = 220
    const val HeroCrossfade = 250
    /** The hero follows focus only after it has rested this long. */
    const val HeroDebounce = 400L
    const val TabBarSlide = 180
    const val Dialog = 180

    /** Decelerate: quick start, soft landing. */
    val Decelerate = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun focusSpec(focused: Boolean, reduce: Boolean) =
        tween<Float>(if (reduce) 0 else if (focused) FocusIn else FocusOut, easing = Decelerate)

    fun pressSpec(reduce: Boolean) = tween<Float>(if (reduce) 0 else Press, easing = Decelerate)

    fun slideSpec(reduce: Boolean) = tween<Float>(if (reduce) 0 else TabBarSlide, easing = Decelerate)

    /** Shelf horizontal scroll feel. */
    fun <T> shelfSpring() = spring<T>(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.9f)
}

val LocalReduceMotion = staticCompositionLocalOf { false }
