---
name: LocalBeat
description: A personal player for your own CD rips, set in the room the records live in.
colors:
  walnut: "#1C1612"
  walnut-deep: "#15100C"
  walnut-raised: "#261E18"
  walnut-high: "#2D241D"
  walnut-hairline: "#3A3029"
  walnut-outline: "#6E6256"
  oak: "#F3EFE8"
  oak-card: "#FBF9F5"
  oak-raised: "#E9E3DA"
  oak-hairline: "#D8D0C4"
  cream: "#EDE6DA"
  dust: "#A39887"
  ink: "#1F1A15"
  ink-muted: "#6B6156"
  felt: "#2E4636"
  felt-deep: "#24382B"
  felt-text: "#B9C4B6"
  brass: "#C9A04E"
  brass-dark: "#7E5B12"
  sage: "#9CC2A5"
  moss: "#262A21"
  moss-light: "#E4E9E0"
  clay: "#D9937A"
  clay-dark: "#9A4B30"
  ok: "#7FB58C"
  error: "#E5735F"
  error-light: "#B3261E"
  brand-gold: "#F2B33D"
  brand-navy: "#1B2A3A"
typography:
  headline:
    fontFamily: "Figtree, Inter, Nunito Sans, Atkinson Hyperlegible Next, sans-serif"
    fontSize: "24sp"
    fontWeight: 700
    lineHeight: "32sp"
  title:
    fontFamily: "Figtree, Inter, Nunito Sans, Atkinson Hyperlegible Next, sans-serif"
    fontSize: "16sp"
    fontWeight: 600
    lineHeight: "24sp"
    letterSpacing: "0.15sp"
  body:
    fontFamily: "Figtree, Inter, Nunito Sans, Atkinson Hyperlegible Next, sans-serif"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
    letterSpacing: "0.25sp"
  body-small:
    fontFamily: "Figtree, Inter, Nunito Sans, Atkinson Hyperlegible Next, sans-serif"
    fontSize: "12sp"
    fontWeight: 400
    lineHeight: "16sp"
    fontFeature: "tnum"
  label:
    fontFamily: "Figtree, Inter, Nunito Sans, Atkinson Hyperlegible Next, sans-serif"
    fontSize: "14sp"
    fontWeight: 600
    lineHeight: "20sp"
    letterSpacing: "0.1sp"
  label-small:
    fontFamily: "Figtree, Inter, Nunito Sans, Atkinson Hyperlegible Next, sans-serif"
    fontSize: "12sp"
    fontWeight: 500
    lineHeight: "16sp"
    letterSpacing: "0.5sp"
    fontFeature: "tnum"
rounded:
  overlay: "6dp"
  art: "8dp"
  row: "10dp"
  chip: "14dp"
  pill: "999dp"
spacing:
  xs: "4dp"
  sm: "8dp"
  md: "12dp"
  gutter: "16dp"
  lg: "24dp"
components:
  play-disc:
    backgroundColor: "{colors.brass}"
    textColor: "{colors.walnut}"
    rounded: "{rounded.pill}"
    size: "48dp"
  play-disc-large:
    backgroundColor: "{colors.brass}"
    textColor: "{colors.walnut}"
    rounded: "{rounded.pill}"
    size: "76dp"
  accent-pill:
    backgroundColor: "{colors.brass}"
    textColor: "{colors.walnut}"
    typography: "{typography.label}"
    rounded: "{rounded.pill}"
    padding: "0 22dp 0 16dp"
    height: "40dp"
  accent-pill-light:
    backgroundColor: "{colors.brass-dark}"
    textColor: "{colors.oak-card}"
    rounded: "{rounded.pill}"
    height: "40dp"
  button-outlined:
    textColor: "{colors.sage}"
    typography: "{typography.label}"
    rounded: "{rounded.pill}"
    height: "40dp"
  chip-mood:
    backgroundColor: "{colors.moss}"
    textColor: "{colors.cream}"
    typography: "{typography.label}"
    rounded: "{rounded.chip}"
    padding: "10dp 14dp"
  chip-mood-light:
    backgroundColor: "{colors.moss-light}"
    textColor: "{colors.ink}"
    rounded: "{rounded.chip}"
    padding: "10dp 14dp"
  chip-occasion:
    backgroundColor: "{colors.walnut-high}"
    textColor: "{colors.cream}"
    typography: "{typography.label}"
    rounded: "{rounded.chip}"
    padding: "10dp 14dp"
  player-strip:
    backgroundColor: "{colors.felt}"
    textColor: "{colors.cream}"
    typography: "{typography.title}"
  nav-bar:
    backgroundColor: "{colors.felt}"
    textColor: "{colors.felt-text}"
    typography: "{typography.label-small}"
  nav-active-pill:
    backgroundColor: "{colors.brass}"
    textColor: "{colors.walnut}"
    rounded: "{rounded.pill}"
  link:
    textColor: "{colors.sage}"
    typography: "{typography.label}"
---

# Design System: LocalBeat

## Overview

**Creative North Star: "The Listening Room"**

