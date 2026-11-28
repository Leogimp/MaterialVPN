# Windows-to-Android Frontend Parity Matrix

## Purpose

This matrix records the behavior implemented by the Windows WPF client and its Android disposition. Wave 0 uses it to prevent scope drift. Later waves use the acceptance column as the feature-level definition of done.

The Android target is the complete frontend with real local data, subscriptions, imports, settings, ping, ViewModels, screens, and a demo tunnel. Android VPN connectivity belongs to a later backend wave.

## Source baseline

| Windows source | Responsibility |
| --- | --- |
| [MainWindow.xaml](../../windows/src/UI/MainWindow.xaml) | Home, Configs, Statistics, Settings, bottom navigation, Add Config overlay |
| [MainViewModel.cs](../../windows/src/UI/MainViewModel.cs) | Profile groups, commands, connection state, traffic polling, settings, ping |
| [MainWindow.xaml.cs](../../windows/src/UI/MainWindow.xaml.cs) | Orb morph, edge curls, file/clipboard import, screen QR scan, keyboard behavior |
| [Theme.xaml](../../windows/src/UI/Themes/Theme.xaml) | Dark purple Material 3 tokens and control styles |
| [OrbShapes.cs](../../windows/src/UI/OrbShapes.cs) | Procedural orb shape families and display weights |
| [SubscriptionService.cs](../../windows/src/Subscriptions/SubscriptionService.cs) | Local profile storage, subscription fetch, merge, deduplication |
| [CoreController.cs](../../windows/src/Core/CoreController.cs) | Windows sing-box process and Clash API statistics |
| [QrDecoder.cs](../../windows/src/Qr/QrDecoder.cs) | ZXing decoding of a captured Windows screen |

## Screen parity

| Area | Windows behavior | Android disposition | Acceptance criteria |
| --- | --- | --- | --- |
| Application shell | Fixed 420×800 borderless window, custom caption, four-item bottom navigation | Port | Compose shell uses a bottom `NavigationBar` below 600 dp and a `NavigationRail` at Medium/Expanded widths. System bars replace the WPF caption. |
| Home header | Small header label plus large Off/Connecting/Protected/Error status | Port | All tunnel states have localized text and an icon or badge; color does not carry state alone. |
| Connect orb | 164 dp power button; 17 shape families; random non-repeating morph on connect; reverse morph on disconnect | Port | Canvas-based orb preserves circle, rounded square, oval, pill, diamond, clamshell, cookie, clover, star, flower, and puffy-diamond families. Shape changes honor reduced motion. |
| Edge curls | Two procedural Catmull-Rom curls draw from screen edges on connect and retract on disconnect | Port | Curls use theme roles, remain decorative, and synchronize with the orb. Reduced motion shows or removes them without translation. |
| Current config card | Name, latency, and navigation to Configs | Port | Card opens Configs, falls back to host when the name is empty, and displays `--` when latency is unknown. |
| Home speed cards | Download and upload Mbps from Clash API totals | Adapt | Cards consume normalized `TunnelStatsSnapshot` values. Demo mode labels values as simulated. Unavailable statistics do not render as zero. |
| Config tabs | Manual tab plus one tab per remote subscription; horizontal scrolling | Port | Manual appears only when manual profiles exist. Empty remote subscriptions still have a tab. Selected tab persists. |
| Config list | Name, description/server, latency, delete action; double-click connects | Adapt | Tap selects. An explicit connect action replaces desktop double-click. Delete requires confirmation and is blocked while the tunnel is active. |
| Config actions | Add, Update subscriptions, Ping all nodes in the selected tab | Port | Actions expose loading, cancellation, empty, partial-failure, and success states. |
| Statistics | Session time, downloaded/uploaded totals, current config, latency, library size | Port | Session time uses monotonic elapsed time. Totals reset per session. Library count includes profiles from all groups. |
| Settings | MTU input, system/gvisor/mixed stack, Save, app version, data folder | Port | MTU validates 128–10000 and defaults to 1400. Settings persist across cold start. About uses the Android version name and app-private directory. |
| Add Config | Full overlay with Scan QR, From file, From clipboard, manual input, hint/error, Cancel/Add | Adapt | Android uses a full-screen modal destination that hides top-level navigation. IME Add, Back, Cancel, focus restoration, and draft preservation work. |
| QR scanning | Captures the Windows screen, hides the app, decodes with ZXing, then fills the input | Adapt | Android uses an in-app CameraX/ML Kit scanner. Android cannot inspect other apps' screens. A scan fills the input and waits for explicit Add confirmation. |

## Non-screen behavior

