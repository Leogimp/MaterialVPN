# Domain Contract

## Constraints

`:core:domain` remains a pure-Kotlin JVM module. It may use Kotlin coroutines and kotlinx.serialization, but it may not import Android APIs, DataStore, OkHttp, CameraX, Compose, or `VpnService`.

Existing parsers, `ProfileDeduplicator`, config builders, `TunnelState`, and `TunnelStateMachine` remain the canonical implementations. New code must not duplicate protocol parsing, identity rules, or tunnel transitions.

## Identifiers and persisted models

Stable storage IDs stay separate from protocol identity. A VLESS UUID is a credential/identity field, not the Android row ID.

```kotlin
@JvmInline
value class ProfileId(val value: String)

@JvmInline
value class ConfigGroupId(val value: String)

enum class ConfigGroupType {
    MANUAL,
    SUBSCRIPTION,
}

data class StoredProfile(
    val id: ProfileId,
    val groupId: ConfigGroupId,
    val profile: VlessProfile,
    val latencyMs: Int? = null,
)

data class ConfigGroup(
    val id: ConfigGroupId,
    val name: String,
    val type: ConfigGroupType,
    val url: String? = null,
    val profiles: List<StoredProfile> = emptyList(),
    val lastRefreshEpochMs: Long? = null,
)

data class ConfigLibrary(
    val groups: List<ConfigGroup> = emptyList(),
    val selectedGroupId: ConfigGroupId? = null,
    val selectedProfileId: ProfileId? = null,
)
```

Rules:

- Exactly one Manual group may exist, and only when it contains at least one profile.
- Subscription groups exist even when their profile list is empty.
- `url` is non-null only for subscription groups.
- `selectedProfileId` must belong to `selectedGroupId`.
- Repository mutations preserve or repair selection deterministically.
- Unknown or duplicate IDs cannot create ambiguous selection.

## Settings

```kotlin
enum class TunStack {
    SYSTEM,
    GVISOR,
    MIXED,
}

data class AppSettings(
    val mtu: Int = 1400,
    val tunStack: TunStack = TunStack.SYSTEM,
)

object SettingsValidator {
    const val MIN_MTU = 128
    const val MAX_MTU = 10_000
    const val DEFAULT_MTU = 1400

    fun validate(settings: AppSettings): Boolean =
        settings.mtu in MIN_MTU..MAX_MTU
}
```

The UI keeps MTU as editable text. A use case or ViewModel validates before save. The repository accepts only valid `AppSettings`.

## Repository failures and state

```kotlin
enum class DataFailure {
    KEY_INVALIDATED,
    CORRUPT_DATA,
    UNSUPPORTED_SCHEMA,
    IO_ERROR,
}

sealed interface ConfigDataState {
    data object Loading : ConfigDataState
    data class Ready(val library: ConfigLibrary) : ConfigDataState
    data class Failed(val error: DataFailure) : ConfigDataState
}

sealed interface SettingsDataState {
    data object Loading : SettingsDataState
    data class Ready(val settings: AppSettings) : SettingsDataState
    data class Failed(val error: DataFailure) : SettingsDataState
}
```

`Loading` appears only during initial read. A decryption, key, corruption, or schema failure must surface as `Failed`; implementations must not replace it with an empty ready state.

```kotlin
enum class ConfigFailure {
    INVALID_PROFILE_LINK,
    INVALID_SUBSCRIPTION_URL,
    DUPLICATE,
    STORAGE_FAILURE,
}

sealed interface ConfigMutationResult {
    data class Success(
        val groupId: ConfigGroupId,
        val profileId: ProfileId? = null,
    ) : ConfigMutationResult

    data object Duplicate : ConfigMutationResult
    data class Failure(val error: ConfigFailure) : ConfigMutationResult
}
```

`ConfigFailure` must map to localized UI text. Implementations must not place raw URLs, profile links, exception messages, UUIDs, or passwords in this result.

## ConfigRepository

```kotlin
interface ConfigRepository {
    val state: StateFlow<ConfigDataState>

    suspend fun addManualLink(link: String): ConfigMutationResult

    suspend fun addSubscription(
        name: String,
        url: String,
    ): ConfigMutationResult

    suspend fun refreshSubscriptions(): RefreshSummary

    suspend fun deleteProfile(profileId: ProfileId): Boolean

    suspend fun selectGroup(groupId: ConfigGroupId)

    suspend fun selectProfile(profileId: ProfileId)

    suspend fun updateLatencies(
        latencies: Map<ProfileId, Int?>,
    )
}
```

Behavior:

- `addManualLink` parses with `VlessParser`, deduplicates with `ProfileDeduplicator`, creates the Manual group when needed, and selects the new group/profile.
- `addSubscription` validates the URL, creates the subscription group immediately, selects it, and persists before any network request.
- The use case supplies `Sub N` when the caller does not provide a name.
- `refreshSubscriptions` processes Manual as a no-op and remote groups with bounded concurrency.
- Refresh merges existing and incoming profiles, preserving the existing profile for each duplicate identity.
- Network, HTTP, parse, or empty-body failure keeps cached profiles and the existing selection.
- `deleteProfile` removes only the addressed stored record. If the Manual group becomes empty, remove the group. If a subscription becomes empty, keep its tab.
- `selectGroup` selects the first profile in that group when the previous selection does not belong to it.
- `selectProfile` selects its group first.
- `updateLatencies` ignores unknown IDs and stores `null` for timeout/unreachable results.

## Refresh results

