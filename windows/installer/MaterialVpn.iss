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
OutputBaseFilename=material-vpn-setup-{#AppVersion}-win-x64
Compression=lzma2/solid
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

[Run]
Filename: "{app}\{#AppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(AppName, '&', '&&')}}"; WorkingDir: "{app}"; Flags: nowait postinstall skipifsilent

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

procedure StopRunningProcesses;
begin
  // Stop the app and the bundled VPN core if they are running.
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
begin
  Result := '';
  NeedsRestart := False;
  StopRunningProcesses;
end;

function InitializeUninstall(): Boolean;
begin
  Result := True;
  StopRunningProcesses;
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usUninstall then
  begin
    StopRunningProcesses;
    RemoveFirewallRules;
  end;

  if CurUninstallStep = usPostUninstall then
  begin
    // Remove leftover install files; keep %AppData% user data by default.
    if DirExists(ExpandConstant('{app}')) then
      DelTree(ExpandConstant('{app}'), True, True, True);
  end;
end;
