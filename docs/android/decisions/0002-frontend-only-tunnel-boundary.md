# ADR 0002: Frontend-Only Tunnel Boundary

## Status

Accepted for Waves 0–4.

## Context

The Android project has a pure tunnel state machine and config builders, but it has no VPN service, native engine, repository, or UI beyond the migration status screen. The requested port covers the complete frontend. Native VPN connectivity remains a separate backend effort with unresolved libbox and physical-device validation work.

The Windows UI couples connection state and Clash API polling to `CoreController`. Copying that coupling would force the frontend waves to solve VPN consent, foreground services, and engine lifecycle.

## Decision

Define `TunnelController` and `TunnelStatsSource` ports in `:core:domain`. Implement both with demo classes in `:core:tunnel` for Waves 0–4.

The demo controller:

- Uses `TunnelStateMachine`.
- Simulates preparation, connection, and shutdown.
- Publishes an in-memory session.
- Never opens a socket for tunnel traffic.
- Never calls `VpnService`.
- Never requests VPN consent.
- Never posts a notification.

The demo statistics source:

- Emits synthetic cumulative counters while a demo session exists.
- Labels samples `SIMULATED`.
- Resets counters per session.
- Stops when the session ends or collection cancels.

The UI displays a Demo badge. In demo `CONNECTED` state it displays “Protected” only with the qualifier “Simulated connection; no traffic is routed.”

## Included frontend network activity

The frontend may use network access for:

- Subscription HTTP fetching.
- TCP latency probes.

The QR scanner may use the camera. These activities do not make the app a VPN and must not be described as tunnel traffic.

## Excluded work

Waves 0–4 must not add:

- libbox or another native engine.
- `VpnService`.
- `BIND_VPN_SERVICE`.
- `VpnService.prepare` or an Android VPN consent launcher.
- Foreground service permissions or service types.
- A persistent VPN notification or notification channel.
- Real traffic routing, DNS, socket protection, or network handoff.
- A real Clash API/libbox statistics adapter.
- Physical-device VPN traffic tests.

`TunnelStartResult.NeedsVpnConsent` and `TunnelState.REVOKED` remain in the contract so the future backend can use them without a screen redesign. The demo does not emit them during normal operation.

## Backend handoff

A later backend wave will:

1. Implement the same controller and statistics ports.
2. Add the VPN service, consent coordinator, and notification.
3. Add required manifest permissions and service declarations.
4. Replace demo bindings in the application graph.
5. Replace `TunnelMode.DEMO` presentation with real-engine presentation.
6. Run physical-device routing, DNS, socket-protection, revocation, shutdown, and handoff tests.

Screens, repositories, and use cases should remain unchanged.

## Consequences

### Benefits

- Feature agents can implement the full product UI without native engine uncertainty.
- Tests use deterministic state and traffic samples.
- The backend seam stays explicit and replaceable.
- The release cannot accidentally imply active VPN protection while only demo state exists.

### Costs

- Demo connection and statistics do not prove proxy reachability.
- The frontend needs clear Demo labeling.
- Real Android consent and notification UX arrives in the backend wave.

## Verification

The [tunnel contract](../contracts/tunnel.md) defines the exact ports and demo behavior. The [test matrix](../test-matrix.md) includes deterministic tunnel tests and a manifest guard that rejects VPN/service/notification declarations during the frontend waves.
