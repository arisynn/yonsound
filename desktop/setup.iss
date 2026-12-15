#define AppName "YonSound"

[Setup]
AppId={{4EDBA742-329C-4F2C-A9E6-D9DC482BC08D}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=Karisyono
AppPublisherURL=https://github.com/arisynn/yonsound
AppSupportURL=https://github.com/arisynn/yonsound/issues
AppUpdatesURL=https://github.com/arisynn/yonsound/releases
AppCopyright=Copyright (C) Karisyono
VersionInfoVersion={#AppVersion}.0
VersionInfoCompany=Karisyono
VersionInfoDescription=YonSound Desktop Installer
VersionInfoProductName={#AppName}
VersionInfoProductVersion={#AppVersion}.0
VersionInfoCopyright=Copyright (C) Karisyono
DefaultDirName={localappdata}\Programs\YonSound
DefaultGroupName=YonSound
UninstallDisplayIcon={app}\YonSound.exe
OutputDir=..\dist-windows
OutputBaseFilename=Yonsound-v{#AppVersion}-Windows-x64-Setup
SetupIconFile=src\main\resources\brand\yonsound.ico
Compression=zip
SolidCompression=no
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
WizardStyle=modern
DisableProgramGroupPage=yes
DisableDirPage=auto

[Tasks]
Name: desktopicon; Description: "Create a desktop shortcut"; GroupDescription: "Shortcuts"

[Files]
Source: "build\image\YonSound\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "..\LICENSE"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\YonSound"; Filename: "{app}\YonSound.exe"
Name: "{autodesktop}\YonSound"; Filename: "{app}\YonSound.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\YonSound.exe"; Description: "Open YonSound"; Flags: nowait postinstall skipifsilent
