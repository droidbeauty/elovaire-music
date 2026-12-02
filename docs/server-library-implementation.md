# Server-library implementation notes

This work is in progress. Existing SMB and HTTPS WebDAV sources remain the only integrated protocols. Offline downloads, persistent audio caching, resumable indexing, OpenSubsonic, Jellyfin, SFTP, discovery, and the requested server settings screen are not yet implemented.

## Streaming and identity

SMB playback uses a synchronous, per-handle sequential read window, growing from 16 KiB to 256 KiB. Metadata and artwork reads retain their existing behavior. Each seek opens a new handle. The buffer checks source, credential, permission, and network generations before exposing data. WebDAV requests explicitly request identity encoding and reject encoded media responses; range support is determined by each response rather than remembered for an entire source. Inventory relocation requires a unique source-provided item ID and an absent old path; an ETag and size do not establish identity across paths.

## Evidence and limits

A deterministic 1 MiB in-memory sequential fixture with 4 KiB consumer reads requires 256 upstream reads without buffering and fewer than 16 with the window. This is a request-count simulation, not an SMB server, latency, throughput, memory, or playback benchmark. Real NAS, device, crossfade, cancellation, and network transition measurements remain necessary. Test sources are excluded from version control by the repository's existing `.gitignore` and currently exist only in the local workspace.

Focused checks used during development:

```sh
./gradlew :app:testDebugUnitTest --tests '*NetworkPlaybackReadAheadTest'
./gradlew :app:testDebugUnitTest --tests '*NetworkConnectivityReducerTest'
./gradlew :app:testDebugUnitTest --tests '*WebDavRangeIsolationTest'
./gradlew :app:testDebugUnitTest --tests '*NetworkLibraryScannerTest'
./gradlew :app:testDebugUnitTest --tests '*network*' --tests '*NetworkPlaybackReadTest'
```

## Remaining work

Implement revision-validated streaming recovery and persistent cache, then durable verified offline downloads and reconciliation, resumable generation-safe indexing, structured server and SFTP integrations, discovery and policies, and complete localized UI. Evaluate DLNA and lower-priority protocols against the requested security and maintainability gates. Add migration, device, server, accessibility, localization, and performance verification before treating the subsystem as complete.
