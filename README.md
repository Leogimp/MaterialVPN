# Assets

Place the following third-party binaries in the `assets` folder (or another location and update paths):

- `sing-box.exe` - sing-box core. Download from https://github.com/SagerNet/sing-box/releases
- `wintun.dll` - Wintun driver library. Download from https://www.wintun.net/

## Build

```powershell
dotnet build -c Release
```

Run the app:

```powershell
dotnet run --project src/UI/MaterialVpn.csproj
```
