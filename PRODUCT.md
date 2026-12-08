# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
People with their own music collections (CD rips and older digital copies) who want a simple, lightweight player for files they own. The first user is the author; the app is sideloaded today, with a wider audience (e.g. a Play Store release) in view. On the Connected edition, several people can be users of one self-hosted music server, each with their own devices and playlists.

Situations: listening at home, out and about, and in the car through Android Auto.

## Product Purpose
A local-first Android music player that reads every tag itself as strict UTF-8 (Android's MediaStore garbles some tags) and groups music by tags, never folder names. It replaced Musicolet for the author. Success means the library looks right (correct names, albums grouped properly, cover art) and playback controls are always at hand.

## Positioning
Your own music, read correctly, with no accounts and no data collection. The Offline edition never requests the INTERNET permission, which anyone can check in Android's app info. The Connected edition adds only the user's own self-hosted music server (LocalBeatServer, over WireGuard).

## Operating Context
- Two editions from one codebase: **Offline** (files in the phone's Music folder) and **Connected** (streams from the music server; albums and playlists can be **Kept** for offline play).
- One of a suite: the phone app, Android Auto, a TV app (planned) and LocalBeat Studio on the desktop share one map of the library (Explore, Library, Playlists, Search) and one vocabulary (`GLOSSARY.md`). The UI plan is `docs/ui-refinement.md`.
- Playlists live on the music server when there is one, so they show on every device and to an AI through Studio's `localbeat mcp`.

## Capabilities and Constraints
- Jetpack Compose UI, Media3 `MediaLibraryService` (drives Android Auto, lock screen, notification, Bluetooth), minSdk 33.
- 10-band equalizer, gapless playback, queues, playlists (.m3u8 shareable), genres, subgenres, moods, occasions, decades, CD rip badge, voice search.
- Selectable bundled fonts (Figtree default, Inter, Nunito Sans, Atkinson Hyperlegible Next); light / dark / follow-system; Listening Room or Material You colours.
- The current terms (`GLOSSARY.md`) and the shared Listening Room look (replaced Prism on 2026-12-08) are the incumbent choices, not locked: they can change, but in step across the suite.
- Undecided: lyrics (only from files, if ever); Play Store release.

## Brand Commitments
- Name: LocalBeat. Mark: a gold disc (#F2B33D) with a navy (#1B2A3A) eighth note, on navy, shared with Studio and the server (`docs/brand/localbeat.svg`).
- **Player controls always at the top of the screen**, in every mode. Never a bottom mini-player.
- **Privacy promise:** local music only, no accounts, no data collection; the Offline edition never has the INTERNET permission, and network code lives in the Connected edition only.

## Evidence on Hand
No testimonials, user counts or reviews exist; don't invent any.

## Product Principles
1. The library is shown as the tags say, read correctly; never guess.
2. Controls are always within reach: player at the top, glanceable.
3. Nothing leaves the device unless it goes to the user's own server.
4. Simple and lightweight over feature-heavy.
5. One product across phone, car, TV and desktop: same names, same ways in.

## Accessibility & Inclusion
Glanceable controls and large touch targets matter: the app is used on the move and next to Android Auto. Atkinson Hyperlegible Next is offered for legibility.
