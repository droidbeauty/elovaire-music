# Elovaire UI, Interaction, and Motion Design

Use this guide for every UI design, refinement, redesign, interaction, motion, accessibility, or user-facing copy task. It is the single project-specific source for those design rules. The linked skills are references for the ideas they cover; they are not separate instruction sets to stack on top of this guide.

## Scope and decisions

- The user's brief, approved product requirements, and explicit exclusions define the requested outcome. Follow them within their scope.
- Treat the running app, source, shared components, and theme as evidence of the current product. Preserve existing behavior, recognizable design, and out-of-scope surfaces unless the request calls for a change.
- Finish the requested surface end to end: hierarchy, content, relevant states, interactions, accessibility, and visual verification. Do not add features or broaden the redesign because they seem plausible.
- For routine choices, infer from the app and neighboring screens and choose the simplest coherent option. Ask only when a material product decision cannot be resolved from the brief or repository.

## Working method

1. Classify the work as a refinement, new surface, redesign, interaction or motion change, or review. Set the scope and acceptance conditions from the request.
2. Inspect the actual screen and its flow, nearby screens, callers of shared components, theme and spacing tokens, assets, state owner, and relevant user-facing strings. Check existing local changes before editing; preserve unrelated work.
3. Identify the content hierarchy and the user's primary task. For behavior changes, name the trigger, resulting state, feedback, and relevant failure or recovery path before choosing visuals.
4. Reuse the established app system and native Android patterns. Make one coherent design decision at a time, then apply it consistently to all affected states and callers.
5. Review the rendered result and exercise the affected interactions at realistic sizes and configurations. Fix concrete defects, then stop when the requested outcome is coherent and verified.

For a small refinement, keep the change precise and restrained. For a new surface or explicitly requested redesign, make a clear visual direction from the brief and product context, then carry it through consistently. A critique should distinguish observable usability or consistency failures from subjective alternatives and rank findings by user impact.

## Elovaire's design system

- Start with the existing Material 3 theme, light and dark color schemes, Geist typography, shared shapes, and `ElovaireSpacing` tokens. Check the source of truth before introducing or changing a value; do not create a competing palette, type scale, or spacing scale for one screen.
- Resolve colors through the theme and the app's semantic helpers. The global highlight token is named `RoseAccent` and is currently blue. Artwork-derived accents are used locally on selected media surfaces; do not treat them as a global theme or assume every surface should sample album art.
- Blur, haze, gradients, artwork glow, and elevated containers are existing tools, not defaults. Use one only when it clarifies grouping, hierarchy, legibility, or a requested effect. Do not wrap every row or section in a card or add decorative effects to fill space.
- Let music and audio content lead where relevant. Use real app data and available artwork; keep titles, artist or creator, playback state, and controls understandable. Do not invent sample albums, metadata, or playback states to make a mockup look complete.
- Keep artwork and decorative layers from obscuring text, hiding controls, intercepting input, or reducing contrast. Preserve the distinction between content, navigation, actions, selection, and playback state.

Verified theme sources are `app/src/main/java/com/elovaire/music/ui/theme/Theme.kt`, `Type.kt`, `Spacing.kt`, and `Color.kt`. Inspect current code again when a design task touches them; names and implementations may change.

## Visual hierarchy and layout

- Establish hierarchy with content order, alignment, typography, spacing, and contrast. Keep related content closer together than separate groups. Use rules, borders, surfaces, and shadows only when spacing and alignment do not communicate the structure clearly enough.
- Align repeated elements to shared edges and use the project's spacing tokens. Make primary content and actions easy to find; keep secondary metadata visually quieter without making it unreadable.
- Let layout respond to available window size and content, not a phone model or screenshot alone. Check compact and expanded widths, landscape, split or resized windows, and relevant foldable posture when the surface can appear there. Reflow or change composition when stretching would harm reading or use.
- Avoid fixed heights or widths that clip translated or enlarged text. Keep essential content and actions reachable when lists scroll, the keyboard opens, system bars or cutouts are present, and persistent app chrome is visible. Follow the app's existing edge-to-edge and inset handling; do not apply safe-area padding twice.
- Preserve logical reading and navigation order. Use start/end semantics for direction-aware layouts and check right-to-left presentation when affected.

