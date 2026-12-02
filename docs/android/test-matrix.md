# Android Frontend Test Matrix

## Purpose

This matrix defines the checks required to call the frontend complete. It covers domain rules, encrypted persistence, subscriptions, imports, ping, demo tunnel state, screens, navigation, lifecycle, accessibility, and the deferred-backend boundary.

## Test data

Use only these safe fixtures for source-controlled examples:

- [Manual links](../../shared/fixtures/frontend/manual_links.txt)
- [Plain subscription](../../shared/fixtures/frontend/subscription_plain.txt)
- [Base64 subscription](../../shared/fixtures/frontend/subscription_base64.txt)
- [Fixture README](../../shared/fixtures/frontend/README.md)

The fixtures use documentation-only IPv4 addresses, `.invalid` hosts, obvious fake passwords, and fake subscription tokens. Tests must not contact those addresses. Network tests use MockWebServer or a local loopback server.

## Test layers

| Layer | Location | Runner |
| --- | --- | --- |
| Domain | `core/domain/src/test` | JUnit |
| Data unit | `core/data/src/test` | JUnit, coroutines test, MockWebServer |
| Data instrumentation | `core/data/src/androidTest` | AndroidX Test on emulator/device |
| Demo tunnel | `core/tunnel/src/test` | JUnit, coroutines test |
| App unit | `app/src/test` | JUnit, coroutines test |
| App UI/instrumentation | `app/src/androidTest` | Compose UI Test, AndroidX Test |
| Manual device | Documented smoke script | Emulator plus one physical camera device |

## Domain and parser tests

| ID | Area | Case | Expected result |
| --- | --- | --- | --- |
| D-001 | Existing parsers | Current VLESS/Shadowsocks suites | All existing tests pass unchanged |
| D-002 | Existing dedupe | Current `ProfileDeduplicator` suite | Identity behavior stays canonical |
| D-003 | Existing tunnel state | Current `TunnelStateMachine` suite | Transition behavior stays canonical |
| D-004 | Import manual | Valid VLESS and Shadowsocks links | Returns `ProfileLink` |
| D-005 | Import manual | Blank, unsupported, malformed link | Returns typed `ImportFailure` |
| D-006 | Import file/clipboard | Comments and unsupported lines precede a valid link | Returns first supported line |
| D-007 | Import file/clipboard | No supported line | Returns `UNSUPPORTED_SCHEME` |
| D-008 | Import URL | HTTPS URL with query token and no user-info | Returns `SubscriptionUrl` |
| D-009 | Import URL | FTP, missing host, or URI user-info | Returns `INVALID_SUBSCRIPTION_URL` |
| D-010 | Import QR | Valid single-line payload | Returns `ProfileLink` or `SubscriptionUrl` |
| D-011 | Settings | MTU 128 and 10,000 | Valid |
| D-012 | Settings | MTU 127, 10,001, zero, or non-numeric text | Invalid before persistence |
| D-013 | Stats | First available sample | Zero Mbps |
| D-014 | Stats | Positive cumulative deltas | Correct decimal Mbps |
| D-015 | Stats | Counter decreases | Reset, rebaseline, zero for that sample |
| D-016 | Stats | Session ID changes | Zero for the new session |
| D-017 | Stats | Zero/negative timestamp delta | Zero |
| D-018 | Stats | `IDLE` or `UNAVAILABLE` | Zero plus correct availability state |
| D-019 | Tunnel use case | No selected profile | `NoProfileSelected` |
| D-020 | Tunnel use case | Toggle from active state | Disconnect request |
| D-021 | Tunnel use case | Toggle from `ERROR`/`REVOKED` without reset | Failure; no start |

## Encrypted persistence tests

