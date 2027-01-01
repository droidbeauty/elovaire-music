# Elovaire Music technical development rules

Apply sections 1–3 to every code change. Read the matching rows below, follow their sections, then use section 9 to verify the result. Keep the working plan and evidence in the task context unless a deliverable is requested. Visual design belongs in [DESIGN.md](../DESIGN.md).

| If the change touches | Read | First place to trace |
|---|---|---|
| Startup, concurrency, failures, background work | 3 | `ElovaireApp`, `AppRuntimeCoordinator`, `AppBackgroundWorkPolicy.kt` |
| Discovery, search, library identity, metadata | 4 | `LibraryRepository`, `LibraryScanCoordinator`, `MediaIdentityResolver` |
| Stored state, backup, edits, deletion | 4–5 | `ElovaireDatabase`, `RoomUserDataStore`, `MediaMutationRuntime` |
| Queue, playback, audio processing, external controls | 6 | `PlaybackManager`, `PlaybackSessionOwner`, `ElovaireMediaLibraryService` |
| Remote sources, downloads, credentials, updates | 5, 7 | `NetworkFileSystemRegistry`, `OfflineDownloadRuntime`, `GitHubUpdateController` |
| Latency, memory, battery, regressions | 8 | The measured slow path and its callers |
| Dependencies, variants, packaging | 2, 7, 9 | Gradle scripts, merged manifest, shipped artifact |

## 1. Decide what must stay true

**Protect user data, authorization and playback continuity first.** Preserve existing contracts outside the request. Stop the affected operation if identity, consent or write outcome is uncertain. Keep independent work available. Never turn uncertainty into deletion, success, a fresh empty database or an automatic retry of a potentially completed write.

1. **Trace the real path.** Read applicable instructions, specifications, Git status and relevant diffs. Follow the initiating action through its owner, asynchronous boundaries, durable write, publication and next cold start. Find alternate callers such as a widget, worker or media controller. Check tests and recent history for earlier fixes. Preserve concurrent edits.
2. **State a testable contract.** Given a starting state and input, specify the observable result, what must remain unchanged, and what happens on interruption. Identify the authoritative record, operation key, point of irreversible effect and evidence of completion. For a pure function, input, output and boundary cases suffice.
3. **Choose the smallest sufficient intervention.** Reuse the owner and existing policies. Prefer Kotlin, platform and installed Jetpack APIs. Add a dependency only for a demonstrated gap after assessing compatibility, license, size, security, maintenance and release shrinking. Keep upgrades and unrelated cleanup separate.
4. **Prove one vertical change at a time.** Connect the real caller to the owner, persistence if needed, and observable result. Verify before extending to another path. Remove superseded code within scope. Leave one implementation of each rule.
5. **Recheck the original failure and its inverse.** A stale scan must lose to a newer edit, and a valid later scan must still publish. A failed operation must release its resources and leave the next valid attempt usable.

| Task | Required method | Reject the patch if |
|---|---|---|
| Bug | Reproduce on the relevant revision or force the suspected ordering with a controlled test. Identify the first violated invariant. Demonstrate failure before the fix where feasible. | It only hides an exception, delays the race or fixes one of several callers sharing the same defect. |
| Feature | Define ownership, defaults for existing installs, command semantics, cancellation, recovery and removal. Implement the smallest complete journey including failure. | Success exists only in memory when durability was promised, or a retry repeats the effect. |
| Refactor | Characterize current outputs, ordering, side effects and serialized forms. Extract a cohesive policy or adapter behind the existing contract. | Callers now coordinate internal steps, state has two owners, or an unrelated behavior changed. |
| Optimization | Establish a repeatable baseline, locate the dominant cost, vary one factor and repeat under equivalent conditions. | Correctness, sound quality or resource use regresses without an approved tradeoff, or the claimed gain is indistinguishable from noise. |

## 2. Keep ownership explicit

Use [build configuration](../buildSrc/src/main/kotlin/AppBuildConfig.kt), the [catalog](../gradle/libs.versions.toml), [wrapper](../gradle/wrapper/gradle-wrapper.properties) and [app script](../app/build.gradle.kts) as live sources. At writing, the app supports API 29+, targets 37 and compiles against 37.2. The Java toolchain is 27 with JVM target 17. Verify resolved artifacts and the selected variant before relying on an API. Guard newer calls and test both sides of changed platform behavior.

