; Build: build.ps1 (PyInstaller onedir -> dist\VDM, then ISCC this file)
#define AppVersion "2.2.0"

[Setup]
AppId={{8C1F3A52-6E2B-4D7A-9B1E-5F0A2C7D4E91}
AppName=VDM - Video Download Manager
AppVersion={#AppVersion}
AppPublisher=VDM
DefaultDirName={localappdata}\Programs\VDM
DefaultGroupName=VDM
PrivilegesRequired=lowest
OutputDir=installer_out
OutputBaseFilename=VDM-Setup-{#AppVersion}
Compression=lzma2/ultra64
SolidCompression=yes
WizardStyle=modern
UninstallDisplayIcon={app}\vdm_crystal.ico
SetupIconFile=assets\vdm.ico
; VDM may be running in the tray during upgrade/uninstall
CloseApplications=force
DisableProgramGroupPage=yes

[Languages]
Name: "turkish"; MessagesFile: "compiler:Languages\Turkish.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "dist\VDM\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "extension\*"; DestDir: "{app}\extension"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "assets\vdm.ico"; DestDir: "{app}"; DestName: "vdm_crystal.ico"; Flags: ignoreversion

[Icons]
Name: "{group}\VDM"; Filename: "{app}\VDM.exe"; IconFilename: "{app}\vdm_crystal.ico"
Name: "{group}\{cm:UninstallProgram,VDM}"; Filename: "{uninstallexe}"
Name: "{userdesktop}\VDM"; Filename: "{app}\VDM.exe"; IconFilename: "{app}\vdm_crystal.ico"; Tasks: desktopicon

[Run]
Filename: "{app}\VDM.exe"; Description: "{cm:LaunchProgram,VDM}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
Type: files; Name: "{app}\settings.json"
Type: files; Name: "{app}\history.json"
Type: files; Name: "{app}\jobs.json"

[Registry]
; autostart entry written by the app's "Windows ile başlat" setting
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueName: "VDM"; Flags: uninsdeletevalue dontcreatekey
