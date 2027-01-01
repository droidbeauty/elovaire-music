# Elovaire UI, interaction and motion design

## Overview

Elovaire is a music and audiobook player. **Give the recording the strongest presence and make the next action obvious.** Quiet luxury here means precise alignment, generous separation between groups, rich artwork, restrained type and a soft landing after each gesture. A listener should be able to skip a track at a glance and spend an entire song reading lyrics without the interface competing for attention.

Apply this guide to new surfaces, refinements, interaction, motion, accessibility and copy. The brief and approved specifications define scope. For a refinement, preserve identity, behavior, wording and neighboring surfaces outside the request. For a redesign, preserve product truth, user choices, state and native affordances. Use [technical rules](docs/TECHNICAL.md) for ownership, persistence and performance.

### Choose the task before the treatment

Use Impeccable’s modes at the level of the current task. A single screen can change modes.

| Mode | Elovaire examples | Design priority | Quick check |
|---|---|---|---|
| Operate | Find a track, reorder a queue, adjust EQ, manage downloads | Stable geometry, familiar controls, immediate feedback | Can a listener repeat the action without searching for a moving target? |
| Read | Lyrics, audiobook descriptions, artist information, changelog | Comfortable line breaks, steady anchors, quiet surroundings | Can the reader keep their place through an update? |
| Experience | Now Playing, album artwork, a transition into a recording | One visual focus, depth from the artwork, restrained movement | Does the cover lead while transport controls remain unmistakable? |

When a listener starts scrubbing, precision takes priority over atmosphere. When they release, restore the listening view without losing their place.

1. Inspect the current render, local diff, route, shared callers, state owner, gestures, strings and neighboring surfaces. Check both player styles where relevant. Source paths below describe the current implementation. Confirm live definitions before changing them.
2. Name the primary task, first visual focus and one outcome the user should notice. For each changed interaction trace **trigger → immediate feedback → committed state → cancellation or recovery**.
3. Reuse the closest component and its semantics. Decide what can be removed before adding emphasis. If spacing, type and alignment already explain a group, leave it open.
4. Verify the whole journey, including the return path. Rank review findings by user impact. Separate observed failures from aesthetic preferences. Stop once the requested change is coherent and verified.

## Colors

Use [Color.kt](app/src/main/java/com/elovaire/music/ui/theme/Color.kt) through [ElovaireTheme](app/src/main/java/com/elovaire/music/ui/theme/Theme.kt). These values identify the current palette. Reference roles in code so theme changes propagate.

| Role | Light | Dark |
|---|---|---|
| Page | Cloud `#FFFFFF` | Night `#000000` |
| Module | Snow `#ECECEC` | Carbon `#111111` |
| Raised control or secondary layer | Frost `#DEDEDE` | Graphite `#1D1D1D` |
| Primary text | InkText `#0D0D0D` | Cloud `#FFFFFF` |
| Secondary text | InkTextSecondary `#5C5E66` | Slate `#AEAEB6` |
| Action fill | RoseAccent `#1162DB` | RoseAccent `#1162DB` |
| Action text | `primaryText` `#1162DB` | `primaryText` `#72A8FF` |

- Let a cover supply color. Reserve global blue for an important action or active state. Avoid tinting unrelated labels, dividers and inactive icons. Keep `equalizerAdjustment`, `AboutCardButtonAccent` and `DestructiveRed` in their intended roles. Use `artworkSurface` for artwork backing where applicable.
- Keep sampled color local to established media surfaces. Test white, black, saturated, low-contrast, missing and late artwork. Use a dependable backing or local scrim when the image cannot guarantee legibility. A track change must never briefly pair the previous cover’s tint with illegible controls.
- Measure final composited colors, including alpha and overlays. Target at least 4.5:1 for normal text and 3:1 for large text and meaningful controls or graphics. Check pressed, focused and selected states. Color alone cannot distinguish playing, selected, disabled, failed or destructive states.