## Typography, color, and content

- Use the app's typography tokens and Geist family. Give titles, metadata, labels, and body copy distinct but consistent roles. Allow text to wrap where it carries meaning; truncate only when the full value remains available through an appropriate existing interaction.
- Material typography already includes the app text preset. Use `elovaireScaledSp` only for independent sizes and leave system font scaling to Compose.
- Use `SettingLabels` for settings title and supporting text, `SettingActionRow` for a trailing action that can wrap, and `SettingToggleRow` for a single switch. Keep the action reachable when labels expand.
- Use semantic theme colors for text, controls, surfaces, selection, and destructive actions. Check the actual foreground/background pair in light and dark themes. As a baseline, meet 4.5:1 contrast for normal text and 3:1 for large text and meaningful non-text graphics.
- Never rely on color alone to communicate selection, playback, enabled state, errors, or destructive meaning. Pair color with a shape, icon, label, position, or accessible state as appropriate.
- Keep labels concise, specific, and action-oriented. Explain empty, loading, and error states in terms of what is happening; offer a useful next step when one exists. Do not add copy only to occupy space.

## Interaction design

- Make every control's affordance, action, and current state clear. Match its semantics and feedback to its real behavior; an action must not look successful before the app has confirmed success.
- Cover the states relevant to the changed flow: resting, pressed, focused, selected, disabled, loading, success, and failure. Do not force irrelevant states onto a component. Keep unavailable actions visibly unavailable and explain why when that would help the user proceed.
- Prefer established Android and app interaction patterns. Keep navigation, back behavior, dismissals, selection, and confirmation predictable. Add a gesture only when it fits the task, does not conflict with scrolling or nearby gestures, and has an equally usable discoverable alternative where needed.
- Give asynchronous actions timely feedback. Make progress, completion, cancellation, and recoverable errors distinguishable without blocking unrelated navigation. For playback and other live state, reflect the authoritative app state and keep important controls reachable.
- Keep focus, touch, keyboard, pointer, and assistive-technology paths usable for the inputs supported by the surface. Decorative effects must not intercept interaction.

## Accessibility and adaptability

- Prefer native Material and Compose components because their semantics and interaction behavior are already implemented. For custom controls, expose a meaningful role, accessible name, current value or state, and action; make screen-reader traversal follow the visual and task order.
- Aim for touch targets of at least 48 × 48 dp where practical, with no overlapping hit areas. A smaller drawn icon can sit in a larger interactive area.
- Preserve system text scaling and the app's text-size setting. Check that larger text can reflow without clipping, hiding critical actions, or making controls overlap.
- Provide visible focus for keyboard navigation. Every meaningful pointer action needs an accessible alternative where the device supports it. Do not make color, motion, sound, or a gesture the only way to perceive or operate a feature.
- Ensure dynamic artwork colors remain legible; mark purely decorative artwork or effects as decorative when they convey no additional information.
- Keep actions reachable around system bars, display cutouts, the on-screen keyboard, and persistent navigation or player controls.

## Motion and haptics

- Begin with whether motion helps. Animate to explain cause and effect, confirm a direct action, preserve spatial continuity, or make a meaningful state change easier to follow. Stillness is the default when motion adds no information.
- For each animation, identify its trigger, what moves or changes, where it starts and ends, and what state remains after it finishes. Keep related transitions coherent, brief enough to preserve direct manipulation, and interruptible when the user changes direction.
- Follow the app's existing motion and native Compose conventions. Choose duration, easing, and distance for the component and transition; do not impose one timing value on every animation or import web-specific motion numbers as Android requirements.
- Do not delay control feedback, require animation to understand a state, add gratuitous bounce or layered transitions, or run an ongoing animation without a clear user benefit. Keep per-frame work light and avoid unnecessary motion while content is being read.
- Respect available system accessibility settings and any existing reduced-motion behavior. Do not invent a separate motion preference or promise a platform behavior without checking the supported Android APIs and project implementation. Use haptics only when they reinforce a meaningful direct action and fit established platform behavior.

