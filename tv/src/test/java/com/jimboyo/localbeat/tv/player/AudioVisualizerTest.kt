package com.jimboyo.localbeat.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class AudioVisualizerTest {
    @Test
    fun analyzerDetectsSineToneInExpectedBand() {
        val analyzer = AudioAnalyzer()
        analyzer.configure(44_100)
        analyzer.active = true

        // Feed a 200 Hz bass sine wave.
        for (i in 0 until AudioAnalyzer.FFT_SIZE) {
            val s = (0.8 * sin(2.0 * PI * 200.0 * i / 44_100.0)).toFloat()
            analyzer.pushMonoSample(s)
        }
        analyzer.markUpdated()

        val bands = FloatArray(AudioAnalyzer.BAND_COUNT)
        val wave = FloatArray(AudioAnalyzer.WAVE_POINTS)
        val energy = analyzer.analyze(bands, wave)

        assertTrue("Bass energy should be strong for 200 Hz tone (got ${energy.bass})", energy.bass > 0.35f)
        assertTrue("Bass should exceed treble for 200 Hz tone", energy.bass > energy.treble + 0.25f)
        assertTrue("RMS should reflect sine amplitude", energy.rms > 0.4f)
    }

    @Test
    fun analyzerReturnsSilenceWhenStale() {
        val analyzer = AudioAnalyzer()
        analyzer.configure(44_100)
        val bands = FloatArray(AudioAnalyzer.BAND_COUNT) { 1f }
        val wave = FloatArray(AudioAnalyzer.WAVE_POINTS) { 1f }

        val energy = analyzer.analyze(bands, wave, nowNs = 1_000_000_000L)
        assertEquals(0f, energy.rms, 1e-6f)
        assertTrue(bands.all { it == 0f })
        assertTrue(wave.all { it == 0f })
    }

    @Test
    fun visualizerModeCyclesForwardAndBackward() {
        assertEquals(VisualizerMode.PRISM_WAVE, VisualizerMode.PRISM_BARS.next())
        assertEquals(VisualizerMode.RADIAL_PULSE, VisualizerMode.PRISM_WAVE.next())
        assertEquals(VisualizerMode.PRISM_BARS, VisualizerMode.RADIAL_PULSE.next())
        assertEquals(VisualizerMode.RADIAL_PULSE, VisualizerMode.PRISM_BARS.previous())
    }
}
