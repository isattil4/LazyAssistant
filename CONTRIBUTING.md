# Contributing to Lazy Assistant

Thank you for your interest in contributing to **Lazy Assistant**! This project includes a native Android app (Kotlin & Jetpack Compose) and a cross-platform Python companion server (Windows, Linux, and macOS).

## Prerequisites

- **Android client**: JDK 17, Android Studio (or Gradle CLI)
- **Python companion server**: Python 3.10+ (64-bit)

## Local Setup

### Python Server
```bash
python3 -m venv .venv
source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
python3 lazy_assistant_server.py
```

### Android App
Open the repository root in Android Studio, or run Gradle directly from the terminal.

## Running Checks Before Opening a PR

Run both suites locally (the same checks enforced in `.github/workflows/ci.yml`):

```bash
# Python syntax and unit/integration tests
python3 -m py_compile lazy_assistant_server.py server/*.py tests/test_server.py
python3 -m unittest discover -s tests -v

# Android JVM & Robolectric tests and debug build
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

On Windows, use `gradlew.bat` in place of `./gradlew`. If a wrapper script is unavailable in your environment, run `gradle` directly.

## Pull Request Guidelines

- Keep changes focused and well scoped; include or update unit tests for behavioral changes.
- Follow existing conventions:
  - **Android**: Material Design 3, Compose state via `ViewModel` / `StateFlow`, strings in `res/values/strings.xml`, and `testTag` modifiers on primary interactive controls.
  - **Python**: Keep route handlers thin, preserve strict localhost checks on dashboard endpoints, and maintain compatibility across Windows, Linux, and macOS.
- Update documentation (`README.md`, `API_ENDPOINTS.md`, etc.) when changing CLI flags, routes, or pairing flows.

## Hygiene & Security Checklist

Before submitting a PR, verify you have **not** committed:
- API keys, `.env` files, release keystores (`*.jks`, `*.keystore`), or private certificates (`key.pem`, `cert.pem`).
- Local runtime data (`clients.json`, `settings.json`, `vlc_watch_history.json`, logs).
- Build outputs (`*.apk`, `*.aab`, `dist/`, `build/`) or personal screenshots containing private hostnames, IPs, or pairing tokens.
- Use clearly synthetic placeholders in unit test fixtures.

For reporting vulnerabilities, please follow [SECURITY.md](SECURITY.md).
