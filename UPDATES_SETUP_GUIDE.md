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
2. **Test on Android:** Open **About** in the Android app (connected as Admin) and tap **Check for PC Update**.
   - **What works automatically today:** The Android app reads the verified PC Companion update from the server (`GET /status` and `POST /updates/check`), warns if `min_android_version_code` is newer than the installed app, and opens the download link.
   - **Optional future step for Android self-updates:** Currently the Android app does not fetch `latest.json` directly on its own. To alert users about standalone Android `.apk` releases even when the PC server hasn't changed, wire `NetworkClientProvider.publicHttpsClient` to fetch `latest.json`, verify the Ed25519 `signature`, and compare `android.versionCode > BuildConfig.VERSION_CODE`.
