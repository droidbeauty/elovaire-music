# Local testing

Test and benchmark sources are intentionally kept in local ignored source roots. Do not change `.gitignore` or force-add these files. A fresh public checkout does not contain this local qualification suite.

Before adding a test, name the production contract or optimization hypothesis, the failure signal that would trigger an action, and the unique coverage it adds. Extend an existing focused test when possible. Keep experiments bounded: compare matched runs, define what result would justify a production change, and retire the experiment when that opportunity is exhausted. Preserve regression tests for material behavior, data, security, compatibility, and performance contracts.

Run the smallest relevant check first:

```sh
./gradlew :app:testDebugUnitTest :buildSrc:test
./gradlew quickQuality
ANDROID_SERIAL=<device-serial> ./gradlew deviceQuality
ANDROID_SERIAL=<device-serial> ./gradlew performanceQuality
./gradlew releaseQuality
```

Device and performance qualification require a connected, awake, unlocked physical device; use the isolated qualification and benchmark variants. For Room query-plan work, run `./gradlew :app:queryPlanCheck`. For a focused instrumentation class, pass `-Papp.androidTestClass=<fully.qualified.Class>` to `:app:connectedDebugAndroidTest`; `deviceQuality` also runs the query-plan check for focused classes other than `RoomQueryPlanQualificationTest`. `./gradlew generateBaselineProfile` runs the profile-generation journey.

For a minified UI smoke test, use the isolated release-qualification variant with an awake, unlocked device:

```sh
ANDROID_SERIAL=<device-serial> ./gradlew :app:connectedReleaseQualificationAndroidTest \
  -Papp.testBuildType=releaseQualification \
  -Papp.androidTestClass=elovaire.music.droidbeauty.app.quality.AppInteractionSmokeTest
```

Inspect test XML and benchmark outputs after Gradle completes. A successful task alone does not establish that tests were discovered, executed, or that a profile was produced.

## Audio playback qualification

The neutral path bypasses app effects and, where supported, lets Media3 submit high-resolution decoded PCM as float. This is an application and sink choice, not evidence that the Android mixer, route, or endpoint preserves those samples. Media3's output startup ramp also affects the first frames. When processing is required, the current sink integration converts high-resolution input to PCM16 before the custom chain; the upscaler can produce float output when the sink supports it. Requested speed, silence skipping, gapless trim, route capability, and recovery can affect the selected path.

The custom chain applies EQ and tone processing, spaciousness, reverb, and the optional harmonic enhancer before its limiter and optional sample-rate conversion. The enhancer is off by default. Output format, route, direct playback, offload, and USB mixer preference are separate observations; none alone proves bit-perfect endpoint audio. The app does not request Android's bit-perfect mixer preference: the sink's exact format and the resulting volume and mute behavior have not been qualified on a compatible USB device.

The processed-path limiter controls sample peaks; it is not a true-peak limiter. Interpolation can produce peaks between source samples, and selecting zero upscaler headroom can allow those peaks to reach the output clamp. Headroom reduces this risk but does not prove that every signal or downstream device will avoid intersample overshoot.

With the local ignored qualification suite present, focused checks include:

```sh
./gradlew :app:testDebugUnitTest --tests '*EqualizerAudioProcessorTest' --tests '*HarmonicEnhancerTest' --tests '*UpscalerAudioProcessorTest'
ANDROID_SERIAL=<device-serial> ./gradlew :app:connectedDebugAndroidTest \
  -Papp.androidTestClass=elovaire.music.droidbeauty.app.data.playback.TransparentPcmBoundaryInstrumentedTest
ANDROID_SERIAL=<device-serial> ./gradlew :app:connectedDebugAndroidTest \
  -Papp.androidTestClass=elovaire.music.droidbeauty.app.data.playback.GaplessPcmBoundaryInstrumentedTest
ANDROID_SERIAL=<device-serial> ./gradlew :app:connectedDebugAndroidTest \
  -Papp.androidTestClass=elovaire.music.droidbeauty.app.data.playback.TrimmedHighResolutionBoundaryInstrumentedTest
ANDROID_SERIAL=<device-serial> ./gradlew :app:connectedDebugAndroidTest \
  -Papp.androidTestClass=elovaire.music.droidbeauty.app.data.playback.EncodedGaplessBoundaryInstrumentedTest
```

The generated two-item PCM tests compare every captured frame across the item boundary at the app processor boundary, for matching 48 kHz items and a 44.1-to-48 kHz transition. A separate 24-bit test injects encoder-delay and padding metadata at the sink boundary and checks trimming across two items after conversion to PCM16. In that synthetic setup Media3 drained the final item's held padding at end of stream; the transition assertion does not depend on that final drain. Neither synthetic test measures downstream gap duration or proves that an encoded decoder supplies correct trim metadata. A separate MP3 fixture verifies decoded frame ordering and inter-item trimming. On an SM-S938B with Media3 1.11.1, the 22,050-frame reference produced 23,087 frames at the app processor boundary when played alone, and two consecutive items produced 45,137; a stock Media3 sink produced the same counts. The extra 1,037 frames (about 23.5 ms at 44.1 kHz) occurred after the final item in this setup, so the final padding was not trimmed at that boundary in this setup and is not attributed to the app-specific sink. Boundary captures observe the specified processor or sink boundary, not the physical output. Compare matched device, route, build, format, settings, and workload when interpreting timings; debug microbenchmarks do not establish sustained performance or battery use. Record unavailable routes and equipment rather than treating an unrun endpoint check as a pass.

On an SM-S938B with Media3 1.11.1, a muted five-second repeat-one fixture produced a stuck-player timeout immediately after three consecutive track transitions were observed at the same reported position. An isolated detector probe reproduced the false timeout with a controlled clock and repeat events at the same period and position. In a separate debug-build test using `PlaybackManager` and a silent five-second fixture, the timeout occurred after 37 transitions; the manager was playing again with repeat-one retained three seconds later. The manager now replaces Media3’s position-only playing watchdog with a repeat-aware watchdog using the same default timeout; Media3’s other stall detectors remain active. On the same device, a subsequent 270-second silent repeat-one run completed at least 50 transitions without a player error or a stop after playback started. A separate device test exercised the scheduled genuine-stall callback and repeat transitions at unchanged reported positions. These checks do not establish physical output continuity or replace longer sustained workloads.
