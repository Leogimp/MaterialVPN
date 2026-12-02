# Data Contract

## Responsibility

`:core:data` implements the repository and network ports defined in the [domain contract](domain.md). It owns encrypted persistence, subscription HTTP access, and TCP latency measurement. It does not own Compose state, camera code, tunnel state, or VPN services.

## Encrypted snapshot

### Storage shape

Persist one versioned `AppDataSnapshot` through DataStore. The snapshot contains:

- Schema version.
- Config groups and stored profiles.
- Subscription URLs and last-refresh timestamps.
- Selected group/profile IDs.
- Latency cache.
- App settings.

DTOs stay in `:core:data`. Mappers convert them to immutable domain models. Domain models must not expose persistence implementation types.

### DataStore location

Use an app-private DataStore file under `context.filesDir`, with a path equivalent to:

```text
files/datastore/material_vpn_snapshot
```

Keep `android:allowBackup="false"` and exclude data from cloud backup and device transfer. Do not place the snapshot in external storage or cache directories.

### Encryption envelope

Use AndroidKeyStore AES-GCM encryption with a non-exportable key.

Recommended key configuration:

- Alias: `materialvpn.snapshot.v1`.
- Purpose: encrypt and decrypt.
- Block mode: `GCM`.
- Padding: `NoPadding`.
- Key size: 256 bits when supported.
- Randomized encryption required.
- User authentication not required for this frontend build.

The key protects app-private data at rest. It does not protect against a rooted device, process memory inspection, or a compromised device.

Use a fresh 12-byte IV for every write. Bind the format version and schema version as GCM associated data. Serialize the plaintext snapshot with kotlinx.serialization, encrypt it, and write an envelope containing:

1. Four-byte magic value `MVPN`.
2. Envelope format version.
3. Snapshot schema version.
4. IV.
5. Ciphertext length.
6. Ciphertext and authentication tag.

Reads must bound envelope and plaintext sizes before allocation. Wave 1 should set `MAX_SNAPSHOT_BYTES` to 64 MiB unless device measurements justify a different limit.

### Atomicity and concurrency

- DataStore provides atomic file replacement.
- Serialize all read-modify-write operations through one mutex.
- Update the in-memory `StateFlow` only after DataStore accepts the write.
- A failed write leaves the previous published state intact.
- Batch ping latency updates into one snapshot mutation.
- Do not perform network or socket work while holding the persistence mutex.

### Failure behavior

| Condition | Required behavior |
| --- | --- |
| No existing snapshot | Publish defaults in `Ready` after initialization |
| Valid snapshot | Decrypt, validate schema, map, publish `Ready` |
| Wrong magic/format version | Publish `Failed(UNSUPPORTED_SCHEMA)` |
| Newer schema version | Publish `Failed(UNSUPPORTED_SCHEMA)`; do not guess a downgrade |
| Authentication failure/tampering | Publish `Failed(CORRUPT_DATA)` |
| Missing or permanently invalidated key | Publish `Failed(KEY_INVALIDATED)` |
| Other I/O failure | Publish `Failed(IO_ERROR)` |

Keep ciphertext after a failure. Do not delete or overwrite it during initialization. A future recovery/export flow may operate on the preserved file.

### Schema migration

- Start at schema version 1.
- Add explicit migrations for later schema changes.
- Reject unknown future versions.
- Never silently drop unknown profiles, subscriptions, or settings.
- Migration tests must verify both old-to-new conversion and failure rollback.

## Repository behavior

`ConfigRepositoryImpl` and `SettingsRepositoryImpl` share one snapshot store and one mutation coordinator.

### Selection repair

After add, delete, or refresh:

1. Keep the selected group when it still exists.
2. Keep the selected profile when it still belongs to that group.
3. Otherwise select the first profile in the selected group.
4. Otherwise prefer Manual when it contains profiles.
5. Otherwise select the first group containing profiles.
6. Otherwise select the first group.
7. Otherwise clear selection.

### Subscription refresh

Use the existing `SubscriptionParser` and `ProfileDeduplicator`.

Refresh algorithm:

1. Snapshot remote groups.
2. Fetch at most four subscriptions concurrently.
3. Fetch each URL with a 15-second timeout and at most one retry after a 500 ms delay.
4. Reject non-HTTP(S) final URLs.
5. Read at most 5 MiB plus one byte from the response stream.
6. Decode UTF-8 and pass the body to `SubscriptionParser`.
7. Treat an empty parsed profile list as `EMPTY_BODY` when cached profiles exist.
8. Merge existing profiles before incoming profiles, preserving the first duplicate.
9. Persist each successful group update.
10. Keep cached profiles and selection on every failure.