| ID | Case | Expected result |
| --- | --- | --- |
| P-001 | First launch with no file | Default settings and empty library in `Ready` |
| P-002 | Save and reload profiles/subscriptions/settings | Domain state round-trips exactly |
| P-003 | Repeated save of equal plaintext | IV or ciphertext differs |
| P-004 | Inspect stored bytes for fixture secrets | No plaintext link, UUID, password, or URL appears |
| P-005 | Flip ciphertext or tag byte | `CORRUPT_DATA`; no data wipe |
| P-006 | Delete/invalidate key alias | `KEY_INVALIDATED`; ciphertext remains |
| P-007 | Unknown future schema version | `UNSUPPORTED_SCHEMA` |
| P-008 | Unknown envelope magic/format | `UNSUPPORTED_SCHEMA` |
| P-009 | Concurrent profile/settings mutations | No lost update; final snapshot contains both |
| P-010 | Delete last Manual profile | Manual group disappears |
| P-011 | Delete last profile in subscription | Empty subscription tab remains |
| P-012 | Delete selected profile | Selection repairs deterministically |
| P-013 | Refresh removes no cached profile on failure | Cache and selection remain |
| P-014 | Process recreation | Encrypted data reloads; demo session does not |
| P-015 | Backup/device-transfer rules | DataStore directory is excluded |
| P-016 | Plaintext scan of app-private files | No plaintext snapshot or temp file exists |

## Subscription tests

| ID | Case | Expected result |
| --- | --- | --- |
| S-001 | Plain-text fixture through MockWebServer | Profiles parse and persist |
| S-002 | Base64 fixture through MockWebServer | Profiles parse and persist |
| S-003 | Line-wrapped base64 body | Existing parser handles it |
| S-004 | Duplicate identity across refresh | First existing profile remains |
| S-005 | Network timeout | `NETWORK`; cache remains |
| S-006 | Non-2xx response | `HTTP_STATUS`; cache remains |
| S-007 | Body over 5 MiB | `BODY_TOO_LARGE`; response closes |
| S-008 | More than 10,000 profiles | `PROFILE_LIMIT_EXCEEDED`; cache remains |
| S-009 | Malformed/empty body with existing cache | `EMPTY_BODY`; cache remains |
| S-010 | Redirect to non-HTTP(S) scheme | Failure; no unsafe fetch |
| S-011 | Four or more subscriptions | No more than four fetches run concurrently |
| S-012 | Partial refresh success | Successful groups update; failed groups keep cache; summary reports both |
| S-013 | URL/log inspection | No token, full URL, response body, or profile link enters logs |
| S-014 | Cancellation | Coroutine cancels; no generic error replaces cancellation |

## Ping tests

| ID | Case | Expected result |
| --- | --- | --- |
| G-001 | Local server accepts TCP | `SUCCESS` with non-negative latency |
| G-002 | Closed local port | `UNREACHABLE` with null latency |
| G-003 | Endpoint delays beyond two seconds | `TIMEOUT` with null latency |
| G-004 | More than eight profiles | At most eight socket probes run concurrently |
| G-005 | Cancel during probes | Remaining work stops; partial results may return |
| G-006 | Persist batch | One repository latency mutation per batch |
| G-007 | UI thread inspection | No socket or DNS work runs on main |

## Import adapter tests

| ID | Case | Expected result |
| --- | --- | --- |
| I-001 | `OpenDocument` selection | No storage permission prompt |
| I-002 | Supported txt/conf/json content | First supported line reaches Add Config |
| I-003 | File over 5 MiB | `TOO_LARGE` |
| I-004 | Unreadable provider URI | `UNREADABLE` |
| I-005 | Clipboard with valid line | Import occurs only after button press |
| I-006 | Clipboard without supported line | Localized error; no raw clipboard text shown |
| I-007 | Repeated file/clipboard import | No duplicate repository record |
| I-008 | Log/crash inspection | Imported text and URI do not leak |

## Demo tunnel tests

