; Material VPN Windows installer (Inno Setup 6)
; Build:
;   ISCC /DAppVersion=0.2.9 /DSourceDir=C:\path\to\publish /DOutputDir=C:\path\to\dist windows\installer\MaterialVpn.iss

#ifndef AppVersion
#define AppVersion "0.0.0"
#endif

#ifndef AppVersionInfo
#define AppVersionInfo "0.0.0.0"
#endif

#ifndef SourceDir
#define SourceDir "..\..\publish"
#endif

#ifndef OutputDir
#define OutputDir "..\..\dist"
#endif

#ifndef RepoRoot
#define RepoRoot "..\.."
#endif

#define AppName "Material VPN"
#define AppPublisher "Material VPN"
#define AppExeName "MaterialVpn.exe"
#define SingBoxExeName "sing-box.exe"

[Setup]
AppId=B7E6D8A1-4F2C-4D3E-9A1B-2C3D4E5F6A70
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
AppPublisher={#AppPublisher}
DefaultDirName={autopf}\MaterialVPN
DefaultGroupName={#AppName}
DisableProgramGroupPage=yes
LicenseFile={#RepoRoot}\LICENSE
OutputDir={#OutputDir}
OutputBaseFilename=MaterialVPN
Compression=lzma2/max
SolidCompression=yes
ArchitecturesInstallIn64BitMode=x64compatible
ArchitecturesAllowed=x64compatible
PrivilegesRequired=admin
WizardStyle=modern
CloseApplications=yes
CloseApplicationsFilter=*.exe
SetupIconFile={#RepoRoot}\windows\src\UI\App.ico
UninstallDisplayIcon={app}\{#AppExeName}
UninstallDisplayName={#AppName}
VersionInfoVersion={#AppVersionInfo}
MinVersion=10.0
UsePreviousAppDir=yes

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#AppName}"; Filename: "{app}\{#AppExeName}"; WorkingDir: "{app}"
Name: "{group}\{cm:UninstallProgram,{#AppName}}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExeName}"; WorkingDir: "{app}"; Tasks: desktopicon

[Registry]
; Register materialvpn://add-sub?url=... so the subscription page's Add button
; (and other apps) can hand subscription links straight to the app.
Root: HKCU; Subkey: "Software\Classes\materialvpn"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""; Flags: uninsdeletekey
Root: HKCU; Subkey: "Software\Classes\materialvpn\shell\open\command"; ValueType: string; ValueName: ""; ValueData: """{app}\{#AppExeName}"" ""%1"""; Flags: uninsdeletekey

[Run]
; runascurrentuser is required here: app.manifest requests requireAdministrator,
; so MaterialVpn.exe can only be started by an elevated token. A postinstall
; entry runs as the original (pre-UAC, unelevated) user by default, and Inno
; starts it with CreateProcess, which fails with "Unable to execute file ...
; CreateProcess failed; code 740. The requested operation requires elevation"
; when the caller is unelevated. Inheriting Setup's own (already elevated,
; PrivilegesRequired=admin) token avoids that failure and the second UAC
; prompt that shellexec would trigger. Setup's /LOG then shows
; "Run as: Current user" instead of "Run as: Original user".
Filename: "{app}\{#AppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(AppName, '&', '&&')}}"; WorkingDir: "{app}"; Flags: nowait postinstall skipifsilent runascurrentuser

[InstallDelete]
; Clean up stale files from previous installs (safe because we own this directory)
Type: filesandordirs; Name: "{app}\*"

[Code]
function ExecSilent(const FileName, Params: string): Integer;
var
  ResultCode: Integer;
begin
  Result := 0;
  if Exec(FileName, Params, '', SW_HIDE, ewWaitUntilTerminated, ResultCode) then
    Result := ResultCode
  else
    Result := -1;
end;

procedure StopRunningProcesses(const IncludeApp: Boolean);
begin
  // Stop the app and the bundled VPN core if they are running.
  if IncludeApp then
    ExecSilent('taskkill.exe', '/F /T /IM "{#AppExeName}"');
  ExecSilent('taskkill.exe', '/F /T /IM "{#SingBoxExeName}"');
end;

procedure RemoveFirewallRules;
var
  AppPath: string;
  CorePath: string;
begin
  AppPath := ExpandConstant('{app}\{#AppExeName}');
  CorePath := ExpandConstant('{app}\{#SingBoxExeName}');
  // Best-effort cleanup of firewall rules created for the installed binaries.
  ExecSilent('netsh.exe', 'advfirewall firewall delete rule name=all program="' + AppPath + '"');
  ExecSilent('netsh.exe', 'advfirewall firewall delete rule name=all program="' + CorePath + '"');
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  SetupSharesAppName: Boolean;
begin
  Result := '';
  NeedsRestart := False;

  // The installer is shipped as MaterialVPN.exe while the app is
  // MaterialVpn.exe, and taskkill matches image names case-insensitively.
  // Killing "{#AppExeName}" here therefore also matches Setup's own loader
  // process (the file the user double-clicked), and /T then takes down the
  // child Setup process that is running this code: the installer disappears
  // without any error message and nothing gets installed. When the setup file
  // and the app share a name, leave the app to RestartManager
  // (CloseApplications=yes) instead, which matches by file path.
  SetupSharesAppName :=
    CompareText(ExtractFileName(ExpandConstant('{srcexe}')), '{#AppExeName}') = 0;
  StopRunningProcesses(not SetupSharesAppName);
end;

function InitializeUninstall(): Boolean;
begin
  Result := True;
  // The uninstaller runs as unins000.exe, so matching the installed binaries by
  // name here cannot match the uninstaller itself.
  StopRunningProcesses(True);
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usUninstall then
  begin
    StopRunningProcesses(True);
    RemoveFirewallRules;
  end;
end;
