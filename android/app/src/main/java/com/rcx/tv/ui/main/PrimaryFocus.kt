package com.rcx.tv.ui.main

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup

/** Holds the screen's primary focus target; the shell requests it after leaving the rail. */
class PrimaryFocusHolder {
    private var requester: FocusRequester? = null

    fun register(r: FocusRequester) {
        requester = r
    }

    internal fun unregister(r: FocusRequester) {
        if (requester === r) requester = null
    }

    /** True if a registered target accepted focus. */
    fun request(): Boolean {
        val r = requester ?: return false
        return try {
            r.requestFocus()
        } catch (_: Throwable) {
            false
        }
    }
}

val LocalPrimaryFocus = staticCompositionLocalOf<PrimaryFocusHolder?> { null }

fun Modifier.rcxPrimaryFocus(): Modifier = composed {
    val holder = LocalPrimaryFocus.current
    val requester = remember { FocusRequester() }
    DisposableEffect(holder, requester) {
        holder?.register(requester)
        onDispose { holder?.unregister(requester) }
    }
    this.focusRequester(requester)
}

/** Set by the shell: moves focus into the left rail (no-op outside a shell). */
val LocalRailEntry = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * Put on every horizontal row / left-most column group of a screen. Left that would leave this group goes
 * straight to the rail instead of letting the 2D focus search fall into another row (the "Left moves down
 * one step" bug). Other directions are untouched.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.rcxLeftEdgeToRail(): Modifier = composed {
    val toRail = LocalRailEntry.current
    this
        .focusProperties {
            onExit = {
                if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Left) {
                    cancelFocusChange()
                    toRail()
                }
            }
        }
        .focusGroup()
}