| ID | Case | Expected result |
| --- | --- | --- |
| T-001 | Normal start | `PREPARING → CONNECTING → CONNECTED` |
| T-002 | Normal stop | `STOPPING → DISCONNECTED`; session clears |
| T-003 | Start while active | Idempotent; same session |
| T-004 | Stop during `PREPARING` | Pending connect cancels; final disconnected |
| T-005 | Stop during `CONNECTING` | Pending success cannot publish |
| T-006 | Rapid alternating taps | One valid session at most; no stale state |
| T-007 | Reset from `ERROR`/`REVOKED` | Disconnected and clear session |
| T-008 | Start from `ERROR`/`REVOKED` before reset | Rejected |
| T-009 | Two successful connections | Different session IDs |
| T-010 | Clock advances while connected | Session duration uses elapsed realtime |
| T-011 | Source implementation scan | No VPN, socket, notification, or libbox reference |
| T-012 | Normal demo operation | No random failure or revocation |

## Demo statistics tests

| ID | Case | Expected result |
| --- | --- | --- |
| TS-001 | No session | `IDLE`, null session, zero counters |
| TS-002 | Session starts | Initial `AVAILABLE` zero sample |
| TS-003 | Fixed seed and clock | Repeatable snapshots |
| TS-004 | Multiple samples | Counters increase monotonically |
| TS-005 | Session changes | Counters and timestamps reset |
| TS-006 | Session stops | `IDLE`; timer work cancels |
| TS-007 | Collector cancels | No timer work survives |
| TS-008 | Near counter overflow | Delta clamps; no negative counter |
| TS-009 | UI label | Demo source renders “Simulated statistics” |

## Screen and ViewModel tests

| ID | Screen | Case |
| --- | --- | --- |
| U-H01 | Home | Every tunnel state renders correct label/action |
| U-H02 | Home | No selection opens Configs |
| U-H03 | Home | Orb reduced-motion path swaps state without spin |
| U-H04 | Home | Curl nodes are decorative |
| U-H05 | Home | Demo qualifier appears in connected state |
| U-C01 | Configs | Manual hidden when empty; empty subscription tab remains |
| U-C02 | Configs | Selection persists across navigation |
| U-C03 | Configs | Delete asks for confirmation |
| U-C04 | Configs | Delete blocked while tunnel active |
| U-C05 | Configs | Ping shows progress/timeout and persists result |
| U-C06 | Configs | Update shows partial-failure summary |
| U-S01 | Stats | Session time and totals reset per session |
| U-S02 | Stats | Unavailable differs from zero |
| U-S03 | Stats | Library plural and locale formatting |
| U-T01 | Settings | Invalid MTU shows inline error and disables Save |
| U-T02 | Settings | Valid MTU/stack save and reload |
| U-T03 | Settings | About uses real version and app-private path |
| U-A01 | Add Config | Blank Add disabled |
| U-A02 | Add Config | File/clipboard/QR populate input without auto-add |
| U-A03 | Add Config | Draft survives recreation |
| U-A04 | Add Config | Back/Cancel does not import |
| U-A05 | Add Config | Duplicate import reports duplicate |
| U-Q01 | QR | Permission rationale precedes prompt |
| U-Q02 | QR | Denial offers manual fallback |
| U-Q03 | QR | First code emits once |
| U-Q04 | QR | Torch and close have accessible names |
| U-Q05 | QR | Rotation/exit releases camera resources |

## Navigation and lifecycle tests

| ID | Case | Expected result |
| --- | --- | --- |
| L-001 | Compact width | Bottom navigation with four destinations |
| L-002 | Medium/Expanded width | Navigation rail and bounded content |
| L-003 | Add Config/QR open | Top-level navigation hides |
| L-004 | Back from Add Config | Returns to previous destination without import |
| L-005 | QR success | Returns text to Add Config exactly once |
| L-006 | Activity recreation | Same demo session and repository state |
| L-007 | Background/resume | Collection stops/resumes; duration remains correct |
| L-008 | Process death/relaunch | Data restores; tunnel disconnected; stats idle |
| L-009 | Edge-to-edge insets | No content hides behind status/navigation bars |
| L-010 | Manifest inspection | No VPN/service/notification permissions or service declarations |

