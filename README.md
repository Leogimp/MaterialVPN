<div align="center">

<img src="branding/virtual-shield-icon.svg" height="28" alt="Material VPN logo"/>
<img src="https://img.shields.io/badge/Material_VPN-D0BCFF?style=for-the-badge&labelColor=D0BCFF&l" alt="Material VPN"/>

### Fast, private, and genuinely nice to use

**A native VLESS / Shadowsocks client for Windows and Android, built in Material Design 3.**

[![Download](https://img.shields.io/badge/release-DOWNLOAD-4F378B?style=for-the-badge&logo=data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI%2BPHBhdGggZmlsbD0iI0VBRERGRiIgZD0iTTExIDNoMnY5LjE3bDMuNTktMy41OEwxOCAxMGwtNiA2LTYtNiAxLjQxLTEuNDJMMTEgMTIuMTdWM3pNNSAxOWgxNHYySDV6Ii8%2BPC9zdmc%2B)](https://github.com/Leogimp/MaterialVPN/releases/latest)
<img src="https://img.shields.io/badge/Windows-.NET_8_·_WPF-4F378B?style=for-the-badge&logo=data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI%2BPHBhdGggZmlsbD0iI0VBRERGRiIgZD0iTTMgNS41IDEwLjUgNC40djcuMUgzem04LjUtMS4yTDIxIDN2OC41aC05LjV6TTMgMTIuNWg3LjV2Ny4xTDMgMTguNXptOC41IDBIMjFWMjFsLTkuNS0xLjN6Ii8%2BPC9zdmc%2B&logoColor=EADDFF" alt="Windows"/>
<img src="https://img.shields.io/badge/Android-Kotlin_·_Compose-4F378B?style=for-the-badge&logo=android&logoColor=EADDFF" alt="Android"/>

</div>

---

## Screenshots

<div align="center">

| **Home** | **Configs** | **Stats** | **Settings** |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-connected.png" width="260"/> | <img src="docs/screenshots/configs-redacted.png" width="260"/> | <img src="docs/screenshots/stats.png" width="260"/> | <img src="docs/screenshots/settings.png" width="260"/> |

</div>

## Features

- **0 client-side speed loss** — the app hands traffic to the bundled native **sing-box** core and gets out of the way. No app-level relay, no extra proxy hop, no added overhead beyond the protocol itself.
- **Material Design 3 done properly** — expressive dark-purple UI, a morphing orb that changes shape on every connect, and Material You dynamic color on Android 12+.
- **VLESS + Shadowsocks** — `vless://` with TLS/Reality and WS / gRPC / HTTP / H2 / HTTPUpgrade / XHTTP transports, plus `ss://` (SIP002 and legacy) including ShadowTLS.
- **Import from anywhere** — paste a link, add a subscription URL, scan a QR code (screen capture on Windows, camera on Android), or load a file.
- **Multiple subscriptions** — grouped into tabs, refreshed in one tap, deduplicated automatically.
- **Live statistics** — real-time download/upload speed, totals, session duration, and per-config latency from the sing-box Clash API.
- **Tray-resident on Windows** — closing the window keeps the tunnel alive, with a state-colored tray icon; launching the app twice focuses the existing window.
- **Tunable** — pick your MTU and TUN stack (`system`, `gvisor`, or `mixed`) in Settings.
- **Local-first** — no account, no ads, no traffic logs. Optional telemetry is **off by default**.

## Download

Grab the latest build from **[GitHub Releases](https://github.com/Leogimp/MaterialVPN/releases/latest)**:

| Platform | Package |
| --- | --- |
| **Windows 10/11 (x64)** | Setup `.exe` (recommended) or portable `win-x64` zip |
| **Android** | Signed APK: `arm64-v8a` for modern phones, `armeabi-v7a` for older 32-bit devices |

> [!NOTE]
> The Windows app requests **administrator privileges** to create the Wintun adapter. Accept the elevation prompt on launch.

## Build & run

### Windows

```powershell
dotnet build -c Release windows/VpnClient.sln
dotnet run --project windows/src/UI/MaterialVpn.csproj
```

Run the tests with `dotnet test windows/VpnClient.sln -c Release`. For an end-to-end connection test against a live profile, see `windows/tests/e2e-connect.ps1`.

### Android

The Kotlin/Compose port builds with Gradle and ships the sing-box engine through a pinned `libbox` AAR. See [`android/README.md`](android/README.md) for prerequisites, build commands, signing, and release details.

## Architecture

| Project | Role |
| --- | --- |
| `windows/src/UI` (**MaterialVpn**) | WPF frontend — M3 theme, morphing orb, tray service, QR/file/clipboard import |
| `windows/src/Core` (**VpnCore**) | VLESS/SS parser, sing-box config builder, core process controller, Clash API stats |
| `windows/src/Subscriptions` (**VpnSubscriptions**) | Subscription fetch, parse, merge, and dedupe |
| `windows/src/Qr` (**VpnQr**) | Screen QR decoder (ZXing) for importing configs from anywhere on screen |
| `windows/tests` (**VpnTests**) | xUnit coverage for the parser, config builder, subscriptions, and telemetry guards |

The UI drives the bundled **sing-box** core over the **Wintun** driver; both binaries ship next to the executable (see [`windows/assets`](windows/assets)). Android follows the same config shape with `VpnService` + `libbox`.

```text
windows/   Windows .NET/WPF client, xUnit tests and native assets
android/   Native Kotlin/Compose client and Gradle build
shared/    Cross-platform fixtures, contracts and documentation
```

## Contributing

Contributions are welcome — bug fixes, performance work, UI polish, docs, and translations. See [`CONTRIBUTING.md`](CONTRIBUTING.md) for the DCO, review process, testing requirements, and the Contributors section on the Settings page.

## License

App code is released under the [MIT License](LICENSE). The bundled sing-box core and Android `libbox` are distributed under **GPL-3.0**; see [`android/README.md`](android/README.md) for the corresponding-source notes.

---

## Optional telemetry — **OFF BY DEFAULT**

**Telemetry is entirely optional and disabled unless you explicitly opt in.** Out of the box, Material VPN collects nothing, samples nothing, and uploads nothing. You can enable or disable it at any time in **Settings → Protelemetry**; the change takes effect immediately.

**If — and only if — you opt in**, the client may send:

- an anonymous per-install fingerprint (a random GUID generated on the device, not a hardware or advertising ID);
- battery level and charging/AC state samples, at most once per minute;
- logs of connection failures **caused by the client itself**, after redaction by the `ProtelemetryFilter`.

**It never sends** your server addresses, UUIDs, passwords, subscription URLs or tokens, imported configs, DNS queries, destinations, browsing history, or any traffic content.

Uploads go to a **self-hosted OpenTelemetry (OTLP/HTTP) collector**, are rate-limited with backoff, and are buffered in memory only. Turning the switch off stops collection and discards unsent data. The Windows client ships the full pipeline today; the Android port exposes the same opt-in setting.