## Typography

[Type.kt](app/src/main/java/com/elovaire/music/ui/theme/Type.kt) defines variable Geist, tracking, line heights and app scaling. Choose a Material role by meaning. Typical base sizes below precede the app preset and Android font scale.

- Reserve display and headline roles for the surface identity. Use title roles for sections. A media row can establish hierarchy with `mediaTitle` (14/21 sp semibold) over quieter metadata. Avoid large headings repeated above every group, all-caps decoration and thin low-contrast type.
- Use the existing lyric weight steps for active-line emphasis. Keep line boxes stable as emphasis moves. Align changing time values so neighboring controls stay still.
- Material typography already includes the app preset. Use `elovaireScaledSp` only for independent sizes. Keep system font scaling intact. Reflow labels before shrinking text. Allow meaningful prose and errors to wrap. Truncate metadata only when the full value remains accessible.
- Test long artist credits, duplicate titles, chapters, multilingual lyrics and missing fields. Remove dangling separators when a field is absent. Never invent metadata to balance a layout.

## Layout

Use [ElovaireSpacing](app/src/main/java/com/elovaire/music/ui/theme/Spacing.kt). The rhythm comes from the contrast between close pairs and open sections.

| Relationship | Current tokens in dp |
|---|---|
| Screen edge and module interior | `screenHorizontalPadding` 20, `moduleInset` 16 |
| Major sections and album header | `sectionVerticalGap` 28, `albumHeaderTopGap` 24 |
| Detail list and compact controls | `detailListTopGap` 16, `detailCompactTopGap` 12 |
| Related items and heading to content | `itemGap` 12, `sectionHeaderGap` 8 |
| Media row | `mediaRowInset` 10, `mediaRowArtwork` 44, `mediaTextStackGap` 4 |

Align heading, first artwork edge and section content to a shared start line. Align title and metadata to one another. Keep a consistent trailing column for durations and actions. Preserve useful density in the library. Give artwork and lyrics more space where the listener pauses.

- Let [RootChromePolicy](app/src/main/java/com/elovaire/music/ui/screens/root/RootChromePolicy.kt) own visible chrome and reserved space. The 56 dp top bars, 66 dp bottom navigation body, 86 dp mini-player reserve and 20 dp scroll tail serve different purposes. Use route padding once. Verify the last row clears controls with and without a song, during active search and with the keyboard open.
- Follow [RootAdaptiveLayout](app/src/main/java/com/elovaire/music/ui/screens/root/RootAdaptiveLayout.kt) for width, height, pane and hinge decisions. Use available window space, including short landscape and split windows. Preserve rail and detail-pane behavior where supported. Bound reading width, reflow actions and keep dialogs, popups and controls within a usable pane.
- Preserve selection, scroll anchor, drafts and playback position through resizing. Use start/end layout and directional navigation in RTL. Keep media transport symbols consistent with playback meaning. Check edge-to-edge insets, cutouts, gesture regions and keyboard dismissal.

## Elevation & Depth

Use a solid page and quiet tonal modules. Keep most rows on the same plane. Introduce depth when something floats above content, blocks input or carries the listener from one state to another.

- For established frosted chrome, follow [RootHazeChrome](app/src/main/java/com/elovaire/music/ui/screens/root/RootHazeChrome.kt). Apply `FrostOpacity` once after backdrop sampling. Avoid stacked translucent fills, double blur, luminous outlines and shadows under every module. Flat modules stay on the solid page.
- Keep cover detail sharp. Clip blur, glow and gradients to their intended backdrop. Protect small controls against busy covers. Decorative layers carry no input or duplicate accessibility description.
- Use one coherent foreground layer for a modal task. A scrim signals that the underlying surface is unavailable. Keep focus and input in the active layer and restore them on dismissal. Remove invisible interceptors as soon as ownership returns.

## Shapes

