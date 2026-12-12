# Elovaire adaptive verification — working record

Dirty working tree at 038a0072. Only the API 37 Pixel 10 Pro Fold emulator (f37, emulator-5564) is authorized. No physical, performance, soak or Play compliance claim. [Tier 3](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality/tier-3) · [Tier 2](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality/tier-2) · [Tier 1](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality/tier-1)

| Guideline | Test | Status | Evidence / next verification |
|---|---|---|---|
| Config_Changes | T-Config_Orientation | Partial | Activity recreation checks orientation flag; test rotated windows |
| Config_Changes | T-Config_State | Partial | Album/book selection and editing survive injected resizing; process restoration pending |
| Config_Combinations | T-Config_Combinations | Not run | Test full folded → rotation → split-screen → expand → fold sequence during playback |
| Multi-Window_Functionality | T-Multi-Window_Functionality | Not run | Test split-screen and live resize |
| Multi-Resume | T-Multi-Window_Focus | Not run | Check focus handoff across two windows |
| Multi-Resume | T-Multi-Window_Resources | Not run | Verify service ownership across multi-resume |
| Camera_Preview | T-Camera_Preview | N/A | No camera feature |
| Media_Projection | T-Media_Projection | N/A | No projection workflow |
| Keyboard_Input | T-Keyboard_Input | Partial | BasicTextField accepted Space; check IME handoff |
| Mouse_Trackpad_Basic | T-Mouse_Trackpad_Basic | Partial | Injected mouse enter/exit; wheel, drag and click pending |
| Stylus_Basic | T-Stylus_Basic | Not run | Physical pen unavailable |
| Stylus_Text_Input | T-Stylus_Text_Input | Not run | Physical handwriting unavailable |
| Responsive_adaptive_layouts / UI_Secondary_Elements | T-Layout_Flow | Partial | Album and book browsers and selected dialogs exercised; incomplete coverage |
| Touch_Targets | T-Touch_Targets | Not run | Measure targets and adjacent collisions |
| Drawable_Focus | T-Drawable_Focus | Partial | AdaptiveInputTest pixel checks on shared actions |
| Keyboard_Navigation | T-Keyboard_Navigation | Partial | AdaptiveInputTest Tab, Enter and Space; verify across panes |
| Keyboard_Shortcuts | T-Keyboard_Shortcuts | Not run | Exercise shortcut dispatch and text editing |
| Keyboard_Media_Playback | T-Keyboard_Media_Playback | Partial | Unhandled Space fallback; verify live playback and modal precedence |
| Keyboard_Send | T-Keyboard_Send | N/A | No message composer |
| Keyboard_Exit | T-Keyboard_Exit | Partial | AdaptiveActivityRecreationTest Escape repeat and Back order; check actual editors |
| Context_Menus | T-Context_Menus | Not run | Verify secondary click and keyboard menu |
| Content_Zoom | T-Content_Zoom | Not run | Assess scalable artwork, lyrics and zoom input |
| Hover_States | T-Hover_States | Partial | AdaptiveInputTest verified shared button hover |
| Foldables_Postures | T-Foldables_Postures | Partial | Eight explicit player fixture tests passed before cleanup; repeat and verify live playback |
| Foldables_Camera | T-Foldables_Camera | N/A | No camera preview |
| Foldables_Multitasking_Scenarios / Foldables_PiP | T-Foldables_PiP | Unmet | No PiP declared; assess useful interactive audio experience separately from background service |
| Foldables_Multitasking_Scenarios | T-Foldables_Attachments | N/A | No attachments workflow |
| Foldables_Multi-Instance | T-Foldables_Multi-Instance | Not run | singleTop does not prove independent instances; verify session and write ownership |

## Evidence

Prior checkpoint before playlist navigation changes: quickQuality passed (1,566 JVM tests, lint 0 errors / 94 warnings); 29 input, album, audiobook and activity instrumentation tests passed together. Full-app smoke passed twice after the light-theme dock contrast fix. Old captures under app/build were lost in cleanup. Earlier results are not a substitute for retesting the current checkout.

Debug qualification uses -PintegrityQualificationCertSha256 with the public SHA-256 digest of the local debug APK certificate, verified by apksigner. Without it startup correctly rejects an unrecognized local build. No release or verification policy changes.

Existing Navigation Compose destinations remain authoritative. BrowseDetailRoute places a browser beside its detail when local bounds permit; detail keeps its slot across resize. This avoids duplicate cross-tab history, transition owners and player instances. The installed adaptive skill's Nav3 recipe assumes a Nav3 graph, unlike this checkout.
