package com.jimboyo.localbeat

import com.jimboyo.localbeat.playback.StreamFormat.FLAC
import com.jimboyo.localbeat.playback.StreamFormat.OPUS
import com.jimboyo.localbeat.playback.StreamNetwork
import com.jimboyo.localbeat.playback.StreamOutput
import com.jimboyo.localbeat.playback.formatToLoad
import com.jimboyo.localbeat.playback.streamFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamQualityTest {
    private val wifi = StreamNetwork()
    private val mobile = StreamNetwork(metered = true)
    private val benefits = listOf(StreamOutput.WIRED, StreamOutput.ANDROID_AUTO)

    @Test
    fun flacOnWifiWhereItCanBeHeard() {
        for (o in benefits) for (setting in listOf(true, false)) assertEquals(FLAC, streamFormat(true, o, wifi, setting))
    }

    @Test
    fun bluetoothAndSpeakerAlwaysOpus() {
        for (n in listOf(wifi, mobile)) assertEquals(OPUS, streamFormat(true, StreamOutput.OTHER, n, true))
    }

    @Test
    fun mobileDataOnlyWhenAllowed() {
        for (o in benefits) {
            assertEquals(OPUS, streamFormat(true, o, mobile, false))
            assertEquals(FLAC, streamFormat(true, o, mobile, true))
        }
    }

    @Test
    fun neverRoamingNorOnMeteredWithDataSaver() {
        for (o in benefits) {
            assertEquals(OPUS, streamFormat(true, o, mobile.copy(roaming = true), true))
            assertEquals(OPUS, streamFormat(true, o, mobile.copy(dataSaver = true), true))
            // Data Saver only limits metered networks.
            assertEquals(FLAC, streamFormat(true, o, wifi.copy(dataSaver = true), false))
        }
    }

    @Test
    fun onlyCdRipsHaveFlac() {
        assertEquals(OPUS, streamFormat(false, StreamOutput.WIRED, wifi, true))
    }

    @Test
    fun outOfReachWhatIsOnThePhonePlays() {
        assertEquals(OPUS, formatToLoad(FLAC, outOfReach = true) { it == OPUS })
        assertEquals(FLAC, formatToLoad(OPUS, outOfReach = true) { it == FLAC })
        assertEquals(FLAC, formatToLoad(FLAC, outOfReach = true) { true })
        assertEquals(FLAC, formatToLoad(FLAC, outOfReach = true) { false })
        assertEquals(FLAC, formatToLoad(FLAC, outOfReach = false) { it == OPUS })
    }
}