LocalBeat is the room the records live in: a dark walnut ground, two fields of turntable felt, and brass only where music is playing or about to. The album art is the only thing allowed to be colourful; every other surface is wood, felt or metal, painted flat. The look is shared across the suite: the phone app (`ui/Theme.kt`, `object Room`) and LocalBeat Studio on the desktop (`gui/src/theme.rs`) carry the same values and must change together.

Colour owns regions instead of decorating components. The felt fields frame the screen at the top (the player strip, which is always there) and at the bottom (the navigation bar); between them the walnut ground holds covers, rows and chips. Light mode swaps walnut for pale oak but keeps both felt fields dark green, so the frame of the room never changes. Material You stays as an alternative colour scheme (Settings > Colours); with it, felt fields fall back to the wallpaper scheme and play colours to its primary.

The system refuses the music-app default of near-black with one neon accent and a rainbow gradient. Density is comfortable and glanceable: big covers, a 16dp gutter, two-row chip strips, fixed-width figures for every count and time.

**Key Characteristics:**
- Walnut ground (oak in light mode); felt green owns the player strip and bottom bar in both modes.
- Brass means "playing": play disc, Shuffle all, progress, the playing row and its bars, the active navigation pill.
- Sage is the interface accent: links, selection, headings' See all, switches, toggled controls.
- Flat fills and hairline borders; no gradients, no glows.
- Tabular figures on every count and duration.
- Bundled, user-selectable fonts; Figtree by default.

## Colors

Warm wood neutrals, one deep green for the frame, and two accents with strict jobs: brass for playing, sage for everything interactive.

### Primary
- **Brass** (brass; brass-dark on the oak ground for contrast): the play colour, exposed in code as `LocalPlayColors`. The play/pause disc, the Shuffle all pill, the progress line and seek bar, the playing song's row and animated bars, the active navigation pill. Nothing else. On the felt fields brass stays the dark-mode value in both modes.
- **Turntable Felt** (felt, felt-deep): the player strip and the bottom navigation bar on the phone; the sidebar and player bar in Studio. Same in light and dark mode. Content on felt is cream with felt-text for secondary lines; felt-deep is the felt field's track and divider colour. In light mode felt also serves as the interface accent (links, selection) in place of sage.

### Secondary
- **Sage** (sage): the interface accent in dark mode: links ("See all", "Go to album"), selection, switches, toggled Shuffle/Repeat icons, pinned "kept" marks, mood chip borders. Material's `primary` and `secondary` both map to it. Studio's SAGE matches it.
- **Moss** (moss; moss-light in light mode): the mood chip fill, a quiet green-tinted container.

### Tertiary
- **Clay** (clay; clay-dark in light mode): occasions and the second category colour in Studio; Material `tertiary` on the phone. Never a play colour.

### Neutral
- **Walnut** (walnut): the page ground in dark mode.
- **Deep Walnut** (walnut-deep): the lowest surface; Studio's side panels and text-input wells.
- **Raised Walnut** (walnut-raised, walnut-high): cards and occasion chips, one and two steps above the ground.
- **Walnut Hairline** (walnut-hairline) and **Walnut Outline** (walnut-outline): card borders and dividers; outlined-button strokes.
- **Pale Oak** (oak, oak-card, oak-raised, oak-hairline): the light-mode ground, cards, raised containers and hairlines.
- **Cream** (cream) and **Dust** (dust): primary and secondary text on walnut and felt.
- **Ink** (ink) and **Muted Ink** (ink-muted): primary and secondary text on oak.
- **OK** (ok) and **Error** (error, error-light): status only.

### Named Rules
**The Brass Means Playing Rule.** Brass appears only on play actions and on what is playing. If a brass element doesn't start, show or control playback (or mark the current destination in the nav), it is wrong. Sage takes the job.

**The Felt Frame Rule.** Felt green owns exactly two regions, the player strip and the bottom bar (Studio: sidebar and player bar), in both light and dark mode. It never becomes a card or button fill on the walnut ground.

**The Flat Room Rule.** Every fill is a single flat colour. No gradients, no glows, no tinted shadows.

## Typography

**Display Font:** none distinct; one family does all roles.
**Body Font:** Figtree by default (bundled variable font), user-selectable from Inter, Nunito Sans and Atkinson Hyperlegible Next.

**Character:** a friendly, open grotesque at Material 3 sizes, weighted up for headings (bold) and titles/labels (semibold) so the screen reads from arm's length and in the car.

### Hierarchy
- **Headline** (700, 24sp/32sp): the song title on Now Playing.
- **Title** (600, 16sp/24sp): section headers (Recently added, Moods), the destination title, the player strip's song title.
- **Body** (400, 14sp/20sp): summaries, artist lines, hints. Body large (16sp) for Now Playing's artist · album · year line.
- **Body small** (400, 12sp/16sp, tabular): durations, track numbers, seek times.
- **Label** (600, 14sp/20sp): buttons, chips, links.
- **Label small** (500, 12sp/16sp, tabular for counts): navigation labels, chip counts.

### Named Rules
**The Fixed Figures Rule.** Every number that counts or times something (song counts, durations, seek times, track numbers) uses tabular figures (`tnum`), so columns and changing times never jitter.

