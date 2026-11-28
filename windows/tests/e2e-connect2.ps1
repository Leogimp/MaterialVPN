$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type @'
using System;
using System.Runtime.InteropServices;
public class E2 {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint dx, uint dy, uint d, UIntPtr e);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr a, int x, int y, int cx, int cy, uint f);
}
'@
function Get-AppCtx {
    $p = Get-Process MaterialVpn -ErrorAction SilentlyContinue
    if (-not $p) { throw "MaterialVpn not running" }
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($p.MainWindowHandle)
    [E2]::SetWindowPos($p.MainWindowHandle, [IntPtr](-1), 0, 0, 0, 0, 0x0001 -bor 0x0002 -bor 0x0010) | Out-Null
    Start-Sleep -Milliseconds 400
    return @{ Root = $root; Rect = $root.Current.BoundingRectangle; Handle = $p.MainWindowHandle }
}
function Click-Name($ctx, $name) {
    $cond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, $name)
    $el = $ctx.Root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $cond)
    if (-not $el) { throw "not found: $name" }
    $r = $el.Current.BoundingRectangle
    [E2]::SetCursorPos([int]($r.X + $r.Width/2), [int]($r.Y + $r.Height/2)) | Out-Null
    Start-Sleep -Milliseconds 150
    [E2]::mouse_event(2,0,0,0,[UIntPtr]::Zero); [E2]::mouse_event(4,0,0,0,[UIntPtr]::Zero)
    Start-Sleep -Milliseconds 900
}
function Get-Names($ctx) {
    $set = @{}
    $els = $ctx.Root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
    foreach ($e in $els) { $n = $e.Current.Name; if ($n) { $set[$n] = $true } }
    return $set
}

$res = [ordered]@{}
$ctx = Get-AppCtx

# make sure we're on the Home page (real mouse click on the nav radio)
Click-Name $ctx 'Home'

# find the orb: the Button whose name is empty (the node card has text, the orb only a glyph)
$btnCond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ControlTypeProperty, [System.Windows.Automation.ControlType]::Button)
$buttons = $ctx.Root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $btnCond)
$orb = $null
foreach ($b in $buttons) {
    $n = $b.Current.Name
    if (-not $n -or $n.Length -le 1) { $orb = $b; break }
}
if (-not $orb) { throw "orb not found" }
$res['orb_found'] = $true

# click it via InvokePattern (no mouse movement)
$orb.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()

# wait for Protected (up to 30s)
$connected = $false; $names = @{}
for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 1
    $names = Get-Names $ctx
    if ($names.ContainsKey('Protected')) { $connected = $true; break }
    if ($names.ContainsKey('Error') -and -not $names.ContainsKey('Connecting')) { if ($i -gt 3) { break } }
}
$res['connected'] = $connected
$res['display'] = $(if ($names.ContainsKey('Protected')) {'Protected'} elseif ($names.ContainsKey('Error')) {'Error'} elseif ($names.ContainsKey('Connecting')) {'Connecting'} else {'Off/other'})
$res['singbox_alive'] = ($null -ne (Get-Process sing-box -ErrorAction SilentlyContinue))
try { $res['public_ip'] = (curl.exe -s --max-time 8 "https://api.ipify.org") } catch { $res['public_ip'] = 'n/a' }
$latency = '?'
$els = $ctx.Root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
foreach ($e in $els) { if ($e.Current.Name -match '^\d+ms$') { $latency = $e.Current.Name } }
$res['latency'] = $latency

# capture any error detail: the status line is the text right after 'AES-256'
$errline = ''
foreach ($e in $els) { $n = $e.Current.Name; if ($n -and $n.Length -gt 20 -and $n -notmatch 'AES|Node|node|Encryption|Latency') { $errline = $n } }
$res['detail'] = $errline

# disconnect via orb again
$orb.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
Start-Sleep -Seconds 4
$final = Get-Names $ctx
$res['disconnected'] = $final.ContainsKey('Off')
$res['singbox_gone'] = ($null -eq (Get-Process sing-box -ErrorAction SilentlyContinue))

$res | ConvertTo-Json | Set-Content "$env:TEMP\opencode\e2e2-result.json" -Encoding utf8
Write-Output ($res | ConvertTo-Json)