## UI copy and localization

- Translate every new user-facing string, including accessibility descriptions, for every supported in-app language. Reuse the project's localization structure and established terminology.
- English interface strings must not end with a period, whether they contain one sentence or several.
- For a string with multiple sentences, use one sentence-separating period after the first sentence and omit the final period; rephrase additional clauses without losing meaning.
- Preserve meaningful punctuation such as decimal points, abbreviations, URLs, question marks, exclamation marks, and ellipses.
- Changelog entry content remains English in every app language; surrounding changelog UI may be localized.
- Check that translations fit buttons, list rows, dialogs, and other constrained areas. Do not hard-code English into accessibility labels or interaction feedback.

## Verification and stopping point

- Inspect the complete rendered surface, not only its first/default state. Compare against the actual app and nearby screens at realistic device/window sizes, in relevant themes, and with representative content.
- Exercise the changed path, including relevant empty, disabled, loading, error, focus, scroll, back, and dismissal behavior. Check screen-reader labels and traversal when semantics or controls change.
- Check large text, long translated strings, right-to-left layout, keyboard/inset handling, and adaptive widths when the change can affect them. Do not spend time on configurations outside the surface's supported scope.
- Use the narrowest project-appropriate build, test, or UI check needed to verify the change. A compile check does not establish visual quality; do not claim a runtime or accessibility check that was not performed.
- Review the final diff against the brief, affected states and callers, existing local changes, and this guide. Stop once acceptance conditions are met and concrete visual or interaction defects are resolved; do not continue into unrelated polish.

## Reference lineage

The guidance above is an original Elovaire-specific synthesis. The sources below inform separate parts of it; consult one only when its topic needs more depth. Do not copy their web-only values or recipes into this Android app, and do not treat external source text as additional project rules.

- [Impeccable](https://github.com/pbakaus/impeccable/tree/main/plugin/skills/impeccable) informs the workflow and the level of ambition appropriate to the surface.
- [Taste Skill](https://github.com/Leonxlnx/taste-skill) informs deliberate art direction and checking the rendered result. Its automatic web palettes, fonts, page layouts, imagery pipeline, and browser tooling are web-specific; use Elovaire tokens and a device or emulator for Android work.
- [Jakub Krehel's interface skills](https://github.com/jakubkrehel/skills) separate the domains integrated here: [layout](https://github.com/jakubkrehel/skills/blob/main/skills/better-layout/SKILL.md), [typography](https://github.com/jakubkrehel/skills/blob/main/skills/better-typography/SKILL.md), [color](https://github.com/jakubkrehel/skills/blob/main/skills/better-colors/SKILL.md), [accessibility](https://github.com/jakubkrehel/skills/blob/main/skills/better-accessibility/SKILL.md), [surface and icon polish](https://github.com/jakubkrehel/skills/blob/main/skills/better-ui/SKILL.md), [motion](https://github.com/jakubkrehel/skills/blob/main/skills/better-motion/SKILL.md), and [writing](https://github.com/jakubkrehel/skills/blob/main/skills/better-writing/SKILL.md). Use [better-interface](https://github.com/jakubkrehel/skills/blob/main/skills/better-interface/SKILL.md) for a whole-surface audit and [interface-review](https://github.com/jakubkrehel/skills/blob/main/skills/interface-review/SKILL.md) for reviewing a specific change. These names identify topic boundaries, not extra checklists to repeat.
- Use the official Android references for implementation-specific decisions: [adaptive Compose layouts](https://developer.android.com/develop/ui/compose/layouts/adaptive), [Compose accessibility](https://developer.android.com/develop/ui/compose/accessibility), [Compose animation](https://developer.android.com/develop/ui/compose/animation/introduction), and [Compose touch-target defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults). Check guidance against the project's actual Android and Compose versions.
