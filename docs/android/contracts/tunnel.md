# Tunnel and Statistics Contract

## Boundary

This contract separates frontend state from Android VPN platform work. Wave 2 implements a demo behind these ports. A later backend wave implements the same ports with a real engine.

The demo must not call `VpnService`, request VPN consent, open a tun interface, route traffic, bind a socket through a VPN, or post a foreground notification.

## Existing state machine

Reuse `com.materialvpn.core.domain.tunnel.TunnelState` and `TunnelStateMachine` without changes:

```text
DISCONNECTED
PREPARING
CONNECTING
CONNECTED
RECONNECTING
STOPPING
ERROR
REVOKED
```

The controller serializes calls and remains the only publisher of tunnel state. It must ignore stale delayed work after a newer start, stop, reset, or disposal.

## Controller types

```kotlin
enum class TunnelMode {
    DEMO,
    REAL,
}

data class TunnelSession(
    val sessionId: String,
    val profileId: ProfileId,
    val startedAtElapsedRealtime: Long,
)

enum class TunnelFailure {
    NO_PROFILE,
    INVALID_SETTINGS,
    CANCELLED,
    ENGINE_FAILURE,
    UNKNOWN,
}

sealed interface TunnelStartResult {
    data object Started : TunnelStartResult
    data object NeedsVpnConsent : TunnelStartResult
    data class Failed(val error: TunnelFailure) : TunnelStartResult
}

interface TunnelController {
    val mode: TunnelMode

    val state: StateFlow<TunnelState>

    val session: StateFlow<TunnelSession?>

    suspend fun start(
        profile: VlessProfile,
        settings: AppSettings,
    ): TunnelStartResult

    suspend fun stop()

    fun reset()
}
```

Contract rules:

- Initial state is `DISCONNECTED`; initial session is `null`.
- `start` validates settings and moves through `PREPARING` and `CONNECTING`.
- Publish a non-null session at the transition to `CONNECTED`.
- `NeedsVpnConsent` is reserved for the future Android backend. The demo never returns it.
- `stop` accepts `PREPARING`, `CONNECTING`, `CONNECTED`, and `RECONNECTING`, moves through `STOPPING`, then publishes `DISCONNECTED` and clears the session.
- Duplicate `stop` calls during `STOPPING` are idempotent.
- `reset` moves `ERROR` or `REVOKED` to `DISCONNECTED` and clears session/error state.
- Starting from `ERROR` or `REVOKED` fails until reset.
- Starting while active is idempotent and does not create a second session.
- Cancelling the caller's coroutine during start cancels pending demo work and restores a safe non-connected state.

## Time source

Domain and demo tests require a deterministic clock.

```kotlin
interface ElapsedTimeClock {
    fun elapsedRealtime(): Long
}
```

The Android implementation returns `SystemClock.elapsedRealtime()`. Tests inject a fake clock. Do not use wall-clock time for session duration because clock changes and timezone changes must not alter elapsed time.

## Demo controller

`DemoTunnelController` lives in `:core:tunnel` and uses the existing state machine.

Default timings, overridable in tests:

| Transition | Delay |
| --- | --- |
| `START` to `PREPARED` | 600 ms |
| `PREPARED` to `CORE_CONNECTED` | 400 ms |
| `DISCONNECT` to `STOPPED` | 150 ms |

Implementation requirements:

- Hold a mutex around state transitions and session replacement.
- Allocate a new session ID for each successful start.
- Increment a generation token for every start/stop/reset.
- Check the generation after every delay.
- Cancel pending jobs on stop.
- Expose `TunnelMode.DEMO`.
- Keep the active profile ID and settings only in memory.
- Do not persist a demo session as connected.

The demo may expose failure/revocation through test fakes, but it must not randomly fail during normal use.

## Statistics types

```kotlin
enum class TunnelStatsStatus {
    IDLE,
    AVAILABLE,
    UNAVAILABLE,
}

enum class TunnelStatsSourceKind {
    SIMULATED,
    ENGINE,
}

data class TunnelStatsSnapshot(
    val sessionId: String?,
    val status: TunnelStatsStatus,
    val downloadedBytes: Long = 0,
    val uploadedBytes: Long = 0,
    val sampledAtElapsedRealtime: Long = 0,
    val source: TunnelStatsSourceKind = TunnelStatsSourceKind.SIMULATED,
)

interface TunnelStatsSource {
    fun observe(
        session: StateFlow<TunnelSession?>,
    ): Flow<TunnelStatsSnapshot>
}
```

Rules:

- Emit `IDLE` with null session and zero counters when no session exists.
- Emit an initial `AVAILABLE` zero sample when a session starts.
- Emit cumulative, monotonic counters for that session.
- Reset counters and timestamps for each new session.
- Emit `IDLE` when the session clears.
- Use `UNAVAILABLE` when a real source cannot provide data. Unavailable is distinct from zero traffic.
- Never expose endpoint URLs, bearer secrets, engine JSON, or engine exceptions.
- `StatsCalculator` in the domain module derives speeds; sources publish counters only.

## Demo statistics source

`DemoTunnelStatsSource` observes the controller's session flow and emits one sample per second while a session exists.

`DemoTrafficGenerator` requirements:

- Accept an injectable random source and clock for deterministic tests.
- Generate positive byte deltas.
- Keep download and upload counters monotonic within a session.
- Avoid overflow by clamping deltas before `Long.MAX_VALUE`.
- Reset all generator state when the session ID changes.
- Stop timer work when the session becomes null or the collector cancels.
- Mark every sample `SIMULATED`.

A deterministic test seed must produce repeatable snapshots. Normal UI use may use a random seed.

## UI state mapping

| Tunnel state | Home label | Orb action | Demo qualifier |
| --- | --- | --- | --- |
| `DISCONNECTED` | Off | Connect | Demo mode badge |
| `PREPARING` | Preparing | Disconnect/cancel | Demo mode badge |
| `CONNECTING` | Connecting | Disconnect/cancel | Demo mode badge |
| `CONNECTED` | Protected | Disconnect | “Simulated connection; no traffic is routed” |
| `RECONNECTING` | Reconnecting | Disconnect | Demo mode badge |
| `STOPPING` | Disconnecting | Disabled | Demo mode badge |
| `ERROR` | Connection failed | Retry after reset | Error detail without secrets |
| `REVOKED` | Permission revoked | Retry after reset | Reserved for future backend/test fakes |

The UI must not display “Protected” without a visible Demo qualifier while `TunnelMode.DEMO` is active.

## Future real backend

A later implementation may:

- Return `NeedsVpnConsent` before starting the engine.
- Publish `REVOKED` when Android revokes VPN access.
- Publish `RECONNECTING` during network handoff.
- Implement `TunnelStatsSourceKind.ENGINE` from Clash API or libbox.
- Publish `UNAVAILABLE` during source startup or failure.

Those changes must not require screen-state redesign.

## Tests

Required demo tests:

- Normal start/stop path.
- Start idempotency.
- Stop during `PREPARING` and `CONNECTING`.
- Rapid alternating taps.
- Stale callback rejection by generation.
- Reset from `ERROR` and `REVOKED`.
- Start rejection before reset.
- Session ID changes per connection.
- Session clears on stop.
- Stats initial zero sample.
- Stats monotonicity and reset.
- Collector cancellation stops timer work.
- Deterministic output under a fixed seed/clock.
- No network or Android VPN API references in the demo module.
