package com.jimboyo.localbeat.tv.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvCoreTest {
    @Test
    fun lanAddressAcceptsPrivateHostsAndRefusesPublic() {
        assertEquals("http://192.168.50.143:4533", LanAddress.requirePrivate("192.168.50.143:4533/"))
        assertEquals("http://10.0.0.5:4533", LanAddress.requirePrivate("http://10.0.0.5:4533"))
        assertEquals("https://music.local:4533", LanAddress.requirePrivate("https://music.local:4533"))
        assertEquals("http://172.16.1.2:4533", LanAddress.requirePrivate("172.16.1.2:4533"))
        assertEquals("http://musicbox:4533", LanAddress.requirePrivate("musicbox:4533"))

        assertFalse(LanAddress.isPrivateHost("example.com"))
        assertFalse(LanAddress.isPrivateHost("8.8.8.8"))
        assertFalse(LanAddress.isPrivateHost("172.32.0.1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun lanAddressThrowsOnPublicDomain() {
        LanAddress.requirePrivate("https://music.example.com")
    }

    @Test
    fun subsonicStreamsOriginalFilesAndSkipsDrm() {
        val sub = TvSubsonic("192.168.50.143:4533", "tv", "secret")
        val stream = sub.streamUrl("song-1")
        assertTrue(stream.startsWith("http://192.168.50.143:4533/rest/stream?id=song-1&"))
        assertFalse("Must never transcode to opus", stream.contains("format=opus"))
        assertFalse("Must never limit bitrate", stream.contains("maxBitRate"))

        val tracks = TvSubsonic.toTracks(
            serverKey = sub.serverKey,
            albums = listOf(JSONObject("""{"id":"a1","artist":"Miles Davis","year":1959}""")),
            songs = listOf(
                JSONObject("""{"id":"s1","albumId":"a1","title":"So What","artist":"Miles Davis","album":"Kind of Blue","duration":562,"suffix":"flac","created":"2026-11-08T21:37:01.123Z"}"""),
                JSONObject("""{"id":"s2","albumId":"a1","title":"DRM Track","artist":"Miles Davis","album":"Kind of Blue","duration":100,"suffix":"m4p"}"""),
                JSONObject("""{"id":"s3","albumId":"a1","title":"Old MP3","artist":"Miles Davis","album":"Kind of Blue","duration":200,"suffix":"mp3"}"""),
            ),
        )
        assertEquals(2, tracks.size)
        assertTrue(tracks[0].cdRip)
        assertFalse(tracks[1].cdRip)
        assertTrue(tracks[0].dateAdded > 0L)
    }

    @Test
    fun queueStoreRestoresAndEnforcesOneHourCarryOn() {
        val saved = SavedQueue(listOf("t1", "t2", "t3"), index = 1, positionMs = 42_000L, savedAtMs = 1_000_000L)
        val roundTrip = TvQueueStore.fromJson(TvQueueStore.toJson(saved))
        assertEquals(saved, roundTrip)

        // Missing track before playing shifts index cleanly and keeps position.
        val restored = TvQueueStore.restore(saved) { it != "t1" }
        assertNotNull(restored)
        assertEquals(listOf("t2", "t3"), restored!!.trackIds)
        assertEquals(0, restored.index)
        assertEquals(42_000L, restored.positionMs)

        // Missing playing track resets position to 0.
        val restoredNoPlaying = TvQueueStore.restore(saved) { it != "t2" }
        assertEquals(1, restoredNoPlaying!!.index)
        assertEquals(0L, restoredNoPlaying.positionMs)

        // Carry on within 1 hour, stopped after 1 hour.
        assertTrue(TvQueueStore.carriesOn(saved, 1_000_000L + 30 * 60_000L))
        assertFalse(TvQueueStore.carriesOn(saved, 1_000_000L + 61 * 60_000L))

        assertNull(TvQueueStore.restore(saved) { false })
    }

    @Test
    fun playingFormatsTime() {
        assertEquals("0:00", Playing.formatTime(0))
        assertEquals("3:05", Playing.formatTime(185_000))
        assertEquals("1:02:03", Playing.formatTime(3_723_000))
    }
}