Use [ElovaireRadii](app/src/main/java/com/elovaire/music/ui/theme/Shape.kt) by object. The dock and modules use 16 dp, cards and inputs 12 dp, buttons and standard artwork 10 dp, tiles 9 dp and dialogs 22 dp. Artwork adapts to its footprint through `gridArtwork`, `artworkSmall`, `compactArtwork` and `albumPreview`.

Keep the clip, image, placeholder, pressed state and transition silhouette aligned. Reserve pills for existing capsule controls. Avoid nested rounded panels, a badge for every attribute or a decorative tile behind every icon. Reuse the app’s icon family and optical weight. Center the visible glyph within its target and keep that target stable during press feedback.

## Components

### Surface contracts

| Surface | Preserve | Check under stress |
|---|---|---|
| Home, library and search | Recognizable artwork, stable row edges, title before metadata, distinct overflow target | A refresh preserves the visible anchor. Old results cannot replace a newer query. Distinguish an empty collection from no matches or unavailable access. |
| Album, artist and playlist detail | One identifying header followed by useful actions and content | Returning restores the originating item. Repeated covers resolve to the right source. Missing artwork retains geometry. |
| Compact player and Now Playing | Both Floating and Compact styles, a clear current item and reachable transport | Tapping a child control triggers only that command. Opening and collapsing never show two active players. |
| Queue and selection | Distinct playing, selected and pressed states, even for duplicate tracks | Reorder retains the active occurrence. Removing an item moves focus predictably. Cancellation restores the previous order. |
| Lyrics and audiobooks | Reading position, chapter context and access to playback | Seeking jumps to the correct context. Manual reading remains possible. An unavailable or unsynced text has a legible resting state. |
| Settings and editors | `SettingLabels`, `SettingActionRow` for wrapping actions, `SettingToggleRow` for one switch | A row and its switch expose one action. Long labels reflow. Failed saves retain the draft and provide recovery. |
| Offline and file operations | Scope, progress, cancellation and ownership of the affected copy | Distinguish removing a download, removing a playlist entry and deleting a device file. Show success only after confirmation. |

### Interaction and feedback

- Use standard Compose or Material behaviors before custom pointer input. Give each control an identifiable purpose, immediate press response and a durable indication of state. Let transient feedback recede without moving nearby targets.
- For compact player input follow [ElovaireGestures](app/src/main/java/com/elovaire/music/ui/interaction/ElovaireGestures.kt). Wait for touch slop before committing to an axis. Keep taps, horizontal track changes and vertical player pulls distinct. Transfer one gesture stream to the player. A cancelled drag cannot also fire a tap or skip.
- During scrubbing, show the proposed position under the finger. Prevent incoming ticks from fighting the preview. Commit only to the same seekable item, reconcile with actual playback and restore on cancellation. Provide accessible adjustment and keyboard actions. Handle duration becoming unknown or the song changing mid-drag.
- Anchor menus to the invoker. Respect the existing Back and predictive Back handlers. Dismiss the topmost transient layer first. A cancelled preview leaves the original route, focus and scroll intact. Keep unsaved work recoverable. Explain irreversible consequences with a specific object and verb.
- Keep valid content visible through refresh where safe. Distinguish waiting, empty, unavailable, permission required, offline, retrying and failed. Localize feedback near the affected action. Prevent duplicate submission while allowing unrelated navigation. Use determinate progress only when a reliable total exists.
- Use haptics sparingly for a meaningful direct commitment or threshold. Respect platform settings. Avoid repeated vibration on progress ticks, every animation frame, automatic track changes or routine navigation.

### Motion and choreography

**Float comes from a responsive start and a gentle stop.** A pressed control responds immediately. A dragged surface stays attached to the finger. On release it travels only the remaining distance and settles softly. Keep the surrounding page still enough to explain what moved. Reserve the longest transitions for a meaningful change in scale or context.

