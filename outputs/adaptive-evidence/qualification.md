# Elovaire adaptive verification — working record

Dirty working tree at 038a0072. Only the API 37 Pixel 10 Pro Fold emulator (f37, emulator-5564) is authorized. No physical, performance, soak or Play compliance claim. [Tier 3](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality/tier-3) · [Tier 2](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality/tier-2) · [Tier 1](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality/tier-1)

| Guideline | Test | Status | Evidence / next verification |
|---|---|---|---|
| Config_Changes | T-Config_Orientation | Partial | Activity recreation checks orientation flag; test rotated windows |
| Config_Changes | T-Config_State | Partial | Album/book selection and editing survive injected resizing; process restoration pending |
| Config_Combinations | T-Config_Combinations | Partial | Live folded rotation, unfold, tabletop and split exercised; repeat after short-layout fix |
| Multi-Window_Functionality | T-Multi-Window_Functionality | Partial | Stacked split short-window controls and maximize retested in both positions; side-by-side and desktop pending |
| Multi-Resume | T-Multi-Window_Focus | Partial | Focus moved between Settings and player, both top-resumed in their tasks |
| Multi-Resume | T-Multi-Window_Resources | Partial | One active session throughout focus exchange; initial maximize crash not reproduced after fix |
| Camera_Preview | T-Camera_Preview | N/A | No camera feature |
| Media_Projection | T-Media_Projection | N/A | No projection workflow |
| Keyboard_Input | T-Keyboard_Input | Partial | BasicTextField accepted Space; check IME handoff |
| Mouse_Trackpad_Basic | T-Mouse_Trackpad_Basic | Partial | Mouse enter/exit, secondary action and primary mouse/touch distinction passed; wheel and drag pending |
| Stylus_Basic | T-Stylus_Basic | Not run | Physical pen unavailable |
| Stylus_Text_Input | T-Stylus_Text_Input | Not run | Physical handwriting unavailable |
| Responsive_adaptive_layouts / UI_Secondary_Elements | T-Layout_Flow | Partial | Album and book browsers and selected dialogs exercised; incomplete coverage |
| Touch_Targets | T-Touch_Targets | Not run | Measure targets and adjacent collisions |
| Drawable_Focus | T-Drawable_Focus | Partial | AdaptiveInputTest pixel checks on shared actions |
| Keyboard_Navigation | T-Keyboard_Navigation | Partial | AdaptiveInputTest Tab, Enter and Space; verify across panes |
| Keyboard_Shortcuts | T-Keyboard_Shortcuts | Partial | Ctrl+F focuses Search and retains its query; more shortcuts pending |
| Keyboard_Media_Playback | T-Keyboard_Media_Playback | Partial | Unhandled Space fallback; verify live playback and modal precedence |
| Keyboard_Send | T-Keyboard_Send | N/A | No message composer |
| Keyboard_Exit | T-Keyboard_Exit | Partial | AdaptiveActivityRecreationTest Escape repeat and Back order; check actual editors |
| Context_Menus | T-Context_Menus | Partial | Secondary mouse click and Shift+F10 dispatched only context action; verify live popup geometry |
| Content_Zoom | T-Content_Zoom | Not run | Assess scalable artwork, lyrics and zoom input |
| Hover_States | T-Hover_States | Partial | AdaptiveInputTest verified shared button hover |
| Foldables_Postures | T-Foldables_Postures | Partial | Eight explicit player fixture tests and live emulator playback across postures; no physical evidence |
| Foldables_Camera | T-Foldables_Camera | N/A | No camera preview |
| Foldables_Multitasking_Scenarios / Foldables_PiP | T-Foldables_PiP | Unmet | No PiP declared; assess useful interactive audio experience separately from background service |
| Foldables_Multitasking_Scenarios | T-Foldables_Attachments | N/A | No attachments workflow |
| Foldables_Multi-Instance | T-Foldables_Multi-Instance | Not run | singleTop does not prove independent instances; verify session and write ownership |

## Evidence

### Qualification rerun, latest UI snapshot

