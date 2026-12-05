param(
  [string]$Version = "",
  [string]$Configuration = "Release",
  [string]$Runtime = "win-x64"
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..")
$project = Join-Path $repoRoot "windows\src\UI\MaterialVpn.csproj"
$iss = Join-Path $PSScriptRoot "MaterialVpn.iss"
$publishDir = Join-Path $repoRoot "publish"
$distDir = Join-Path $repoRoot "dist"

if ([string]::IsNullOrWhiteSpace($Version)) {
  $gradle = Join-Path $repoRoot "android\app\build.gradle.kts"
  $match = Select-String -Path $gradle -Pattern 'versionName\s*=\s*"([^"]+)"' | Select-Object -First 1
  if (-not $match) { throw "Could not determine version from $gradle" }
  $Version = $match.Matches[0].Groups[1].Value
}

$verParts = $Version.Split('.')
while ($verParts.Count -lt 4) { $verParts += '0' }
$versionInfo = ($verParts[0..3] -join '.')

if (Test-Path $publishDir) { Remove-Item -Recurse -Force $publishDir }
if (-not (Test-Path $distDir)) { New-Item -ItemType Directory -Force -Path $distDir | Out-Null }

Write-Host "Publishing Material VPN $Version ($Runtime)..."
dotnet publish $project -c $Configuration -r $Runtime --self-contained true -p:PublishSingleFile=false -p:Version=$Version -o $publishDir
if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed with exit code $LASTEXITCODE" }

$iscc = "C:\Program Files (x86)\Inno Setup 6\ISCC.exe"
if (-not (Test-Path $iscc)) {
  $iscc = (Get-Command ISCC.exe -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source)
}
if (-not $iscc -or -not (Test-Path $iscc)) {
  throw "Inno Setup compiler (ISCC.exe) not found. Install Inno Setup 6 or add ISCC.exe to PATH."
}

Write-Host "Building installer..."
& $iscc "/DAppVersion=$Version" "/DAppVersionInfo=$versionInfo" "/DSourceDir=$publishDir" "/DOutputDir=$distDir" "/DRepoRoot=$repoRoot" $iss
if ($LASTEXITCODE -ne 0) { throw "ISCC failed with exit code $LASTEXITCODE" }

Write-Host "Done. Installer: $(Join-Path $distDir "material-vpn-setup-$Version-$Runtime.exe")"