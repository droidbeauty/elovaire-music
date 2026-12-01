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