| Behavior | Windows implementation | Android disposition | Acceptance criteria |
| --- | --- | --- | --- |
| Manual imports | `vless://` and `ss://` links stored in the Manual group | Port | Parser validates the link, repository deduplicates it, and the Manual tab becomes selected. |
| Subscription import | Adds `http://` or `https://` URL under an auto-generated `Sub N` name | Port | URL is validated, stored encrypted, fetched with size/time bounds, and shown as a tab even before the first successful refresh. |
| File import | Reads txt/conf/json and selects the first supported line | Port | Uses `OpenDocument` and `ContentResolver`; no broad storage permission; imports are capped at 5 MB. |
| Clipboard import | Reads clipboard after explicit button press and selects the first supported line | Port | Reads only on user action, caps content at 5 MB, and does not log clipboard text. |
| Subscription refresh | Two attempts, four concurrent subscriptions, merge old and new profiles, keep cache on failure | Port | Existing profiles remain after network, HTTP, parse, or empty-body failures. Per-subscription results are reported without exposing URLs. |
| Deduplication | VLESS identity uses host/port/UUID/SNI; Shadowsocks identity includes method, password, and ShadowTLS fields | Port | Reuse `ProfileDeduplicator`; no second identity implementation. |
| Ping | TCP connect with a two-second timeout, eight-way parallelism, result written into profile description | Port | TCP latency uses `Dispatchers.IO`, two-second timeout, cancellation, and eight-way limit. Store latency separately from profile description. |
| Settings persistence | Plain `settings.json` | Harden | Persist settings in the same encrypted snapshot as subscriptions and profiles. |
| Profile persistence | Plain `subscriptions.json` | Harden | Persist profiles and subscription URLs with AndroidKeyStore AES-GCM encryption and atomic DataStore writes. |
| Tunnel lifecycle | Windows sing-box process remains active when the WPF window hides in the tray | Adapt | Demo state survives Activity recreation while the process lives. Process death clears demo session state. No tray or background service is added. |
| Session statistics | Polls authenticated local Clash API each second | Adapt | UI consumes a normalized stats flow. Demo source simulates counters. Real Clash API/libbox source is deferred. |
| Tray icon and balloons | State-colored tray icon, restore/toggle/exit menu, background-running notice | Defer | No Android foreground service, persistent notification, quick-settings tile, or tray equivalent in these waves. |
| Single-instance window | Second launch activates the existing WPF window | Defer | Android activity lifecycle and launcher behavior are sufficient for the frontend. |

## Material and responsive parity

| Token or pattern | Windows reference | Android rule |
| --- | --- | --- |
| Primary | `#D0BCFF` | `MaterialTheme.colorScheme.primary`; purple fallback remains the parity baseline. |
| On primary | `#381E72` | Pair with `onPrimary`. |
| Primary container | `#4F378B` | Pair with `onPrimaryContainer`. |
| Background | `#141314` | Use `background`/`surface` roles, not raw values in components. |
| Surface | `#1C1B1F` | Use surface-container roles for hierarchy. |
| Surface container high | `#2B2930` | Use for selected rows, inputs, and tonal controls. |
| Secondary text | `#CAC4D0` | Use `onSurfaceVariant`. |
| Error | `#FFB4AB` | Use `error` with text/icon semantics. |
| Typography | Segoe UI with WPF display sizes | Use Material 3 type roles and sp; verify font scale 2.0. |
| Icons | Segoe MDL2 Assets glyphs | Use one Material icon family. |
| Shape | 14–23 dp controls, 20 dp cards | Use Material shape tokens and concentric nesting. |
| Motion | 700 ms sine spin/pulse and curl draw | Use Compose animation with reduced-motion fallback. |

## Accessibility parity requirements

- Every icon-only action has a localized content description.
- The orb exposes Connect/Disconnect and current state to accessibility services.
- Decorative curls and orb geometry do not create accessibility nodes.
- Form labels remain visible, and field errors are announced politely.
- Interactive targets measure at least 48×48 dp with at least 8 dp separation.
- Reading order follows the visual order.
- State uses text, icon, or shape in addition to color.
- Compact and Expanded layouts support RTL and large fonts.

## Scope exclusions

These items remain outside the frontend waves:

- libbox and native engine bindings.
- `VpnService` and `VpnService.prepare` consent.
- Foreground service and VPN notification.
- Actual traffic routing, DNS, socket protection, and network handoff.
- Real Clash API or libbox statistics adapter.
- Physical-device VPN traffic tests.

The demo must state that it does not route traffic. See the [frontend plan](frontend-port-plan.md) and [tunnel contract](contracts/tunnel.md).
