package com.rcx.tv.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Downmixes decoded multichannel PCM (3 to 8 channels) to stereo using ITU-R BS.775 coefficients
 * (centre and surrounds at -3 dB, LFE dropped), followed by a [SoftLimiter] because an un-normalised
 * downmix can exceed full scale.
 *
 * It is only active when the audio sink cannot play that many PCM channels. [maxPcmChannels] is read
 * at every (re)configuration, so a change in the HDMI route (stereo TV speakers, then an AVR) takes
 * effect the next time the sink reconfigures. When the sink handles the channel count natively, or
 * the stream is passed through as encoded audio, this processor reports itself inactive and costs
 * nothing.
 *
 * Handles 16-bit and float PCM. Channel orders follow Android's: 5.1 = FL FR FC LFE BL BR.
 */
@UnstableApi
class DownmixAudioProcessor(
    private val maxPcmChannels: () -> Int,
) : BaseAudioProcessor() {

    private var coefs = FloatArray(0)
    private var inCh = 0
    private var scratch = FloatArray(0)
    private val limiter = SoftLimiter()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        val ch = inputAudioFormat.channelCount
        if ((enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) || ch !in 3..8 || ch <= maxPcmChannels()) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        inCh = ch
        coefs = matrixFor(ch)
        limiter.configure(inputAudioFormat.sampleRate, 2)
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, enc)
    }

    override fun onFlush() { limiter.reset() }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val src = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val inFrame = inputAudioFormat.bytesPerFrame
        val frames = src.remaining() / inFrame
        val out = replaceOutputBuffer(frames * outputAudioFormat.bytesPerFrame)
        if (scratch.size < frames * 2) scratch = FloatArray(frames * 2)
        val s = scratch
        val c = coefs
        val n = inCh
        var pos = src.position()
        val step = if (float) 4 else 2
        for (f in 0 until frames) {
            var l = 0f; var r = 0f
            for (k in 0 until n) {
                val v = if (float) src.getFloat(pos) else src.getShort(pos) / 32768f
                pos += step
                l += v * c[k]
                r += v * c[n + k]
            }
            s[2 * f] = l; s[2 * f + 1] = r
        }
        inputBuffer.position(inputBuffer.position() + frames * inFrame)
        limiter.process(s, frames)
        if (float) {
            for (i in 0 until frames * 2) out.putFloat(s[i])
        } else {
            for (i in 0 until frames * 2) out.putShort(toPcm16(s[i]))
        }
        out.flip()
    }

    companion object {
        private const val H = 0.70710678f

        internal fun toPcm16(v: Float): Short = (v * 32768f).roundToInt().coerceIn(-32768, 32767).toShort()

        /** Row 0 = left, row 1 = right, each [channels] long. */
        fun matrixFor(channels: Int): FloatArray {
            val l = FloatArray(channels); val r = FloatArray(channels)
            fun set(ch: Int, left: Float, right: Float) { if (ch < channels) { l[ch] = left; r[ch] = right } }
            when (channels) {
                3 -> { set(0, 1f, 0f); set(1, 0f, 1f); set(2, H, H) }                       // FL FR FC
                4 -> { set(0, 1f, 0f); set(1, 0f, 1f); set(2, H, 0f); set(3, 0f, H) }       // FL FR BL BR
                5 -> { set(0, 1f, 0f); set(1, 0f, 1f); set(2, H, H); set(3, H, 0f); set(4, 0f, H) }
                6 -> { set(0, 1f, 0f); set(1, 0f, 1f); set(2, H, H); /* LFE dropped */ set(4, H, 0f); set(5, 0f, H) }
                7 -> { // FL FR FC LFE BC SL SR
                    set(0, 1f, 0f); set(1, 0f, 1f); set(2, H, H)
                    set(4, 0.5f, 0.5f); set(5, H, 0f); set(6, 0f, H)
                }
                else -> { // 8: FL FR FC LFE BL BR SL SR
                    set(0, 1f, 0f); set(1, 0f, 1f); set(2, H, H)
                    set(4, H * 0.7071f, 0f); set(5, 0f, H * 0.7071f)
                    set(6, H * 0.7071f, 0f); set(7, 0f, H * 0.7071f)
                }
            }
            return l + r
        }
    }
}
