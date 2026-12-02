# ADR 0003: Lifecycle and Statistics Semantics

## Status

Accepted for the complete frontend port.

## Context

Windows polls the Clash API from the WPF view model and stops UI polling when the window parks in the tray. Android has no tray, and the requested frontend has no foreground VPN service. The port therefore needs explicit rules for Activity recreation, backgrounding, process death, session time, and traffic samples.

The future Android engine may expose statistics through Clash API, libbox, or another source. The frontend must not encode one engine's response format.

## Decision

### Scope and ownership

- Repositories and `TunnelController` live at application scope.
- Feature ViewModels live at navigation-destination scope.
- `TunnelStatsSource` lives at application scope and exposes a cold `Flow`.
- Compose collects flows with `collectAsStateWithLifecycle`.
- ViewModels launch work in `viewModelScope`.
- No `GlobalScope` or unowned timer survives the UI lifecycle.

### Activity recreation

An active demo session survives Activity recreation because the controller and repositories live in the application graph. ViewModels reconnect to the same state flows.

Add Config preserves its draft with `SavedStateHandle`. Navigation Compose restores the back stack and selected destination.

### Backgrounding

Collection stops when the UI leaves the active lifecycle. The demo controller may keep its in-memory session while the process lives. No UI-only polling loop continues for a hidden screen.

Session duration uses `startedAtElapsedRealtime`, so resuming computes the correct duration without replaying missed ticks.

### Process death

Persisted profiles, subscriptions, settings, selections, and latency survive. The demo session does not.

After process death:

- Tunnel state initializes to `DISCONNECTED`.
- Session is null.
- Statistics are `IDLE`.
- The app does not auto-connect.

A future real backend may reconnect through its service, but that behavior belongs to the backend wave.

### Session statistics

`TunnelStatsSource` publishes normalized `TunnelStatsSnapshot` values:

- `IDLE` when no session exists.
- `AVAILABLE` for valid cumulative counters.
- `UNAVAILABLE` when a source cannot provide data.

The UI treats `UNAVAILABLE` differently from zero traffic. Sources do not calculate Mbps. `StatsCalculator` derives speeds from consecutive cumulative samples.

Speed rules:

- First sample returns zero.
- Samples must share a session ID.
- A counter decrease triggers a reset and returns zero for that sample.
- A non-positive elapsed delta returns zero.
- Negative results clamp to zero.
- Mbps uses decimal units: `deltaBytes * 8 / deltaMilliseconds / 1_000_000`.

### Demo statistics

The demo emits an initial zero sample and one synthetic sample per second while connected. It resets on each new session and stops when the session clears. Tests inject a clock and random seed.

### Error and retry state

`ERROR` and `REVOKED` require reset before another start. `STOPPING` ignores duplicate disconnect requests. Starting while already active is idempotent.

The future backend may emit `REVOKED` after Android revokes VPN permission and `RECONNECTING` during network handoff. The UI contract already covers both states.

## Consequences

### Benefits

- Activity rotation does not duplicate sessions or reset statistics.
- Backgrounding does not create hidden polling work.
- Process death leaves honest disconnected state.
- A future engine can replace the stats source without UI changes.
- Deterministic tests cover timing and counter resets.

### Costs

- The frontend does not keep a demo tunnel alive after process death.
- Real background VPN behavior needs a later service design.
- Sources must provide cumulative counters or adapt them before implementing the port.

## Verification

The [domain contract](../contracts/domain.md), [tunnel contract](../contracts/tunnel.md), and [test matrix](../test-matrix.md) define the required rotation, background, process-death, cancellation, session-reset, and source-unavailability checks.
