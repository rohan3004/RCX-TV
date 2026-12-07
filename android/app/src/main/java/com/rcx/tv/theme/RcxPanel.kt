package com.rcx.tv.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Flat, solid rounded panel: one fill from the surface ramp (bg / s1 / s2), no gradient and no rim. Pass
 * [outline] (usually `Rcx.colors.s2`) only where a panel sits on a same-coloured surface and needs a faint 1 dp edge.
 */
fun Modifier.rcxPanel(shape: Shape, color: Color, outline: Color? = null): Modifier = this
    .clip(shape)
    .background(color, shape)
    .let { if (outline != null) it.border(1.dp, outline, shape) else it }
