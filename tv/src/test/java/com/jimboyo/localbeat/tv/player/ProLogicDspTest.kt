package com.jimboyo.localbeat.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class ProLogicDspTest {

    @Test
    fun offModeIsExactBypass() {
        val dsp = ProLogicDsp(44_100)
        val out = DoubleArray(2)
        dsp.processFrame(0.42, -0.73, SurroundMode.OFF, out)
        assertEquals(0.42, out[0], 0.0)
        assertEquals(-0.73, out[1], 0.0)
    }

    @Test
    fun monoCenterSignalHasZeroSurroundBleed() {
        val sr = 44_100
        val dsp = ProLogicDsp(sr)
        val out = DoubleArray(2)
        for (n in 0 until 4_000) {
            val s = 0.6 * sin(2.0 * PI * 440.0 * n / sr)
            dsp.processFrame(s, s, SurroundMode.HALL, out)
            assertEquals("Centered vocal/bass must stay mono (no rear echo)", out[0], out[1], 1e-12)
        }
    }

    @Test
    fun stereoSideSignalProducesDelayedHallAmbience() {
        val sr = 48_000
        val dsp = ProLogicDsp(sr)
        val out = DoubleArray(2)
        // Feed a 5 ms burst of pure stereo difference (1 kHz) then silence for 40 ms.
        val burstLen = (sr * 0.005).toInt()
        val total = (sr * 0.045).toInt()
        var lateEnergy = 0.0
        for (n in 0 until total) {
            val x = if (n < burstLen) 0.5 * sin(2.0 * PI * 1_000.0 * n / sr) else 0.0
            dsp.processFrame(x, -x, SurroundMode.HALL, out)
            // After 16 ms, dry input is 0, so any energy is the delayed DPL II rear matrix.
            if (n >= (sr * 0.016).toInt()) {
                lateEnergy += out[0] * out[0] + out[1] * out[1]
            }
        }
        assertTrue("Expected delayed DPL II surround tail, got energy=$lateEnergy", lateEnergy > 0.5)
    }

    @Test
    fun highPassAttenuatesSubBassRelativeToMidband() {
        fun tailRms(freqHz: Double): Double {
            val sr = 48_000
            val dsp = ProLogicDsp(sr)
            val out = DoubleArray(2)
            val total = sr / 2 // 0.5 s
            val measureFrom = sr / 4
            var sumSq = 0.0
            var count = 0
            for (n in 0 until total) {
                val x = 0.5 * sin(2.0 * PI * freqHz * n / sr)
                dsp.processFrame(x, -x, SurroundMode.HALL, out)
                // Subtract the dry component to isolate the wet surround matrix.
                val wetL = out[0] - x * SurroundMode.HALL.dryGain
                val wetR = out[1] - (-x) * SurroundMode.HALL.dryGain
                if (n >= measureFrom) {
                    sumSq += wetL * wetL + wetR * wetR
                    count++
                }
            }
            return sqrt(sumSq / count)
        }

        val bassRms = tailRms(40.0)
        val midRms = tailRms(1_000.0)
        assertTrue(
            "40 Hz sub-bass ($bassRms) should be strongly attenuated vs 1 kHz midband ($midRms)",
            bassRms < midRms * 0.15,
        )
    }

    @Test
    fun softLimiterPreventsClippingOnHotSignal() {
        val sr = 44_100
        val dsp = ProLogicDsp(sr)
        val out = DoubleArray(2)
        for (n in 0 until 4_000) {
            val l = sin(2.0 * PI * 1_000.0 * n / sr)
            val r = -l
            dsp.processFrame(l, r, SurroundMode.HALL, out)
            assertTrue("Left clipped: ${out[0]}", abs(out[0]) <= 1.0)
            assertTrue("Right clipped: ${out[1]}", abs(out[1]) <= 1.0)
        }
    }

    @Test
    fun surroundModeCyclesAndParsesSafely() {
        assertEquals(SurroundMode.SUBTLE, SurroundMode.OFF.next())
        assertEquals(SurroundMode.HALL, SurroundMode.SUBTLE.next())
        assertEquals(SurroundMode.OFF, SurroundMode.HALL.next())
        assertEquals(SurroundMode.HALL, SurroundMode.fromName("HALL"))
        assertEquals(SurroundMode.OFF, SurroundMode.fromName(null))
        assertEquals(SurroundMode.OFF, SurroundMode.fromName("UNKNOWN"))
    }
}
