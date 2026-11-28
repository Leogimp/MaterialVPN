# Material VPN for Android

Native Kotlin/Jetpack Compose port of the Windows Material VPN client. The migration follows `MaterialVPN-Android-Migration-Plan.md` supplied with the project.

## Current status

| Phase | Status |
| --- | --- |
| Phase 0: decisions and core spike | Blocked: libbox 1.15+ decision and physical-device validation are pending |
| Phase 1: project skeleton and domain layer | Implemented in this branch; verification is run locally and in CI |
| Phase 2: tunnel vertical slice | Not started |
| Phase 3: storage, subscriptions and imports | Not started |
| Phase 4: UI and feature parity | Foundation theme/status screen only |
| Phase 5: hardening and release | Not started |

The debug APK is intentionally a foundation build. It does **not** declare or start a `VpnService`, route traffic, or connect to a VPN.

## Decisions recorded for Phase 1

- Native Kotlin with Jetpack Compose and Material 3.
- Minimum Android API 26, target/compile API 36.
- Material You dynamic color on Android 12+ with the existing purple fallback.
- Pure Kotlin `:core:domain` module with no Android dependencies.
- Android backup disabled until Keystore-backed encrypted storage is implemented.
- Unknown VLESS security values and unknown transports are rejected.
- Subscription parsing is bounded to 5 MB and 10,000 profiles.

## Open release blockers

1. Obtain a pinned libbox 1.15+ AAR or approve a reproducible source build.
2. Run the Phase 0 traffic/DNS/socket-protection/shutdown/handoff tests on a physical Android device.
3. Choose distribution (Google Play, direct APK, or both).
4. Resolve the application license and GPL-3.0 corresponding-source obligations before distributing a libbox-linked build.

## Build

Prerequisites:

- JDK 17
- Android SDK with API 36 and Build-Tools 36.0.0
- Android NDK 27.1.12297006 for the later native libbox pipeline

From this directory:

```powershell
.\gradlew.bat spotlessApply
.\gradlew.bat :core:domain:test
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. An unsigned release APK can be assembled with `.\gradlew.bat :app:assembleRelease`.

## Verification

The following checks pass locally:

- `spotlessCheck`
- `:core:domain:test` — 82 tests
- `:app:assembleDebug`
- `:app:lintDebug`
- `:app:assembleRelease`

The GitHub Actions workflow runs formatting, domain tests, debug APK assembly and lint.

## Module roadmap

- `:app` — Compose UI, ViewModels and Android entry points.
- `:core:domain` — profile parsing, config generation, subscription parsing, deduplication and tunnel state rules.
- `:core:data` — Room, DataStore, Keystore encryption and repositories (Phase 3).
- `:core:tunnel` — `VpnService`, libbox engine, platform interface and network monitor (Phase 2).
- `:benchmark` — device performance and handoff measurements (Phase 0/5).
- `:native:libbox` — pinned AAR/source-build inputs, ABI packaging and checksums (Phase 0).

## Security notes

- No credentials are stored by the foundation build.
- Generated VPN configuration and runtime secrets must stay in app-private storage and be deleted on stop.
- Do not enable Android backup until encrypted storage and backup exclusions are verified.
- Release logs must not contain UUIDs, passwords, subscription tokens or full profile links.
