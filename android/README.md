# Material VPN for Android

Native Kotlin/Jetpack Compose port of the Windows Material VPN client. The migration follows `MaterialVPN-Android-Migration-Plan.md` supplied with the project.

## Current status

| Phase | Status |
| --- | --- |
| Phase 0: decisions and core spike | libbox pinned and bundled (`native/libbox`); physical-device validation pending |
| Phase 1: project skeleton and domain layer | Implemented in this branch; verification is run locally and in CI |
| Phase 2: tunnel vertical slice | Real engine implemented: `VpnService` + libbox engine adapter, consent flow, Clash API stats |
| Phase 3: storage, subscriptions and imports | Implemented (encrypted snapshot store; Room deferred) |
| Phase 4: UI and feature parity | Theme, status screen, configs, stats, settings and import flows |
| Phase 5: hardening and release | CI signing and release automation added; release hardening pending |

The APKs now ship the real tunnel: a `TunnelVpnService` establishes the tun interface, runs the sing-box engine (libbox, reflective adapter over the pinned AAR in `native/libbox`, consumed by `:core:tunnel` as a local AAR file dependency so its classes and jni libraries are packaged) with the same config shape as the Windows client, probes the Clash API for readiness and feeds live traffic counters to the UI. A network monitor rebinds the engine after default-network changes. Without the libbox AAR the engine reports a clean `ENGINE_FAILURE`; the demo controllers remain under `core.tunnel.demo` for previews and tests.

## Decisions recorded for Phase 1

- Native Kotlin with Jetpack Compose and Material 3.
- Minimum Android API 26, target/compile API 36.
- Material You dynamic color on Android 12+ with the existing purple fallback.
- Pure Kotlin `:core:domain` module with no Android dependencies.
- Android backup disabled until Keystore-backed encrypted storage is implemented.
- Unknown VLESS security values and unknown transports are rejected.
- Subscription parsing is bounded to 5 MB and 10,000 profiles.

## Open release blockers

1. Run the Phase 0 traffic/DNS/socket-protection/shutdown/handoff tests on a physical Android device.
2. Decide whether to add Google Play distribution alongside direct APK releases.
3. Resolve the application license and GPL-3.0 corresponding-source obligations before distributing a libbox-linked build.

## libbox AAR provenance

