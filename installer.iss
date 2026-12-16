; Lazy Assistant Companion Server — Inno Setup 6 Installer Script
; Prerequisites:
;   1. Clean old artifacts and build the --onedir distribution with PyInstaller:
;        Remove-Item -Recurse -Force build, dist, LazyAssistantServer.spec -ErrorAction SilentlyContinue
;        python -m PyInstaller --noconfirm --clean --noupx --onedir --windowed `
;          --icon=app_icon.ico --version-file=version_info.txt `
;          --add-data "server/static;server/static" --add-data "version.json;." --add-data "app_icon.ico;." `
;          --collect-submodules server --collect-submodules pystray --collect-submodules PIL `
;          --name LazyAssistantServer lazy_assistant_server.py
;   2. (Optional / Recommended) Sign dist\LazyAssistantServer\LazyAssistantServer.exe with signtool.exe.
;   3. Compile this script with Inno Setup 6 (ISCC.exe installer.iss or ISCC.exe /DMyAppVersion=x.y.z installer.iss).
;   4. Sign the resulting dist\installer\LazyAssistantSetup.exe with signtool.exe.

#define MyAppName "Lazy Assistant Companion"
#ifndef MyAppVersion
  #define MyAppVersion "1.2.5"
#endif
#define MyAppPublisher "Lazy Assistant"
#define MyAppExeName "LazyAssistantServer.exe"
#define MyAppMutexName "LazyAssistantSingleInstanceMutex"

[Setup]
AppId={{7B6F5C4E-8F29-4A6D-9B0E-3C1A4D2F9012}}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName={#MyAppName} {#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={autopf}\Lazy Assistant
DefaultGroupName=Lazy Assistant
DisableProgramGroupPage=yes
OutputDir=dist\installer
OutputBaseFilename=LazyAssistantSetup
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
AppMutex={#MyAppMutexName}
CloseApplications=yes
RestartApplications=no
UninstallDisplayIcon={app}\{#MyAppExeName}
#ifexist "app_icon.ico"
SetupIconFile=app_icon.ico
#endif

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "autostart"; Description: "Launch Lazy Assistant in the system tray at Windows sign-in"; GroupDescription: "Startup & Shortcuts:"
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "Startup & Shortcuts:"; Flags: unchecked
Name: "firewall_private"; Description: "Allow Lazy Assistant through Windows Firewall on Private & Domain networks (TCP 5000, UDP 5001)"; GroupDescription: "Network & Firewall:"
Name: "firewall_public"; Description: "Also allow on Public Wi-Fi networks (not recommended for shared public hotspots)"; GroupDescription: "Network & Firewall:"; Flags: unchecked

[Files]
Source: "dist\LazyAssistantServer\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Comment: "Start Lazy Assistant Companion in System Tray"
Name: "{group}\Open Dashboard in Tray"; Filename: "{app}\{#MyAppExeName}"; Comment: "Open Lazy Assistant Companion"
Name: "{group}\{cm:UninstallProgram,{#MyAppName}}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "LazyAssistantCompanion"; ValueData: """{app}\{#MyAppExeName}"" --no-browser"; Flags: uninsdeletevalue; Tasks: autostart
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run"; ValueType: binary; ValueName: "LazyAssistantCompanion"; ValueData: "02 00 00 00 00 00 00 00 00 00 00 00"; Flags: uninsdeletevalue; Tasks: autostart

[Run]
; Remove stale rules before adding fresh scoped firewall rules
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Server (HTTPS 5000)"""; Flags: runhidden waituntilterminated; Tasks: firewall_private or firewall_public
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Discovery (UDP 5001)"""; Flags: runhidden waituntilterminated; Tasks: firewall_private or firewall_public
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Server Public (HTTPS 5000)"""; Flags: runhidden waituntilterminated; Tasks: firewall_private or firewall_public
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Discovery Public (UDP 5001)"""; Flags: runhidden waituntilterminated; Tasks: firewall_private or firewall_public

; Private & Domain Firewall Rules (scoped to exe path, TCP 5000 + UDP 5001)
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall add rule name=""Lazy Assistant Server (HTTPS 5000)"" dir=in action=allow program=""{app}\{#MyAppExeName}"" protocol=TCP localport=5000 profile=private,domain enable=yes"; Flags: runhidden waituntilterminated; Tasks: firewall_private
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall add rule name=""Lazy Assistant Discovery (UDP 5001)"" dir=in action=allow program=""{app}\{#MyAppExeName}"" protocol=UDP localport=5001 profile=private,domain enable=yes"; Flags: runhidden waituntilterminated; Tasks: firewall_private

; Optional Public Firewall Rules (only if explicitly selected)
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall add rule name=""Lazy Assistant Server Public (HTTPS 5000)"" dir=in action=allow program=""{app}\{#MyAppExeName}"" protocol=TCP localport=5000 profile=public enable=yes"; Flags: runhidden waituntilterminated; Tasks: firewall_public
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall add rule name=""Lazy Assistant Discovery Public (UDP 5001)"" dir=in action=allow program=""{app}\{#MyAppExeName}"" protocol=UDP localport=5001 profile=public enable=yes"; Flags: runhidden waituntilterminated; Tasks: firewall_public

; Optional post-install launch (run as non-elevated desktop user so tray/autostart context matches login)
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(MyAppName, '&', '&&')}}"; Flags: nowait postinstall skipifsilent runasoriginaluser

[UninstallRun]
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Server (HTTPS 5000)"""; Flags: runhidden waituntilterminated; RunOnceId: "RemoveLazyAssistantFirewallTcp"
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Discovery (UDP 5001)"""; Flags: runhidden waituntilterminated; RunOnceId: "RemoveLazyAssistantFirewallUdp"
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Server Public (HTTPS 5000)"""; Flags: runhidden waituntilterminated; RunOnceId: "RemoveLazyAssistantFirewallTcpPublic"
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Lazy Assistant Discovery Public (UDP 5001)"""; Flags: runhidden waituntilterminated; RunOnceId: "RemoveLazyAssistantFirewallUdpPublic"
Filename: "{sys}\reg.exe"; Parameters: "delete ""HKCU\Software\Microsoft\Windows\CurrentVersion\Run"" /v ""LazyAssistantCompanion"" /f"; Flags: runhidden waituntilterminated; RunOnceId: "RemoveLazyAssistantAutostart"
Filename: "{sys}\reg.exe"; Parameters: "delete ""HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run"" /v ""LazyAssistantCompanion"" /f"; Flags: runhidden waituntilterminated; RunOnceId: "RemoveLazyAssistantStartupApproved"
