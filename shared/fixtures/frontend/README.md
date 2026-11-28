# Safe Frontend Fixtures

These files support Android frontend tests and manual import checks. They contain documentation-only IPv4 addresses, `.invalid` hostnames, fake passwords, and fake subscription tokens.

Do not replace them with real profiles, subscription URLs, UUIDs, passwords, or tokens.

## Files

| File | Contents |
| --- | --- |
| `manual_links.txt` | One fake VLESS link and one fake Shadowsocks link for manual/file/clipboard/QR tests |
| `subscription_plain.txt` | A plain-text subscription with comments and two fake profiles |
| `subscription_base64.txt` | The same subscription encoded as line-wrapped Base64 |

## Usage

- Serve subscription files from MockWebServer or a local loopback test server.
- Do not contact the documentation-only addresses in the profile links.
- Use a local TCP server for ping tests.
- Generate QR images from `manual_links.txt` during tests; do not commit QR images containing real credentials.
- Assert that logs and crash output exclude the fixture links, UUIDs, passwords, and subscription tokens.

The [test matrix](../../../docs/android/test-matrix.md) defines the expected cases. The [data contract](../../../docs/android/contracts/data.md) defines size and logging limits.
