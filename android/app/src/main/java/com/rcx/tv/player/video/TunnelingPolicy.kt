package com.rcx.tv.player.video

import android.os.Build

/** User setting for tunneled playback. */
enum class TunnelingSetting {
    AUTO, ON, OFF;

    companion object {
        fun parse(key: String?): TunnelingSetting = when (key?.trim()?.lowercase()) {
            "on", "true" -> ON
            "off", "false" -> OFF
            else -> AUTO
        }
    }
}

/**
 * Decides whether to enable tunneled playback.
 *
 * Auto only enables it on device models in [knownGood]. That set is EMPTY on purpose: no device has
 * been A/B tested yet. Sources: Amazon documents tunneling for Fire OS 6+ (H.264/H.265/VP9, secure and
 * non-secure) and recommends it for 4K60, but Media3 says reliability is device-specific, and this app
 * has a history of tunneling black screens on Amlogic/MediaTek TVs (docs/research/VIDEO_QUALITY.md 4c).
 *
 * Candidates to test first, Build.MODEL values UNVERIFIED (from memory, confirm with `adb shell getprop
 * ro.product.model` on the device): Fire TV Stick 4K Max (AFTKA), Fire TV Cube gen 2/3 (AFTR, AFTGAZL).
 * Add a model to [knownGood] only after a soak test with DRM channels.
 */
object TunnelingPolicy {
    val knownGood: Set<String> = emptySet()

    /**
     * @param isDrm channel uses Widevine (secure decoder).
     * @param hasSecureTunneledDecoder a decoder with secure + tunneling capability exists for the
     *   stream's codec (e.g. MediaCodecUtil.getDecoderInfo(mime, secure = true, tunneling = true) != null).
     */
    fun resolve(
        setting: TunnelingSetting,
        model: String = Build.MODEL.orEmpty(),
        sdk: Int = Build.VERSION.SDK_INT,
        isDrm: Boolean,
        hasSecureTunneledDecoder: Boolean,
        allowlist: Set<String> = knownGood,
    ): Boolean {
        if (setting == TunnelingSetting.OFF || sdk < 23) return false
        if (isDrm && !hasSecureTunneledDecoder) return false
        return when (setting) {
            TunnelingSetting.ON -> true
            TunnelingSetting.AUTO -> allowlist.any { it.equals(model, ignoreCase = true) }
            TunnelingSetting.OFF -> false
        }
    }
}
