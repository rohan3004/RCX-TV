package com.rcx.tv.ui

import com.rcx.tv.ui.components.RcxFocusMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RcxFocusMathTest {
    @Test fun restIsUntouched() {
        assertEquals(1f, RcxFocusMath.scale(0f, 0f, RcxFocusMath.CardScale), 0.0001f)
        assertEquals(0f, RcxFocusMath.lift(0f, 18f), 0.0001f)
    }

    @Test fun focusedCardScalesToTarget() {
        assertEquals(1.08f, RcxFocusMath.scale(1f, 0f, RcxFocusMath.CardScale), 0.0001f)
        assertEquals(-18f, RcxFocusMath.lift(1f, 18f), 0.0001f)
    }

    @Test fun pressShrinksAFocusedCardButStaysAboveRest() {
        val pressed = RcxFocusMath.scale(1f, 1f, RcxFocusMath.CardScale)
        assertTrue(pressed < 1.08f)
        assertTrue(pressed > 1f)
    }

    @Test fun overlaysSkipDrawingAtRest() {
        assertFalse(RcxFocusMath.visible(0f))
        assertTrue(RcxFocusMath.visible(0.5f))
    }
}
