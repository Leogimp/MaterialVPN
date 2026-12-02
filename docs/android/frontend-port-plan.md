# Android Complete Frontend Port Plan

## Status

Wave 0 defines the contracts and implementation sequence. It changes documentation and safe fixtures only. Android source and build files remain untouched until Wave 1.

## Product scope

The port delivers the Windows Home, Configs, Statistics, Settings, Add Config, and QR experiences as native Kotlin/Jetpack Compose screens. It includes real encrypted persistence, subscription fetching, file/clipboard/QR import, settings, TCP ping, feature ViewModels, navigation, accessibility, and tests.

A replaceable demo implementation supplies tunnel state and simulated traffic statistics. It does not start a VPN or route traffic. libbox, `VpnService`, consent, foreground notification, and physical-device traffic testing belong to a later backend wave.

The [parity matrix](parity-matrix.md) records each Windows behavior and its Android disposition.

## Architecture

### Modules

| Module | Status after Wave 1 | Responsibility |
| --- | --- | --- |
| `:app` | Existing, extended | Compose screens, feature ViewModels, navigation, camera UI, Android import adapters, manual composition root |
| `:core:domain` | Existing, extended | Models, repository ports, tunnel ports, use cases, normalized statistics calculations |
| `:core:data` | New | Encrypted DataStore snapshot, repositories, OkHttp subscription fetcher, TCP pinger |
| `:core:tunnel` | New | Demo controller and demo statistics source; future home for the real backend |

The existing pure-Kotlin parsers, deduplicator, config builders, and state machine remain in `:core:domain`. Later agents must reuse them.

### Package ownership in `:app`

| Package | Owner |
| --- | --- |
| `com.materialvpn.ui.theme` | Wave 1 UI foundation |
| `com.materialvpn.ui.components` | Wave 1 UI foundation |
| `com.materialvpn.ui.format` | Wave 1 UI foundation |
| `com.materialvpn.ui.accessibility` | Wave 1 UI foundation |
| `com.materialvpn.feature.home` | Wave 3 Home |
| `com.materialvpn.feature.configs` | Wave 3 Configs |
| `com.materialvpn.feature.stats` | Wave 3 Statistics |
| `com.materialvpn.feature.settings` | Wave 3 Settings |
| `com.materialvpn.feature.addconfig` | Wave 3 Add Config |
| `com.materialvpn.feature.qr` | Wave 3 QR |
| `com.materialvpn.platform` | Wave 2 platform imports |
| `com.materialvpn.di` | Wave 4 integration |
| `com.materialvpn.ui.navigation` | Wave 4 integration |

### State ownership

- Repositories own profiles, groups, selections, settings, and latency cache.
- `TunnelController` owns tunnel and session state.
- `TunnelStatsSource` owns normalized traffic samples.
- Feature ViewModels own transient screen state and user-intent jobs.
- Navigation Compose owns top-level and modal destinations.
- `SavedStateHandle` owns the Add Config draft.
- Repositories and tunnel objects live at application scope. ViewModels live at navigation-destination scope.

## Wave summary

| Wave | Objective | May run in parallel | Gate |
| --- | --- | --- | --- |
| 0 | Freeze scope, contracts, security/lifecycle decisions, fixtures, and ownership | Documentation workstreams | All Wave 0 artifacts exist; no Android source/build changes |
| 1 | Create modules, domain contracts, shared design system, and test fakes | Domain and UI work after build setup | Modules compile; domain/design-system tests pass |
| 2 | Implement encrypted persistence, subscriptions, ping, imports, and demo tunnel | Four disjoint workstreams | Data/tunnel/import tests pass, including encrypted-store instrumentation |
| 3 | Implement all feature screens and ViewModels | Six feature agents | Feature tests pass; shared files remain untouched |
| 4 | Integrate navigation/DI, polish, run end-to-end checks, update CI/docs | QA and CI after shell integration | Full frontend acceptance passes with no VPN backend artifacts |

## Wave 0: plan and contracts

### Tasks

