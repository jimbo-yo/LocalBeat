package com.jimboyo.localbeat

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.jimboyo.localbeat.audio.RoadNoise
import com.jimboyo.localbeat.audio.RoadNoiseProcessor
import com.jimboyo.localbeat.audio.RoadNoiseState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class RoadNoiseTest {
    private val rate = 44_100

    private fun db(v: Double) = 10.0.pow(v / 20)

    /** Interleaved stereo; the right channel at [right] of the left. */
    private fun stereo(seconds: Double, right: Double = 1.0, f: (t: Double) -> Double): FloatArray {
        val n = (rate * seconds).toInt()
        return FloatArray(n * 2) { i -> (f((i / 2).toDouble() / rate) * if (i % 2 == 0) 1.0 else right).toFloat() }
    }

    private fun sine(freq: Double, levelDb: Double, seconds: Double = 1.0) = stereo(seconds) { t -> db(levelDb) * sin(2 * PI * freq * t) }

    private fun bytes(samples: FloatArray, float: Boolean): ByteBuffer {
        val b = ByteBuffer.allocateDirect(samples.size * if (float) 4 else 2).order(ByteOrder.nativeOrder())
        for (s in samples) if (float) b.putFloat(s) else b.putShort((s * 32767).toInt().toShort())
        b.flip()
        return b
    }

    /** Plays [samples] in 10 ms buffers; [level] says what's chosen at each one. */
    private fun run(samples: FloatArray, float: Boolean = true, end: Boolean = false, sampleRate: Int = rate, level: (buffer: Int) -> RoadNoise): FloatArray {
        var now = 0
        val p = RoadNoiseProcessor { level(now) }
        p.configure(AudioProcessor.AudioFormat(sampleRate, 2, if (float) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT))
        p.flush()
        val out = ArrayList<Float>(samples.size)
        fun take() {
            val o = p.output
            while (o.hasRemaining()) out.add(if (float) o.getFloat() else o.getShort() / 32768f)
        }
        val chunk = 882
        for (i in samples.indices step chunk) {
            now = i / chunk
            p.queueInput(bytes(samples.copyOfRange(i, minOf(samples.size, i + chunk)), float))
            take()
        }
        if (end) { p.queueEndOfStream(); take(); assertTrue(p.isEnded) }
        return out.toFloatArray()
    }

    /** RMS in dB, a full-scale sine being 0, over the second half. */
    private fun levelDb(s: FloatArray): Double {
        var sum = 0.0
        for (i in s.size / 2 until s.size) sum += s[i].toDouble() * s[i]
        return 10 * log10(2 * sum / (s.size - s.size / 2))
    }

    private fun peak(s: FloatArray) = s.maxOf { abs(it) }.toDouble()

    @Test
    fun offLeavesAudioUntouched() {
        val samples = sine(1000.0, -3.0)
        for (float in listOf(true, false)) {
            val p = RoadNoiseProcessor { RoadNoise.OFF }
            p.configure(AudioProcessor.AudioFormat(rate, 2, if (float) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT))
            p.flush()
            val input = bytes(samples, float)
            val before = ByteArray(input.remaining()).also { input.duplicate().get(it) }
            p.queueInput(input)
            val out = p.output
            assertArrayEquals(before, ByteArray(out.remaining()).also { out.get(it) })
        }
    }

    @Test
    fun quietIsRaisedAndLoudHeld() {
        for (l in listOf(RoadNoise.LOW, RoadNoise.HIGH)) {
            assertEquals("quiet, $l", -45 + l.boostDb, levelDb(run(sine(1000.0, -45.0, 2.0)) { l }), 0.5)
            val loud = l.thresholdDb + (-6 - l.thresholdDb) / l.ratio + l.boostDb
            assertEquals("loud, $l", loud, levelDb(run(sine(1000.0, -6.0, 2.0)) { l }), 0.7)
        }
    }

    @Test
    fun neverOverTheCeiling() {
        // Silence, then full-scale bursts: the compressor is still wide open when each one hits.
        val bursts = stereo(3.0) { t -> if (t % 0.5 < 0.25) db(-50.0) * sin(2 * PI * 440 * t) else sin(2 * PI * 3000 * t) }
        // Full-scale bass, which the level detector mostly ignores.
        val bass = sine(40.0, 0.0)
        val clicks = stereo(1.0) { t -> if ((t * rate).toInt() % 5000 == 0) 1.0 else 0.0 }
        for (s in listOf(bursts, bass, clicks)) for (float in listOf(true, false)) for (l in listOf(RoadNoise.LOW, RoadNoise.HIGH)) {
            assertTrue(peak(run(s, float) { l }) <= RoadNoiseProcessor.CEILING + 1.0 / 32768)
        }
        // The limiter turns down smoothly before the cut-off that backs it up is needed.
        assertTrue(peak(run(bursts) { RoadNoise.HIGH }) > RoadNoiseProcessor.CEILING * 0.9)
    }

    @Test
    fun bothChannelsGetTheSameGain() {
        val s = stereo(2.0, right = 0.25) { t -> (0.1 + 0.9 * abs(sin(2 * PI * t))) * sin(2 * PI * 700 * t) }
        val out = run(s) { RoadNoise.HIGH }
        for (i in out.indices step 2) assertEquals(out[i] * 0.25, out[i + 1].toDouble(), 1e-5)
    }

    @Test
    fun sixteenBitAndFloatAgree() {
        val s = stereo(2.0) { t -> (0.05 + 0.9 * abs(sin(2 * PI * t))) * sin(2 * PI * 700 * t) }
        val a = run(s, float = true) { RoadNoise.HIGH }
        val b = run(s, float = false) { RoadNoise.HIGH }
        assertEquals(a.size, b.size)
        for (i in a.indices) assertEquals(a[i], b[i], 0.0005f)
    }

    @Test
    fun bassDoesNotDuckEverything() {
        val turnedDown = { f: Double -> -12 + RoadNoise.HIGH.boostDb - levelDb(run(sine(f, -12.0, 2.0)) { RoadNoise.HIGH }) }
        assertTrue(turnedDown(50.0) < turnedDown(1000.0) - 4)
    }

    @Test
    fun switchingLevelsMakesNoClicks() {
        // A click is a jump between two samples bigger than the tone itself makes.
        val s = sine(200.0, -12.0, 4.0)
        val levels = listOf(RoadNoise.OFF, RoadNoise.LOW, RoadNoise.HIGH, RoadNoise.OFF, RoadNoise.HIGH, RoadNoise.LOW, RoadNoise.OFF)
        val out = run(s) { b -> levels[(b / 50).coerceAtMost(levels.lastIndex)] }
        assertEquals(s.size, out.size)
        fun step(x: FloatArray) = (2 until x.size).maxOf { abs(x[it] - x[it - 2]) }
        val loudest = db(-12 + RoadNoise.HIGH.boostDb)
        assertTrue("${step(out)}", step(out) < loudest * 2 * PI * 200 / rate * 1.1)
        // Off again: the very same samples as went in.
        for (i in out.size - 44_100 until out.size) assertEquals(s[i], out[i], 0f)
    }

    @Test
    fun theEndOfASongIsNotCutOff() {
        val s = sine(1000.0, -45.0)
        val out = run(s, end = true) { RoadNoise.HIGH }
        val wait = out.size - s.size
        assertEquals((RoadNoiseProcessor.LOOK_AHEAD_MS * rate / 1000).toInt() * 2, wait)
        // The last sample of the song comes out last, raised.
        assertEquals(s[s.size - 2] * db(RoadNoise.HIGH.boostDb), out[out.size - 2].toDouble(), 0.001)
    }

    @Test
    fun anySampleRate() {
        for (r in listOf(8_000, 48_000, 96_000, 192_000)) {
            val s = FloatArray(r * 2) { i -> (db(-45.0) * sin(2 * PI * 1000 * (i / 2) / r)).toFloat() }
            assertEquals(-45 + RoadNoise.HIGH.boostDb, levelDb(run(s, sampleRate = r) { RoadNoise.HIGH }), 0.5)
        }
    }

    @Test
    fun androidAutoTurnsItOnAndOffAgain() {
        val auto = RoadNoiseState(auto = true)
        val driving = auto.inCar(true)
        assertEquals(RoadNoise.HIGH, driving.level)
        assertEquals(auto, driving.inCar(false))
        // The level used last, also when changed during the drive.
        assertEquals(RoadNoise.LOW, driving.choose(RoadNoise.LOW).inCar(false).inCar(true).level)
        // Turned off during the drive: stays off.
        assertEquals(RoadNoise.OFF, driving.choose(RoadNoise.OFF).inCar(false).level)
        // Turned on by the user: Android Auto leaves it alone.
        val own = auto.choose(RoadNoise.LOW)
        assertEquals(own, own.inCar(true).inCar(false))
        // Not asked to: nothing happens.
        assertEquals(RoadNoiseState(), RoadNoiseState().inCar(true))
    }
}
