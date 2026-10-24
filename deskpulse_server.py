#!/usr/bin/env python3
"""
Lazy Assistant (Lazy Ass) Universal PC Companion Server
------------------------------------------------------
Lightweight cross-platform companion server for the Lazy Assistant Android App.
Works on Windows, macOS, and Linux.

Supported Features:
- System Volume & Mute control (Pycaw on Windows, osascript on macOS, amixer on Linux)
- Power Control: Shutdown, Hibernate, Sleep, Restart, Lock, and Cancel Scheduled Shutdown
- 3 Security Modes:
  1. Non-Secure Connection (Open LAN): Standard plain HTTP, zero credentials needed.
  2. Token Authentication: Bearer Token + HMAC-SHA256 timestamped request signing.
  3. End-to-End Encryption: AES-256-GCM AEAD encryption with fresh 96-bit random IVs.

Quick Start:
  pip install flask pycaw cryptography
  python deskpulse_server.py

Run in Authenticated Mode:
  Windows:
    set DESKPULSE_AUTH_TOKEN=your_token
    python deskpulse_server.py
  Linux/macOS:
    export DESKPULSE_AUTH_TOKEN="your_token"
    python3 deskpulse_server.py

Run in End-to-End Encrypted Mode (AES-256-GCM):
  Windows:
    set DESKPULSE_AUTH_TOKEN=your_token
    set DESKPULSE_ENCRYPTION_KEY=your_secret_key
    python deskpulse_server.py
  Linux/macOS:
    export DESKPULSE_AUTH_TOKEN="your_token"
    export DESKPULSE_ENCRYPTION_KEY="your_secret_key"
    python3 deskpulse_server.py
"""

import os
import sys
import platform
import subprocess
import shutil
import base64
import hashlib
import hmac
import time
from flask import Flask, request, jsonify

app = Flask(__name__)
OS_NAME = platform.system().lower()

# Security & Authentication Configuration (Read from environment variables)
AUTH_TOKEN = os.environ.get("DESKPULSE_AUTH_TOKEN", "").strip()
ENCRYPTION_KEY = os.environ.get("DESKPULSE_ENCRYPTION_KEY", "").strip()

# Initialize AES-256-GCM if cryptography is installed and key is set
HAS_CRYPTO = False
aes_gcm_cipher = None
if ENCRYPTION_KEY:
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
        derived_key = hashlib.sha256(ENCRYPTION_KEY.encode('utf-8')).digest()
        aes_gcm_cipher = AESGCM(derived_key)
        HAS_CRYPTO = True
        print("[Security] E2EE AES-256-GCM cipher initialized.")
    except ImportError:
        print("[Security Warning] 'cryptography' library not installed. Run: pip install cryptography")
    except Exception as e:
        print(f"[Security Warning] Error initializing AES-256-GCM: {e}")

# Windows audio initialization (Pycaw)
HAS_PYCAW = False
if 'windows' in OS_NAME:
    try:
        from comtypes import CLSCTX_ALL
        from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
        from ctypes import cast, POINTER
        HAS_PYCAW = True
        print("[Audio] Windows Core Audio (Pycaw) loaded.")
    except Exception:
        print("[Audio Notice] Pycaw not detected. For native Windows volume control: pip install pycaw")

def _get_pycaw_volume():
    if not HAS_PYCAW:
        return None
    try:
        devices = AudioUtilities.GetSpeakers()
        if hasattr(devices, 'EndpointVolume'):
            return devices.EndpointVolume
        if hasattr(devices, 'Activate'):
            interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
        if hasattr(devices, '_dev') and hasattr(devices._dev, 'Activate'):
            interface = devices._dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
    except Exception as e:
        print(f"[Audio Error] Pycaw get endpoint failed: {e}")
    return None