Separate source copy under /private/tmp/eloq.VpbibY/fold-verify to avoid unrelated concurrent cleanup. Gradle wrapper with --no-configuration-cache, -Pksp.incremental=false and the verified local debug certificate digest. :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest successful in 47 s. XML totals: 1,569 tests, 0 failures, errors or skips. Preceding :app:detekt invocation reported only AppServices.kt:97 LargeClass (concurrent non-UI changes). Not a clean static gate.

adb -s emulator-5564 shell am instrument -w -e class [qualified selections] elovaire.music.droidbeauty.app.qualification.test/androidx.test.runner.AndroidJUnitRunner:

- 18 passed (65.931 s): AdaptiveInputTest, AdaptiveSettingsTest, SmartPlaylistAdaptiveTest, FoldSafeUpdateDialogTest, NetworkSourceEditorTest (Jellyfin selection and removal confirmation), CollectionInteractionsTest (Polish playlist dialog).
- 16 passed (50.284 s): PlayerFoldLayoutInstrumentedTest (two short cases and five injected layouts, explicit method list), PlaybackProgressAccessibilityTest (8), PlayerBackdropInstrumentedTest audiobookControlsAndChaptersRemainUsableAcrossWindowResize.
- 20 passed (59.935 s): AdaptiveSearchTest, AdaptiveAlbumGridTest, AudiobookDetailInteractionTest (selection, chapter actions, large text and tag save), AdaptiveNavigationRailTest (short navigation, safe pane and rail-space checks).

### Screen and lifecycle decisions

| Area | Layout and interaction reviewed | Evidence boundary |
|---|---|---|
| Home / Library | Keep existing type, spacing, cover treatment and compact pairs. Avoid an orphan fourth tile on medium widths. Rail consumes width before deciding the content class. | res11.png; shell tests; no physical baseline |
| Album / artist / audiobook / playlist | Existing NavHost and selected destination own detail. Browser gets a distinct pane when large enough; album and book internal summaries only split with sufficient additional room. Retain item keys and remove lazy-node transfer on resize. | Collection and book selection captures; artist needs separate live coverage |
| Search / Settings | Measured local header, original search owner, single Back to results. Switch immediate preferences in the trailing pane; isolate edits to avoid losing drafts. | search-browser, settings-browser, settings-rtl-large |
| NAS / EQ / playlist / offline actions | Keep existing surfaces and typography, constrain modal bounds to a safe region. Bound nested lists and allow reaching final actions by scrolling. | Geometry and interaction retests pending |
| Playback | A single player. Queue on the trailing side without duplicated metadata; classic portrait switch; tabletop separates summary and controls. In short horizontal windows measure the primary controls independently of artwork. | Live split replay below; no claim about audio quality |
| Input and restoration | Back and Escape remain ordered through the activity dispatcher. Ctrl+F is gated to browsing. External audio uses the same content and MIME checks on cold and warm launches. Use the retained pending-intent owner for the active load, not a reference to the old Activity. | Verify real external VIEW and replacement on latest build |

No new orientation lock or configChanges bypass. Existing singleTop and keyboardHidden / uiMode handling remain in the manifest. No PiP declaration or independent multi-instance navigation contract: background media service and multi-resume do not prove PiP or independent tasks. Independent instances would require verified shared playback ownership and serialized library writes. Do not infer either feature from this pass.

Debug gfxinfo during simultaneous builds and device changes indicated severe frame delays (7,704 of 7,771 frames marked janky). This is a diagnostic warning, not a controlled comparison. The target for benchmark checks is the separate non-debuggable minified benchmark package; no threshold or emulator check was relaxed.

### Post-fix split-screen replay

**Emulator soak, 16:15:28–16:46:19 UTC**. The first active sample was 15360 ms, the last manual active reading 1822448 ms, a 30m07s increase. Repeated dumpsys media_session samples (~52 s apart) matched one active qualification session, title Northern Sky and queue size 2. Media pause ended the run at 1835979 ms. This was not an uninterrupted trace or acoustic test. See thirty-minute.png. Selected UTC/position samples:

| UTC | ms | UTC | ms |
|---|---:|---|---:|
| 16:15:28 | 15360 | 16:31:07 | 926263 |
| 16:17:13 | 121451 | 16:32:51 | 1028609 |
| 16:18:58 | 224249 | 16:34:33 | 1127411 |
| 16:20:42 | 326523 | 16:36:16 | 1226088 |
| 16:22:25 | 430331 | 16:37:59 | 1330775 |
| 16:24:10 | 535811 | 16:39:45 | 1432601 |
| 16:25:54 | 638799 | 16:41:28 | 1534689 |
| 16:27:38 | 732531 | 16:43:12 | 1638174 |
| 16:29:23 | 828610 | 16:44:55 | 1742651 |
| 16:30:15 | 875165 | 16:45:49 | 1794151 |