`native/libbox/libbox.aar` is built from source with a pinned toolchain; `tools/build-libbox.sh` reproduces it and CI re-runs the build, comparing entry-level content (native libraries, manifest, proguard rules and the generated bindings' API surface) against the committed artifact — the AAR zip container itself is not byte-reproducible, so a whole-file hash would false-fail across machines.

The engine is the **sing-box-lx** fork (`Leadaxe/sing-box-lx`, a thin downstream of upstream sing-box kept rebaseable on upstream tags). Upstream refuses the XHTTP transport (its VLESS transports are only `http, ws, quic, grpc, httpupgrade`), so subscription nodes with `type=xhttp` fail at engine start on the vanilla engine; the fork adds XHTTP (`with_xhttp`) and the REALITY post-quantum key share required by Xray >= v26.9.8 servers. The fork's own published Android AAR omits `with_clash_api` (its app drives the core over the native CommandClient), but this repository probes readiness and traffic through the Clash REST API, so this build adds `with_clash_api` back — the same code path the fork's desktop binaries (and our Windows engine) ship.

- sing-box-lx v1.14.9-lx.56 (base: upstream sing-box v1.14.9), module `./experimental/libbox`; the four go.mod submodules (`wireguard-go`, `sing-tun`, `gvisor`, `utls`) are mandatory source replaces and are checked out with `--recurse-submodules`
- Build tags: `with_gvisor,with_utls,with_clash_api,with_xhttp,badlinkname,tfogo_checklinkname0`
- gomobile v0.1.13 (SagerNet fork, the version the fork's `lib_install` target pins), `-androidapi 24`, ABIs `arm64-v8a, x86_64` (per-ABI binds merged with sing-box `merge_aar`; the 32-bit armeabi-v7a ABI was dropped)
- Go 1.27.5 (the fork's pinned `go.version`), Android NDK 27.1.12297006, JDK 17, `GOFLAGS="-p=1"`, `GOGC=40`
- Checksum file: `native/libbox/libbox.sha256`
- CI verifies every push with the `libbox-verify` job (`tools/build-libbox.sh --verify`)
- Windows bundles the matching fork binary (`windows/assets/sing-box.exe`, from the fork's `sing-box-1.14.9-lx.56-windows-amd64.zip`, plus the 386 legacy build for `win-x86`); the desktop tag set keeps `with_clash_api`, which the client uses for readiness probing and stats

## Build

- The libbox AAR is built from source (`tools/build-libbox.sh`) and needs the
  Android NDK; see "libbox AAR provenance" below.

Prerequisites:

- JDK 17
- Android SDK with API 36 and Build-Tools 36.0.0
- Android NDK 27.1.12297006 for the libbox build pipeline (`tools/build-libbox.sh`)

From this directory:

```powershell
.\gradlew.bat spotlessApply
.\gradlew.bat :core:domain:test
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. An unsigned release APK can be assembled with `.\gradlew.bat :app:assembleRelease`; CI signs it before publishing.

## GitHub releases

The release workflow publishes a signed, optimized APK and its SHA-256 checksum when an `android-vX.Y.Z` tag points to a commit on the `android` branch. The tag version must match `versionName` in `app/build.gradle.kts`. Prerelease tags such as `android-v0.1.0-beta.1` are published as prereleases.

Before the first release, create an Android signing keystore and back it up securely:

```powershell
keytool -genkeypair -v -keystore material-vpn-release.jks -alias material-vpn -keyalg RSA -keysize 4096 -validity 10000
```

Add these **Actions repository secrets** in GitHub under **Settings → Secrets and variables → Actions**:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded contents of `material-vpn-release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_PASSWORD` | Signing key password |

The workflow uses the single private-key entry in the keystore automatically; no alias secret is required.

To base64-encode the keystore in PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path "material-vpn-release.jks")))
```

Never commit the keystore or its passwords. Keep the same signing key for future updates; changing it prevents Android from installing an update over an existing app.

After updating `versionName` and `versionCode`, create and push the release tag:

```powershell
git tag android-v0.1.0
git push origin android-v0.1.0
```

The workflow rejects unsigned publication when a secret is missing. Re-running it updates the APK assets on an existing GitHub Release.

## Verification

The following checks pass locally:

- `spotlessCheck`
- `:core:domain:test` — 82 tests
- `:core:tunnel:test` — 39 tests
- `:app:assembleDebug`
- `:app:lintDebug`
- `:app:assembleRelease`
- `:app:lintRelease`

The GitHub Actions CI workflow runs formatting, domain tests, debug APK assembly and lint, plus a `libbox-verify` job that rebuilds the pinned AAR from sing-box-lx source and compares it entry by entry with the committed checksum. Tagged Android releases additionally build and lint the release variant, then sign and verify the APK before publishing it to GitHub Releases.

## Module roadmap

- `:app` — Compose UI, ViewModels and Android entry points.
- `:core:domain` — profile parsing, config generation, subscription parsing, deduplication and tunnel state rules.
- `:core:data` — Room, DataStore, Keystore encryption and repositories (Phase 3).
- `:core:tunnel` — `VpnService`, libbox engine, platform interface, network monitor and stats source.
- `:benchmark` — device performance and handoff measurements (Phase 0/5).
- `native/libbox` — pinned AAR binary, sha256 checksum and reproducible source-build script (`tools/build-libbox.sh`, sing-box-lx); consumed by `:core:tunnel` as a local AAR dependency.

## Security notes

- No credentials are stored by the foundation build.
- Generated VPN configuration and runtime secrets must stay in app-private storage and be deleted on stop.
- Do not enable Android backup until encrypted storage and backup exclusions are verified.
- Release logs must not contain UUIDs, passwords, subscription tokens or full profile links.