```kotlin
enum class SubscriptionRefreshError {
    NETWORK,
    HTTP_STATUS,
    BODY_TOO_LARGE,
    PROFILE_LIMIT_EXCEEDED,
    MALFORMED_BODY,
    EMPTY_BODY,
    STORAGE,
}

data class SubscriptionRefreshResult(
    val groupId: ConfigGroupId,
    val succeeded: Boolean,
    val addedCount: Int,
    val error: SubscriptionRefreshError? = null,
)

data class RefreshSummary(
    val total: Int,
    val succeeded: Int,
    val failed: Int,
    val results: List<SubscriptionRefreshResult>,
)
```

The summary contains group IDs and counts, not subscription URLs or profile contents.

## SettingsRepository

```kotlin
sealed interface SettingsSaveResult {
    data object Saved : SettingsSaveResult
    data class Failure(val error: DataFailure) : SettingsSaveResult
}

interface SettingsRepository {
    val state: StateFlow<SettingsDataState>

    suspend fun save(settings: AppSettings): SettingsSaveResult
}
```

Settings share the encrypted snapshot with configuration data. A save must use the same serialized mutation path as profile changes so concurrent writes cannot lose updates.

## Import contract

```kotlin
enum class ImportFailure {
    EMPTY_INPUT,
    UNSUPPORTED_SCHEME,
    INVALID_PROFILE_LINK,
    INVALID_SUBSCRIPTION_URL,
}

enum class ImportTextMode {
    MANUAL,
    FILE,
    CLIPBOARD,
    QR,
}

sealed interface ImportRequest {
    data class ProfileLink(val link: String) : ImportRequest
    data class SubscriptionUrl(val url: String) : ImportRequest
    data class Invalid(val reason: ImportFailure) : ImportRequest
}

object ImportInputParser {
    fun parse(
        input: String,
        mode: ImportTextMode,
    ): ImportRequest
}
```

Rules:

- `MANUAL` trims the complete input and requires one supported value.
- `FILE`, `CLIPBOARD`, and `QR` select the first non-empty line whose trimmed prefix is `vless://`, `ss://`, `http://`, or `https://`, case-insensitively.
- Profile links must pass `VlessParser` before the parser returns `ProfileLink`.
- Subscription URLs must use HTTP(S), include a host, and omit URI user-info.
- Query tokens are allowed because subscriptions commonly use them.
- The parser returns domain failures, not exception text.

```kotlin
class ImportConfigUseCase(
    private val configRepository: ConfigRepository,
) {
    suspend fun invoke(request: ImportRequest): ConfigMutationResult
}
```

`Invalid` never reaches the repository. The use case returns the input failure unchanged.

## Ping contract

```kotlin
enum class PingOutcome {
    SUCCESS,
    TIMEOUT,
    UNREACHABLE,
    CANCELLED,
}

data class PingMeasurement(
    val latencyMs: Int?,
    val outcome: PingOutcome,
)

interface ProfilePinger {
    suspend fun measure(profile: VlessProfile): PingMeasurement
}
```

```kotlin
class PingProfilesUseCase(
    private val pinger: ProfilePinger,
    private val configRepository: ConfigRepository,
) {
    suspend fun invoke(
        profiles: List<StoredProfile>,
    ): Map<ProfileId, PingMeasurement>
}
```

Requirements:

- TCP connect only; do not promise ICMP behavior.
- Two-second per-profile timeout.
- At most eight concurrent probes.
- Run blocking socket work on `Dispatchers.IO`.
- Propagate coroutine cancellation.
- Return partial results when callers cancel.
- Persist one batch after probing, not one encrypted write per profile.
- `SUCCESS` requires a non-null latency; other outcomes store `null`.

## Tunnel use case

The full tunnel port appears in the [tunnel contract](tunnel.md).

```kotlin
sealed interface TunnelActionResult {
    data object Started : TunnelActionResult
    data object Stopped : TunnelActionResult
    data object NeedsVpnConsent : TunnelActionResult
    data object NoProfileSelected : TunnelActionResult
    data class Failed(val error: TunnelFailure) : TunnelActionResult
}

class TunnelSessionUseCase(
    private val controller: TunnelController,
    private val configRepository: ConfigRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun connect(profileId: ProfileId): TunnelStartResult

    suspend fun disconnect()

    suspend fun toggle(): TunnelActionResult
}
```

`connect` resolves the stored profile and current settings. `toggle` disconnects from `CONNECTING`, `CONNECTED`, or `RECONNECTING`; otherwise it connects the selected profile. `STOPPING` ignores duplicate toggle requests. `ERROR` and `REVOKED` require `reset()` before a new start.

## Normalized statistics math

```kotlin
data class SpeedRates(
    val downloadMbps: Double,
    val uploadMbps: Double,
)

object StatsCalculator {
    fun speeds(
        previous: TunnelStatsSnapshot?,
        current: TunnelStatsSnapshot,
    ): SpeedRates
}
```

Rules:

- Return zero for the first sample.
- Require matching non-null session IDs.
- Require `AVAILABLE` status and a positive elapsed delta.
- Treat a counter decrease as a reset, rebaseline it, and return zero for that sample.
- Clamp negative results to zero.
- Calculate Mbps as `deltaBytes * 8 / deltaMilliseconds / 1_000_000`.
- Return zero when the source is unavailable or the sample timestamp is invalid.

## Testing ownership

Domain tests live under `core/domain/src/test/kotlin`. Shared fake implementations live under `app/src/test/kotlin/com/materialvpn/testing` so Wave 3 feature agents can reuse them.

Required coverage includes import modes, invalid URLs, selection repair, deletion rules, refresh summaries, ping cancellation/concurrency, tunnel actions, first-sample speed, counter reset, session change, long gaps, and unavailable stats.
