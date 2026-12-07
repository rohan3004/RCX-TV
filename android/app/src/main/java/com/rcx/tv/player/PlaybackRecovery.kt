package com.rcx.tv.player

import androidx.media3.common.PlaybackException
import kotlin.math.min
import kotlin.random.Random

/**
 * Decides what to do when playback fails or stalls. Pure logic: no Android, no player, no coroutines.
 * The caller feeds it events (error, buffering, playing) and executes the [Action] it returns.
 * Time comes from an injected clock and jitter from an injected random source, so every path is
 * unit-tested ([PlaybackRecoveryTest]).
 *
 * Policy, per error [Category] (attempt n counts since the last stable playback or [reset]):
 *
 * | Category          | Attempt 1              | Attempt 2           | Attempt 3+          | Budget |
 * |-------------------|------------------------|---------------------|---------------------|--------|
 * | NETWORK           | RePrepare              | RePrepare           | ReResolveUrl        | 5      |
 * | TOKEN_EXPIRED     | RefreshToken (once)    | ReResolveUrl        | ReResolveUrl        | 3      |
 * | DRM               | ResetDrm               | ResetDrm            | ResetDrm            | 3      |
 * | DECODER           | RePrepare              | DecoderFallback     | DecoderFallback     | 3      |
 * | BEHIND_LIVE_WINDOW| ResyncLive             | ResyncLive          | ResyncLive, then ReResolveUrl after 4 | 6 |
 * | SOURCE_PARSE      | RePrepare              | ReResolveUrl        | ReResolveUrl        | 3      |
 * | UNKNOWN           | ReResolveUrl           | ReResolveUrl        | ReResolveUrl        | 3      |
 * | FATAL             | GiveUp (no retry)      |                     |                     | 0      |
 *
 * On top of the per-category budget there is a [Config.maxTotalAttempts] cap. Retries wait
 * `baseBackoffMs * 2^(n-1)` (capped at [Config.maxBackoffMs]) with +/-[Config.jitter] random spread so a
 * CDN hiccup doesn't make every box on the network retry on the same millisecond. The counters reset
 * after [Config.stableAfterMs] of uninterrupted playing, so a stream that plays for a minute and then
 * fails starts with a fresh budget, while a play-freeze-reload loop keeps spending the same one.
 *
 * Stall watchdog: [onBuffering] arms it; [checkStall] (poll about once a second, or sleep until
 * [stallDeadlineMs]) returns an action when buffering has lasted [Config.stallMs]: RePrepare twice,
 * then ReResolveUrl, then GiveUp. [onPlaying], [onIdle] and [reset] disarm it.
 *
 * Not thread-safe: call it from the player (main) thread.
 */
