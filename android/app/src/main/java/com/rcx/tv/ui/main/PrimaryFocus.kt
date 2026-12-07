package com.rcx.tv.ui.main

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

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