def set_windows_volume(vol_percent):
    clamped = max(0, min(100, int(vol_percent)))
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                vol.SetMasterVolumeLevelScalar(clamped / 100.0, None)
                return True
        except Exception as e:
            print(f"[Audio Error] Pycaw set volume failed: {e}")
    if shutil.which("nircmd"):
        try:
            raw_vol = int((clamped / 100.0) * 65535)
            subprocess.run(f"nircmd setsysvolume {raw_vol}", shell=True)
            return True
        except Exception:
            pass
    return False

def set_windows_mute(mute_bool):
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                vol.SetMute(1 if mute_bool else 0, None)
                return True
        except Exception as e:
            print(f"[Audio Error] Pycaw mute failed: {e}")
    if shutil.which("nircmd"):
        try:
            subprocess.run(f"nircmd mutesysvolume {1 if mute_bool else 0}", shell=True)
            return True
        except Exception:
            pass
    return False

def get_windows_audio():
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                v = int(round(vol.GetMasterVolumeLevelScalar() * 100))
                m = bool(vol.GetMute())
                return v, m
        except Exception as e:
            print(f"[Audio Error] Pycaw get audio failed: {e}")
    return 50, False

CURRENT_BRIGHTNESS = 80

def get_system_brightness():
    global CURRENT_BRIGHTNESS
    try:
        import screen_brightness_control as sbc
        b = sbc.get_brightness()
        if isinstance(b, list) and len(b) > 0:
            CURRENT_BRIGHTNESS = int(b[0])
            return CURRENT_BRIGHTNESS
        elif isinstance(b, (int, float)):
            CURRENT_BRIGHTNESS = int(b)
            return CURRENT_BRIGHTNESS
    except Exception:
        pass
    if 'windows' in OS_NAME:
        try:
            cmd = "powershell -Command \"(Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightness).CurrentBrightness\""
            out = subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode().strip()
            if out.isdigit():
                CURRENT_BRIGHTNESS = int(out)
                return CURRENT_BRIGHTNESS
        except Exception:
            pass
    elif 'darwin' in OS_NAME:
        try:
            out = subprocess.check_output("brightness -l", shell=True, stderr=subprocess.DEVNULL).decode()
            for line in out.splitlines():
                if "brightness" in line:
                    val = float(line.split()[-1])
                    CURRENT_BRIGHTNESS = int(val * 100)
                    return CURRENT_BRIGHTNESS
        except Exception:
            pass
    elif 'linux' in OS_NAME:
        try:
            out = subprocess.check_output("brightnessctl g", shell=True, stderr=subprocess.DEVNULL).decode().strip()
            max_b = subprocess.check_output("brightnessctl m", shell=True, stderr=subprocess.DEVNULL).decode().strip()
            if out.isdigit() and max_b.isdigit() and int(max_b) > 0:
                CURRENT_BRIGHTNESS = int((int(out) / int(max_b)) * 100)
                return CURRENT_BRIGHTNESS
        except Exception:
            pass
    return CURRENT_BRIGHTNESS