Use the [motion package](app/src/main/java/elovaire/music/app/ui/motion), including `rememberMotionSpecs()`, `MotionTransitions`, `MotionModifiers.kt` and [MotionTokens.kt](app/src/main/java/elovaire/music/app/ui/motion/MotionTokens.kt). Prefer the existing component transition over assembling a new one. These nominal token values are in milliseconds. Dispatch commands immediately.

| Event | Existing timing | Direction |
|---|---|---|
| Press and release | `Micro` 80 | Use the role-specific press scale. Release with the matching chrome or media spring. Keep the hit area fixed. |
| Tab choice and top-level switch | `TabSelection` 170, `TopLevelExit` 80, `TopLevelEnter` 210 | Confirm selection promptly. Keep the navigation frame stable. |
| Popup | `PopupEnter` 260, `PopupExit` 170 | Orient to the anchor. Let dismissal clear the way promptly. |
| List and chrome | `ListReveal` 240, `ListPlacement` 260, `ChromeResize` 220 | Move changed items only. Keep the scroll anchor and avoid a second layout jump. |
| Detail and album | `DetailEnter` 340, `DetailExit` 260, `AlbumDetail` 420 | Preserve hierarchy and direction. Let matching artwork carry the transition. |
| Player | `Player` 440, `PlayerFade` 220 | Coordinate artwork, controls and backdrop from one presentation progress. Avoid serial fades. |

- Use `refinedEnter` for early travel and gentle deceleration, `refinedExit` for departure. Prefer a well-damped settle for interactive releases. Avoid elastic overshoot, repeated rebound, slow initial drift and continuous decorative floating. Leave static content still.
- For album navigation, reuse [AlbumSharedTransition](app/src/main/java/com/elovaire/music/ui/screens/AlbumSharedTransition.kt) and the originating artwork token. If the source disappears, use a quiet fallback. Never fly to another occurrence of the same cover.
- For player pulls, preserve current progress and release velocity. Reversing mid-transition starts from the visible frame. Ensure exactly one layer receives input. Test opening, immediately closing and reopening before settlement. Never gate transport commands on animation completion.
- Use stable keys and the bounded reveal registry in `MotionList.kt`. Avoid replay on scroll, recomposition or metadata refresh. Follow synchronized lyrics with the active line, jump across large seeks and avoid animating through every skipped word. Keep playback time independent of animation time.
- [MotionRuntime](app/src/main/java/elovaire/music/app/ui/motion/MotionRuntime.kt) observes animator, transition and window scales. If any reaches zero, remove decorative travel, stagger and delay, snap to the meaningful end state and preserve feedback. Compose scales its animation clock. Do not multiply Compose durations again. Verify custom frame loops separately.
- Keep per-frame work local. Prefer layer transforms for visual travel when geometry stays fixed. Use layout animation when siblings must actually move. Avoid bitmap sampling, broad recomposition or rebuilding blur layers on every frame. Stop invisible work and verify transitions during active playback.

### Accessibility and input

- Provide at least 48 × 48 dp for independently actionable touch targets. A small glyph can live in larger bounds. Avoid overlapping expanded targets and nested actions that consume the same tap.
- Expose localized names, roles, state, range and available actions. Merge a row when it has one purpose. Leave independent overflow and transport controls reachable. Omit redundant artwork descriptions. Announce meaningful state changes without reading each playback tick.
- Preserve visible focus, logical traversal and accessible alternatives to swipe, drag, long press and hover. Support keyboard, pointer, switch access and TalkBack where applicable. A person must be able to complete the task without relying on motion, sound, vibration or color alone.

### UI copy and localization

- Translate every new user-facing string, including accessibility descriptions, for every supported in-app language. Reuse the project's localization structure and established terminology.
- English interface strings must not end with a period, whether they contain one sentence or several.
- For a string with multiple sentences, use one sentence-separating period after the first sentence and omit the final period. Rephrase additional clauses without losing meaning.
- Preserve meaningful punctuation such as decimal points, abbreviations, URLs, question marks, exclamation marks, and ellipses.
- Changelog entry content remains English in every app language. Surrounding changelog UI may be localized.
- Check that translations fit buttons, list rows, dialogs, and other constrained areas. Do not hard-code English into accessibility labels or interaction feedback.

