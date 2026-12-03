package com.jimboyo.localbeat.tv.core

import com.jimboyo.localbeat.library.Library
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
        assertTrue(stream.startsWith("http://192.168.50.143:4533/rest/stream?id=song-1&format=raw&"))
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

        // Fire OS 6 (API < 27): FLAC requests lossless WAV; MP3 stays raw.
        assertTrue(sub.streamUrl(tracks[0], preferWavForFlac = true).contains("format=wav"))
        assertTrue(sub.streamUrl(tracks[1], preferWavForFlac = true).contains("format=raw"))
        // Newer Android TV (API >= 27): FLAC stays raw.
        assertTrue(sub.streamUrl(tracks[0], preferWavForFlac = false).contains("format=raw"))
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

    @Test
    fun playlistParsingAndSearchWork() {
        val sub = TvSubsonic("192.168.50.143:4533", "james", "secret")
        val tracks = TvSubsonic.toTracks(
            serverKey = sub.serverKey,
            albums = listOf(JSONObject("""{"id":"a1","artist":"Hole","year":1994}""")),
            songs = listOf(
                JSONObject("""{"id":"s1","albumId":"a1","title":"Violet","artist":"Hole","album":"Live Through This","duration":204,"suffix":"flac"}"""),
                JSONObject("""{"id":"s2","albumId":"a1","title":"Miss World","artist":"Hole","album":"Live Through This","duration":180,"suffix":"flac"}"""),
            ),
        )
        val lib = Library(tracks)
        val pl = TvSubsonic.toPlaylist(
            serverKey = sub.serverKey,
            username = "james",
            p = JSONObject("""{"id":"p1","name":"90s Rock","owner":"james","comment":"Loud guitars","entry":[{"id":"s1"},{"id":"s2"}]}"""),
        )
        assertNotNull(pl)
        assertEquals("90s Rock", pl!!.name)
        assertFalse(pl.readOnly)
        assertEquals(2, pl.trackIds.size)

        val res = TvSearch.run("hole violet", lib, listOf(pl))
        assertEquals(1, res.tracks.size)
        assertEquals("Violet", res.tracks[0].title)

        val plRes = TvSearch.run("90s", lib, listOf(pl))
        assertEquals(1, plRes.playlists.size)
        assertEquals("90s Rock", plRes.playlists[0].name)
    }

    @Test
    fun parseIndexTracksMapsFieldsAndSkipsDrm() {
        val sub = TvSubsonic("192.168.50.143:4533", "tv", "secret")
        val indexObj = JSONObject(
            """{
              "version": 1,
              "revision": "abc123",
              "tracks": [
                {
                  "id": "s1", "path": "Hole/Live Through This/01. Violet.flac",
                  "size": 24000000, "durationMs": 204000, "dateAdded": 1731000000,
                  "title": "Violet", "artist": "Hole", "albumArtist": "Hole",
                  "album": "Live Through This", "track": 1, "disc": 1, "year": 1994,
                  "genre": "Rock; Grunge", "mood": "Raw", "mbAlbumId": "mb-1",
                  "coverArt": "a1", "suffix": "flac", "cdRip": true
                },
                {
                  "id": "s2", "path": "Old/DRM.m4p", "durationMs": 100000,
                  "title": "DRM", "artist": "X", "album": "Y", "suffix": "m4p", "cdRip": false
                }
              ]
            }""",
        )
        val tracks = TvSubsonic.parseIndexTracks(sub.serverKey, indexObj)
        assertEquals(1, tracks.size)
        assertEquals("Violet", tracks[0].title)
        assertEquals(1994, tracks[0].year)
        assertTrue(tracks[0].cdRip)
        assertEquals("a1", tracks[0].serverCoverArt)
        assertEquals(1731000000L, tracks[0].dateAdded)
    }
}
