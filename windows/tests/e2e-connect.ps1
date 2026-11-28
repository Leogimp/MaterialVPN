$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type @'
using System;
using System.Runtime.InteropServices;
public class E2E {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint dx, uint dy, uint d, UIntPtr e);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr a, int x, int y, int cx, int cy, uint f);
}
'@

function Get-AppWindow {
    $p = Get-Process MaterialVpn -ErrorAction SilentlyContinue
    if (-not $p) { throw "MaterialVpn not running" }
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($p.MainWindowHandle)
    $r = $root.Current.BoundingRectangle
    [E2E]::SetWindowPos($p.MainWindowHandle, [IntPtr](-1), 0, 0, 0, 0, 0x0001 -bor 0x0002 -bor 0x0010) | Out-Null
    Start-Sleep -Milliseconds 400
    return @{ Root = $root; Rect = $r }
}

function Click-Name($ctx, $name) {
    $cond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, $name)
    $el = $ctx.Root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $cond)
    if (-not $el) { throw "element not found: $name" }
    $r = $el.Current.BoundingRectangle
    $x = [int]($r.X + $r.Width / 2); $y = [int]($r.Y + $r.Height / 2)
    [E2E]::SetCursorPos($x, $y) | Out-Null
    Start-Sleep -Milliseconds 150
    [E2E]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero); [E2E]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 800
}

function Click-Abs($x, $y) {
    [E2E]::SetCursorPos([int]$x, [int]$y) | Out-Null
    Start-Sleep -Milliseconds 150
    [E2E]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero); [E2E]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 800
}

function Get-Names($ctx) {
    $set = @{}
    $els = $ctx.Root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
    foreach ($e in $els) { $n = $e.Current.Name; if ($n) { $set[$n] = $true } }
    return $set
}

$steps = [ordered]@{}
$Link = $env:E2E_VLESS_LINK
if (-not $Link) { throw "Set E2E_VLESS_LINK to the vless:// link to test (not stored in this repo)" }
$nodeName = [Uri]::UnescapeDataString(($Link -split '#')[-1])
$ctx = Get-AppWindow
$steps['window'] = "found $($ctx.Rect.Width)x$($ctx.Rect.Height)"

# 1. add the VLESS node via the Add dialog
Click-Name $ctx 'Configs'
Click-Name $ctx 'Add'
Start-Sleep -Milliseconds 600
$dlgCond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, 'Add config')
$dlg = $ctx.Root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $dlgCond)
if (-not $dlg) { throw "add dialog did not open" }
$editCond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ControlTypeProperty, [System.Windows.Automation.ControlType]::Edit)
$edit = $dlg.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $editCond)
$edit.GetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern).SetValue($Link)
Start-Sleep -Milliseconds 300
$btnCond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, 'Add')
$dlgAdd = $dlg.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $btnCond)
$r = $dlgAdd.Current.BoundingRectangle
Click-Abs ($r.X + $r.Width/2) ($r.Y + $r.Height/2)
Start-Sleep -Milliseconds 800
$names = Get-Names $ctx
$steps['node_added'] = $names.ContainsKey($nodeName)

# 2. select the node and connect via double-click
$itemCond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, $nodeName)
$item = $ctx.Root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $itemCond)
if (-not $item) { throw "node item not found in list" }
$ir = $item.Current.BoundingRectangle
$ix = [int]($ir.X + $ir.Width/2); $iy = [int]($ir.Y + $ir.Height/2)
[E2E]::SetCursorPos($ix, $iy) | Out-Null; Start-Sleep -Milliseconds 200
[E2E]::mouse_event(2,0,0,0,[UIntPtr]::Zero); [E2E]::mouse_event(4,0,0,0,[UIntPtr]::Zero)
Start-Sleep -Milliseconds 300
[E2E]::mouse_event(2,0,0,0,[UIntPtr]::Zero); [E2E]::mouse_event(4,0,0,0,[UIntPtr]::Zero)
Start-Sleep -Seconds 3

# 3. wait for Protected (up to 25s)
$connected = $false
$lastNames = @{}
for ($i = 0; $i -lt 25; $i++) {
    $lastNames = Get-Names $ctx
    if ($lastNames.ContainsKey('Protected')) { $connected = $true; break }
    Start-Sleep -Seconds 1
}
$steps['connected'] = $connected
$steps['status_display'] = $(if ($lastNames.ContainsKey('Protected')) { 'Protected' } elseif ($lastNames.ContainsKey('Error')) { 'Error' } else { 'unknown' })
$steps['header_label'] = $(if ($lastNames.ContainsKey('Connection Established')) { 'Connection Established' } elseif ($lastNames.ContainsKey('Connection Failed')) { 'Connection Failed' } else { 'other' })

# latency visible?
$latency = '?'
$latEls = $ctx.Root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
foreach ($e in $latEls) { if ($e.Current.Name -match '^\d+ms$') { $latency = $e.Current.Name } }
$steps['latency'] = $latency

# 4. disconnect
$w = Get-AppWindow
Click-Abs ($w.Rect.X + $w.Rect.Width/2) ($w.Rect.Y + $w.Rect.Height*0.41)
Start-Sleep -Seconds 3
$final = Get-Names $w
$steps['disconnected'] = $final.ContainsKey('Off')

$steps | ConvertTo-Json | Set-Content "$env:TEMP\opencode\e2e-result.json" -Encoding utf8
Write-Output ($steps | ConvertTo-Json)
