package com.jimboyo.localbeat.tv.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Dolby Pro Logic II (Music) surround ambience enhancer for stereo PCM output
 * (e.g. Fire TV -> TOSLINK -> DPL II receiver).
 *
 * Leaves the source files untouched and operates live in ExoPlayer's audio sink.
 */
enum class SurroundMode(
    val label: String,
    /** Dry front stage Mid (center) gain. */
    val dryMidGain: Double,
    /** Dry front stage Side (L-R) gain (>1.0 widens the stage & feeds DPL II rears). */
    val drySideGain: Double,
    /** Delayed/diffused DPL II surround matrix gain. */
    val wetGain: Double,
    /** Feedback amount in the rear hall diffuser (0 = pure early reflections, >0 = hall tail). */
    val hallFeedback: Double,
    /** Fraction of band-limited Mid mixed into the delayed rear hall tank (0 in Subtle). */
    val hallMidFeed: Double,
) {
    OFF("Surround: Off", 1.0, 1.0, 0.0, 0.0, 0.0),
    SUBTLE("Surround: Subtle", 0.88, 1.35, 0.55, 0.18, 0.0),
    HALL("Surround: Hall", 0.80, 1.55, 0.85, 0.42, 0.20);

    fun next(): SurroundMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): SurroundMode =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

/**
 * Pure-Kotlin stereo DSP core for Dolby Pro Logic II rear-ambience matrixing.
 *
 * Signal flow for stereo `(L, R)`:
 * 1. Decompose into Mid `M = 0.5 * (L + R)` and Side `S = 0.5 * (L - R)`.
 * 2. Shape dry front stage (`M * dryMidGain`, `S * drySideGain`) so DPL II Music
 *    opens up the front width and steers stereo instruments cleanly outward.
 * 3. Extract band-limited rear feed (`160 Hz - 9 kHz` Butterworth HPF + LPF) from
 *    full-scale stereo difference `(L - R)` (plus a touch of `M` in Hall mode so even
 *    narrow mixes bloom into the rear hall).
 * 4. Feed two decorrelated stereo surround tanks (`Ls` @ 21 ms, `Rs` @ 31 ms) with
 *    gentle damped feedback and two-stage all-pass phase-shift networks.
 * 5. Matrix `Ls` and `Rs` back into `(Lt, Rt)` with Dolby Pro Logic II directional
 *    weights (`+0.866 / -0.50` for Left Surround, `-0.50 / +0.866` for Right Surround).
 */
class ProLogicDsp(sampleRate: Int) {
    private val sr = sampleRate.coerceAtLeast(8_000)

    // Band-pass filters on the surround ambience feed.
    private val hpfL = Biquad.highPass(HPF_HZ, sr)
    private val lpfL = Biquad.lowPass(LPF_HZ, sr)
    private val hpfR = Biquad.highPass(HPF_HZ, sr)
    private val lpfR = Biquad.lowPass(LPF_HZ, sr)

    // Distinct hall delay lines for Left Surround (~21 ms) and Right Surround (~31 ms).
    private val delayL = DoubleArray(((sr * DELAY_LS_MS) / 1000.0).toInt().coerceAtLeast(1))
    private val delayR = DoubleArray(((sr * DELAY_RS_MS) / 1000.0).toInt().coerceAtLeast(1))
    private var idxL = 0
    private var idxR = 0