- Production Kotlin lives under `app/src/main/java/com/elovaire/music`. Use the declared package for imports and test filters. Tests occupy multiple directory trees. Search by symbol across source sets. Check registration and runtime reachability before assuming a client, flag or test fixture is shipped.
- Wire lifetimes and dependencies in `core` through the existing container, services and dependency contracts. Pass the smallest read or action interface needed. Keep concrete stores out of consumers and UI implementations out of core. Keep `domain/kernel` independent of Android, AndroidX and data implementations. Follow the [architecture checks](../buildSrc/src/main/kotlin/ArchitectureBoundaryCheckTask.kt).
- Put deterministic policy in pure functions, ordering and side effects in the owning coordinator, platform translation in adapters. Extend a large coordinator only for orchestration it owns. Extract a policy when it has independent invariants or duplicated decisions. Avoid pass-through layers, parallel service locators and speculative modules.
- Expose immutable snapshots. Publish fields that must agree together from one committed version. Derive projections from that version. Ensure equality detects meaningful changes. Never mutate a collection after publication.
- Keep ViewModels free of Activity and View references. Collect state with lifecycle-aware APIs. Store small reconstruction inputs in saved state, reload authoritative records after recreation, and persist acknowledged durable operations before relying on process survival. Keep side effects out of recomposition. Reattachment must neither repeat commands nor lose pending consent.
- Treat persisted keys, enum encodings, WorkManager class names, intent actions, media IDs, provider authorities and exported formats as versioned contracts. Trace existing installs, queued work and external readers before renaming or removing them.

