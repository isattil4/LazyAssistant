# Simple Release & Update Setup Guide

A straightforward checklist for publishing signed updates to **[isattil4/LazyAssistant_Updates](https://github.com/isattil4/LazyAssistant_Updates)** and connecting them to the PC Companion Server and Android app.

---

## Part 1: One-Time Setup

### Step 1 — Generate Your Signing Keypair
Run this once in Python on your PC (requires `cryptography`):

```bash
python -c '
import base64
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

priv = Ed25519PrivateKey.generate()
with open("ed25519_private.pem", "wb") as f:
    f.write(priv.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    ))

pub_b64 = base64.b64encode(
    priv.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)
).decode("ascii")
print("PUBLIC KEY:", pub_b64)
'
```

- Save `ed25519_private.pem` somewhere safe **offline** (never commit or upload it to GitHub).
- Copy the printed `PUBLIC KEY` string.

### Step 2 — Add the `README.md` to `LazyAssistant_Updates`
In your `https://github.com/isattil4/LazyAssistant_Updates` repo, create `README.md` (you can copy the release README template describing `LazyAssistantSetup.exe`, the Android `.apk`, and `latest.json` SHA-256 verification) and push it to `main`.

### Step 3 — Verify PC Companion Server Configuration *(Already Set)*
`server/updates.py` is already configured with your update feed and Ed25519 public key:

```python
DEFAULT_UPDATE_MANIFEST_URL = "https://raw.githubusercontent.com/isattil4/LazyAssistant_Updates/main/latest.json"
DEFAULT_UPDATE_PUBLIC_KEY_B64 = "Js1Au2lDjquldU9+N+42EcIvchEEax2cNjuSuUuuHiw="
```

*(You can still override either value temporarily for testing in `http://localhost:5000` under **Updates** or via `LAZY_ASSISTANT_UPDATE_URL` / `LAZY_ASSISTANT_UPDATE_PUBKEY`.)*

---

## Part 2: Every Time You Release an Update

### Step 1 — Bump the Version
From this repo root:

```bash
python3 scripts/bump_version.py --both --patch
```
*(Or use `--server 1.0.5` / `--app 1.0.5` to bump only one side.)*

### Step 2 — Build & Locate the `.exe` and `.apk` Files
1. **Windows Installer (`.exe`):**
   Follow [BUILD_WINDOWS_EXE.md](BUILD_WINDOWS_EXE.md) (`PyInstaller` + `ISCC.exe .\installer.iss` + optional Authenticode signing).
   - Output file: `dist\installer\LazyAssistantSetup.exe`
   - *(Always generate `latest.json` from the final signed `.exe` so the SHA-256 matches.)*
2. **Android App (`.apk`):**
   Build the APK via Gradle (or export the APK from AI Studio's menu):
   ```bash
   gradle :app:assembleRelease
   ```
   - Release output path: `app/build/outputs/apk/release/app-release.apk`
   - *(Debug output if testing: `app/build/outputs/apk/debug/app-debug.apk`)*
   - Copy/rename the APK to include the version number so the release filename matches `latest.json`, for example:
     `LazyAssistant-v1.0.5.apk`

> **Important:** Attach `.exe` and `.apk` files as **GitHub Release assets** (Step 3 below). Do **not** `git add` / `git commit` binary files into the repository branch itself—keep only `README.md` and `latest.json` in `main`.

### Step 3 — Upload `.exe` and `.apk` to a GitHub Release
Choose either **Option A (Web Browser)** or **Option B (GitHub CLI)**:

#### Option A — Upload via GitHub Web UI (Drag & Drop)
1. Open **[isattil4/LazyAssistant_Updates -> Draft a new release](https://github.com/isattil4/LazyAssistant_Updates/releases/new)**.
2. Click **Choose a tag**, type `v1.0.5` (matching your bumped version), and select **Create new tag: v1.0.5 on publish**.
3. Set **Release title** to `Lazy Assistant v1.0.5` and write your release notes.
4. Scroll down to the **"Attach binaries by dropping them here or selecting them"** box.
5. Drag and drop **both** files into that box:
   - `LazyAssistantSetup.exe` (from `dist\installer\`)
   - `LazyAssistant-v1.0.5.apk` (your renamed APK)
6. Wait until both upload progress bars finish completely.
7. Leave **Set as the latest release** checked (or check **Set as a pre-release** for a `beta` build).
8. Click **Publish release**.

#### Option B — Upload via GitHub CLI (`gh`)
If you have [GitHub CLI](https://cli.github.com/) installed and logged in (`gh auth login`), create the release and upload both binaries in one command:

```bash
gh release create v1.0.5 \
  "dist/installer/LazyAssistantSetup.exe" \
  "LazyAssistant-v1.0.5.apk" \
  --repo isattil4/LazyAssistant_Updates \
  --title "Lazy Assistant v1.0.5" \
  --notes "Bug fixes and improvements."
```
*(If the `v1.0.5` release already exists and you want to add/replace a file, run `gh release upload v1.0.5 "dist/installer/LazyAssistantSetup.exe" "LazyAssistant-v1.0.5.apk" --repo isattil4/LazyAssistant_Updates --clobber`.)*

Once published, verify the asset filenames on the release page match these exact URLs:
- `https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.5/LazyAssistantSetup.exe`
- `https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.5/LazyAssistant-v1.0.5.apk`

### Step 4 — Generate & Sign `latest.json`
Update the version/paths below (pointing to the **exact same** `.exe` and `.apk` files you just uploaded) and run this script locally to create a signed `latest.json`:

```python
import base64, datetime, hashlib, json
from cryptography.hazmat.primitives import serialization

VERSION = "1.0.5"
MIN_ANDROID_CODE = 5
NOTES = "Bug fixes and improvements."
WIN_EXE_PATH = "dist/installer/LazyAssistantSetup.exe"
APK_PATH = f"LazyAssistant-v{VERSION}.apk"
PRIVATE_KEY_PATH = "ed25519_private.pem"

REPO_DL = f"https://github.com/isattil4/LazyAssistant_Updates/releases/download/v{VERSION}"

def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest().lower()

manifest = {
    "version": VERSION,
    "api_version": 1,
    "min_android_version_code": MIN_ANDROID_CODE,
    "channel": "stable",
    "published_at": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "release_notes": NOTES,
    "artifacts": {
        "win-x64": {
            "url": f"{REPO_DL}/LazyAssistantSetup.exe",
            "sha256": sha256_file(WIN_EXE_PATH),
        }
    },
    "android": {
        "versionName": VERSION,
        "versionCode": MIN_ANDROID_CODE,
        "url": f"{REPO_DL}/LazyAssistant-v{VERSION}.apk",
        "sha256": sha256_file(APK_PATH),
    },
}

canonical = json.dumps(manifest, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
with open(PRIVATE_KEY_PATH, "rb") as f:
    priv = serialization.load_pem_private_key(f.read(), password=None)
manifest["signature"] = base64.b64encode(priv.sign(canonical)).decode("ascii")

with open("latest.json", "w", encoding="utf-8") as f:
    json.dump(manifest, f, indent=2)

print("Created signed latest.json")
```

### Step 5 — Push `latest.json`
Commit and push only `latest.json` to the `main` branch of `isattil4/LazyAssistant_Updates`:

```bash
git add latest.json
git commit -m "Release v1.0.5"
git push origin main
```

Confirm it loads at:
`https://raw.githubusercontent.com/isattil4/LazyAssistant_Updates/main/latest.json`

---

## Part 3: Verify & How Android Uses It

1. **Test on PC:** Open `http://localhost:5000` and click **Check for Updates**. It should show `Update v1.0.5 available` with your release notes and download button.
2. **Test on Android:**
   - **Automatic periodic checks:** The Android app automatically checks `latest.json` every **12 hours** on launch / foreground resume, verifies the Ed25519 signature (`Js1Au2lDjquldU9+N+42EcIvchEEax2cNjuSuUuuHiw=`), shows a **dismissible update banner card** at the top of the Dashboard, and adds a **green dot badge** on the **Settings** gear icon (and **System** tab).
   - **Manual check:** Open **Settings -> System -> About** and tap **Check for App Update** (works anytime, even offline from PC) or **Check for PC Update** (when connected as Admin).

---

## Part 4: Automate Releases with GitHub Actions

Instead of building, uploading `.exe`/`.apk`, and signing `latest.json` by hand, you can automate the entire flow with a GitHub Actions workflow (`.github/workflows/release.yml`) in your **main source repository**:

### 1. Add Repository Secrets (One-Time)
In your main source repo on GitHub, go to **Settings -> Secrets and variables -> Actions -> New repository secret** and add:
1. **`UPDATES_REPO_TOKEN`**: A GitHub Fine-Grained Personal Access Token with **Contents: Read & Write** permission scoped to `isattil4/LazyAssistant_Updates` (needed so the workflow can create releases and push `latest.json` to your separate updates repo).
2. **`ED25519_PRIVATE_KEY`**: Full contents of your `ed25519_private.pem` private key.
3. **Android Release Signing Secrets** (matches `app/build.gradle.kts`):
   - `KEYSTORE_BASE64`: Base64-encoded `.jks` upload keystore (`base64 -w0 my-upload-key.jks`)
   - `STORE_PASSWORD`: Your keystore password
   - `KEY_PASSWORD`: Your upload key password

### 2. Add `.github/workflows/release.yml` to Your Main Repo
Whenever you bump `version.json` and push a tag (`git tag v1.0.5 && git push origin v1.0.5`), this workflow builds both installers, creates the GitHub Release on `isattil4/LazyAssistant_Updates`, uploads the binaries, signs `latest.json`, and pushes it to `main`:

```yaml
name: Build & Publish Updates

on:
  push:
    tags:
      - 'v*'
  workflow_dispatch:

jobs:
  build-windows:
    runs-on: windows-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-python@v5
        with:
          python-version: '3.11'
      - name: Install Python dependencies & PyInstaller
        run: pip install flask psutil pycaw comtypes cryptography screen_brightness_control pystray pillow pyinstaller
      - name: Build Tray Executable
        run: |
          python -m PyInstaller --noconfirm --clean --noupx --onedir --windowed `
            --icon=app_icon.ico --version-file=version_info.txt `
            --add-data "server/static;server/static" --add-data "version.json;." --add-data "app_icon.ico;." `
            --collect-submodules pystray --collect-submodules PIL `
            --name LazyAssistantServer lazy_assistant_server.py
      - name: Build Inno Setup Installer
        run: |
          choco install innosetup -y
          & "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" ".\installer.iss"
      - uses: actions/upload-artifact@v4
        with:
          name: windows-installer
          path: dist/installer/LazyAssistantSetup.exe

  build-android:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '17'
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '9.3.1'
      - name: Decode Release Keystore & Build APK
        env:
          KEYSTORE_BASE64: ${{ secrets.KEYSTORE_BASE64 }}
          STORE_PASSWORD: ${{ secrets.STORE_PASSWORD }}
          KEY_PASSWORD: ${{ secrets.KEY_PASSWORD }}
        run: |
          echo "$KEYSTORE_BASE64" | base64 -d > my-upload-key.jks
          gradle :app:assembleRelease
          VER=$(python3 -c 'import json; print(json.load(open("version.json"))["android"]["versionName"])')
          cp app/build/outputs/apk/release/app-release.apk "LazyAssistant-v${VER}.apk"
      - uses: actions/upload-artifact@v4
        with:
          name: android-apk
          path: LazyAssistant-v*.apk

  publish-updates:
    needs: [build-windows, build-android]
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/download-artifact@v4
        with:
          path: release-assets
      - uses: actions/checkout@v4
        repository: isattil4/LazyAssistant_Updates
        token: ${{ secrets.UPDATES_REPO_TOKEN }}
        path: updates-repo
      - name: Publish Release & Sign latest.json
        env:
          GH_TOKEN: ${{ secrets.UPDATES_REPO_TOKEN }}
          ED25519_PRIVATE_KEY: ${{ secrets.ED25519_PRIVATE_KEY }}
        run: |
          pip install cryptography
          VER=$(python3 -c 'import json; print(json.load(open("version.json"))["server"]["version"])')
          AND_VER=$(python3 -c 'import json; print(json.load(open("version.json"))["android"]["versionName"])')
          AND_CODE=$(python3 -c 'import json; print(json.load(open("version.json"))["android"]["versionCode"])')
          EXE_FILE="release-assets/windows-installer/LazyAssistantSetup.exe"
          APK_FILE=$(ls release-assets/android-apk/LazyAssistant-v*.apk | head -n 1)
          APK_NAME=$(basename "$APK_FILE")

          gh release create "v${VER}" "$EXE_FILE" "$APK_FILE" \
            --repo isattil4/LazyAssistant_Updates \
            --title "Lazy Assistant v${VER}" \
            --generate-notes

          python3 - <<PY
          import base64, datetime, hashlib, json, os
          from cryptography.hazmat.primitives import serialization

          def sha256(p):
              h = hashlib.sha256()
              with open(p, "rb") as f:
                  for c in iter(lambda: f.read(65536), b""):
                      h.update(c)
              return h.hexdigest().lower()

          dl = f"https://github.com/isattil4/LazyAssistant_Updates/releases/download/v${VER}"
          manifest = {
              "version": "${VER}",
              "api_version": 1,
              "min_android_version_code": int("${AND_CODE}"),
              "channel": "stable",
              "published_at": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
              "release_notes": "Lazy Assistant v${VER} release.",
              "artifacts": {
                  "win-x64": {"url": f"{dl}/LazyAssistantSetup.exe", "sha256": sha256("${EXE_FILE}")}
              },
              "android": {
                  "versionName": "${AND_VER}",
                  "versionCode": int("${AND_CODE}"),
                  "url": f"{dl}/${APK_NAME}",
                  "sha256": sha256("${APK_FILE}")
              }
          }
          canonical = json.dumps(manifest, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
          priv = serialization.load_pem_private_key(os.environ["ED25519_PRIVATE_KEY"].encode("utf-8"), password=None)
          manifest["signature"] = base64.b64encode(priv.sign(canonical)).decode("ascii")
          with open("updates-repo/latest.json", "w", encoding="utf-8") as f:
              json.dump(manifest, f, indent=2)
          PY

          cd updates-repo
          git config user.name "github-actions[bot]"
          git config user.email "github-actions[bot]@users.noreply.github.com"
          git add latest.json
          git commit -m "Release v${VER}"
          git push origin main
```

### 3. Releasing After Setup
```bash
python3 scripts/bump_version.py --both --patch
git add version.json app/build.gradle.kts server/config.py version_info.txt installer.iss
git commit -m "Bump version to v1.0.5"
git tag v1.0.5
git push origin main --tags
```