    // One-pole low-pass damping inside the hall feedback loop (~4.5 kHz) so tails sound warm.
    private val dampAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * 4_500.0 / sr)).coerceIn(0.05, 0.95)
    private var dampL = 0.0
    private var dampR = 0.0

    // Two-stage all-pass networks with different poles to decorrelate Ls and Rs
    // and introduce ~90° phase shift relative to the dry front signal.
    private val apL1 = AllPass(0.62)
    private val apL2 = AllPass(-0.48)
    private val apR1 = AllPass(-0.58)
    private val apR2 = AllPass(0.51)

    fun reset() {
        hpfL.reset()
        lpfL.reset()
        hpfR.reset()
        lpfR.reset()
        delayL.fill(0.0)
        delayR.fill(0.0)
        idxL = 0
        idxR = 0
        dampL = 0.0
        dampR = 0.0
        apL1.reset()
        apL2.reset()
        apR1.reset()
        apR2.reset()
    }

    /**
     * Processes one stereo sample pair `(l, r)` in-place into `out[0]` (Lt) and `out[1]` (Rt).
     */
    fun processFrame(l: Double, r: Double, mode: SurroundMode, out: DoubleArray) {
        if (mode == SurroundMode.OFF) {
            out[0] = l
            out[1] = r
            return
        }

        val mid = 0.5 * (l + r)
        val side = 0.5 * (l - r)

        // Dry front stage with gentle Mid/Side widening.
        val dryM = mid * mode.dryMidGain
        val dryS = side * mode.drySideGain
        val dryL = dryM + dryS
        val dryR = dryM - dryS

        // Full-scale stereo difference (L - R = 2 * side) keeps Subtle 100% free of
        // centered-vocal bleed; Hall adds a small band-limited Mid feed for true hall bloom.
        val feedL = lpfL.process(hpfL.process((l - r) + mid * mode.hallMidFeed))
        val feedR = lpfR.process(hpfR.process((r - l) + mid * mode.hallMidFeed))

        val delayedL = delayL[idxL]
        dampL += dampAlpha * (delayedL - dampL)
        delayL[idxL] = feedL + dampL * mode.hallFeedback
        idxL = if (idxL + 1 == delayL.size) 0 else idxL + 1

        val delayedR = delayR[idxR]
        dampR += dampAlpha * (delayedR - dampR)
        delayR[idxR] = feedR + dampR * mode.hallFeedback
        idxR = if (idxR + 1 == delayR.size) 0 else idxR + 1

        val ls = apL2.process(apL1.process(delayedL))
        val rs = apR2.process(apR1.process(delayedR))

        // Dolby Pro Logic II directional matrix:
        //   Lt += +0.866 * Ls - 0.50 * Rs
        //   Rt += -0.50  * Ls + 0.866 * Rs
        val wetL = DPL2_MAJOR * ls - DPL2_MINOR * rs
        val wetR = -DPL2_MINOR * ls + DPL2_MAJOR * rs

        out[0] = softLimit(dryL + wetL * mode.wetGain)
        out[1] = softLimit(dryR + wetR * mode.wetGain)
    }

    private fun softLimit(x: Double): Double {
        // Transparent below ±0.90; smooth knee above so hot CD masters never hard-clip.
        val a = abs(x)
        if (a <= 0.90) return x
        val sign = if (x < 0.0) -1.0 else 1.0
        return sign * (0.90 + 0.10 * tanh((a - 0.90) / 0.10))
    }

    private class AllPass(private val g: Double) {
        private var z = 0.0
        fun reset() { z = 0.0 }
        fun process(x: Double): Double {
            val y = -g * x + z
            z = x + g * y
            return y
        }
    }

    private class Biquad(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double,
    ) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun reset() {
            z1 = 0.0
            z2 = 0.0
        }

        fun process(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        companion object {
            private val BUTTERWORTH_Q = 1.0 / sqrt(2.0)

            fun highPass(freqHz: Double, sampleRate: Int): Biquad {
                val w0 = 2.0 * PI * (freqHz / sampleRate).coerceIn(0.0001, 0.45)
                val cosW = cos(w0)
                val alpha = sin(w0) / (2.0 * BUTTERWORTH_Q)
                val a0 = 1.0 + alpha
                return Biquad(
                    b0 = ((1.0 + cosW) * 0.5) / a0,
                    b1 = -(1.0 + cosW) / a0,
                    b2 = ((1.0 + cosW) * 0.5) / a0,
                    a1 = (-2.0 * cosW) / a0,
                    a2 = (1.0 - alpha) / a0,
                )
            }

            fun lowPass(freqHz: Double, sampleRate: Int): Biquad {
                val w0 = 2.0 * PI * (freqHz / sampleRate).coerceIn(0.0001, 0.45)
                val cosW = cos(w0)
                val alpha = sin(w0) / (2.0 * BUTTERWORTH_Q)
                val a0 = 1.0 + alpha
                return Biquad(
                    b0 = ((1.0 - cosW) * 0.5) / a0,
                    b1 = (1.0 - cosW) / a0,
                    b2 = ((1.0 - cosW) * 0.5) / a0,
                    a1 = (-2.0 * cosW) / a0,
                    a2 = (1.0 - alpha) / a0,
                )
            }
        }
    }

    companion object {
        const val HPF_HZ = 160.0
        const val LPF_HZ = 9_000.0
        const val DELAY_LS_MS = 21.0
        const val DELAY_RS_MS = 31.0
        private const val DPL2_MAJOR = 0.8660254037844386 // cos(30°)
        private const val DPL2_MINOR = 0.5                // sin(30°)
    }
}

/**
 * Media3 [BaseAudioProcessor] running [ProLogicDsp] on decoded stereo PCM.
 * Reads [mode] per buffer so switching Off / Subtle / Hall takes effect live.
 */
@UnstableApi
class ProLogicProcessor(private val mode: () -> SurroundMode) : BaseAudioProcessor() {
    private var dsp: ProLogicDsp? = null
    private var lastMode: SurroundMode = SurroundMode.OFF
    private val frameOut = DoubleArray(2)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        Log.i(TAG, "ProLogic configured: ${inputAudioFormat.sampleRate} Hz, ${inputAudioFormat.channelCount} ch, enc=${inputAudioFormat.encoding}")
        return inputAudioFormat
    }

    @Deprecated("Overrides deprecated BaseAudioProcessor.onFlush")
    override fun onFlush() {
        dsp = if (inputAudioFormat.channelCount == 2 && inputAudioFormat.sampleRate > 0) {
            ProLogicDsp(inputAudioFormat.sampleRate)
        } else {
            null
        }
        lastMode = SurroundMode.OFF
    }

    override fun onReset() {
        dsp = null
        lastMode = SurroundMode.OFF
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val cur = mode()
        val processor = dsp
        val out = replaceOutputBuffer(size)

        if (cur == SurroundMode.OFF || processor == null) {
            if (lastMode != SurroundMode.OFF) {
                Log.i(TAG, "ProLogic -> OFF")
                processor?.reset()
                lastMode = SurroundMode.OFF
            }
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (cur != lastMode) {
            Log.i(TAG, "ProLogic -> $cur")
            if (lastMode == SurroundMode.OFF) processor.reset()
            lastMode = cur
        }

        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (isFloat) {
            while (inputBuffer.remaining() >= 8) {
                val l = inputBuffer.getFloat().toDouble()
                val r = inputBuffer.getFloat().toDouble()
                processor.processFrame(l, r, cur, frameOut)
                out.putFloat(frameOut[0].toFloat())
                out.putFloat(frameOut[1].toFloat())
            }
        } else {
            while (inputBuffer.remaining() >= 4) {
                val l = inputBuffer.getShort() / 32768.0
                val r = inputBuffer.getShort() / 32768.0
                processor.processFrame(l, r, cur, frameOut)
                out.putShort((frameOut[0] * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                out.putShort((frameOut[1] * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
    }

    private companion object {
        const val TAG = "LocalBeatTv"
    }
}
