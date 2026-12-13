package com.jimboyo.localbeat

import com.jimboyo.localbeat.playback.StreamAhead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class StreamAheadKeyTest {
    private fun stream(id: String, salt: String, host: String = "10.8.0.1:4533") =
        "http://$host/rest/stream?u=my-phone&t=0123abcd$salt&s=$salt&v=1.16.1&c=LocalBeat&f=json&id=$id&format=opus&maxBitRate=160"

    @Test fun sameSongSameKeyWhateverTheLogin() {
        assertEquals(StreamAhead.keyFor(stream("s1", "aaaa")), StreamAhead.keyFor(stream("s1", "bbbb")))
    }

    @Test fun keyLeavesOutTheLogin() {
        val key = StreamAhead.keyFor(stream("s1", "aaaa"))
        assertEquals("10.8.0.1:4533/rest/stream?id=s1&format=opus&maxBitRate=160", key)
    }

    @Test fun otherSongOrServerOrFormatIsAnotherKey() {
        val k = StreamAhead.keyFor(stream("s1", "aaaa"))
        assertNotEquals(k, StreamAhead.keyFor(stream("s2", "aaaa")))
        assertNotEquals(k, StreamAhead.keyFor(stream("s1", "aaaa", host = "192.168.1.10:4533")))
        assertNotEquals(k, StreamAhead.keyFor(stream("s1", "aaaa").replace("format=opus", "format=raw")))
    }

    @Test fun filesAndOddUrlsAreTheirOwnKey() {
        assertEquals("file:///data/x/kept/abc", StreamAhead.keyFor("file:///data/x/kept/abc"))
        assertEquals("http://h/rest/stream?format=opus", StreamAhead.keyFor("http://h/rest/stream?format=opus"))
        assertEquals("not a url", StreamAhead.keyFor("not a url"))
    }
}