## Do's and Don'ts

### Review before completion

- **Look first.** Review the rendered surface in context with real or authorized fixture content. At a glance, identify the recording or task, the primary action and current state. Remove competing emphasis before increasing visual weight.
- **Exercise the transitions.** Check idle, press, focus, selection, cancellation, loading, failure, retry and return as applicable. Watch motion at normal speed, interrupt it and repeat with animations disabled. Look for an initial jump, trailing flash, duplicate content, lost focus or an invisible input layer.
- **Challenge the layout.** Check affected light and dark themes, bright and absent artwork, long translations, RTL, large system text combined with the app preset, compact height, expanded windows, hinge and keyboard. Confirm the last action stays reachable.
- **Use the closest tests.** Relevant examples include `MotionRuntimeTest`, `MotionSpecsTest`, `RapidMotionInterleavingTest`, `LyricsMotionInstrumentedTest`, `AdaptiveInputTest` and `AdaptiveSettingsRestorationTest`. Verify semantics and actual device behavior for the changed path. Compilation cannot establish visual quality, readability or motion continuity.
- **Respect scope.** Review the diff, shared callers and existing user changes. Avoid unrelated redesigns, new settings, imagined content or unsupported verification claims.

### Reference lineage

Android governs implementation, system behavior and input. Consult [adaptive layouts](https://developer.android.com/develop/ui/compose/layouts/adaptive), [accessibility defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults), [gesture handling](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures), [animation specifications](https://developer.android.com/develop/ui/compose/animation/customize) and [animation performance](https://developer.android.com/develop/ui/compose/animation/quick-guide).

Apply Apple’s [Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines) selectively for [motion continuity](https://developer.apple.com/design/human-interface-guidelines/motion), [feedback](https://developer.apple.com/design/human-interface-guidelines/feedback) and [gestures](https://developer.apple.com/design/human-interface-guidelines/gestures). Retain Android navigation, touch sizes, semantics and Elovaire materials.

[Impeccable](https://github.com/pbakaus/impeccable/tree/main/plugin/skills/impeccable) informs task modes, restraint, refinement scope and rendered review. The following references supply additional context only.

- [Taste Skill](https://github.com/Leonxlnx/taste-skill) informs deliberate art direction and checking the rendered result. Its automatic web palettes, fonts, page layouts, imagery pipeline, and browser tooling are web-specific. Use Elovaire tokens and a device or emulator for Android work.
- [Jakub Krehel's interface skills](https://github.com/jakubkrehel/skills) separate the domains integrated here: [layout](https://github.com/jakubkrehel/skills/blob/main/skills/better-layout/SKILL.md), [typography](https://github.com/jakubkrehel/skills/blob/main/skills/better-typography/SKILL.md), [color](https://github.com/jakubkrehel/skills/blob/main/skills/better-colors/SKILL.md), [accessibility](https://github.com/jakubkrehel/skills/blob/main/skills/better-accessibility/SKILL.md), [surface and icon polish](https://github.com/jakubkrehel/skills/blob/main/skills/better-ui/SKILL.md), [motion](https://github.com/jakubkrehel/skills/blob/main/skills/better-motion/SKILL.md), and [writing](https://github.com/jakubkrehel/skills/blob/main/skills/better-writing/SKILL.md). Use [better-interface](https://github.com/jakubkrehel/skills/blob/main/skills/better-interface/SKILL.md) for a whole-surface audit and [interface-review](https://github.com/jakubkrehel/skills/blob/main/skills/interface-review/SKILL.md) for reviewing a specific change. These names identify topic boundaries, not extra checklists to repeat.