References for [architecture](https://developer.android.com/topic/architecture/recommendations) and [saved state](https://developer.android.com/topic/libraries/architecture/viewmodel/viewmodel-savedstate).

## 3. Control time, work and failure

### Ownership and ordering

- Use the shortest scope that covers the promised lifetime. Tie each job, observer, listener, callback, permit and handle to a release path, including partial initialization. Make start and stop safe to repeat. A screen disappearing must not kill service playback or accepted durable work.
- Make suspend functions safe to call from main. Use `AppDispatchers` for blocking I/O and CPU work. Respect APIs with their own dispatchers or thread affinity. Keep main, Binder, player and audio callbacks short. Never wait synchronously for disk, network, a worker or another thread holding a contested lock.
- Use `AppClock.elapsedTimeMs()` for in-process budgets and intervals. Use wall time for calendar records and cross-reboot deadlines with validity bounds. Test clock rollback, expiry and reboot. Inject time and operation IDs via existing boundaries.
- Define ordering per resource. Serialize dependent edits. Coalesce equivalent refreshes. Cancel obsolete searches. Preserve every accepted non-interchangeable command or explicitly reject admission. Bound pending work, parallelism and buffered bytes. Specify behavior at capacity.
- A cancellation request cannot retract completed I/O. Capture the target identity and revision at admission. At commit, compare against current state **inside the same serialization boundary as the write**. Recheck before publishing delayed results. A check followed by suspension leaves a race. Prefer a conditional database update and inspect affected rows when ownership spans processes or workers.
- Keep locks and transactions short. Avoid external callbacks, network and provider calls inside them. Use a staged operation with revalidation across slow steps. Keep atomic state update lambdas free of effects because they can run repeatedly.
- Propagate coroutine cancellation through catch blocks and result wrappers. Cancel underlying calls or close streams where supported. Check cancellation inside long loops. Use scoped cleanup in `finally`. Restrict non-cancellable work to bounded cleanup or essential bookkeeping after an irreversible effect.

### Scheduling and recovery

Route work through existing admission policy. Defer optional startup and maintenance during critical interactions. Keep playback in its service lifecycle. For persistent work use the established WorkManager integration with a stable logical key, deliberate keep/replace semantics and relevant constraints. Pass IDs, reload durable state and revalidate authority on every run. Make each checkpoint safe to replay. Resolve the gap between a committed request and failed enqueue through reconciliation. Stop obsolete workers from publishing after removal or replacement.

Classify failures at the boundary using `classifyBackendFailure` and the correct operation kind where applicable. Keep causes available internally and sanitize diagnostics.

| Disposition | Required response |
|---|---|
| RetryableTransient | Retry only repeatable operations within one shared attempt and elapsed-time budget. Back off with jitter, respect server delays and stop on cancellation. |
| PermissionRequired, SourceUnavailable | Preserve prior data. Wait for authorization or a relevant availability change. Prevent retry loops. |
| MalformedInput | Isolate invalid optional fields. Reject malformed identity, authority, framing or required content. |
| Superseded | Release resources and discard stale output without changing newer state. |
| PermanentConflict, IntegrityFailure | Stop replacement or installation. Preserve recoverable evidence and require reconciliation or fresh authorization as applicable. |
| InvariantViolation | Fail the affected operation safely. Capture a sanitized diagnostic and add a reproducer. |

Use [coroutine practices](https://developer.android.com/kotlin/coroutines/coroutines-best-practices), [persistent work semantics](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/manage-work) and [ANR guidance](https://developer.android.com/topic/performance/vitals/anr).

## 4. Preserve library identity and completeness

**Distinguish the source object, its content revision, the app record and each occurrence in a collection.** A title is presentation metadata. A changed revision can invalidate cached bytes while the same track retains its favorites. Two occurrences of one track can have distinct queue positions.

- Use `MediaIdentityResolver` and `MediaIdPolicy.kt`. Respect MediaStore volume and row ID, SAF authority and document identity, direct file rules, source-scoped network paths and opaque server item IDs. The app ID validity rule excludes zero. A positive-only filter can discard valid records.
- Resolve moves through existing relocation and matching policies. Never merge ambiguous matches by title, basename or list position. Carry confirmed mappings through playlists, favorites, history, offline copies, playback checkpoints and caches. Test duplicates, source removal, same path with replaced content and equal item IDs on different servers.
- Recheck actual grants and volume availability at use. Use content resolver contracts and cancellable queries. Request only required columns. Bound tree traversal and guard against cycles. A null cursor, permission loss, unmounted volume, incomplete remote page or cancelled scan gives insufficient evidence for pruning.
- Scope each scan to source, roots, configuration and generation. Coalesce observer bursts while retaining changes arriving during a scan. Validate incremental checkpoints against the source version. Fall back to a scoped rebuild if continuity is lost. Advance the watermark only after its covered records persist.
- Allow deletion by absence only after an authoritative, complete enumeration of the same scope with no superseding edit. Preserve unvisited branches and deletion markers. Keep partial progress distinguishable from a complete snapshot. Route patches through `LibrarySnapshotPublisher` and verify derived indexes, albums, audiobooks and active queue metadata agree.
- For search and smart playlists, define locale, normalization, missing fields, tie-breakers and duplicate semantics. Compare incremental results with a full recomputation on the same fixture. Avoid repeated normalization, sorting or whole-library reads per keystroke.
- Treat files, tags, lyrics, artwork and server payloads as untrusted. Validate lengths against remaining bytes before arithmetic or allocation. Bound nesting, item count, pixels, decoded bytes and processing time. Handle truncated reads, invalid timestamps, unsupported containers and malformed optional tags. Preserve valid fallback sources. Do not silently rewrite unknown fields.

Consult [shared media access](https://developer.android.com/training/data-storage/shared/media) and [offline data design](https://developer.android.com/topic/architecture/data-layer/offline-first).

## 5. Make durable changes recoverable

### Database, preferences and backup

- Classify each field as user-owned, reconstructible, transient or secret. Define its single writer, lifetime, removal policy and backup eligibility. Keep relational invariants in Room and settings in the existing settings stores. Use atomic read-modify-write APIs. A failed write must leave the previous durable value usable.
- Commit related rows together. Enforce uniqueness and referential rules at the database boundary where appropriate. Avoid replacement semantics that accidentally cascade deletes. Bind query values and allowlist dynamic identifiers. Use stable ordering for pagination.
- For a schema change, inspect [exported schemas](../app/schemas) and all supported upgrade paths. Bump the version, register the migration, generate the new schema and preserve historical exports. Test fresh creation, the last upgrade and older supported chains with populated data. Assert IDs, relationships, defaults and user records after reopening. Schema validation alone misses semantic loss. Never use destructive fallback to repair user data.
- Keep serialized formats versioned. Bound and validate before applying. Distinguish missing, corrupt and unsupported future data. Preserve unreadable originals when recovery is possible. Test legacy reads and current round trips. Reject silent reset or overwrite on a decode error.
- Follow the [privacy and backup contract](privacy-policy.md) and actual backup rules. Resolve portable references against a sufficiently complete library. Stage and validate an explicit restore before applying it. A delayed automatic restore must respect newer edits and deletions. Repeating restore must preserve legitimate duplicates without duplicating effects.

### File writes, tag edits and deletion

Use `MediaMutationRuntime`, `MediaMutationJournal`, the verified file transaction and [mutation state machine](../app/src/main/java/com/elovaire/music/domain/kernel/MediaMutationStateMachine.kt). Use `DeviceDeleteCoordinator` for device deletion. A Room transaction cannot roll back a provider, file or server write.

1. Serialize by canonical target. Acquire multiple targets in the established stable order. Check identity, expected revision, capability, free space and permission. Bind any pending approval to the exact operation and targets. Persist required pending state before launching consent.
2. On return, reject stale, unrelated or already-consumed callbacks. Revalidate the target and grant. Denial, cancellation or failed pending-state persistence must leave no executable phantom request.
3. For replacement, prepare a private staged copy, close it and verify expected changes plus preserved audio and untouched metadata. Recheck the destination revision. Use the supported atomic or conditional write path. Retain recovery material until persisted verification succeeds.
4. Reopen the destination and verify the actual outcome. For deletion distinguish confirmed absence from denied or unavailable access. Publish confirmed changes once, invalidate only dependent caches and reconcile affected records. Report partial batch outcomes per target.
5. Exercise interruption on both sides of each durable boundary. Follow `DurableRecoveryRuntime` and the journal. Under the current state machine, pre-commit recovery maps to `Cancelled`, `Committed` to `NeedsRepair`, and `PersistedVerified` or `Published` to `Completed`. Inspect ambiguous external effects before replay or cleanup. Never blindly repeat a destructive call after a timeout.

See [Room migration testing](https://developer.android.com/training/data-storage/room/migrating-db-versions) and [SQLite performance](https://developer.android.com/topic/performance/sqlite-performance-best-practices).

## 6. Preserve playback across every entry point

- Trace commands from the app, notification, media buttons, Android Auto, widgets and external controllers through the existing session and playback owners. Apply caller and command authorization at the session boundary. Resolve supplied media IDs against accessible library records. Keep browse results bounded and IDs stable.
- Access each Media3 player on its application looper. Keep session, player, effects, focus, route observers and foreground notification lifetimes coordinated. Release each resource once. A late callback from a replaced player or outgoing crossfade must not change the active session.
- Update queue, active occurrence, index, source, repeat and shuffle coherently. Follow `normalizePlaybackQueue` for empty and invalid indices. Preserve the active occurrence through reorder, metadata refresh and restore. Define the successor when removing it. Check an empty queue, a single item, duplicate tracks, last-item removal and a rapid sequence of seek, skip and clear.
- Keep playback intent, buffering, actual output and interruption eligibility distinct. Only resume a still-current eligible interruption. Explicit pause, stop or replacement must invalidate obsolete resume work. Test focus loss and regain, unplug, route change, delayed media availability and service recreation with the screen closed.
- Persist queue structure and position against the same session identity. Reject late checkpoints from older sessions. Validate position against known duration and seekability. Preserve unknown-duration semantics. Restore without resurrecting removed sources or automatically overriding a newer command.
- Keep blocking reads, analysis, metadata parsing and avoidable allocation out of audio processing. Check sample format, channel count, frame alignment, buffer position, end-of-stream draining, seek flush and format changes. Bound decoder and sink recovery. Verify effect bypass, transition gain, clipping, gaps and audio-session rebinding with representative fixtures and real output routes when affected.

Check [Media3 threading](https://developer.android.com/media/media3/exoplayer/hello-world), [service playback](https://developer.android.com/media/media3/session/background-playback) and [audio focus](https://developer.android.com/media/optimize/audio-focus).

## 7. Protect network, offline and release boundaries

### Source and transfer rules

- Trace each protocol through registration, capability checks, reads, writes and tests. [Server implementation notes](server-library-implementation.md) describe work in progress. Confirm current wiring before extending it. Keep opaque server items separate from filesystem paths. Verify original-byte availability before enabling file operations.
- Scope credentials, sessions, connections, cache entries and partial downloads to the correct source and authorization context. Invalidate old handles on source edits, removal or connectivity generation changes. Recheck local-network access. Respect `NetworkOperationAdmission` so scans and downloads cannot exhaust playback capacity.
- Validate scheme, authority, port and path against the configured source. Reject traversal, ambiguous escaping and out-of-root targets. Revalidate redirects before forwarding credentials. Keep certificate, hostname and host-key checks intact. Use existing credential storage and redact authorization headers, query tokens, source addresses and raw exceptions.
- Define connection, read and total budgets. Enforce byte limits during streaming even without a declared length. Validate status, range start and end, total length, revision and actual byte count. A full response to a resume request must never be appended. On changed validators discard or quarantine incompatible partial bytes. Reopen at a verified offset only for the same representation.
- Use conditional writes when concurrency matters. Treat a failed precondition as conflict. After a lost acknowledgement reconcile remote state before retrying. Reject unsafe replacement when the protocol cannot satisfy required guarantees.
- Persist transfer ownership and checkpoints. Verify completed content before promotion and reconcile database/file disagreement on restart. Keep incomplete files out of playable results. A cancelled worker must not resurrect a removed download. Distinguish individual and collection ownership before deleting a shared copy. Never propagate local cache removal into remote deletion.

### Privacy and distribution

- Enforce each feature's authorization at the request boundary, including background paths. Respect separate gates for public metadata, online lyrics, configured music sources and updates. Send only documented fields. Keep diagnostics local and sanitized through `PrivacySafeLogging.kt`. Exclude secrets, media paths, listening history and raw payloads from logs, fixtures and reports.
- Review merged manifests, exported components, explicit intent targets, URI grants, FileProvider paths, mutable PendingIntents and backup exclusions when exposure changes. Validate incoming actions, types, sizes and permissions before I/O. Use the narrowest grant and revoke temporary access when finished.
- Preserve installation verification and update checks. Validate release origin, asset identity, checksum, package, version and Android-verified signing lineage before handing off to installation. A checksum delivered with the APK cannot establish publisher identity. Keep installation user-approved and qualification identities isolated.
- Keep dependency verification, repository restrictions, stable-version checks and wrapper checksums intact. Inspect resolved release dependencies and packaged native libraries. Use narrow, justified R8 rules and test the optimized path. Never expose signing material or weaken verification to unblock a build.

Use [Android security guidance](https://developer.android.com/privacy-and-security/security-best-practices), [Keystore](https://developer.android.com/training/articles/keystore) and [release optimization](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization).

## 8. Measure performance without sacrificing correctness

1. **Define the observable interval.** Start at the triggering event and end at useful completion. Measure cold launch through usable library or playback readiness when relevant. Moving work past first draw can shift the delay to the first command.
2. **Control variables.** Compare the same physical device, OS, build type, compilation mode, dataset, route, network conditions, cache state and thermal conditions. Separate cold and warm runs. Keep fixture preparation outside measurements. Run several iterations and inspect distribution, outliers and failed attempts.
3. **Locate the cause.** Use Perfetto to distinguish running, runnable, blocked and waiting time. Follow the dependency across threads. Inspect main-thread disk and Binder calls, lock holders, GC, queue depth and repeated invalidations. Use debug StrictMode and LeakCanary to diagnose issues. Measure release-like builds for performance claims.
4. **Reduce proven waste.** Eliminate unnecessary work before parallelizing it. Batch I/O, project required columns, inspect query plans on representative data and measure index write costs. Share expensive upstream work only for the lifetime that needs it. Decode artwork at required dimensions, bound caches by bytes, handle memory pressure and preserve source quality.
5. **Verify the tradeoff.** Repeat the baseline scenario and check neighboring flows. Compare typical and tail latency, memory after repeated cycles, CPU, bytes transferred and wakeups as applicable. Check audio underruns during scans or downloads. Keep existing project thresholds. If evidence is inconclusive, make no speed claim.

| Symptom | First measurement | Regression guard |
|---|---|---|
| Slow startup or first play | Startup trace, synchronous initialization, first database open, recovery and time to audio | Cold and warm starts with empty and populated libraries |
| Large-library slowdown | Rows read, query plan, sort and allocation counts, snapshot publications | Full scan versus one edited track, equivalent final state |
| Playback stalls | Buffer starvation, read latency, competing permits, decoder and sink events | Seek during transfer, network loss and route change |
| Memory growth | Retained owners, heap and native allocations, open descriptors, decoded byte totals | Repeated open, play, switch and release cycles |
| Idle battery use | Active jobs, polling, retries, wake locks and observer activity | Paused, backgrounded, offline and permission-denied states |

See [Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) and [Android memory management](https://developer.android.com/topic/performance/memory).

## 9. Verify the changed contract

Choose checks by risk. Start focused, then expand for shared contracts. Use the wrapper at repository root. Read the [root tasks](../build.gradle.kts), [selection logic](../buildSrc/src/main/kotlin/InstrumentationTestSelection.kt) and [benchmark configuration](../macrobenchmark/build.gradle.kts) if names or behavior change.

| Change | Minimum meaningful evidence |
|---|---|
| Pure policy, parser, reducer | Focused JVM test for normal, boundary and invalid input. Check invariants over representative sequences. |
| Coroutine ordering, retries, recovery | Control time and completion order. Pause A, commit B, release A and assert B survives both in memory and after reopen. Check cancellation releases admission. |
| Room, provider, files, backup | Device test with real platform boundary, populated fixtures, denied access, interrupted write and restart. Include migration and query-plan checks where affected. |
| Service, session, worker, widget | Exercise affected entry points without an Activity, background and restart paths. Use a physical device for affected audio routes and hardware. |
| Network or offline | Deterministic local fixtures for malformed, short, delayed, redirected and changed responses. Verify persisted bytes and cleanup. Use authorized test servers for protocol interoperability claims. |
| Shared architecture or resources | Compile affected variants, run relevant regression suites and `quickQuality`. Exercise API 29, changed API boundaries and target behavior as applicable. |
| Release, signing, native code, dependencies | Inspect merged and packaged results. Run relevant release gates and exercise a minified build with approved credentials and fixtures. |
| Documentation only | Check links, symbol names, command selection and diff against current sources. |

### Commands and limits

Run only applicable commands. Replace example filters with actual test declarations. Use an isolated test device and disposable media. Confirm the selected serial, installed package, signing configuration and fixtures before device work. Debug uses the `.qualification` suffix. Orchestrator is configured with `clearPackageData=false`. Give tests isolated state and clean up only what they own.

```sh
# Focused examples
./gradlew :app:testDebugUnitTest --tests '*PlaybackSessionStoreTest'
./gradlew :app:testDebugUnitTest --tests '*WebDavRangeIsolationTest'
./gradlew :app:connectedDebugAndroidTest -Papp.androidTestClass=elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabaseMigrationTest
./gradlew :app:queryPlanCheck

# Broader gates, selected independently
./gradlew quickQuality
./gradlew deviceQuality
./gradlew performanceQuality
./gradlew releaseQuality
./gradlew technicalQualification
```

- `quickQuality` covers debug unit tests, lint, Detekt and repository guardrails. `deviceQuality` runs connected correctness tests. Remove focused filters for full qualification.
- `performanceQuality` requires a physical device and includes benchmark metrics and Baseline Profile generation. Review generated changes separately. To compare fresh compatible results, run `./gradlew benchmarkRegressionCheck -Papp.benchmarkBaselineDir="$BASELINE_DIR" -Papp.benchmarkBaselineCommit="$BASELINE_COMMIT"` with both variables set to the verified baseline. The comparison can skip without a baseline. Inspect the result.
- `releaseQuality` includes quick checks and release readiness, including manifest, signing, native page size, artifact and dependency checks. `technicalQualification` combines device, performance and release gates. It does not imply a same-device regression comparison or authorize distribution.
- Use existing tests as patterns. For example, inspect `MediaFileMutationRecoveryTest`, `NetworkScanProcessDeathInstrumentedTest`, `PortableUserDataBackupRuntimeTest` and `PlaybackRecoveryInstrumentedTest`. Prefer controlled fakes for time, failure and ordering. Exercise Android contracts on Android. Activity recreation alone cannot demonstrate process-death recovery.

### Completion gate

- [ ] The original acceptance case, relevant failures and the next valid attempt work through the actual owner. Durable results survive reopen where promised.
- [ ] Tests assert observable outcomes and preserved data. No arbitrary sleeps, weakened assertions, blanket suppressions or production bypasses.
- [ ] Exit codes, selected classes, fresh results, executed counts and skips were inspected. Distinguish baseline failures, blocked checks and unverified assumptions from passing evidence.
- [ ] Performance claims have comparable measurements. Security and compatibility claims cover the relevant build and platform boundary.
- [ ] Review the complete diff and untracked files. Run `git diff --check` for tracked changes. Preserve unrelated work and remove task-owned temporary artifacts. Leave no credentials, test media or unsolicited generated files.

Use [Android testing strategies](https://developer.android.com/training/testing/fundamentals/strategies) and [AndroidJUnitRunner isolation guidance](https://developer.android.com/training/testing/instrumented-tests/androidx-test-libraries/runner).
