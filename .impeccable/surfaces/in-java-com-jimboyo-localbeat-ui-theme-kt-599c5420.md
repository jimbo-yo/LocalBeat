---
version: 1
slug: "in-java-com-jimboyo-localbeat-ui-theme-kt-599c5420"
primary_target: "app/src/main/java/com/jimboyo/localbeat/ui/Theme.kt"
related_targets: []
---

# Surface brief: LocalBeat suite look (phone app, Studio)

Scope: the whole suite's visual world, replacing Prism (phone `ui/Theme.kt`, Studio `gui/src/theme.rs`). Visitor mode: Operate. First surface: the phone's Explore screen with the player strip.

Audience and job: one person (and later Play Store users) playing their own CD rips at home, in the car (Android Auto) and at the desk; glanceable controls, player always on top.

Constraints: player controls at the top; no INTERNET in the offline edition; Material You stays as the alternative (Settings > Colours); the LocalBeat mark (gold disc, navy note) is unchanged.

## Direction contract

THESIS: The app is the room the records live in: walnut-dark ground, deep turntable-felt green fields, and brass only on play actions and what is playing. Refuses the category default of near-black with one neon accent and a rainbow gradient.

OWN-WORLD: Walnut #1C1612 ground (light: pale oak #F3EFE8), felt green #2E4636 owns the player strip and bottom bar in both modes, brass #C9A04E (light #8A6416) for play button, progress, Shuffle all, the playing row; cream text #EDE6DA, dust #A39887. Flat fills, hairline borders, fixed-width figures; no gradients or glows.

STORY: The listener sees what is playing on the felt strip, taps brass to play, and browses covers on dark wood; nothing else competes with the album art.

FIRST VIEWPORT: Felt-green player strip (cover, title, brass play disc, next, brass progress line) at the top; walnut Explore below: title row, summary, brass Shuffle all + outlined Random album, Recently added covers, Moods chips; felt-green bottom bar with a brass active pill.

FORM: Listening Room, candidate 7 of 7 on the grounded list. seed:7ba5e18640eaf650. Raises: brass reserved for playing (orienteering), colour owns regions (guide map), fixed-width figures (split-flap), printed-mark states (centre rail).

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
