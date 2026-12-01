---
status: accepted
---

# Retire Phone Sync; manage Kept music per device through the music server

LocalBeat started with an iPod-style "rip on desktop, push to `/sdcard/Music/`"
model (LocalBeat Studio's Phone Sync over USB/Wi-Fi) and later added the
Connected edition with a music server over WireGuard. Keeping both active on the
same phone caused conflicts: local files in `/sdcard/Music/` unconditionally
shadowed newer CD rips on the music server (`Library.merge`), and removing
Synced files left unplayable MediaStore ghosts on the phone.

Decided (2026-12-01): **retire Studio's Phone Sync** and make **Kept** — managed
from both the phone and Studio through the music server — the single offline
mechanism for Connected phones.

## Decisions

- **Offline edition stays as legacy; Connected + music server ignores `/sdcard/Music/`.**
  - The Offline edition remains as a local-only legacy build and continues to
    receive shared UI updates that don't involve the music server (plus a fix
    in `LibraryRepository` to verify file existence so deleted local files never
    leave unplayable MediaStore ghosts).
  - In the Connected edition, while the music server is enabled, the phone does
    not scan or merge `/sdcard/Music/` at all. No shadowing, no `Library.merge`
    between phone and server, and no `standIns` mapping.
- **Per-device Kept lists stored on the music server.**
  - Each device belonging to a user (e.g. `my-phone`) has its own Kept list on
    the music server, exposed through an OpenSubsonic extension (e.g.
    `localbeatKept`), so both the phone and LocalBeat Studio can view and edit
    it.
- **Intent-based granularity: Albums and Playlists.**
  - A device's Kept list stores **Albums** (by shared album identity:
    MusicBrainz release ID when present, else folded artist + album — the same
    grouping key shared by phone, Studio and TV) and **Playlists** (by server
    playlist ID), not a static snapshot of song IDs.
  - On each catalogue refresh, the phone computes its target offline set as
    `songs in Kept albums ∪ songs in Kept playlists`. Re-ripping an album (e.g.
    replacing an old AAC copy with a verified CD rip) or adding songs to a Kept
    playlist automatically downloads the new/updated songs and deletes replaced
    or un-kept files from `filesDir/offline/`.
  - To catch in-place audio replacements (same song ID, new file), the phone
    tracks each downloaded file's server revision (or `suffix` + `size`/`created`
    fingerprint) and re-downloads when it changes.
- **Explicit Kept only, 160 kbps Opus.**
  - No automatic LRU cache of streamed songs: what is stored offline is strictly
    what the user chose to Keep.
  - Kept files stay 160 kbps Opus for predictable size estimates in Studio and
    compact storage on the phone.
- **Lossless concurrent edits from phone and Studio.**
  - Edits are item-level adds/removes (`+album`, `-album`, `+playlist`,
    `-playlist`), queued on the phone while offline so concurrent changes on the
    phone and in Studio merge without clobbering each other. Un-keeping on the
    phone deletes the local files immediately and queues the removal.
- **Phone status reporting for Studio.**
  - The phone sends a lightweight status snapshot to the music server (free
    bytes on device, kept bytes, songs ready / queued, last synced timestamp) so
    Studio's device manager can show a real storage meter and download progress.
- **Opportunistic + Wi-Fi background downloads.**
  - Downloads run in-app whenever LocalBeat is open or playing (respecting the
    "Use mobile data" setting), and also via periodic Android `WorkManager` on
    Wi-Fi so albums checked off in Studio download automatically (e.g.
    overnight) before the user opens the app.

## Considered options

- **Keep Phone Sync and Kept side by side on Connected phones** (fixing
  precedence so server CD rips win over older local copies): rejected. Two
  parallel transfer pipelines and a merge layer between `/sdcard/Music/` and the
  music server add ongoing complexity once the phone has a direct tunnel to the
  music server.
- **Store Kept as a flat list of song IDs:** rejected. Re-ripping an album or
  editing a Kept playlist would silently leave the phone with stale, partial, or
  un-kept songs.
- **Automatic LRU cache of streamed songs alongside Kept:** rejected for now.
  Explicit Kept managed from both phone and desktop is simpler and predictable.
- **Retire the Offline edition completely:** rejected. Keeping it as a legacy
  build costs little once Connected + music server stops merging `/sdcard/Music/`.

## Consequences

- **LocalBeat (phone):**
  - Skip `/sdcard/Music/` scanning and merging when the music server is enabled;
    simplify `LibraryRepository` / `Library` accordingly.
  - Fix MediaStore ghost rows in `LibraryRepository` for Offline / no-server use
    by verifying file existence during scans.
  - Replace local-only `pinned` song IDs in `SubsonicServer` with server-synced
    per-device Kept albums + playlists, offline edit queue, status reporting,
    and a `WorkManager` Wi-Fi background download worker.
  - One-time migration on upgrade: map any existing locally-pinned albums on the
    phone into the new server-backed Kept list; existing files in
    `/sdcard/Music/` are simply ignored and can be deleted by the user to
    reclaim space.
- **LocalBeatServer:**
  - Add per-device Kept storage and OpenSubsonic extension endpoints (get/patch
    a device's Kept albums & playlists, post/read device storage & sync status,
    list a user's devices for Studio).
- **LocalBeatStudio:**
  - Retire the USB/Wi-Fi Phone Sync pipeline (`localbeat sync`, `.ripshelf-sync.json`,
    pushing to `/sdcard/Music/`).
  - Replace the Phone page with a per-device **Kept** manager backed by the
    music server (pick a device, filter/toggle Kept albums & playlists in bulk,
    view device storage & download progress).
- **Glossary:**
  - Retire **Synced**; update **Kept** and **On this phone** in `GLOSSARY.md`.
