#ifndef AppVersion
  #define AppVersion "1.0.0-beta.0"
#endif
[Setup]
AppId={{2E826B74-DF62-4B55-B1F0-5C42D5CA14AC}
AppName=Kavach Receiver
AppVersion={#AppVersion}
AppPublisher=Kavach
DefaultDirName={localappdata}\Programs\Kavach
DefaultGroupName=Kavach
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\dist\package\windows-x64
OutputBaseFilename=Kavach_{#AppVersion}
Compression=lzma2
SolidCompression=yes
CloseApplications=yes
UninstallDisplayIcon={app}\Kavach.exe
[Files]
Source: "..\dist\Kavach.exe"; DestDir: "{app}"; Flags: ignoreversion
[Icons]
Name: "{group}\Kavach Receiver"; Filename: "{app}\Kavach.exe"
Name: "{group}\Kavach Relay Host"; Filename: "{app}\Kavach.exe"; Parameters: "--host-relay"
Name: "{autodesktop}\Kavach Receiver"; Filename: "{app}\Kavach.exe"; Tasks: desktopicon
[Tasks]
Name: desktopicon; Description: "Create a desktop shortcut"; Flags: unchecked
[Run]
Filename: "{app}\Kavach.exe"; Description: "Launch Kavach Receiver"; Flags: nowait postinstall skipifsilent
