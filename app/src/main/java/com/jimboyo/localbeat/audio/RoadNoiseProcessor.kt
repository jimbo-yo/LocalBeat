package com.jimboyo.localbeat.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Road noise compression: compressor, boost, then a look-ahead limiter. Runs
 * right after [EqualizerProcessor] in ExoPlayer's audio sink, so it applies on
 * every output. [level] is read for every buffer; changes fade in, without clicks.
 *
 * One gain for all channels, so the stereo image stays put. The level is measured
 * with the bass turned down, so a kick drum doesn't duck the vocals.
 *
 * Off copies the audio through untouched. On delays it by [LOOK_AHEAD_MS], so the
 * limiter can turn down before a peak rather than cut it off.
 */
@UnstableApi
class RoadNoiseProcessor(private val level: () -> RoadNoise) : BaseAudioProcessor() {
    private var channels = 0
    private var isFloat = false
    private var fresh = true

    // Compressor. Settings glide to the chosen level's; gainDb is the turning-down in force (<= 0).
    private var threshold = 0.0
    private var slope = 0.0
    private var boost = 0.0
    private var gainDb = 0.0
    private var power = 0.0
    private var hpIn = DoubleArray(0)
    private var hpOut = DoubleArray(0)
    private var hpCoef = 0.0
    private var levelCoef = 0.0
    private var attackCoef = 0.0
    private var releaseCoef = 0.0
    private var glideCoef = 0.0

    // Limiter: the last `ahead` frames wait here, compressed.
    private var ahead = 0
    private var wet = DoubleArray(0)
    private var pos = 0
    private var filled = 0
    /** The lowest gain needed by the frames still waiting: a queue of candidates, rising. */
    private var minGain = DoubleArray(0)
    private var minAt = LongArray(0)
    private var minHead = 0
    private var minSize = 0
    private var frame = 0L
    private var limit = 1.0
    private var limitRelease = 0.0
    /** The last `ahead + 1` limits, averaged so the gain moves smoothly into a peak. */
    private var limits = DoubleArray(0)
    private var limitPos = 0
    private var limitSum = 0.0