**The Reader's Font Rule.** The font is the listener's choice. New screens use the theme's text styles and never hard-code a family.

## Layout

A single column on the phone with a 16dp gutter. The player strip sits at the top of every screen, never as a bottom mini-player; it expands in place to Now Playing (full controls on felt, big art and queue on walnut below). Root destinations show a utility row under the strip (destination title, On this phone toggle, Settings) instead of an app title. The bottom navigation bar holds four destinations; wide windows switch to a navigation rail.

Explore is a stack of single-row sections, each with a title row and a See all link: horizontal cover rows that peek the next card (genre cards sized so 2.7 show), and chip strips in two staggered rows that scroll together so a chip is always cut at the edge. Album grids are two columns of big covers.

Spacing follows a 4dp base: 4 / 8 / 12 / 16 / 24dp, with 6dp and 10dp used for icon gaps and card inner padding. Lists end with 16 to 24dp of bottom padding.

## Elevation & Depth

Flat. Depth comes from tonal steps of walnut (deep, ground, raised, high) and from the felt fields framing the walnut, never from shadows. The only shadow on the phone is the lift on a row being dragged to reorder. Studio uses soft ambient shadows on floating windows and popups only (window: 0 10px 30px black at 43%; popup: 0 6px 18px at 35%).

### Named Rules
**The Tonal Step Rule.** A container that needs to stand out moves one walnut step up (raised, then high) or gains a hairline; it does not cast a shadow.

## Shapes

Gently rounded and consistent: album art at 8dp, list rows clip at 10dp, chips and cards at 14dp, buttons and the active nav indicator as full pills, the play button as a perfect disc. Borders are 1dp hairlines (outline-variant at half opacity on cards; sage at 40% on mood chips). Progress lines are square-ended 3dp bars in the strip and 6dp rounded tracks on the seek bar, with a narrow 6 by 22dp knob.

## Components

### Buttons
- **Shape:** full pills, 40dp tall.
- **Accent pill (Shuffle all):** brass fill, walnut content (brass-dark with white on oak), padding 16dp start / 22dp end, icon then label. One per screen: the screen's main play action.
- **Outlined (Random album):** hairline outline, sage label (felt on oak), same height, sits beside the accent pill.
- **Text (See all, Go to album):** sage label, no container.
- **Play disc:** solid brass circle with a walnut glyph, 48dp in the player strip, 76dp on Now Playing.

### Chips
- **Mood:** moss fill with a sage hairline, cream label, tabular count at 72% opacity; 14dp radius, 10 by 14dp padding.
- **Occasion:** one walnut step up (walnut-high), cream label, dust count, no border; quieter than moods so Shuffle all stays the brightest thing on Explore.

### Cards / Containers
- **Corner Style:** 14dp.
- **Background:** walnut-raised (oak-card in light mode).
- **Shadow Strategy:** none (see Elevation & Depth).
- **Border:** 1dp outline-variant at 50%.
- **Internal Padding:** 10dp, cover thumbnail 44 to 56dp then text.

### Navigation
- **Bottom bar:** felt field, felt-text icons and labels (label small); the active destination gets a brass pill indicator with a walnut icon. Same in light and dark mode.
- **Studio sidebar:** felt field; the selected row gets a raised card and a brass icon.

### Player strip (signature)
The felt band at the top of every screen: 52dp cover, title and artist, a brass play disc, Next, and a 3dp brass progress line along its bottom edge. Tapping or dragging down opens Now Playing, which keeps the felt for its controls (title, seek bar with tabular times, Shuffle / Previous / Play / Next / Repeat) and puts the cover and queue on walnut below.

### Playing marks
The playing song's title turns brass and its track number is replaced by three animated brass bars (still when paused).

### The LocalBeat mark
A gold disc (brand-gold) with a brand-navy eighth note, drawn in code (`LocalBeatMark`) and as the launcher icon; shared with Studio and LocalBeatServer and changed in all three repos together. Brand gold is the mark's colour only, never an interface colour.

## Do's and Don'ts

### Do:
- **Do** use `LocalPlayColors` (brass) for anything that plays or shows what is playing, and the theme's primary (sage, felt on oak) for everything else interactive.
- **Do** wrap the player strip and bottom bar in `Felt { }` so they stay felt green in both modes.
- **Do** use tabular figures for every count, duration and time.
- **Do** keep the phone's `Room` and Studio's `theme.rs` values in step; change both in the same pass.
- **Do** keep Material You working: every Room-only treatment checks `LocalRoom` and falls back to the wallpaper scheme.

### Don't:
- **Don't** put brass on links, selection, headings, switches or decoration.
- **Don't** use felt as a fill on the walnut ground (cards, buttons, chips on a page).
- **Don't** use gradients, glows or tinted shadows anywhere.
- **Don't** add a bottom mini-player or an app title on the main page.
- **Don't** use brand gold or navy outside the LocalBeat mark.
- **Don't** hard-code a font family; the user picks one of the bundled four. Studio bundles Figtree (static 400/600/700 instances of the same font, `gui/assets/fonts`), with system fonts only as fallback for scripts Figtree lacks.
