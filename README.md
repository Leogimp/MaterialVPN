<div align="center">

<img src="branding/virtual-shield-icon.png" width="110" alt="Material VPN logo"/>

<img src="https://img.shields.io/badge/Material_VPN-D0BCFF?style=for-the-badge&labelColor=D0BCFF&logo=dotnet&logoColor=381E72" alt="Material VPN"/>

### A VLESS / Shadowsocks client for Windows, with an Android client in migration
Built in **Material Design 3**

*Dark purple · expressive morphing orb · lives in your tray*

<img src="https://img.shields.io/badge/.NET_8-4F378B?style=for-the-badge&logo=dotnet&logoColor=EADDFF" alt=".NET 8"/>
<img src="https://img.shields.io/badge/WPF-D0BCFF?style=for-the-badge&logoColor=381E72" alt="WPF"/>
<img src="https://img.shields.io/badge/sing_box-2B2930?style=for-the-badge&logoColor=CAC4D0" alt="sing-box"/>
<img src="https://img.shields.io/badge/Wintun-2B2930?style=for-the-badge&logoColor=CAC4D0" alt="Wintun"/>
<img src="https://img.shields.io/badge/xUnit-2B2930?style=for-the-badge&logoColor=CAC4D0" alt="xUnit"/>
<img src="https://img.shields.io/badge/MD3-4F378B?style=for-the-badge&logoColor=EADDFF" alt="Material Design 3"/>

</div>

---

## Screenshots

<div align="center">

| **Home** | **Configs** | **Stats** | **Settings** |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-connected.png" width="260"/> | <img src="docs/screenshots/configs-redacted.png" width="260"/> | <img src="docs/screenshots/stats.png" width="260"/> | <img src="docs/screenshots/settings.png" width="260"/> |

</div>

## Features

- **One-tap connect** — an expressive M3 orb that morphs into a fresh random silhouette on every press and retracts its edge curls on disconnect
- **VLESS + Shadowsocks** — paste `vless://` / `ss://` links or subscription URLs, scan them from your screen with **QR import**, or load them from a file
- **Multiple subscriptions** — grouped into tabs, refreshed with one tap, deduplicated automatically
- **Live statistics** — real-time download/upload speeds, session duration and per-config latency from the sing-box Clash API
- **Tray-resident** — closing the window parks the app in the system tray; the tunnel stays up, with a state-colored tray icon (gray / amber / green / red)
- **Tunable** — MTU and TUN stack (`system` / `gvisor` / `mixed`) selectable in Settings
- **Single instance** — launching twice activates the existing window instead

## Architecture

| Project | Role |
| --- | --- |
| `windows/src/UI` (**MaterialVpn**) | WPF frontend — M3 theme, morphing orb, tray service, QR/file/clipboard import |
| `windows/src/Core` (**VpnCore**) | VLESS parser, sing-box config builder, core process controller, Clash API stats |
| `windows/src/Subscriptions` (**VpnSubscriptions**) | Subscription store: fetch, parse, merge and dedupe remote subs |
| `windows/src/Qr` (**VpnQr**) | Screen QR decoder (ZXing) for importing configs from anywhere on screen |
| `windows/tests` (**VpnTests**) | xUnit coverage for the parser, config builder and subscription logic |

The UI drives the bundled **sing-box** core over the **Wintun** driver — both binaries ship next to the executable (see [`windows/assets`](windows/assets)).

## Repository layout

```text
windows/   Windows .NET/WPF client, xUnit tests and native assets
android/   Native Kotlin/Compose client and Gradle build
shared/    Cross-platform fixtures, contracts and documentation
```

The Android migration status and build instructions are in [`android/README.md`](android/README.md).

## Build & run

```powershell
dotnet build -c Release windows/VpnClient.sln
dotnet run --project windows/src/UI/MaterialVpn.csproj
```

> [!NOTE]
> The app manifest requests **administrator privileges** (needed to create the Wintun adapter). Accept the elevation prompt on launch.

For an end-to-end connection test against a live profile, see `windows/tests/e2e-connect.ps1`.

## Design system

The UI implements a Material Design 3 dark purple scheme — all tokens live in [`windows/src/UI/Themes/Theme.xaml`](windows/src/UI/Themes/Theme.xaml):

| Token | Value | Role |
| --- | :---: | --- |
| Primary | ![](https://img.shields.io/badge/D0BCFF-D0BCFF?style=flat-square&labelColor=D0BCFF) `#D0BCFF` | Filled buttons, orb, active nav |
| On Primary | ![](https://img.shields.io/badge/381E72-381E72?style=flat-square&labelColor=381E72) `#381E72` | Icons on primary surfaces |
| Primary Container | ![](https://img.shields.io/badge/4F378B-4F378B?style=flat-square&labelColor=4F378B) `#4F378B` | Secondary container accents |
| Background | ![](https://img.shields.io/badge/141314-141314?style=flat-square&labelColor=141314) `#141314` | Window background |
| Surface | ![](https://img.shields.io/badge/1C1B1F-1C1B1F?style=flat-square&labelColor=1C1B1F) `#1C1B1F` | Title bar, nav bar |
| Surface Container High | ![](https://img.shields.io/badge/2B2930-2B2930?style=flat-square&labelColor=2B2930) `#2B2930` | Cards, segmented toggles |
| On Surface Variant | ![](https://img.shields.io/badge/CAC4D0-CAC4D0?style=flat-square&labelColor=CAC4D0) `#CAC4D0` | Secondary text |
| Error | ![](https://img.shields.io/badge/FFB4AB-FFB4AB?style=flat-square&labelColor=FFB4AB) `#FFB4AB` | Error state |

---

<div align="center">

<img src="https://img.shields.io/badge/Material_VPN_1.0-4F378B?style=flat-square&logoColor=EADDFF" alt="Material VPN 1.0"/>

</div>