    /** 0 = the untouched audio, 1 = the processed audio, between while switching. */
    private var mix = 0.0
    private var mixStep = 0.0
    private var frameIn = DoubleArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        channels = inputAudioFormat.channelCount.coerceAtLeast(0)
        isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        fun coef(ms: Double) = exp(-1000.0 / (ms * rate))
        hpCoef = exp(-2 * PI * DETECTOR_BASS_HZ / rate)
        levelCoef = coef(LEVEL_MS)
        attackCoef = coef(ATTACK_MS)
        releaseCoef = coef(RELEASE_MS)
        glideCoef = coef(GLIDE_MS)
        limitRelease = coef(LIMIT_RELEASE_MS)
        mixStep = 1000.0 / (FADE_MS * rate)
        ahead = (LOOK_AHEAD_MS * rate / 1000).toInt().coerceAtLeast(1)
        hpIn = DoubleArray(channels); hpOut = DoubleArray(channels); frameIn = DoubleArray(channels)
        wet = DoubleArray(ahead * channels)
        minGain = DoubleArray(ahead + 1); minAt = LongArray(ahead + 1)
        limits = DoubleArray(ahead + 1)
        fresh = true
        mix = 0.0
        clear()
    }

    override fun onReset() {
        channels = 0
        mix = 0.0
        wet = DoubleArray(0)
    }

    private fun clear() {
        hpIn.fill(0.0); hpOut.fill(0.0)
        wet.fill(0.0)
        power = 0.0; gainDb = 0.0
        pos = 0; filled = 0
        minHead = 0; minSize = 0; frame = 0
        limit = 1.0; limitPos = 0
        limits.fill(1.0); limitSum = limits.size.toDouble()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val to = level()
        val on = to != RoadNoise.OFF
        val out = replaceOutputBuffer(size)
        if (channels == 0 || (!on && mix == 0.0)) {
            fresh = false
            filled = 0
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (mix == 0.0 && filled == 0) {
            clear()
            threshold = to.thresholdDb; slope = 1 - 1 / to.ratio; boost = to.boostDb
            // A song starting with it on is processed from its first sample.
            if (fresh) { mix = 1.0; filled = ahead }
        }
        fresh = false
        while (inputBuffer.hasRemaining()) {
            for (c in 0 until channels) {
                frameIn[c] = if (isFloat) inputBuffer.getFloat().toDouble() else inputBuffer.getShort() / 32768.0
            }
            if (on) {
                threshold = to.thresholdDb + (threshold - to.thresholdDb) * glideCoef
                slope = (1 - 1 / to.ratio).let { it + (slope - it) * glideCoef }
                boost = to.boostDb + (boost - to.boostDb) * glideCoef
            }
            process(frameIn, out)
            // Fade in only once the look-ahead holds real audio.
            if (filled < ahead) filled++
            else mix = if (on) min(1.0, mix + mixStep) else max(0.0, mix - mixStep)
        }
        if (mix == 0.0 && !on) filled = 0
        out.flip()
    }

    /** The frames still waiting in the look-ahead. */
    override fun onQueueEndOfStream() {
        if (channels == 0 || mix == 0.0) return
        val out = replaceOutputBuffer(ahead * channels * if (isFloat) 4 else 2)
        frameIn.fill(0.0)
        repeat(ahead) { process(frameIn, out) }
        out.flip()
        mix = 0.0
        filled = 0
        fresh = true
    }

    /** Takes one frame in; writes the frame from [ahead] frames ago. */
    private fun process(x: DoubleArray, out: ByteBuffer) {
        // The loudest channel, bass turned down, averaged over a few milliseconds.
        var loudest = 0.0
        for (c in 0 until channels) {
            val y = hpCoef * (hpOut[c] + x[c] - hpIn[c])
            hpIn[c] = x[c]; hpOut[c] = y
            loudest = max(loudest, y * y)
        }
        power = loudest + (power - loudest) * levelCoef
        // * 2: a full-scale sine counts as 0 dB.
        val over = DB_PER_LN_POWER * ln(power * 2 + 1e-12) - threshold
        // A soft knee: turning down starts gently, a little before the threshold.
        val excess = when {
            over <= -KNEE_DB / 2 -> 0.0
            over >= KNEE_DB / 2 -> over
            else -> (over + KNEE_DB / 2).let { it * it / (2 * KNEE_DB) }
        }
        val target = -excess * slope
        gainDb = target + (gainDb - target) * if (target < gainDb) attackCoef else releaseCoef
        val gain = exp((gainDb + boost) * LN_PER_DB)

        // The gain this frame needs to stay under the ceiling, and the lowest of those waiting.
        var peak = 0.0
        for (c in 0 until channels) peak = max(peak, abs(x[c] * gain))
        val need = if (peak > CEILING) CEILING / peak else 1.0
        val cap = minGain.size
        while (minSize > 0 && minGain[(minHead + minSize - 1) % cap] >= need) minSize--
        if (minSize > 0 && minAt[minHead] < frame - ahead) { minHead = (minHead + 1) % cap; minSize-- }
        val tail = (minHead + minSize) % cap
        minGain[tail] = need; minAt[tail] = frame; minSize++
        frame++
        limit = min(minGain[minHead], 1 + (limit - 1) * limitRelease)
        limitSum += limit - limits[limitPos]
        limits[limitPos] = limit
        limitPos = if (limitPos + 1 == limits.size) 0 else limitPos + 1
        val limitNow = limitSum / limits.size

        var k = pos * channels
        for (c in 0 until channels) {
            val processed = (wet[k] * limitNow).coerceIn(-CEILING, CEILING)
            write(if (mix >= 1.0) processed else processed * mix + x[c] * (1 - mix), out)
            wet[k] = x[c] * gain
            k++
        }
        pos = if (pos + 1 == ahead) 0 else pos + 1
    }

    private fun write(v: Double, out: ByteBuffer) {
        if (isFloat) out.putFloat(v.toFloat())
        else out.putShort((v * 32768).roundToInt().coerceIn(-32768, 32767).toShort())
    }

    companion object {
        const val LOOK_AHEAD_MS = 5.0
        /** The limiter's ceiling, -1 dB: nothing processed gets louder. */
        val CEILING = 10.0.pow(-1.0 / 20)
        private const val ATTACK_MS = 15.0
        private const val RELEASE_MS = 300.0
        private const val LEVEL_MS = 10.0
        private const val LIMIT_RELEASE_MS = 80.0
        private const val GLIDE_MS = 60.0
        private const val FADE_MS = 60.0
        private const val KNEE_DB = 6.0
        private const val DETECTOR_BASS_HZ = 150.0
        private val LN_PER_DB = ln(10.0) / 20
        private val DB_PER_LN_POWER = 10 / ln(10.0)
    }
}
