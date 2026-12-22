# LocalBeat

The LocalBeat suite plays the user's own CD rips and older copies on four
surfaces: the phone app, Android Auto, the TV app, and LocalBeat Studio on
the desktop.
They share one map of the library and one vocabulary.

## The library

**Album**:
A release as the tags describe it, grouped by tags, never by folder.

**Artist**:
The artist an album or song is filed under.
_Avoid_: Album artist (on screen)

**Song**:
One recording on an album.
_Avoid_: Track (on screen)

**Genre**:
A broad style (e.g. Rock) that groups one or more subgenres.
_Avoid_: Broad genre (on screen)

**Subgenre**:
A specific style within a genre (e.g. Jangle pop within Rock).

**Mood**:
A feeling tag on a song (e.g. Driving, Mellow), written by Studio's AI Genres & Moods tool.

**Occasion**:
A setting or activity tag on a song (e.g. Dinner Party, Road Trip, Walking in the Woods), written by Studio's AI Genres & Moods tool.

**Decade**:
The ten years a song (or its album) was first released in, by original release year (e.g. 1980s).

**CD rip**:
An album ripped from CD and verified; every other album is an older copy or unknown.
_Avoid_: Verified FLAC, CD RIP (all caps)

## Ways in

**Entry point**:
One of the four shared ways into the library: Explore, Library, Playlists, Search. Each surface shows them in its own form.

**Explore**:
The entry point for discovering music: Shuffle all, Random album, Recently added, Moods, Occasions, Genres, Decades and Christmas. Christmas songs are excluded from Shuffle all and normal views unless selected or explicitly included.
_Avoid_: Browse, Quick Play

**Library**:
The entry point that lists everything by Albums, Artists and Songs.

**Recently added**:
Albums in the order they arrived in the library, newest arrival first.
_Avoid_: Newest, Recently Added

**Playlist**:
A named, ordered list of songs, belonging to a user and stored on the music server (or only on the phone when there is no server).

**Search**:
The entry point that finds moods, occasions, genres, decades, playlists, artists, albums and songs by typed words.

## Playing

**Queue**:
The songs that will play next, in order.
_Avoid_: Up Next

**Player**:
The transport controls and the playing song. At the top of the screen on the phone; a bottom bar in Studio.

**Road noise compression**:
Lifting the quiet parts of a song and holding the loud ones, so music stays audible in the car: Off, Low or High.
_Avoid_: Night mode, Loudness, Normalisation

**Lyrics**:
The words of a song, kept in its file (`LYRICS` tag), found on LRCLIB by Studio ("Find lyrics"). LocalBeatStudio ADR-0002.

**Synced lyrics**:
Lyrics with a time for each line, so the line being sung is highlighted as the song plays.
_Avoid_: Timed lyrics, Karaoke

**Instrumental**:
A song with no words (as LRCLIB marks it); no lyrics are looked for again.

## Where music is

**Music server**:
The user's LocalBeatServer, reached over WireGuard, holding the full library.
_Avoid_: LocalBeat server, the server, Subsonic server

**Kept**:
A music-server album or playlist chosen (on the phone or in Studio) to stay downloaded on a device so it plays without the music server.
_Avoid_: Synced, pinned, offline

**TV app**:
LocalBeat on a television, streaming from the music server over the home network and keeping nothing on the device.
_Avoid_: Firestick app, Fire TV app

**On this phone**:
Music that plays without the music server: kept albums and playlists (or local files in the legacy offline edition).
_Avoid_: On phone, local music
