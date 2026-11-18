# Building & Signing the Windows Companion `.exe` (PyInstaller + Authenticode)

This guide explains how to package `lazy_assistant_server.py` into a standalone Windows executable (`.exe`) with PyInstaller, embed an application icon and version metadata, and sign it with **Microsoft Authenticode** to resolve Windows Defender SmartScreen warnings.

---

## 1. Prerequisites

1. **Python 3.10+** (64-bit) with required server dependencies installed:
   ```powershell
   pip install flask psutil pycaw comtypes cryptography screen_brightness_control pyinstaller
   ```
2. **Windows 10/11 SDK** (provides `signtool.exe` for Authenticode signing):
   - Installed via Visual Studio Installer (*Windows 11 SDK* / *Windows 10 SDK*) or the standalone [Windows SDK](https://developer.microsoft.com/en-us/windows/downloads/windows-sdk/).
   - Default `signtool.exe` location:
     ```text
     C:\Program Files (x86)\Windows Kits\10\bin\<SDK_VERSION>\x64\signtool.exe
     ```

---

## 2. Dashboard Favicon vs. `.exe` File Icon

* **Browser Dashboard Favicon (`/favicon.ico`)**:
  The web management dashboard favicon is already embedded inline inside `lazy_assistant_server.py` (`FAVICON_SVG`) and served at `/favicon.ico` with `200 OK`. You do **not** need `--add-data` for the web favicon—rebuilding from the updated script includes it automatically.
* **Windows `.exe` File & Taskbar Icon (`--icon`)**:
  To give the `.exe` binary itself a custom icon in Windows Explorer and the taskbar, create a multi-resolution `.ico` file (`16, 32, 48, 64, 128, 256` px) and pass `--icon=app_icon.ico` to PyInstaller:
  ```powershell
  # Optional: convert an SVG/PNG to a multi-size .ico using ImageMagick
  magick -background none icon.svg -define icon:auto-resize=256,128,64,48,32,16 app_icon.ico
  ```

---

## 3. Recommended PyInstaller Metadata (`version_info.txt`)

Adding PE version metadata reduces antivirus/SmartScreen false positives and displays proper file details in Windows **Properties > Details**. Create `version_info.txt`:

```python
VSVersionInfo(
  ffi=FixedFileInfo(
    filevers=(1, 0, 0, 0),
    prodvers=(1, 0, 0, 0),
    mask=0x3f,
    flags=0x0,
    OS=0x40004,
    fileType=0x1,
    subtype=0x0,
    date=(0, 0)
  ),
  kids=[
    StringFileInfo([
      StringTable(
        '040904B0',
        [
          StringStruct('CompanyName', 'Lazy Assistant'),
          StringStruct('FileDescription', 'Lazy Assistant PC Companion Server'),
          StringStruct('FileVersion', '1.0.0.0'),
          StringStruct('InternalName', 'LazyAssistantServer'),
          StringStruct('OriginalFilename', 'LazyAssistantServer.exe'),
          StringStruct('ProductName', 'Lazy Assistant Companion'),
          StringStruct('ProductVersion', '1.0.0.0')
        ]
      )
    ]),
    VarFileInfo([VarStruct('Translation', [1033, 1200])])
  ]
)
```

---

## 4. Build the `.exe` with PyInstaller

### Option A: Single-File Build (`--onefile`)
```powershell
pyinstaller --noconfirm --clean --noupx --onefile `
  --icon=app_icon.ico `
  --version-file=version_info.txt `
  --name LazyAssistantServer `
  lazy_assistant_server.py
```

### Option B: Directory Build (`--onedir`, Lower AV/SmartScreen Friction)
`--onedir` avoids extracting binaries into `%TEMP%` on every launch, which significantly lowers heuristic detections:
```powershell
pyinstaller --noconfirm --clean --noupx --onedir `
  --icon=app_icon.ico `
  --version-file=version_info.txt `
  --name LazyAssistantServer `
  lazy_assistant_server.py
```

> **Important Flags:**
> - Always include `--noupx`. UPX compression modifies PE section entropy and frequently triggers SmartScreen and Windows Defender heuristics even on signed executables.
> - If you add `--noconsole` (or `--windowed`) for a silent background process, remember the server still keeps running on port `5000`. Use the dashboard's **Shut Down** button before launching a newly built `.exe` (see [Section 7](#7-troubleshooting)).

Output binary will be written to `.\dist\LazyAssistantServer.exe` (or `.\dist\LazyAssistantServer\LazyAssistantServer.exe` for `--onedir`).

---

## 5. Authenticode Code Signing

### Path A: Self-Signed Certificate (Personal PC / Local LAN)
For running the `.exe` on your own Windows PCs without purchasing a commercial certificate, create a local Code Signing certificate and trust it on each PC where you run the server.

Run PowerShell **as Administrator**:

```powershell
# 1. Create a Code Signing certificate valid for 3 years
$cert = New-SelfSignedCertificate `
  -Type CodeSigningCert `
  -Subject "CN=LazyAssistant Local" `
  -CertStoreLocation "Cert:\CurrentUser\My" `
  -NotAfter (Get-Date).AddYears(3)

# 2. Export private+public key (.pfx) for signing
$pwd = ConvertTo-SecureString -String "ChangeThisStrongPassword!" -Force -AsPlainText
Export-PfxCertificate -Cert $cert -FilePath ".\LazyAssistantCodeSign.pfx" -Password $pwd

# 3. Export public certificate (.cer) and trust it on this PC
Export-Certificate -Cert $cert -FilePath ".\LazyAssistantCodeSign.cer"
Import-Certificate -FilePath ".\LazyAssistantCodeSign.cer" -CertStoreLocation "Cert:\LocalMachine\Root"
Import-Certificate -FilePath ".\LazyAssistantCodeSign.cer" -CertStoreLocation "Cert:\LocalMachine\TrustedPublisher"
```

Sign the `.exe` using `signtool.exe` (replace `<SDK_VERSION>` with your installed Windows SDK folder, e.g., `10.0.22621.0`):

```powershell
$signtool = Get-ChildItem "C:\Program Files (x86)\Windows Kits\10\bin\*\x64\signtool.exe" |
  Sort-Object FullName -Descending |
  Select-Object -First 1 -ExpandProperty FullName

& $signtool sign `
  /fd SHA256 `
  /f ".\LazyAssistantCodeSign.pfx" `
  /p "ChangeThisStrongPassword!" `
  /tr "http://timestamp.digicert.com" `
  /td SHA256 `
  ".\dist\LazyAssistantServer.exe"
```

### Path B: Public Distribution (Trusted CA / Azure Trusted Signing)
If you distribute the `.exe` to other users' PCs:
1. Obtain an **EV Code Signing Certificate**, an **OV Code Signing Certificate**, or configure **Azure Trusted Signing** (self-signed certificates only remove warnings on PCs where `.cer` is explicitly trusted).
2. Sign using your certificate store or hardware token:
   ```powershell
   & $signtool sign `
     /a `
     /fd SHA256 `
     /tr "http://timestamp.digicert.com" `
     /td SHA256 `
     ".\dist\LazyAssistantServer.exe"
   ```
3. *(Optional)* Submit clean signed builds to [Microsoft Security Intelligence](https://www.microsoft.com/en-us/wdsi/filesubmission) to clear any initial SmartScreen reputation warnings.

---

## 6. Verify the Authenticode Signature

Run `signtool verify`:
```powershell
& $signtool verify /pa /v ".\dist\LazyAssistantServer.exe"
```
You can also right-click `LazyAssistantServer.exe` -> **Properties** -> **Digital Signatures** to confirm the SHA-256 signature and timestamp are valid.

---

## 7. Troubleshooting

### "Windows protected your PC" on an Already-Transferred `.exe`
- Windows attaches a `Zone.Identifier` (Mark-of-the-Web) stream to files downloaded from browsers or transferred over the internet/cloud drives.
- Immediate bypass: click **More info** -> **Run anyway**, or unblock the file in PowerShell:
  ```powershell
  Unblock-File ".\LazyAssistantServer.exe"
  ```

### Dashboard Still Shows Old Behavior or Empty Fields After Rebuilding
- `lazy_assistant_server.py` enforces a single running instance per port (`5000` by default). If a previous `.exe` process is still running in the background, launching the new `.exe` detects the open port, opens the **existing** server's dashboard, and exits.
- Click **Shut Down** in the dashboard header (or terminate `LazyAssistantServer.exe` in Task Manager) **before** launching your newly built `.exe`.
- Mutable data files (`settings.json`, `clients.json`, `cert.pem`, `key.pem`, `lazy_assistant_server.log`) are stored in the OS user data directory (`%LOCALAPPDATA%\LazyAssistant\` on Windows, `~/Library/Application Support/LazyAssistant/` on macOS, `~/.local/share/lazy-assistant/` on Linux), and legacy sidecar files in the `.exe` folder are migrated automatically on startup. If an older `settings.json` has an unwanted `selected_adapter_ip`, select your Wi-Fi adapter in the dashboard and click **Apply**.
