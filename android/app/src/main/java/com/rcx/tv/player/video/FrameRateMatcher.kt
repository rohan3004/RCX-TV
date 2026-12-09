package com.rcx.tv.player.video

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.Surface
import androidx.media3.common.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Matches the display refresh rate to the content frame rate (25 fps -> 50 Hz, 30 -> 60, ...).
 *
 * Wiring (see docs/INTEGRATION_VIDEO.md): call [onVideoFormat] from Player.Listener/AnalyticsListener
 * when the video format changes, [onFrameTimestamp] from a VideoFrameMetadataListener (only used when
 * the format has no frame rate), optionally [setSurface], [restore]/[reapply] on stop/start, and
 * [release] when the player screen is left. Everything runs on the main thread except
 * [onFrameTimestamp], which is safe to call from the playback thread.
 *
 * Playback keeps running during a switch; [state] lets the UI show a "Switching display" label.
 */
class FrameRateMatcher(
    private val activity: Activity,
    @Volatile var mode: FrameRateMode = FrameRateMode.ALWAYS,
) {
    sealed interface State {
        object Idle : State
        data class Switching(val hz: Float) : State
        data class Matched(val hz: Float) : State
        object Failed : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val main = Handler(Looper.getMainLooper())
    private val displayManager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val estimator = FrameRateEstimator()

    private var pendingRate: Float? = null
    private var appliedRate: Float? = null   // last rate we asked the display for
    private var surface: Surface? = null
    private var failures = 0
    private var released = false
    private var waitingForModeId = -1

    /** elapsedRealtime of the last display/surface rate change we asked for (or saw complete); 0 = never. */
    @Volatile var lastDisplayChangeAtMs: Long = 0L
        private set

    /**
     * True while a display-mode / frame-rate change we caused is in flight or just finished. During an HDMI
     * re-sync Fire OS / the TV (HDMI-CEC) can send a media pause/stop to the active session; the player uses
     * this to tell that apart from a real user pause.
     */
    fun inDisplayChangeWindow(windowMs: Long = DISPLAY_CHANGE_WINDOW_MS): Boolean =
        waitingForModeId >= 0 ||
            (lastDisplayChangeAtMs != 0L && android.os.SystemClock.elapsedRealtime() - lastDisplayChangeAtMs < windowMs)

    private fun markDisplayChange() { lastDisplayChangeAtMs = android.os.SystemClock.elapsedRealtime() }

    private val applyRunnable = Runnable { pendingRate?.let { apply(it) } }
    private val timeoutRunnable = Runnable { onSwitchTimeout() }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (waitingForModeId < 0 || displayId != display()?.displayId) return
            if (display()?.mode?.modeId == waitingForModeId) onSwitched()
        }
    }

    /** Surface used for Surface.setFrameRate on API 30+. Optional. */
    fun setSurface(s: Surface?) { main.post { surface = s } }

    /** Call when the selected video track changes (zap, ABR rung, new period). */
    fun onVideoFormat(format: Format) {
        main.post {
            if (released || mode == FrameRateMode.OFF) return@post
            val declared = if (format.frameRate > 0f) FrameRateLogic.snap(format.frameRate) else null
            if (declared != null) {
                estimator.reset()
                schedule(declared)
            } else {
                // Unknown rate (many live HLS/DASH): measure from timestamps, keep the last schedule.
                estimator.reset()
            }
        }
    }

    /** Presentation timestamp (us) of each rendered frame. Cheap once the estimate is done. */
    fun onFrameTimestamp(us: Long) {
        if (estimator.isDone() || mode == FrameRateMode.OFF) return
        val rate = estimator.add(us) ?: return
        main.post { if (!released) schedule(rate) }
    }

    /** Leaves the player screen or goes to background: back to the system's default mode. */
    fun restore() {
        main.post { restoreNow() }
    }

    /** Back in the foreground: re-request the last rate. */
    fun reapply() {
        main.post { appliedRate = null; pendingRate?.let { schedule(it) } }
    }

    fun release() {
        main.post {
            if (released) return@post
            restoreNow()
            released = true
            pendingRate = null
        }
    }

    // ---- internals (main thread) ----

    private fun schedule(rate: Float) {
        if (rate == appliedRate && waitingForModeId < 0) { pendingRate = rate; main.removeCallbacks(applyRunnable); return }
        pendingRate = rate
        main.removeCallbacks(applyRunnable)
        main.postDelayed(applyRunnable, DEBOUNCE_MS) // zapping: only the channel we rest on counts
    }

    private fun apply(rate: Float) {
        if (released || failures >= MAX_FAILURES) return
        if (rate == appliedRate) return
        when (mode) {
            FrameRateMode.OFF, FrameRateMode.SEAMLESS_ONLY -> return // ExoPlayer's own strategy handles seamless
            FrameRateMode.ALWAYS -> Unit
        }
        val d = display() ?: return
        val cur = d.mode.toInfo()
        val target = FrameRateLogic.chooseMode(d.supportedModes.map { it.toInfo() }, cur, rate)
        appliedRate = rate
        markDisplayChange()
        if (Build.VERSION.SDK_INT >= 30) setSurfaceFrameRate(rate)
        if (target == null || target.id == cur.id) {
            _state.value = State.Matched(cur.refreshRate)
            return
        }
        Log.i(TAG, "content ${rate}fps: switching ${cur.refreshRate}Hz -> ${target.refreshRate}Hz (mode ${target.id})")
        waitingForModeId = target.id
        _state.value = State.Switching(target.refreshRate)
        displayManager.registerDisplayListener(displayListener, main)
        setPreferredMode(target.id)
        main.removeCallbacks(timeoutRunnable)
        main.postDelayed(timeoutRunnable, SWITCH_TIMEOUT_MS)
    }

    private fun onSwitched() {
        main.removeCallbacks(timeoutRunnable)
        waitingForModeId = -1
        failures = 0
        markDisplayChange()
        displayManager.unregisterDisplayListener(displayListener)
        _state.value = State.Matched(display()?.refreshRate ?: 0f)
    }

    private fun onSwitchTimeout() {
        if (waitingForModeId < 0) return
        waitingForModeId = -1
        displayManager.unregisterDisplayListener(displayListener)
        failures++
        Log.w(TAG, "display did not switch within ${SWITCH_TIMEOUT_MS}ms (failures=$failures)")
        if (failures >= MAX_FAILURES) {
            setPreferredMode(0) // give up for this session
            _state.value = State.Failed
        } else {
            appliedRate = null
            _state.value = State.Idle
        }
    }

    private fun restoreNow() {
        main.removeCallbacks(applyRunnable)
        main.removeCallbacks(timeoutRunnable)
        if (waitingForModeId >= 0) {
            waitingForModeId = -1
            displayManager.unregisterDisplayListener(displayListener)
        }
        if (appliedRate != null) {
            markDisplayChange()
            setPreferredMode(0)
            if (Build.VERSION.SDK_INT >= 30) setSurfaceFrameRate(0f)
        }
        appliedRate = null
        _state.value = State.Idle
    }

    private fun setPreferredMode(id: Int) {
        if (Build.VERSION.SDK_INT < 23) return
        val w = activity.window ?: return
        val attrs = w.attributes
        if (attrs.preferredDisplayModeId == id) return
        attrs.preferredDisplayModeId = id
        w.attributes = attrs
    }

    private fun setSurfaceFrameRate(rate: Float) {
        val s = surface?.takeIf { it.isValid } ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                s.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS)
            } else if (Build.VERSION.SDK_INT >= 30) {
                s.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Surface.setFrameRate failed", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun display(): Display? =
        if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay

    private fun Display.Mode.toInfo() = DisplayModeInfo(modeId, physicalWidth, physicalHeight, refreshRate)

    companion object {
        const val DISPLAY_CHANGE_WINDOW_MS = 8_000L
        private const val TAG = "FrameRateMatcher"
        const val DEBOUNCE_MS = 1_500L
        const val SWITCH_TIMEOUT_MS = 2_500L
        private const val MAX_FAILURES = 2
    }
}