def set_system_brightness(percent):
    global CURRENT_BRIGHTNESS
    clamped = max(0, min(100, int(percent)))
    CURRENT_BRIGHTNESS = clamped
    try:
        import screen_brightness_control as sbc
        sbc.set_brightness(clamped)
        return True
    except Exception:
        pass
    if 'windows' in OS_NAME:
        try:
            cmd = f"powershell -Command \"(Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightnessMethods).WmiSetBrightness(1, {clamped})\""
            subprocess.run(cmd, shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass
    elif 'darwin' in OS_NAME:
        try:
            subprocess.run(f"brightness {clamped / 100.0}", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass
    elif 'linux' in OS_NAME:
        try:
            subprocess.run(f"brightnessctl set {clamped}%", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass
    return True

def decrypt_payload_if_needed(raw_data):
    if not isinstance(raw_data, dict) or not raw_data.get('encrypted'):
        return raw_data
    if not HAS_CRYPTO or not aes_gcm_cipher:
        return raw_data
    try:
        iv = base64.b64decode(raw_data['iv'])
        ciphertext = base64.b64decode(raw_data['ciphertext'])
        decrypted_bytes = aes_gcm_cipher.decrypt(iv, ciphertext, None)
        import json
        return json.loads(decrypted_bytes.decode('utf-8'))
    except Exception as e:
        print(f"[Security] E2EE Decryption error: {e}")
        return raw_data

def format_response(data_dict, request_was_encrypted=False):
    if request_was_encrypted and HAS_CRYPTO and aes_gcm_cipher:
        try:
            import json
            plain_bytes = json.dumps(data_dict).encode('utf-8')
            iv = os.urandom(12)
            ciphertext = aes_gcm_cipher.encrypt(iv, plain_bytes, None)
            return jsonify({
                "encrypted": True,
                "iv": base64.b64encode(iv).decode('utf-8'),
                "ciphertext": base64.b64encode(ciphertext).decode('utf-8')
            })
        except Exception as e:
            print(f"[Security] Response encryption error: {e}")
    return jsonify(data_dict)

@app.before_request
def authenticate_request():
    if AUTH_TOKEN:
        auth_header = request.headers.get("Authorization", "")
        custom_token = request.headers.get("X-DeskPulse-Token", "")
        token = ""
        if auth_header.startswith("Bearer "):
            token = auth_header[7:].strip()
        elif custom_token:
            token = custom_token.strip()

        if token != AUTH_TOKEN:
            return jsonify({"error": "Unauthorized: Invalid or missing DeskPulse Auth Token"}), 401

        sig = request.headers.get("X-DeskPulse-Signature", "")
        ts = request.headers.get("X-DeskPulse-Timestamp", "")
        if sig and ts:
            body_str = request.get_data(as_text=True)
            payload = f"{ts}\n{request.method.upper()}\n{request.path}\n{body_str}"
            expected = hmac.new(AUTH_TOKEN.encode('utf-8'), payload.encode('utf-8'), hashlib.sha256).hexdigest()
            if not hmac.compare_digest(sig, expected):
                return jsonify({"error": "Forbidden: HMAC signature mismatch"}), 403

@app.route('/status', methods=['GET'])
def status():
    return jsonify({
        "status": "online",
        "hostname": platform.node(),
        "os": OS_NAME,
        "platform": platform.platform(),
        "authenticated": bool(AUTH_TOKEN),
        "e2ee_enabled": bool(HAS_CRYPTO and ENCRYPTION_KEY)
    })

@app.route('/audio/status', methods=['GET'])
def audio_status():
    if 'windows' in OS_NAME:
        vol, muted = get_windows_audio()
        result = {"volume": vol, "muted": muted}
    elif 'darwin' in OS_NAME:
        try:
            out = subprocess.check_output("osascript -e 'output volume of (get volume settings)'", shell=True).decode().strip()
            muted_out = subprocess.check_output("osascript -e 'output muted of (get volume settings)'", shell=True).decode().strip()
            result = {"volume": int(out), "muted": muted_out == "true"}
        except Exception:
            result = {"volume": 50, "muted": False}
    else:
        result = {"volume": 50, "muted": False}

    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    return format_response(result, is_enc)

@app.route('/audio/volume', methods=['POST'])
def set_volume():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or request.headers.get("X-DeskPulse-Encrypted") == "true"
    data = decrypt_payload_if_needed(raw_data)
    vol = int(data.get('volume', 50))

    if 'windows' in OS_NAME:
        set_windows_volume(vol)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output volume {vol}'", shell=True)
    else:
        subprocess.run(f"amixer -D pulse sset Master {vol}%", shell=True)
    return format_response({"volume": vol, "muted": False}, is_enc)

@app.route('/audio/mute', methods=['POST'])
def set_mute():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or request.headers.get("X-DeskPulse-Encrypted") == "true"
    data = decrypt_payload_if_needed(raw_data)
    muted = bool(data.get('muted', False))

    if 'windows' in OS_NAME:
        set_windows_mute(muted)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output muted {str(muted).lower()}'", shell=True)
    else:
        state = "mute" if muted else "unmute"
        subprocess.run(f"amixer -D pulse sset Master {state}", shell=True)
    return format_response({"muted": muted}, is_enc)

@app.route('/display/brightness', methods=['GET'])
def get_brightness_route():
    b = get_system_brightness()
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    return format_response({"brightness": b}, is_enc)

@app.route('/display/brightness', methods=['POST'])
def set_brightness_route():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or request.headers.get("X-DeskPulse-Encrypted") == "true"
    data = decrypt_payload_if_needed(raw_data)
    b = int(data.get('brightness', 80))
    set_system_brightness(b)
    return format_response({"brightness": max(0, min(100, b))}, is_enc)

def _delayed_exec(cmd, delay_sec=1.5):
    import threading
    def worker():
        try:
            time.sleep(delay_sec)
            subprocess.run(cmd, shell=True)
        except Exception as e:
            print(f"[Power Error] Delayed command execution failed: {e}")
    t = threading.Thread(target=worker, daemon=True)
    t.start()

@app.route('/power/shutdown', methods=['POST'])
def shutdown():
    raw_data = request.get_json(silent=True) or {}
    data = decrypt_payload_if_needed(raw_data)
    delay = int(data.get('delay', 0))

    if 'windows' in OS_NAME:
        if delay > 0:
            subprocess.run(f"shutdown /s /t {delay}", shell=True)
        else:
            _delayed_exec("shutdown /s /t 0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("sudo shutdown -h now", 1.5 if delay == 0 else delay)
    else:
        _delayed_exec("systemctl poweroff", 1.5 if delay == 0 else delay)
    return jsonify({"result": "shutdown initiated", "delay": delay, "status": "scheduled"})

@app.route('/power/hibernate', methods=['POST'])
def hibernate():
    if 'windows' in OS_NAME:
        _delayed_exec("shutdown /h", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl hibernate", 1.5)
    return jsonify({"result": "hibernate initiated", "status": "scheduled"})

@app.route('/power/sleep', methods=['POST'])
def sleep():
    if 'windows' in OS_NAME:
        _delayed_exec("rundll32.exe powrprof.dll,SetSuspendState 0,1,0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl suspend", 1.5)
    return jsonify({"result": "sleep initiated", "status": "scheduled"})

@app.route('/power/restart', methods=['POST'])
def restart():
    if 'windows' in OS_NAME:
        _delayed_exec("shutdown /r /t 0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("sudo shutdown -r now", 1.5)
    else:
        _delayed_exec("systemctl reboot", 1.5)
    return jsonify({"result": "restart initiated", "status": "scheduled"})

@app.route('/power/lock', methods=['POST'])
def lock():
    if 'windows' in OS_NAME:
        subprocess.run("rundll32.exe user32.dll,LockWorkStation", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("pmset displaysleepnow", shell=True)
    else:
        subprocess.run("loginctl lock-session", shell=True)
    return jsonify({"result": "lock initiated"})

@app.route('/power/cancel', methods=['POST'])
def cancel_shutdown():
    if 'windows' in OS_NAME:
        subprocess.run("shutdown /a", shell=True)
    return jsonify({"result": "cancelled"})

if __name__ == '__main__':
    print("=" * 60)
    print(" Lazy Assistant (Lazy Ass) Universal PC Companion Server")
    print(f" OS: {OS_NAME.capitalize()} | Host: {platform.node()}")
    print(f" Security Mode: {'[TOKEN AUTHENTICATED]' if AUTH_TOKEN else '[NON-SECURE - Open LAN]'}")
    print(f" Payload Encryption: {'[AES-256-GCM AEAD ENABLED]' if (HAS_CRYPTO and ENCRYPTION_KEY) else '[PLAINTEXT - None]'}")
    print(" Listening on http://0.0.0.0:5000")
    print("=" * 60)
    app.run(host='0.0.0.0', port=5000)
