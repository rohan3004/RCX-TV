package com.rcx.tv.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Frosted-glass surface without blur (blur is too heavy for a Stick Lite): a faint vertical tint that is a touch
 * brighter at the top, plus a 1 dp rim that catches light on the upper edge and fades out below. [tint] is the
 * text colour of the theme, so the same call works on dark and light backgrounds. Static draw, no animation.
 */
fun Modifier.rcxGlass(shape: Shape, tint: Color, strength: Float = 1f): Modifier = this
    .background(
        Brush.verticalGradient(listOf(tint.copy(alpha = 0.15f * strength), tint.copy(alpha = 0.06f * strength))),
        shape,
    )
    .border(
        1.dp,
        Brush.verticalGradient(listOf(tint.copy(alpha = 0.34f * strength), tint.copy(alpha = 0.05f * strength), tint.copy(alpha = 0.12f * strength))),
        shape,
    )
