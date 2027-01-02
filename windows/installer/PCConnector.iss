#define MyAppName "PC Connector"
#ifndef MyAppVersion
#define MyAppVersion "1.0.0"
#endif
#define MyAppPublisher "PC Connector"
#define MyAppExeName "PCConnector.exe"

[Setup]
AppId={{9B7E52A4-5F2C-4E1B-9C4D-7F12B8D3E100}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={autopf}\{#MyAppName}
DefaultGroupName={#MyAppName}
OutputDir=output
OutputBaseFilename=PCConnector-Setup-x64
Compression=lzma2
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
SetupIconFile=..\PCConnector\Assets\PCConnector.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
PrivilegesRequired=admin
WizardStyle=modern

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "..\publish\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Run]
; Allow PC Connector UDP discovery (45820) and TLS control/files (45821) through Windows 10 Firewall
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""PC Connector Discovery (UDP 45820)"" dir=in action=allow protocol=UDP localport=45820"; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""PC Connector TLS (TCP 45821)"" dir=in action=allow protocol=TCP localport=45821"; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""PC Connector Guest Share (TCP 45823)"" dir=in action=allow protocol=TCP localport=45823"; Flags: runhidden waituntilterminated
; Register built-in "PC Connector Camera" DirectShow virtual webcam (Zoom, Google Meet, Messenger, Discord ready — no OBS needed!)
Filename: "{sys}\regsvr32.exe"; Parameters: "/s ""{app}\softcam.dll"""; Flags: runhidden waituntilterminated; Check: FileExists(ExpandConstant('{app}\softcam.dll'))
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(MyAppName, '&', '&&')}}"; Flags: nowait postinstall skipifsilent

[UninstallRun]
Filename: "{sys}\regsvr32.exe"; Parameters: "/u /s ""{sys}\PCConnectorCredProv.dll"""; Flags: runhidden waituntilterminated; Check: FileExists(ExpandConstant('{sys}\PCConnectorCredProv.dll'))
Filename: "{sys}\regsvr32.exe"; Parameters: "/u /s ""{app}\softcam.dll"""; Flags: runhidden waituntilterminated; Check: FileExists(ExpandConstant('{app}\softcam.dll'))
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""PC Connector Discovery (UDP 45820)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""PC Connector TLS (TCP 45821)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""PC Connector Guest Share (TCP 45823)"""; Flags: runhidden waituntilterminated

[UninstallDelete]
Type: files; Name: "{commonappdata}\PCConnector\unlock.dat"
