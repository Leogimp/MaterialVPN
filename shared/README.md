# Shared cross-platform assets

This directory is for artifacts that define behavior shared by the Windows and Android clients without coupling their builds or runtimes.

Planned contents:

- `fixtures/profiles/` — golden VLESS and Shadowsocks links
- `fixtures/subscriptions/` — plain-text and base64 subscription responses
- `contracts/` — expected sing-box configuration and protocol behavior
- `docs/` — parity, security and leakage test matrices

Do not place Windows binaries, Android native libraries, credentials, subscription tokens or generated runtime configuration here.
