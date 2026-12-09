package com.rcx.tv.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import com.rcx.tv.R
import com.composables.icons.lucide.R as Lucide

/**
 * The app's single icon facade. Screens use `RcxIcons.X` and never import an icon library directly.
 *
 * Set: Lucide (https://lucide.dev, ISC licence) via `com.composables:icons-lucide-android` (MIT wrapper).
 * The artifact ships one vector drawable per icon, so R8 resource shrinking (`isShrinkResources`) drops the
 * ~1,600 we don't reference. Lucide icons are stroke-only (2dp stroke on a 24dp grid): tint them with
 * LocalContentColor or a colour token. Use the Filled variants only for selected/favourite states.
 *
 * The getters are @Composable because they resolve a drawable; call them from composition.
 */
object RcxIcons {
    val Search: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_search)
    val Home: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_house)
    val Live: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_radio)
    val Guide: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_calendar_days)
    val Settings: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_settings)
    val Play: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_play)
    val Pause: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_pause)
    val Rewind: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_rewind)
    val Forward: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_fast_forward)
    val SkipBack: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_skip_back)
    val SkipForward: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_skip_forward)
    val Info: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_info)
    val Audio: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_audio_lines)
    val Subtitles: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_captions)
    val Quality: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_sliders_horizontal)
    val Aspect: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_ratio)
    val Language: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_languages)
    val Timer: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_timer)
    val Volume: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_volume_2)
    val Mute: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_volume_x)
    val Back: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_arrow_left)
    val Close: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_x)
    val Check: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_check)
    val ChevronLeft: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_chevron_left)
    val ChevronRight: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_chevron_right)
    val ChevronUp: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_chevron_up)
    val ChevronDown: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_chevron_down)
    val Refresh: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_refresh_cw)
    val Wifi: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_wifi)
    val Tv: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_tv)
    val List: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_list)
    val Grid: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_layout_grid)
    val Mic: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_mic)
    val Keypad: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_grid_3x3)
    val Star: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_star)
    val Clock: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_clock)
    val Warning: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_triangle_alert)
    val Error: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_circle_alert)
    val Download: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_download)
    val Upload: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_upload)
    val Devices: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_monitor_smartphone)
    val Link: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_link)
    val Lock: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_lock)
    val Remote: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_gamepad_2)
    val Sync: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_refresh_ccw)
    val Trash: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_trash_2)
    val Edit: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_pencil)
    val More: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_ellipsis_vertical)
    val Phone: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_smartphone)
    val Server: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_server)

    // Player overlay: start over (catch-up), picture settings, stats for nerds.
    val StartOver: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_rotate_ccw)
    val Picture: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_monitor)
    val Stats: ImageVector @Composable get() = ImageVector.vectorResource(Lucide.drawable.lucide_ic_activity)

    /** Outline star: favourite action when the channel is not yet a favourite. */
    val Favorite: ImageVector @Composable get() = Star

    /** Filled star: channel is a favourite / selected state. */
    val FavoriteFilled: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.ic_star_filled)
}
