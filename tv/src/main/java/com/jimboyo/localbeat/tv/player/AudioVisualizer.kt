package com.jimboyo.localbeat.tv.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class VisualizerMode(val label: String) {
    PRISM_BARS("Prism Bars"),
    PRISM_WAVE("Prism Wave"),
    RADIAL_PULSE("Radial Pulse");

    fun next(): VisualizerMode = entries[(ordinal + 1) % entries.size]
    fun previous(): VisualizerMode = entries[(ordinal - 1 + entries.size) % entries.size]

    companion object {
        fun fromName(name: String?): VisualizerMode =
            entries.firstOrNull { it.name == name } ?: PRISM_BARS
    }
}

data class AudioEnergy(
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
    val rms: Float = 0f,
)

/**
 * Lightweight, allocation-free PCM tap + 512-point radix-2 FFT analyzer for TV visualizers.
 *
 * The audio thread writes mono samples into a circular buffer only while [active] is true,
 * and the UI thread calls [analyze] at ~30 fps to compute 32 log-spaced spectrum bands,
 * a 128-point waveform, and bass/mid/treble energy.
 */
class AudioAnalyzer {
    @Volatile
    var active: Boolean = false

    @Volatile
    private var sampleRate: Int = 44_100

    private val ring = FloatArray(FFT_SIZE)
    @Volatile
    private var writePos: Int = 0
    @Volatile
    private var lastWriteNs: Long = 0L

    // Scratch buffers owned by the UI/reader thread (no per-frame allocations).
    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val mag = FloatArray(FFT_SIZE / 2)

    fun configure(sr: Int) {
        sampleRate = sr.coerceAtLeast(8_000)
        reset()
    }

    fun reset() {
        ring.fill(0f)
        writePos = 0
        lastWriteNs = 0L
    }

    fun pushMonoSample(s: Float) {
        val pos = writePos
        ring[pos] = s
        writePos = (pos + 1) and FFT_MASK
    }

    fun markUpdated() {
        lastWriteNs = System.nanoTime()
    }

    /**
     * Reads the latest 512 samples and fills [outBands] (length [BAND_COUNT], 0f..1f)
     * and [outWave] (length [WAVE_POINTS], -1f..1f). Returns band energy summary.
     */
    fun analyze(outBands: FloatArray, outWave: FloatArray, nowNs: Long = System.nanoTime()): AudioEnergy {
        // If audio hasn't arrived in > 250 ms (paused/idle), return silence cleanly.
        val stale = lastWriteNs == 0L || (nowNs - lastWriteNs) > 250_000_000L
        if (stale) {
            outBands.fill(0f)
            outWave.fill(0f)
            return AudioEnergy()
        }

        val head = writePos
        var sumSq = 0.0
        for (i in 0 until FFT_SIZE) {
            val s = ring[(head + i) and FFT_MASK]
            sumSq += s * s
            real[i] = s * HANN[i]
            imag[i] = 0f
        }

        // Downsample latest 512 samples -> 128 waveform points.
        val waveStep = FFT_SIZE / outWave.size.coerceAtLeast(1)
        for (i in outWave.indices) {
            val idx = (head + i * waveStep) and FFT_MASK
            outWave[i] = ring[idx].coerceIn(-1f, 1f)
        }

        fft512(real, imag)

        val half = FFT_SIZE / 2
        val norm = 2f / FFT_SIZE
        for (k in 0 until half) {
            val re = real[k]
            val im = imag[k]
            mag[k] = sqrt(re * re + im * im) * norm
        }

        // Map bins 1..255 logarithmically across 32 musical bands (~45 Hz to ~16 kHz).
        val nyquist = sampleRate * 0.5f
        val minHz = 45f
        val maxHz = nyquist.coerceAtMost(16_000f)
        val bands = outBands.size
        val logRatio = ln((maxHz / minHz).toDouble())

        for (b in 0 until bands) {
            val f0 = (minHz * kotlin.math.exp(logRatio * b / bands)).toFloat()
            val f1 = (minHz * kotlin.math.exp(logRatio * (b + 1) / bands)).toFloat()
            val bin0 = ((f0 / nyquist) * half).toInt().coerceIn(1, half - 1)
            val bin1 = ((f1 / nyquist) * half).toInt().coerceIn(bin0, half - 1)
            var peak = 0f
            for (k in bin0..bin1) {
                if (mag[k] > peak) peak = mag[k]
            }
            // Convert linear magnitude to perceptual dB scale (-56 dB .. -4 dB -> 0f..1f)
            // with gentle high-frequency tilt so treble stays lively on modern masters.
            val db = if (peak > 1e-6f) 20f * log10(peak) else -96f
            val tilt = (b.toFloat() / bands) * 8f
            val scaled = ((db + 56f + tilt) / 52f).coerceIn(0f, 1f)
            outBands[b] = scaled.pow(1.15f)
        }

        val bass = averageRange(outBands, 0, (bands / 5).coerceAtLeast(1))
        val mid = averageRange(outBands, (bands / 5).coerceAtLeast(1), (bands * 3 / 5).coerceAtLeast(2))
        val treble = averageRange(outBands, (bands * 3 / 5).coerceAtLeast(2), bands)
        val rms = sqrt((sumSq / FFT_SIZE)).toFloat().coerceIn(0f, 1f)
        return AudioEnergy(bass = bass, mid = mid, treble = treble, rms = rms)
    }