On the same Fold, PID 14597, play Horizon → Northern Sky from the Home album view. Open player, enter split via Overview paired with system Settings, close queue, move divider to 35% and maximize. Repeat in lower half with divider at y=1397 then drag to y=20. Both maximizes retained playback. The lower run shows 134083, 152777, 168080 ms and the same two-item queue. Compare split-short.png with split-short-now.png and maximize-after.png. Additional captures: res11.png (Home), lowerhalf.png, expanded-final.png, fold-queue-current.png, phone-player-current.png, phone-landscape-current.png and tabletop-right.png. These are emulator display captures, not physical phones or tablets.

The initial 10-test batch passed the album and audiobook resize checks but failed keyboard context and short player. The keyboard test had not left Android touch mode; actual Tab then Shift+F10 passed. At native density 700×300 dp the player shows transport and format, and opens and closes Queue. At synthetic 1 px/dp with the emulator's larger system insets, scroll-to Play and Queue passed separately (2 tests, 7.521 s). See adaptive-short-player.png. Large-font RTL Urdu preferences retained selection through resize (settings-rtl-large.png).

lyrics-book-empty.png, draft-open.png and draft-fold2.png show the synthetic editor before the IME fix. Draft persisted, Cancel hidden. The temporary draft was cancelled without saving. Status contrast was intermittent when going from rotated cover to book. These captures predate the focus/configuration reapplication change.

### Live playback and window transitions — 12 December

First continuity run **failed**. In the lower split, dumpsys window showed Settings focused, then Elovaire; dumpsys activity showed both top-resumed. MediaSession was PLAYING at 924843 then 939898 ms, same queue and item. Last good sample 16:07:42 UTC at 979868 ms. Dragging the divider to the top to maximize Elovaire at 16:08:17 UTC crashed PID 12325, confirmed in exit-info and crash buffer. Main thread IllegalStateException: Apply is called on deactivated node, three-child Column with 18 dp spacing, applyLateChanges during lazy list subcomposition. Album detail below the player transferred exactly this header via movableContentOf between LazyColumn and the supporting pane. Changed it and equivalent audiobook content to render locally while preserving state outside the branches. Repeat with an album open behind playback; the incomplete run is not soak evidence.

AppInteractionSmokeTest methods findShortcutFocusesSearchAndKeepsExistingQuery and topLevelNavigationMenuAndPlayerSmoke passed together (2 tests, 85.467 s). The qualification APK used the local debug certificate; online access declined.

Pre-fix emulator captures: folded-live.png (cover), fold-land.png (rotated cover), book-live.png (book), live-table2.png (tabletop), split-player.png (half split), split-short.png (resized lower window). Android reported multi-window mode for the qualification task. The synthetic silent track Northern Sky was played from a two-item queue. These captures demonstrate layout and playback position, not sound output. The smaller split showed a seek line but lost timing and transport controls. The dark player also showed poor system-icon contrast in some postures. Neither issue is considered verified fixed by these captures.

### Navigation-level Fold checks — working tree based on d19801b0

On f37, two isolated instrumentation runs completed (8 tests in 79.657 s, then 7 tests in 26.111 s, overlapping cases, not 15 unique tests). The first covered search, six smart/regular playlist and dialog cases and album browsing. The second covered search with the corrected header, settings, two root rail/hinge cases, both playlist name dialog cases and book selection. No other hardware used. The second APK assembled despite two Detekt complexity findings; simplifications need fresh qualification.

The sibling PNGs are Compose root captures from nonprivate dark fixtures, not full-device Play assets. At 1 px/dp, album-browser, book-browser and playlist-browser use 840×800 injected book layouts. search-browser and settings-browser are 900×800 expanded fixtures. The search test uses a stub detail, exercising the real browser and navigation only. Its initial fixed inset let the local title overlap the field; the measured header now sits above the field and the second capture shows the separation. Recaptured Settings with its themed Surface; the selected audiobook entry, labels and controls are visible.