1. **W0.1 Parity inventory.** Map Windows behavior to Port, Adapt, or Defer.
2. **W0.2 Contract freeze.** Publish exact domain, data, tunnel, and UI signatures.
3. **W0.3 Decision records.** Freeze encrypted storage, frontend-only tunnel boundary, lifecycle, and stats semantics.
4. **W0.4 Test matrix and fixtures.** Define test coverage and add documentation-only sample data.

### Artifacts

- `docs/android/parity-matrix.md`
- `docs/android/frontend-port-plan.md`
- `docs/android/contracts/domain.md`
- `docs/android/contracts/data.md`
- `docs/android/contracts/tunnel.md`
- `docs/android/contracts/ui.md`
- `docs/android/decisions/0001-encrypted-snapshot-store.md`
- `docs/android/decisions/0002-frontend-only-tunnel-boundary.md`
- `docs/android/decisions/0003-lifecycle-and-stats.md`
- `docs/android/test-matrix.md`
- `shared/fixtures/frontend/README.md`
- `shared/fixtures/frontend/manual_links.txt`
- `shared/fixtures/frontend/subscription_plain.txt`
- `shared/fixtures/frontend/subscription_base64.txt`

### Gate

All artifacts exist, use safe fixtures, and agree on public contracts. No unresolved decision blocks Wave 1.

## Wave 1: foundation

### W1.1 Build and module scaffold

**Owner:** Build agent.  
**Depends on:** Wave 0 gate.

Own all Gradle files, version catalog entries, module lockfiles, manifest changes, backup rules, and test-runner configuration. Add `:core:data` and `:core:tunnel`. Pin compatible coroutine, DataStore, OkHttp, Navigation, lifecycle, window-size-class, CameraX, ML Kit, and test dependencies.

Add only `CAMERA` to the existing `INTERNET` permission. Keep backup disabled and add data-extraction exclusions. Do not add VPN, foreground-service, or notification permissions.

**Acceptance:** Modules configure and compile; dependency locking succeeds; the merged manifest has no VPN/service/notification declarations.

### W1.2 Domain contracts and test fakes

**Owner:** Domain agent.  
**Depends on:** W1.1 dependency setup.

Implement the models, ports, use cases, and statistics math defined in the [domain contract](contracts/domain.md) and [tunnel contract](contracts/tunnel.md). Add shared fake repositories, pinger, controller, and stats source for feature tests.

**Acceptance:** Existing domain tests pass; import and stats edge cases pass; `:core:domain` has no Android dependency.

### W1.3 Shared UI foundation

**Owner:** UI foundation agent.  
**Depends on:** W1.1.

Create the Material theme, shared cards/headers/badges/metrics/profile/import/state components, locale-aware formatters, reduced-motion support, common strings, and Compact/Expanded previews.

**Acceptance:** Components use semantic color/type/shape roles; previews cover both width classes; feature agents need no shared-theme edits.

## Wave 2: data and demo infrastructure

### W2.1 Encrypted persistence and repositories

**Owner:** Data persistence agent.  
**Depends on:** W1.1, W1.2.

Implement the encrypted snapshot, DataStore serializer, mappers, `ConfigRepositoryImpl`, `SettingsRepositoryImpl`, and `DataModule` described in the [data contract](contracts/data.md).

**Acceptance:** Round-trip, tamper, key-loss, schema-version, process-recreation, and plaintext-leak tests pass.

### W2.2 Subscription fetching and TCP ping

**Owner:** Network/data agent.  
**Depends on:** W1.2.

Implement bounded OkHttp subscription fetching and the cancellable TCP pinger. Reuse `SubscriptionParser` and `ProfileDeduplicator`.

**Acceptance:** MockWebServer and local-socket tests cover limits, failures, cache retention, timeout, cancellation, and concurrency.

### W2.3 Demo tunnel and statistics

**Owner:** Tunnel demo agent.  
**Depends on:** W1.2.

Implement `DemoTunnelController`, `DemoTunnelStatsSource`, and deterministic traffic generation using `TunnelStateMachine`.

**Acceptance:** State transitions, rapid taps, stop-during-connect, stale callbacks, counter reset, and session isolation pass deterministic tests. The module contains no VPN or network code.

### W2.4 File and clipboard adapters

**Owner:** Platform import agent.  
**Depends on:** W1.1 and the frozen import contract.

