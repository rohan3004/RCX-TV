package com.rcx.tv.theme

import android.content.Context

/**
 * The app targets Fire TV, Android TV and Google TV only, so every device is a TV. Kept (not removed)
 * because sync/LanSync still asks it for the device kind it advertises to paired devices.
 */
object DeviceKind {
    @Suppress("UNUSED_PARAMETER")
    fun isTv(ctx: Context): Boolean = true
}