Do not log request URLs, authorization headers, response bodies, profile names, or parsed links. A debug logger may record group ID, status code, byte count, duration, and domain error code.

### TCP ping

`TcpProfilePinger` implements `ProfilePinger`.

- Use `Socket.connect` with a two-second timeout on `Dispatchers.IO`.
- Resolve the host and port from `VlessProfile`.
- Return `TIMEOUT` on timeout, `UNREACHABLE` on connection failure, and `CANCELLED` when coroutine cancellation interrupts the operation.
- Do not send application data.
- Do not treat a successful TCP handshake as proof that the proxy works.
- `PingProfilesUseCase` owns the eight-way concurrency limit and batch persistence.

## Subscription remote data source

```kotlin
sealed interface SubscriptionFetchResult {
    data class Success(val body: String) : SubscriptionFetchResult
    data class Failure(val error: SubscriptionRefreshError) : SubscriptionFetchResult
}

interface SubscriptionRemoteDataSource {
    suspend fun fetch(url: String): SubscriptionFetchResult
}
```

`OkHttpSubscriptionRemoteDataSource` requirements:

- Validate HTTP(S) scheme and host before request creation.
- Reject URI user-info.
- Send a stable Android user agent.
- Apply connect/read/write timeouts.
- Follow redirects only while the final URL remains HTTP(S).
- Enforce the byte cap while streaming.
- Close the response body on every path.
- Convert cancellation to coroutine cancellation, not a generic network failure.

## File and clipboard import boundary

The Android adapters live in `:app` because they use `ContentResolver`, `Uri`, and clipboard APIs. They implement this port:

```kotlin
sealed interface ImportReadResult {
    data class Success(val text: String) : ImportReadResult
    data class Failure(val reason: ImportReadFailure) : ImportReadResult
}

enum class ImportReadFailure {
    CANCELLED,
    TOO_LARGE,
    UNREADABLE,
}

interface ConfigImportSource {
    suspend fun readDocument(uri: Uri): ImportReadResult
    suspend fun readClipboard(): ImportReadResult
}
```

Requirements:

- File selection uses `OpenDocument`; no storage permission.
- File and clipboard reads cap content at 5 MB.
- Clipboard reads occur only after explicit user action.
- The pure `ImportInputParser` selects the first supported line.
- Imported text does not enter logs, crash reports, or analytics.

## Proposed implementation files

These paths are planned for Wave 2. Wave 0 does not create them.

```text
core/data/src/main/kotlin/com/materialvpn/core/data/
├── di/DataModule.kt
├── persistence/
│   ├── AppDataSnapshot.kt
│   ├── EncryptedSnapshotCipher.kt
│   ├── EncryptedAppDataSerializer.kt
│   ├── AppDataStore.kt
│   └── SnapshotMapper.kt
├── remote/
│   ├── SubscriptionRemoteDataSource.kt
│   └── OkHttpSubscriptionRemoteDataSource.kt
├── repository/
│   ├── ConfigRepositoryImpl.kt
│   └── SettingsRepositoryImpl.kt
└── ping/TcpProfilePinger.kt
```

## Required tests

### Unit tests

- Snapshot mapping and selection repair.
- Manual-group removal.
- Empty subscription tab retention.
- Duplicate profile behavior.
- Refresh merge ordering.
- Structured failure mapping.
- Concurrent mutation serialization with a fake store.
- Ping timeout/unreachable/cancellation with a local server.
- Subscription size, timeout, redirect, HTTP, malformed, and empty-body cases with MockWebServer.

### Instrumented tests

- Encrypt/decrypt round trip.
- Fresh IV on repeated writes.
- Ciphertext lacks plaintext profile links, UUIDs, passwords, and subscription URLs.
- Tamper detection.
- Missing/invalid key behavior.
- Unsupported envelope/schema behavior.
- DataStore recovery after process recreation.
- No plaintext snapshot remains in app-private storage.

## Security acceptance

- No credentials appear in source-controlled fixtures beyond obvious fake values.
- No repository API returns raw secret-bearing exception text.
- No backup or device-transfer path restores unusable ciphertext.
- Release logs redact subscription tokens and profile secrets.