Next run: AdaptiveInputTest, AdaptiveSearchTest and AdaptiveSettingsTest passed together (6 tests, 21.316 s). PlayerFoldLayoutInstrumentedTest passed by explicit method: 5 injected constraints (29.648 s), 2 reported book tests including RTL (17.483 s) and 1 reported tabletop case (12.968 s). At 390 dpi the adaptive-book-player and adaptive-book-lyrics PNGs are 2076×2152; adaptive-tabletop-player and adaptive-tabletop-queue are 2152×2076. These exercise queue placement, closing the queue, editing an unsaved lyric and returning, and tabletop transport geometry, not service/audio continuity. Restore state 2 and free rotation after testing state 1 with portrait and rotation 1.

The player remains a full-window sibling of the constrained browsing scaffold. Separating book folds constrain the shared chrome to one region, with a second region available to compatible destinations. Tabletop puts ordinary browsing in a single safe region with recalculated insets. Settings uses a localized destination list beside immediately applied preferences. NAS folder editing and playlist file operations stay single-pane to avoid replacement navigation discarding work. Search and playlist destinations replace the current detail above their original tab so that a single Back restores the browser.

### Fold API 37 — recreation timeout, 12 December

The combined instrumentation run stopped in activity recreation. Exit history and data_app_anr identify qualification PID 5669, 16:05:56 +0100, Job Service Start timeout (8013 ms) for OfflineFileReconciliationWorker through SystemJobService. No Java stack was captured. At 16:05:54 and 16:06:08 the main thread was in binder_thread_read with synchronous system_server transactions (1498 and 2274 ms respectively); thread 5690 also waited 6110 ms on system_server. These samples do not establish an application lock or identify a particular app call.

Classification: EXTERNAL_BOTTLENECK. CPU 98% total, IRQ 53%, softirq 4.7%, CPU PSI avg10 89.01, memory 0.01, IO some 13.75. App CPU 30% of one of four cores (3385 minor / 32 major faults), system_server 65% of one core. Another app timed out within two seconds. High IRQ pressure and delayed system services are consistent with scheduler starvation. Both isolated AdaptiveActivityRecreationTest cases passed in 43.366 s on the same installed build; the interrupted suite is not counted as passed.

- Immediate remediation: N/A -- No application code change required (External system bottleneck)
- Long-term remediation: N/A -- No application code change required (External system bottleneck)

### Fold API 37 — instrumentation startup, 16:16:27 +0100

The playlist rerun did not reach test code. Exit history reports BIND APPLICATION ANR PID 8532. Main was runnable in ART DexFileVerifier.CheckIntraSection during LoadedApk.getClassLoader → ActivityThread.initInstrumentation, with 4.26 s CPU and 19.10 s scheduler wait. Binder pool threads 8547–8549 waited in binder_thread_read, with no evidence of an app lock owner. CPU 95% total, IRQ 41%, softirq 2.8%; CPU/memory/IO some PSI avg10 85.76/0/10.82. App 19% of one core, 3039 minor / 55 major faults, system_server 56% of one core. EXTERNAL_BOTTLENECK: CPU contention during instrumentation dex verification. Repeat without concurrent builds.

- Immediate remediation: N/A -- No application code change required (External system bottleneck)
- Long-term remediation: N/A -- No application code change required (External system bottleneck)

Prior checkpoint before playlist navigation changes: quickQuality passed (1,566 JVM tests, lint 0 errors / 94 warnings); 29 input, album, audiobook and activity instrumentation tests passed together. Full-app smoke passed twice after the light-theme dock contrast fix. Old captures under app/build were lost in cleanup. Earlier results are not a substitute for retesting the current checkout.

Debug qualification uses -PintegrityQualificationCertSha256 with the public SHA-256 digest of the local debug APK certificate, verified by apksigner. Without it startup correctly rejects an unrecognized local build. No release or verification policy changes.

Existing Navigation Compose destinations remain authoritative. BrowseDetailRoute places a browser beside its detail when local bounds permit; detail keeps its slot across resize. This avoids duplicate cross-tab history, transition owners and player instances. The installed adaptive skill's Nav3 recipe assumes a Nav3 graph, unlike this checkout.
