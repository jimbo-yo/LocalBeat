# LocalBeat

An Android music player for a personal music library, part of the LocalBeat suite
(with [LocalBeatStudio](https://github.com/jimbo-yo/LocalBeatStudio) and
[LocalBeatServer](https://github.com/jimbo-yo/LocalBeatServer)).

- **Two editions from one codebase** (same player and interface):
  - **Offline** (`LocalBeat-<v>.apk`): no `INTERNET` permission, no accounts,
    no network code. Scans and plays music files directly from the phone's
    `Music` folder (with server-only controls omitted).
  - **Connected** (`LocalBeat-Connected-<v>.apk`): streams from a self-hosted
    [LocalBeatServer](https://github.com/jimbo-yo/LocalBeatServer) (Subsonic /
    OpenSubsonic API) with synced playlists. When the music server is enabled,
    the server is the sole library source and the phone's `Music` folder is
    ignored: streamed songs are only buffered temporarily in memory, while
    albums and playlists marked **Kept** are downloaded into the app's private
    storage for offline playback (and are the only tracks shown when offline or
    when the "On this phone" filter is enabled). Turning the music server off
    in Settings falls back to the phone's `Music` folder.
- **Strict UTF-8 tags**: reads Vorbis/Opus/FLAC tags directly rather than relying
  on Android's MediaStore scanner.
- **Android Auto**: Media3 `MediaLibraryService` with browse tree, artwork
  provider, and voice search support.
- **Audio & UI**: 10-band equalizer, gapless playback, queues, `.m3u8` playlists,
  genres, decades, selectable bundled fonts, and Listening Room / Material You themes.

## Build

Requires Android Studio / JDK 17+ and Android SDK (compileSdk 37, minSdk 33).

```sh
./gradlew :app:testOfflineDebugUnitTest
./gradlew :app:testConnectedDebugUnitTest
./gradlew dist   # builds dist/LocalBeat-<v>.apk and LocalBeat-Connected-<v>.apk
```

Notes for working on the code are in [CLAUDE.md](CLAUDE.md) and [docs/](docs/).

## License

MIT: see [LICENSE](LICENSE).
