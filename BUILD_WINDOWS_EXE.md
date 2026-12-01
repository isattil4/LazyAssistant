# Building & Signing the Windows Companion `.exe` & Installer

This guide explains how to package `lazy_assistant_server.py` into a standalone Windows system tray application (`.exe`) with PyInstaller, wrap it in a clean Windows installer (`installer.iss`) that configures scoped Windows Firewall rules, and sign both the `.exe` and installer with **Microsoft Authenticode**.

---

## 1. Prerequisites

1. **Python 3.10+** (64-bit) with required server and system tray dependencies installed:
   ```powershell
   pip install flask psutil pycaw comtypes cryptography screen_brightness_control pystray pillow pyinstaller
   ```
   > `pystray` and `pillow` power the native Windows/macOS/Linux system tray icon (`Open Dashboard`, `Show QR & PIN`, `VLC Status`, `Launch at Login`, `Quit`).
2. **Windows 10/11 SDK** (provides `signtool.exe` for Authenticode signing):
   - Installed via Visual Studio Installer (*Windows 11 SDK* / *Windows 10 SDK*) or the standalone [Windows SDK](https://developer.microsoft.com/en-us/windows/downloads/windows-sdk/).
   - Default `signtool.exe` location:
     ```text
     C:\Program Files (x86)\Windows Kits\10\bin\<SDK_VERSION>\x64\signtool.exe
     ```
3. **Inno Setup 6** (provides `ISCC.exe` to compile `installer.iss` into `LazyAssistantSetup.exe`):
   - Download from [jrsoftware.org/isinfo.php](https://jrsoftware.org/isinfo.php).

---

## 2. Shared Icon (`app_icon.ico`) & Dashboard Assets

* **Application, Tray Icon & Favicon (`app_icon.ico`)**:
  `app_icon.ico` (multi-resolution `16, 32, 48, 64, 128, 256` px in the repository root) powers the Windows `.exe`/installer icon, the `pystray` system tray icon (`server/tray.py`), and the browser dashboard `/favicon.ico` (`server/dashboard_ui.py`). Include `--add-data "app_icon.ico;."` when packaging with PyInstaller so frozen `.exe` builds load `app_icon.ico` at runtime (with a Pillow/SVG fallback if omitted):
  ```powershell
  # Optional: convert an SVG/PNG to a multi-size .ico using ImageMagick
  magick -background none icon.svg -define icon:auto-resize=256,128,64,48,32,16 app_icon.ico
  ```
* **Browser Dashboard Assets (`/favicon.ico` & `/static/*`)**:
  Dashboard UI files live under `server/static/` (`dashboard.html`, `dashboard.css`, `dashboard.js`, `qrcode.min.js`) and are rendered by `server/dashboard_ui.py`. Include `--add-data "server/static;server/static"` (Windows) when packaging with PyInstaller so frozen `.exe` builds serve `/`, `/favicon.ico`, and `/static/*` cleanly.

---

## 3. Unified Version Metadata (`version.json` & `version_info.txt`)

Versions for both the Android app (`versionName`, `versionCode`) and PC companion server (`SERVER_VERSION`, `version_info.txt`, `installer.iss`) are managed from **`version.json`** at the repository root:
```powershell
# Bump both Android + Server together (auto-increments Android versionCode)
python scripts/bump_version.py --both --patch

# Or bump only one platform independently (API compatibility uses API_VERSION = 1)
python scripts/bump_version.py --server 1.0.5
python scripts/bump_version.py --app --patch
```

Adding PE version metadata reduces antivirus/SmartScreen false positives and displays proper file details in Windows **Properties > Details**. `version_info.txt` (kept in sync by `scripts/bump_version.py`, matching `1.0.4.0`):

```python
VSVersionInfo(
  ffi=FixedFileInfo(
    filevers=(1, 0, 4, 0),
    prodvers=(1, 0, 4, 0),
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
          StringStruct('FileVersion', '1.0.4.0'),
          StringStruct('InternalName', 'LazyAssistantServer'),
          StringStruct('OriginalFilename', 'LazyAssistantServer.exe'),
          StringStruct('ProductName', 'Lazy Assistant Companion'),
          StringStruct('ProductVersion', '1.0.4.0')
        ]
      )
    ]),
    VarFileInfo([VarStruct('Translation', [1033, 1200])])
  ]
)
```

---

## 4. Build the Tray `.exe` with PyInstaller

### Option A: Directory Build (`--onedir` — Recommended for Inno Setup & Low AV Friction)
`--onedir` avoids extracting binaries into `%TEMP%` on every launch and pairs directly with `installer.iss`. Use `--windowed` (equivalent to `--noconsole`) because the companion now lives cleanly in the system tray. Include `--collect-submodules pystray` and `--collect-submodules PIL` so PyInstaller bundles `pystray`'s dynamic Win32 backend (`pystray._win32`) and Pillow's ICO encoder (`PIL.IcoImagePlugin`):
```powershell
python -m PyInstaller --noconfirm --clean --noupx --onedir --windowed `
  --icon=app_icon.ico `
  --version-file=version_info.txt `
  --add-data "server/static;server/static" `
  --add-data "version.json;." `
  --add-data "app_icon.ico;." `
  --collect-submodules pystray `
  --collect-submodules PIL `
  --name LazyAssistantServer `
  lazy_assistant_server.py
```

### Option B: Standalone Single-File Build (`--onefile`)
```powershell
python -m PyInstaller --noconfirm --clean --noupx --onefile --windowed `
  --icon=app_icon.ico `
  --version-file=version_info.txt `
  --add-data "server/static;server/static" `
  --add-data "version.json;." `
  --add-data "app_icon.ico;." `
  --collect-submodules pystray `
  --collect-submodules PIL `
  --name LazyAssistantServer `
  lazy_assistant_server.py
```
> *Note*: On macOS/Linux PyInstaller builds, use a colon separator instead of a semicolon: `--add-data "server/static:server/static" --add-data "version.json:." --add-data "app_icon.ico:."`.

> **Important Flags & CLI Options:**
> - Using `python -m PyInstaller` guarantees PyInstaller uses the **same** Python environment/venv where `pystray` and `pillow` were installed via `pip`.
> - Always include `--collect-submodules pystray --collect-submodules PIL` so dynamic tray backends (`pystray._win32`) and `.ico` encoders (`PIL.IcoImagePlugin`) are never stripped in `--windowed` builds.
> - Always include `--noupx`. UPX compression modifies PE section entropy and frequently triggers SmartScreen and Windows Defender heuristics even on signed executables.
> - Use `--windowed` so no black console window stays open while the system tray icon runs.
> - Runtime CLI flags supported by the `.exe`:
>   - `--no-browser`: Starts silently in the system tray without opening a browser tab (used automatically by the **Launch at Login** registry entry).
>   - `--no-tray`: Runs without a tray icon (useful for headless/CLI debugging).
>   - `--data-dir <DIR>`: Overrides the default `%LOCALAPPDATA%\LazyAssistant\` user data directory.

Output binary will be written to `.\dist\LazyAssistantServer\LazyAssistantServer.exe` (`--onedir`) or `.\dist\LazyAssistantServer.exe` (`--onefile`).

---

## 5. Build the Windows Installer (`installer.iss`)

Once `.\dist\LazyAssistantServer\` is built (and signed — see Section 6), compile `installer.iss` with Inno Setup 6:

```powershell
& "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" ".\installer.iss"
```

This generates `.\dist\installer\LazyAssistantSetup.exe`, which:
1. Installs to `C:\Program Files\Lazy Assistant` with Start Menu shortcuts and an optional Desktop shortcut.
2. Uses `AppMutex=LazyAssistantSingleInstanceMutex` + `CloseApplications=yes` so upgrades cleanly close a running tray instance instead of failing on locked `.exe` files.
3. Adds **scoped Windows Firewall rules** (`TCP 5000` for HTTPS API + `UDP 5001` for LAN auto-discovery) tied specifically to `LazyAssistantServer.exe` on **Private & Domain** networks (removing standard non-admin firewall popup confusion for end users), and cleans those rules up automatically on uninstall.
4. Offers an optional **"Launch Lazy Assistant in the system tray at Windows sign-in"** task (`HKCU\...\Run` with `--no-browser`), which stays in sync with the tray & web dashboard **Launch at Login** toggle.

---

## 6. Authenticode Code Signing

Recommended release order:
1. Build `.\dist\LazyAssistantServer\LazyAssistantServer.exe` (`--onedir`).
2. **Sign `LazyAssistantServer.exe`** (and any custom binaries you distribute).
3. Run `ISCC.exe .\installer.iss` to produce `.\dist\installer\LazyAssistantSetup.exe`.
4. **Sign `LazyAssistantSetup.exe`**.

### Path A: Self-Signed Certificate (Personal PC / Local LAN)
For running on your own Windows PCs without purchasing a commercial certificate, create a local Code Signing certificate and trust it on each PC.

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

Sign both the companion `.exe` and the Inno Setup installer using `signtool.exe`:

```powershell
$signtool = Get-ChildItem "C:\Program Files (x86)\Windows Kits\10\bin\*\x64\signtool.exe" |
  Sort-Object FullName -Descending |
  Select-Object -First 1 -ExpandProperty FullName

# Sign the built app exe before compiling installer.iss
& $signtool sign `
  /fd SHA256 `
  /f ".\LazyAssistantCodeSign.pfx" `
  /p "YourStrongPfxPassword!" `
  /tr "http://timestamp.digicert.com" `
  /td SHA256 `
  ".\dist\LazyAssistantServer\LazyAssistantServer.exe"

# Compile installer.iss -> .\dist\installer\LazyAssistantSetup.exe
& "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" ".\installer.iss"

# Sign the final installer
& $signtool sign `
  /fd SHA256 `
  /f ".\LazyAssistantCodeSign.pfx" `
  /p "YourStrongPfxPassword!" `
  /tr "http://timestamp.digicert.com" `
  /td SHA256 `
  ".\dist\installer\LazyAssistantSetup.exe"
```

### Path B: Public Distribution (Trusted CA / Azure Trusted Signing)
If you distribute to other users' PCs:
1. Obtain an **EV Code Signing Certificate**, an **OV Code Signing Certificate**, or configure **Azure Trusted Signing** (self-signed certificates only remove warnings on PCs where `.cer` is explicitly trusted).
2. Sign both `.\dist\LazyAssistantServer\LazyAssistantServer.exe` and `.\dist\installer\LazyAssistantSetup.exe`:
   ```powershell
   & $signtool sign /a /fd SHA256 /tr "http://timestamp.digicert.com" /td SHA256 ".\dist\LazyAssistantServer\LazyAssistantServer.exe"
   & "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" ".\installer.iss"
   & $signtool sign /a /fd SHA256 /tr "http://timestamp.digicert.com" /td SHA256 ".\dist\installer\LazyAssistantSetup.exe"
   ```
3. *(Optional)* Submit clean signed builds to [Microsoft Security Intelligence](https://www.microsoft.com/en-us/wdsi/filesubmission) to clear any initial SmartScreen reputation warnings.

---

## 7. Verify Authenticode Signatures

Run `signtool verify`:
```powershell
& $signtool verify /pa /v ".\dist\LazyAssistantServer\LazyAssistantServer.exe"
& $signtool verify /pa /v ".\dist\installer\LazyAssistantSetup.exe"
```
You can also right-click either `.exe` -> **Properties** -> **Digital Signatures** to confirm the SHA-256 signature and timestamp are valid.

---

## 8. Troubleshooting

### "Windows protected your PC" on an Already-Transferred `.exe`
- Windows attaches a `Zone.Identifier` (Mark-of-the-Web) stream to files downloaded from browsers or transferred over the internet/cloud drives.
- Immediate bypass: click **More info** -> **Run anyway**, or unblock the file in PowerShell:
  ```powershell
  Unblock-File ".\LazyAssistantSetup.exe"
  ```

### System Tray Icon Is Not Visible After Launching `.exe`
1. **Check the Windows Overflow Tray (`^` near the clock):**
   - Windows 10/11 automatically places new tray icons inside the **"Show hidden icons" (`^`)** popup next to the clock until you drag the Lazy Assistant icon onto the taskbar (or enable it under **Settings -> Personalization -> Taskbar -> Other system tray icons**).
2. **Stop any existing server still running on port `5000`:**
   - If you previously ran `python lazy_assistant_server.py` (or an older headless `.exe`), port `5000` is already bound. Launching the new `--windowed` `.exe` detects the active server, opens the browser dashboard, and exits immediately without creating a tray icon.
   - End any existing `python.exe` / `LazyAssistantServer.exe` in **Task Manager** (or click **Shut Down** in the web dashboard header) and relaunch `LazyAssistantServer.exe`.
3. **Inspect the Companion Log for `[Tray]` Errors:**
   - Open `%LOCALAPPDATA%\LazyAssistant\lazy_assistant_server.log`:
     - If you see `[Tray] Missing tray dependencies ...`, `pystray` or `pillow` (or `pystray._win32` / `PIL.IcoImagePlugin`) was missing from the PyInstaller environment. Run `python -m pip install pystray pillow pyinstaller` and rebuild using `python -m PyInstaller --clean ... --collect-submodules pystray --collect-submodules PIL`.
     - If you see `[Tray] System tray icon is active`, the icon is running and Windows placed it in the `^` overflow menu.

### PC Restarted and App Did Not Autostart
1. **Verify Launch at Login was enabled (standalone PyInstaller `.exe` does not auto-enable it):**
   - Standalone `.exe` builds from Section 4 do not modify the Windows Registry on their own. Right-click the tray icon -> **Launch at Login** (or click **Enable Startup** in the web dashboard at `http://localhost:5000`), or install via `LazyAssistantSetup.exe` (`installer.iss`) with **"Launch Lazy Assistant in the system tray at Windows sign-in"** checked.
   - Check in PowerShell that the entry points to your current `.exe`:
     ```powershell
     Get-ItemProperty "HKCU:\Software\Microsoft\Windows\CurrentVersion\Run" -Name LazyAssistantCompanion -ErrorAction SilentlyContinue
     ```
2. **Check Windows Task Manager -> Startup apps (`StartupApproved`):**
   - If you ever disabled the app in **Task Manager -> Startup apps** or **Settings -> Apps -> Startup**, Windows writes a block flag under `HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run` even if the `Run` key still exists. Re-enable it there or toggle **Enable Startup** in the dashboard.
3. **Check if `--no-browser` actually started it silently in the background:**
   - At login, the startup command passes `--no-browser`, so **no browser tab opens**. Check **Task Manager -> Details** for `LazyAssistantServer.exe`, check the **`^` (Show hidden icons)** tray popup, or visit `http://localhost:5000` and inspect `%LOCALAPPDATA%\LazyAssistant\lazy_assistant_server.log` for the latest timestamp.
4. **Do NOT set "Run this program as administrator" on `LazyAssistantServer.exe`:**
   - Windows Explorer runs non-elevated at sign-in and silently skips `HKCU\...\Run` entries for `.exe` files marked *Run as administrator* (Compatibility tab). Leave administrator elevation unchecked.

### Dashboard Still Shows Old Behavior or Existing Tray Instance Exits Immediately
- `lazy_assistant_server.py` enforces a single running instance via both a Windows named mutex (`LazyAssistantSingleInstanceMutex`) and port check (`5000` by default). If a previous `.exe` process is still running in the tray, launching the new `.exe` detects the open port, opens the **existing** server's dashboard, and exits.
- Right-click the Lazy Assistant tray icon -> **Quit** (or click **Shut Down** in the dashboard header) **before** launching a newly built `.exe`.
- Mutable data files (`settings.json`, `clients.json`, `cert.pem`, `key.pem`, `lazy_assistant_server.log`) are stored in the OS user data directory (`%LOCALAPPDATA%\LazyAssistant\` on Windows, `~/Library/Application Support/LazyAssistant/` on macOS, `~/.local/share/lazy-assistant/` on Linux), and legacy sidecar files in the `.exe` folder are migrated automatically on startup. If an older `settings.json` has an unwanted `selected_adapter_ip`, select your Wi-Fi adapter in the dashboard and click **Apply**.