class PlaybackRecovery(
    private val config: Config = Config(),
    private val clock: () -> Long,
    private val random: () -> Double = { Random.nextDouble() },
) {
    data class Config(
        val baseBackoffMs: Long = 800,
        val maxBackoffMs: Long = 15_000,
        /** Fraction of the delay added or removed at random: 0.2 means +/-20 %. */
        val jitter: Double = 0.2,
        val maxTotalAttempts: Int = 8,
        val stableAfterMs: Long = 60_000,
        val stallMs: Long = 10_000,
        val maxStallRecoveries: Int = 3,
        val liveWindowResyncsBeforeReResolve: Int = 4,
    )

    enum class Category { NETWORK, TOKEN_EXPIRED, DRM, DECODER, BEHIND_LIVE_WINDOW, SOURCE_PARSE, UNKNOWN, FATAL }

    /** What the player reported. [httpStatus] is the HTTP response code found in the cause chain, if any. */
    data class ErrorInfo(
        val errorCode: Int,
        val httpStatus: Int? = null,
        /** The request URL carried a token already past its `exp` (JioApiClient.isStreamTokenExpired). */
        val tokenExpired: Boolean = false,
    )

    /** What the caller must do. [delayMs] is how long to wait before doing it. */
    sealed interface Action {
        val delayMs: Long

        /** Seek to the live edge and prepare again on the same source. */
        data class ResyncLive(override val delayMs: Long = 0) : Action
        /** Prepare the same media item again. */
        data class RePrepare(override val delayMs: Long) : Action
        /** Refresh the access token, then fetch a new stream URL. Issued at most once per streak. */
        data class RefreshToken(override val delayMs: Long) : Action
        /** Ask the API for a new stream URL (new `__hdnea__`), then stop, clear items and prepare it. */
        data class ReResolveUrl(override val delayMs: Long) : Action
        /** Drop the DRM session: stop, clearMediaItems, then load a fresh item so a new session and licence are made. */
        data class ResetDrm(override val delayMs: Long) : Action
        /** Rebuild the player with tunneling off and software decoders allowed, then prepare. */
        data class DecoderFallback(override val delayMs: Long) : Action
        /** Out of budget or not recoverable: show [category]'s error and stop retrying. */
        data class GiveUp(val category: Category) : Action { override val delayMs: Long get() = 0 }
    }

    private var total = 0
    private val perCategory = HashMap<Category, Int>()
    private var tokenRefreshed = false
    private var playingSince = NONE
    private var bufferingSince = NONE
    private var stallRecoveries = 0

    /** Call on a zap or any intentional load: starts a fresh budget. */
    fun reset() {
        total = 0
        perCategory.clear()
        tokenRefreshed = false
        playingSince = NONE
        bufferingSince = NONE
        stallRecoveries = 0
    }

    /** Player is rendering (STATE_READY and playWhenReady). Idempotent: keeps the first timestamp. */
    fun onPlaying() {
        bufferingSince = NONE
        if (playingSince == NONE) playingSince = clock()
    }

    /** STATE_BUFFERING while the user has not paused. Idempotent: keeps the first timestamp. */
    fun onBuffering() {
        playingSince = NONE
        if (bufferingSince == NONE) bufferingSince = clock()
    }

    /** STATE_IDLE/ENDED or the user paused: nothing to watch. */
    fun onIdle() {
        playingSince = NONE
        bufferingSince = NONE
    }

    fun onError(info: ErrorInfo): Action {
        val now = clock()
        if (playingSince != NONE && now - playingSince >= config.stableAfterMs) resetBudgets()
        playingSince = NONE
        bufferingSince = NONE

        val category = classify(info)
        if (category == Category.FATAL) return Action.GiveUp(category)
        val used = (perCategory[category] ?: 0) + 1
        if (used > budgetOf(category) || total + 1 > config.maxTotalAttempts) return Action.GiveUp(category)
        perCategory[category] = used
        total++
        val wait = backoffMs(used)
        return when (category) {
            Category.NETWORK -> if (used <= 2) Action.RePrepare(wait) else Action.ReResolveUrl(wait)
            Category.TOKEN_EXPIRED ->
                if (!tokenRefreshed) { tokenRefreshed = true; Action.RefreshToken(minOf(wait, 400)) }
                else Action.ReResolveUrl(wait)
            Category.DRM -> Action.ResetDrm(wait)
            Category.DECODER -> if (used == 1) Action.RePrepare(wait) else Action.DecoderFallback(wait)
            Category.BEHIND_LIVE_WINDOW ->
                if (used <= config.liveWindowResyncsBeforeReResolve) Action.ResyncLive() else Action.ReResolveUrl(wait)
            Category.SOURCE_PARSE -> if (used == 1) Action.RePrepare(wait) else Action.ReResolveUrl(wait)
            Category.UNKNOWN -> Action.ReResolveUrl(wait)
            Category.FATAL -> Action.GiveUp(category)
        }
    }

    /** Epoch of the clock at which a stall is declared, or null when not buffering. */
    fun stallDeadlineMs(): Long? = if (bufferingSince == NONE) null else bufferingSince + config.stallMs

    /** Null while all is well. When buffering has lasted too long, returns the recovery and re-arms the timer. */
    fun checkStall(): Action? {
        val deadline = stallDeadlineMs() ?: return null
        if (clock() < deadline) return null
        stallRecoveries++
        bufferingSince = clock() // give the recovery a full window before the next verdict
        return when {
            stallRecoveries > config.maxStallRecoveries -> { bufferingSince = NONE; Action.GiveUp(Category.NETWORK) }
            stallRecoveries <= 2 -> Action.RePrepare(0)
            else -> Action.ReResolveUrl(0)
        }
    }

    /** Delay before retry number [attempt] (1-based): exponential, capped, with random spread. */
    internal fun backoffMs(attempt: Int): Long {
        val exp = config.baseBackoffMs shl min(attempt - 1, 20)
        val capped = min(exp, config.maxBackoffMs)
        val spread = (random().coerceIn(0.0, 1.0) * 2 - 1) * config.jitter // -jitter..+jitter
        return (capped * (1 + spread)).toLong().coerceAtLeast(0)
    }

    private fun resetBudgets() {
        total = 0
        perCategory.clear()
        tokenRefreshed = false
        stallRecoveries = 0
    }

    private fun budgetOf(c: Category): Int = when (c) {
        Category.NETWORK -> 5
        Category.TOKEN_EXPIRED -> 3
        Category.DRM -> 3
        Category.DECODER -> 3
        Category.BEHIND_LIVE_WINDOW -> config.liveWindowResyncsBeforeReResolve + 2
        Category.SOURCE_PARSE -> 3
        Category.UNKNOWN -> 3
        Category.FATAL -> 0
    }

    companion object {
        private const val NONE = Long.MIN_VALUE

        fun classify(info: ErrorInfo): Category {
            val http = info.httpStatus
            if (info.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) return Category.BEHIND_LIVE_WINDOW
            if (info.tokenExpired || http == 403 || http == 404 || http == 410) return Category.TOKEN_EXPIRED
            return when (info.errorCode) {
                PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
                PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
                PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> Category.FATAL

                PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
                PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
                PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
                PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
                PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
                PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED -> Category.DRM

                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> Category.DECODER

                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> Category.SOURCE_PARSE

                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                PlaybackException.ERROR_CODE_TIMEOUT -> Category.NETWORK

                else -> Category.UNKNOWN
            }
        }

        /** Builds [ErrorInfo] from a player error, reading the HTTP status from the cause chain. */
        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        fun infoFrom(error: PlaybackException): ErrorInfo {
            var status: Int? = null
            var expired = false
            var t: Throwable? = error
            var depth = 0
            while (t != null && depth++ < 8) {
                if (t is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                    status = t.responseCode
                    expired = t.responseCode == 403 &&
                        com.rcx.tv.data.JioApiClient.isStreamTokenExpired(t.dataSpec.uri.toString())
                    break
                }
                t = t.cause
            }
            return ErrorInfo(error.errorCode, status, expired)
        }
    }
}
