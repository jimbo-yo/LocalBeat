package com.jimboyo.localbeat.tags

import java.nio.channels.FileChannel

/** Lyrics from a song file's own tags. */
object LyricsReader {
    /**
     * An Ogg (Opus/Vorbis) file's `LYRICS` tag, or `UNSYNCEDLYRICS` (Picard's name); null if
     * it has neither or isn't Ogg. MP3/AAC files aren't read: lyrics are only kept in Opus
     * copies of FLAC files.
     */
    fun fromOgg(channel: FileChannel): Lyrics? {
        if (!OggTags.isOgg(channel)) return null
        val c = OggTags.read(channel)?.comments ?: return null
        return Lyrics.parse(c.first("LYRICS", "UNSYNCEDLYRICS"))
    }
}