## Accessibility and visual checks

| ID | Case | Expected result |
| --- | --- | --- |
| A-001 | TalkBack on all screens | Names, roles, headings, and reading order are correct |
| A-002 | Icon-only controls | Localized content descriptions exist |
| A-003 | Touch-target measurement | At least 48×48 dp and 8 dp separation |
| A-004 | Status color independence | Text/icon/shape communicates state |
| A-005 | Font scale 2.0 | Primary actions and status do not clip |
| A-006 | RTL locale | Navigation, tabs, forms, and cards mirror correctly |
| A-007 | Reduced animation | Orb/curls use instant state change |
| A-008 | Form errors | Errors appear inline and announce politely |
| A-009 | Dark/light/high-contrast review | Text and controls retain required contrast |
| A-010 | Long profile names/large counts | Ellipsis or wrapping avoids overlap |
| A-011 | Windows screenshot comparison | Dark-purple hierarchy, cards, orb, and nav remain recognizable |
| A-012 | Expanded-width review | Content does not stretch into unreadable line lengths |

## Manual smoke script

Run on an emulator and one physical Android device with a camera.

1. Launch the app and confirm Home renders in demo mode.
2. Add both fixture profile links.
3. Confirm Manual appears and both profiles persist.
4. Start the demo connection and inspect Home/Stats labels.
5. Rotate the device and confirm the session continues.
6. Background and resume; confirm duration remains correct.
7. Disconnect and confirm counters reset.
8. Change MTU and stack, force-stop, relaunch, and confirm settings persist.
9. Confirm the tunnel remains disconnected after force-stop.
10. Serve the plain and base64 fixtures from a local test server, add each subscription, refresh, and inspect dedupe.
11. Disable the test server and refresh; confirm cached profiles remain and failures appear.
12. Import each fixture through the document picker and clipboard.
13. Scan a QR containing a fixture link; confirm the input fills and Add still requires confirmation.
14. Deny camera permission; confirm the scanner offers a fallback.
15. Ping a controlled local TCP endpoint and a closed port.
16. Enable font scale 2.0, RTL, and reduced motion; repeat primary flows.
17. Inspect logcat for fixture links, UUIDs, passwords, and subscription tokens.

## Verification commands

Run from `android/` in PowerShell.

### Wave checks

```powershell
.\gradlew.bat spotlessCheck
.\gradlew.bat :core:domain:test
.\gradlew.bat :core:data:testDebugUnitTest
.\gradlew.bat :core:tunnel:testDebugUnitTest
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:compileDebugKotlin
.\gradlew.bat :app:lintDebug
```

### Full automated verification

```powershell
.\gradlew.bat spotlessCheck
.\gradlew.bat :core:domain:test
.\gradlew.bat :core:data:testDebugUnitTest
.\gradlew.bat :core:tunnel:testDebugUnitTest
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:lintDebug
.\gradlew.bat :app:assembleRelease
.\gradlew.bat :app:lintRelease
```

### Instrumented verification

```powershell
.\gradlew.bat :core:data:connectedDebugAndroidTest
.\gradlew.bat :app:connectedDebugAndroidTest
```

### Backend-boundary check

```powershell
adb shell dumpsys package com.materialvpn |
    Select-String -Pattern "BIND_VPN_SERVICE|FOREGROUND_SERVICE|POST_NOTIFICATIONS"
```

Expect no output. A `VpnService` declaration also fails the manifest test even if no permission appears in this command.

## Exit criteria

The frontend passes when:

- All automated tests and lint checks pass.
- Instrumented persistence/navigation/accessibility tests pass.
- Manual smoke steps pass on emulator and physical camera hardware.
- No fixture secret appears in logs.
- No VPN backend permission, service, notification, or native engine appears.
- Demo labeling remains visible wherever demo state or synthetic statistics appear.