    private fun averageRange(arr: FloatArray, from: Int, to: Int): Float {
        if (to <= from) return 0f
        var sum = 0f
        for (i in from until to) sum += arr[i]
        return (sum / (to - from)).coerceIn(0f, 1f)
    }

    companion object {
        const val FFT_SIZE = 512
        const val FFT_MASK = FFT_SIZE - 1
        const val BAND_COUNT = 32
        const val WAVE_POINTS = 128

        private val HANN = FloatArray(FFT_SIZE) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
        }

        private val BIT_REV = IntArray(FFT_SIZE).apply {
            val bits = 9 // log2(512)
            for (i in 0 until FFT_SIZE) {
                var x = i
                var r = 0
                for (b in 0 until bits) {
                    r = (r shl 1) or (x and 1)
                    x = x ushr 1
                }
                this[i] = r
            }
        }

        /** In-place iterative radix-2 Cooley-Tukey FFT (N = 512). */
        internal fun fft512(re: FloatArray, im: FloatArray) {
            for (i in 0 until FFT_SIZE) {
                val j = BIT_REV[i]
                if (j > i) {
                    val tr = re[i]; re[i] = re[j]; re[j] = tr
                    val ti = im[i]; im[i] = im[j]; im[j] = ti
                }
            }
            var size = 2
            while (size <= FFT_SIZE) {
                val half = size ushr 1
                val step = -2.0 * PI / size
                val wStepRe = cos(step).toFloat()
                val wStepIm = sin(step).toFloat()
                var start = 0
                while (start < FFT_SIZE) {
                    var wRe = 1f
                    var wIm = 0f
                    for (k in 0 until half) {
                        val even = start + k
                        val odd = even + half
                        val tRe = wRe * re[odd] - wIm * im[odd]
                        val tIm = wRe * im[odd] + wIm * re[odd]
                        re[odd] = re[even] - tRe
                        im[odd] = im[even] - tIm
                        re[even] += tRe
                        im[even] += tIm
                        val nextWRe = wRe * wStepRe - wIm * wStepIm
                        wIm = wRe * wStepIm + wIm * wStepRe
                        wRe = nextWRe
                    }
                    start += size
                }
                size = size shl 1
            }
        }
    }
}

/**
 * Pass-through Media3 [BaseAudioProcessor] that taps decoded PCM into [AudioAnalyzer]
 * without altering the audio stream.
 */
@UnstableApi
class VisualizerProcessor(private val analyzer: AudioAnalyzer) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        analyzer.configure(inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    @Deprecated("Overrides deprecated BaseAudioProcessor.onFlush")
    override fun onFlush() {
        analyzer.reset()
    }

    override fun onReset() {
        analyzer.reset()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return

        if (analyzer.active) {
            val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
            val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            val bytesPerSample = if (isFloat) 4 else 2
            val frameBytes = channels * bytesPerSample
            val startPos = inputBuffer.position()
            val limit = inputBuffer.limit()
            // Sample every frame (or stride if a huge buffer arrives) cleanly without allocating.
            var pos = startPos
            while (pos + frameBytes <= limit) {
                val mono = if (isFloat) {
                    if (channels >= 2) {
                        0.5f * (inputBuffer.getFloat(pos) + inputBuffer.getFloat(pos + 4))
                    } else {
                        inputBuffer.getFloat(pos)
                    }
                } else {
                    if (channels >= 2) {
                        (inputBuffer.getShort(pos) + inputBuffer.getShort(pos + 2)) * (0.5f / 32768f)
                    } else {
                        inputBuffer.getShort(pos) / 32768f
                    }
                }
                analyzer.pushMonoSample(mono)
                pos += frameBytes
            }
            analyzer.markUpdated()
        }

        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }
}