Implement `ConfigImportSource` and its Android `ContentResolver`/clipboard adapter. Add a fake for tests.

**Acceptance:** Reads are size-bounded and structured; no storage permission or content logging appears.

## Wave 3: feature screens

All six agents start after the Wave 2 gate. They own disjoint packages and resource files.

| Task | Screen | Required behavior |
| --- | --- | --- |
| W3.1 | Home | Status, procedural orb/curls, current config navigation, speed cards, demo labeling, reduced motion |
| W3.2 | Configs | Tabs, selection, list, explicit connect, guarded delete, Add/Update/Ping, empty/loading/error states |
| W3.3 | Statistics | Monotonic session time, totals, current config, latency, library count, unavailable/simulated states |
| W3.4 | Settings | MTU validation, stack selection, encrypted save, About/version/data directory |
| W3.5 | Add Config | File/clipboard/QR/manual import, live errors, IME actions, draft restoration, explicit confirmation |
| W3.6 | QR scanner | CameraX preview, permission rationale/denial, torch, one-shot result, lifecycle cleanup |

Each agent owns its ViewModel, route wrapper, stateless screen, previews, tests, and `strings_<feature>.xml`.

**Acceptance:** Feature unit and Compose tests pass; all text is localized; touch targets, semantics, large fonts, RTL, and reduced motion pass; demo claims remain explicit.

## Wave 4: integration and verification

### W4.1 Shell, navigation, and composition root

**Owner:** Integration agent.  
**Depends on:** Wave 3 gate.

Replace `MigrationStatusScreen`, enable edge-to-edge, add adaptive navigation and modal routes, construct the application graph, and bind ViewModels. Remove obsolete foundation strings.

**Acceptance:** Navigation/back stack, Activity recreation, process death, insets, and modal behavior pass.

### W4.2 End-to-end and accessibility checks

**Owner:** QA agent.  
**Depends on:** W4.1 shell availability.

Run the flows in the [test matrix](test-matrix.md), including import, persistence, demo session, settings, subscriptions, ping, QR permission, font scale, RTL, and reduced motion.

**Acceptance:** All automated and manual checks pass; a manifest test confirms the backend boundary.

### W4.3 CI and documentation

**Owner:** CI/docs agent.  
**Depends on:** W4.1.

Extend Android CI to all new unit-test tasks and update `android/README.md` with the implemented frontend and deferred backend.

**Acceptance:** CI describes the demo accurately and runs formatting, tests, assembly, and lint.

### W4.4 Final fixes

Apply defects sequentially after W4.2 and W4.3. Original feature owners join only when a fix belongs to their package.

## Parallelization boundaries

1. Build files, manifest, version catalog, and lockfiles have one owner per wave.
2. Domain/UI foundation work starts only after dependency setup.
3. Wave 2 persistence, network, tunnel, and platform-import agents own separate paths.
4. Wave 3 feature agents do not edit theme, components, navigation, Gradle, manifest, or another feature package.
5. Feature resource files stay separate. The existing `strings.xml` belongs to Wave 4.
6. Parallel agents run `spotlessCheck`, not repository-wide `spotlessApply`.
7. Wave 4 integration completes before QA edits tests. Final fixes run sequentially.
8. No agent touches generated build output, `local.properties`, or the existing untracked `release/` directory.

## Supporting infrastructure versus deferred VPN backend

### Required for the frontend

- Encrypted DataStore snapshot and AndroidKeyStore key management.
- Profile/settings repositories.
- Subscription HTTP client and cache behavior.
- File/clipboard adapters.
- Camera permission and QR scanning.
- TCP ping.
- Demo controller and simulated stats.
- Navigation, ViewModels, strings, accessibility, and tests.

### Deferred backend work

- libbox/native bindings.
- `VpnService` and consent coordinator.
- Foreground service and notification channel.
- Real traffic/DNS/socket-protection behavior.
- Real Clash API or libbox statistics adapter.
- Physical-device traffic, revocation, shutdown, and handoff tests.

## Backend handoff

A later backend wave should implement the existing `TunnelController` and `TunnelStatsSource` ports, add the VPN platform pieces, and replace demo bindings in the application graph. Screens and repositories should not need redesign. The contract documents define the seam.
