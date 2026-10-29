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

Run in Strict End-to-End Encrypted Mode (AES-256-GCM):
  Method 1: Direct CLI flag (Easiest)
    python deskpulse_server.py --only-e2ee --key your_secret_key
    # or prompt for key securely without exposing it in terminal history:
    python deskpulse_server.py --only-e2ee

  Method 2: Environment Variable
    Windows (CMD):
      set DESKPULSE_ENCRYPTION_KEY=your_secret_key
      python deskpulse_server.py
    Windows (PowerShell):
      $env:DESKPULSE_ENCRYPTION_KEY="your_secret_key"
      python deskpulse_server.py
    Linux/macOS:
      DESKPULSE_ENCRYPTION_KEY="your_secret_key" python3 deskpulse_server.py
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
import socket
import json
import threading
import re
import ipaddress
import argparse
import getpass
from flask import Flask, request, jsonify

app = Flask(__name__)
OS_NAME = platform.system().lower()
DISCOVERY_PORT = 5001

# Command-line Argument Parser
parser = argparse.ArgumentParser(description="Lazy Assistant PC Companion Server")
parser.add_argument("--key", "-k", default="", help="AES-256 secret key for End-to-End Encryption (E2EE)")
parser.add_argument("--only-e2ee", "--e2ee", action="store_true", help="Start strictly in End-to-End Encrypted (E2EE) mode only")
parser.add_argument("--token", "-t", default="", help="Authentication token for HMAC-SHA256 request signing")
parser.add_argument("--port", "-p", type=int, default=int(os.environ.get("DESKPULSE_PORT", 5000)), help="HTTP server port (default: 5000)")
parser.add_argument("--adapter", "-a", default="", help="Network adapter name, IP, or index for UDP broadcast")
cli_args, _ = parser.parse_known_args()

# Security & Authentication Configuration (Read from CLI args, env vars, or interactive input)
AUTH_TOKEN = (cli_args.token or os.environ.get("DESKPULSE_AUTH_TOKEN", "")).strip()
ENCRYPTION_KEY = (cli_args.key or os.environ.get("DESKPULSE_ENCRYPTION_KEY", "")).strip()
STRICT_E2EE = cli_args.only_e2ee or os.environ.get("DESKPULSE_ONLY_E2EE", "").lower() in ("1", "true", "yes")

# If strict E2EE mode was requested but key wasn't provided yet, prompt for it
if STRICT_E2EE and not ENCRYPTION_KEY:
    if sys.stdin and sys.stdin.isatty():
        try:
            ENCRYPTION_KEY = getpass.getpass("Enter AES-256 Secret Key for E2EE Mode: ").strip()
        except Exception:
            ENCRYPTION_KEY = ""
    if not ENCRYPTION_KEY:
        print("\n[Fatal Error] Server was ordered to start in ONLY E2EE mode, but no encryption key was provided.")
        print("Usage: python deskpulse_server.py --only-e2ee --key <YOUR_SECRET_KEY>")
        print("   or: export DESKPULSE_ENCRYPTION_KEY=\"YOUR_SECRET_KEY\" && python3 deskpulse_server.py")
        sys.exit(1)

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
        print("\n[Fatal Security Error] 'cryptography' library not installed.")
        print("End-to-End Encryption requires the 'cryptography' package.")
        print("Please install it: pip install cryptography")
        if STRICT_E2EE or ENCRYPTION_KEY:
            sys.exit(1)
    except Exception as e:
        print(f"[Security Warning] Error initializing AES-256-GCM: {e}")
        if STRICT_E2EE:
            sys.exit(1)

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
    if hasattr(request, '_decrypted_payload') and request._decrypted_payload is not None:
        return request._decrypted_payload
    if not isinstance(raw_data, dict) or not raw_data.get('encrypted'):
        if HAS_CRYPTO and ENCRYPTION_KEY:
            raise ValueError("Unencrypted payload rejected in E2EE mode")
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
        raise ValueError(f"Decryption failed: {e}")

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

# Connection tracking for Auto-Discovery Beacon:
# Stops broadcasting when connected, restarts if idle > 3 hours
LAST_CONNECTION_TIME = 0.0
IS_CONNECTED = False
IDLE_RESTART_THRESHOLD = int(os.environ.get("DESKPULSE_IDLE_RESTART_SEC", 3 * 3600))  # 3 hours (10,800s)

@app.before_request
def authenticate_request():
    global LAST_CONNECTION_TIME, IS_CONNECTED
    now = time.time()
    LAST_CONNECTION_TIME = now
    if not IS_CONNECTED:
        IS_CONNECTED = True
        print(f"\n[Auto-Discovery] Connection established with client {request.remote_addr} ({request.method} {request.path}).")
        print("  -> Stopping UDP broadcast beacon (device is now connected).")

    # 1. Enforce End-to-End Encryption (E2EE) and detect Mode Mismatches
    is_client_encrypted = request.headers.get("X-DeskPulse-Encrypted") == "true"

    if (HAS_CRYPTO and ENCRYPTION_KEY) or STRICT_E2EE:
        if request.path != '/status':
            if not is_client_encrypted:
                return jsonify({
                    "error": "Connection Mode Mismatch: PC server is running in End-to-End Encrypted (E2EE) mode. Your app profile is sending unencrypted requests. Please enable E2EE in the PC profile."
                }), 403

            # For requests that carry a payload, require valid encrypted JSON envelope
            if request.method in ('POST', 'PUT', 'PATCH') or (request.content_length and request.content_length > 0):
                raw_data = request.get_json(silent=True)
                if raw_data is not None:
                    if not isinstance(raw_data, dict) or not raw_data.get('encrypted') or not raw_data.get('iv') or not raw_data.get('ciphertext'):
                        return jsonify({
                            "error": "Connection Mode Mismatch: Unencrypted payload received in E2EE mode. Expected encrypted JSON wrapper."
                        }), 403
                    try:
                        iv = base64.b64decode(raw_data['iv'])
                        ciphertext = base64.b64decode(raw_data['ciphertext'])
                        decrypted_bytes = aes_gcm_cipher.decrypt(iv, ciphertext, None)
                        import json
                        request._decrypted_payload = json.loads(decrypted_bytes.decode('utf-8'))
                    except Exception as e:
                        print(f"[Security] E2EE Decryption failure in before_request: {e}")
                        return jsonify({
                            "error": "Forbidden: Decryption failed. Encryption key mismatch between Android app and PC server."
                        }), 403
    else:
        # Server is in Open LAN (unencrypted) mode
        if is_client_encrypted and request.path != '/status':
            return jsonify({
                "error": "Connection Mode Mismatch: App is sending encrypted requests, but the PC server is running in unencrypted (Open LAN) mode. Please disable E2EE in the PC profile or start the server in E2EE mode."
            }), 403

    # 2. Enforce Auth Token and HMAC signature if configured
    if AUTH_TOKEN:
        auth_header = request.headers.get("Authorization", "")
        custom_token = request.headers.get("X-DeskPulse-Token", "")
        token = ""
        if auth_header.startswith("Bearer "):
            token = auth_header[7:].strip()
        elif custom_token:
            token = custom_token.strip()

        if token != AUTH_TOKEN:
            return jsonify({
                "error": "Authentication Mismatch: PC server requires an Auth Token, but your app profile has an invalid or missing token."
            }), 401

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

def send_system_media_key(key_code_win, mac_cmd, linux_cmd):
    if 'windows' in OS_NAME:
        try:
            import ctypes
            KEYEVENTF_EXTENDEDKEY = 0x0001
            KEYEVENTF_KEYUP = 0x0002
            ctypes.windll.user32.keybd_event(key_code_win, 0, KEYEVENTF_EXTENDEDKEY, 0)
            time.sleep(0.05)
            ctypes.windll.user32.keybd_event(key_code_win, 0, KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP, 0)
            return True
        except Exception as e:
            print(f"[Media] Windows keybd_event error: {e}")
            return False
    elif 'darwin' in OS_NAME:
        try:
            subprocess.run(mac_cmd, shell=True, timeout=2)
            return True
        except Exception as e:
            print(f"[Media] macOS error: {e}")
            return False
    else:
        try:
            subprocess.run(linux_cmd, shell=True, timeout=2)
            return True
        except Exception as e:
            print(f"[Media] Linux error: {e}")
            return False

@app.route('/media/play_pause', methods=['POST'])
def media_play_pause():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB3, # VK_MEDIA_PLAY_PAUSE
        "osascript -e 'tell application \"System Events\" to key code 16'",
        "playerctl play-pause || xdotool key XF86AudioPlay"
    )
    return format_response({"action": "play_pause", "status": "ok"}, is_enc)

@app.route('/media/next', methods=['POST'])
def media_next():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB0, # VK_MEDIA_NEXT_TRACK
        "osascript -e 'tell application \"Spotify\" to next track' 2>/dev/null || osascript -e 'tell application \"Music\" to next track'",
        "playerctl next || xdotool key XF86AudioNext"
    )
    return format_response({"action": "next", "status": "ok"}, is_enc)

@app.route('/media/previous', methods=['POST'])
def media_previous():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB1, # VK_MEDIA_PREV_TRACK
        "osascript -e 'tell application \"Spotify\" to previous track' 2>/dev/null || osascript -e 'tell application \"Music\" to previous track'",
        "playerctl previous || xdotool key XF86AudioPrev"
    )
    return format_response({"action": "previous", "status": "ok"}, is_enc)

@app.route('/media/stop', methods=['POST'])
def media_stop():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB2, # VK_MEDIA_STOP
        "osascript -e 'tell application \"Spotify\" to pause' 2>/dev/null",
        "playerctl stop || xdotool key XF86AudioStop"
    )
    return format_response({"action": "stop", "status": "ok"}, is_enc)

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
    is_enc = raw_data.get('encrypted', False) or request.headers.get("X-DeskPulse-Encrypted") == "true"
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
    return format_response({"result": "shutdown initiated", "delay": delay, "status": "scheduled"}, is_enc)

@app.route('/power/hibernate', methods=['POST'])
def hibernate():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    if 'windows' in OS_NAME:
        _delayed_exec("shutdown /h", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl hibernate", 1.5)
    return format_response({"result": "hibernate initiated", "status": "scheduled"}, is_enc)

@app.route('/power/sleep', methods=['POST'])
def sleep():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    if 'windows' in OS_NAME:
        _delayed_exec("rundll32.exe powrprof.dll,SetSuspendState 0,1,0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl suspend", 1.5)
    return format_response({"result": "sleep initiated", "status": "scheduled"}, is_enc)

@app.route('/power/restart', methods=['POST'])
def restart():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    if 'windows' in OS_NAME:
        _delayed_exec("shutdown /r /t 0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("sudo shutdown -r now", 1.5)
    else:
        _delayed_exec("systemctl reboot", 1.5)
    return format_response({"result": "restart initiated", "status": "scheduled"}, is_enc)

@app.route('/power/lock', methods=['POST'])
def lock():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    if 'windows' in OS_NAME:
        subprocess.run("rundll32.exe user32.dll,LockWorkStation", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("pmset displaysleepnow", shell=True)
    else:
        subprocess.run("loginctl lock-session", shell=True)
    return format_response({"result": "lock initiated"}, is_enc)

@app.route('/power/cancel', methods=['POST'])
def cancel_shutdown():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    if 'windows' in OS_NAME:
        subprocess.run("shutdown /a", shell=True)
    return format_response({"result": "cancelled"}, is_enc)

def detect_adapters():
    """
    Detects local IPv4 network adapters and their broadcast addresses cross-platform.
    Supports Windows (PowerShell / ipconfig), macOS (ifconfig), and Linux (ip / ifconfig).
    """
    adapters = []

    # 1. Try psutil if available
    try:
        import psutil
        for iface_name, addrs in psutil.net_if_addrs().items():
            for addr in addrs:
                if addr.family == socket.AF_INET and addr.address != '127.0.0.1':
                    bcast = addr.broadcast or '255.255.255.255'
                    adapters.append({
                        'name': iface_name,
                        'ip': addr.address,
                        'broadcast': bcast
                    })
        if adapters:
            return adapters
    except Exception:
        pass

    os_type = platform.system().lower()

    # 2. Windows: PowerShell Get-NetIPAddress or ipconfig
    if 'windows' in os_type:
        try:
            cmd = 'powershell -NoProfile -Command "Get-NetIPAddress -AddressFamily IPv4 | Select-Object -Property InterfaceAlias, IPAddress, PrefixLength | ConvertTo-Json"'
            raw = subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL, text=True).strip()
            if raw:
                import json
                items = json.loads(raw)
                if isinstance(items, dict):
                    items = [items]
                for item in items:
                    ip = item.get('IPAddress')
                    alias = item.get('InterfaceAlias', 'Adapter')
                    prefix = item.get('PrefixLength', 24)
                    if ip and ip != '127.0.0.1' and 'loopback' not in alias.lower():
                        try:
                            net = ipaddress.IPv4Network(f'{ip}/{prefix}', strict=False)
                            bcast = str(net.broadcast_address)
                        except Exception:
                            bcast = '255.255.255.255'
                        adapters.append({'name': alias, 'ip': ip, 'broadcast': bcast})
        except Exception:
            pass

        if not adapters:
            try:
                out = subprocess.check_output('ipconfig /all', shell=True, text=True, stderr=subprocess.DEVNULL)
                current_adapter = 'Ethernet/Wi-Fi'
                current_ip = None
                current_mask = '255.255.255.0'
                for line in out.splitlines():
                    line_s = line.strip()
                    if line and not line.startswith(' ') and ':' in line:
                        current_adapter = line.split(':')[0].strip()
                        current_ip = None
                    elif 'IPv4 Address' in line_s or 'IP Address' in line_s:
                        m = re.search(r'(\d+\.\d+\.\d+\.\d+)', line_s)
                        if m:
                            current_ip = m.group(1)
                    elif 'Subnet Mask' in line_s:
                        m = re.search(r'(\d+\.\d+\.\d+\.\d+)', line_s)
                        if m:
                            current_mask = m.group(1)
                    if current_ip and current_ip != '127.0.0.1':
                        try:
                            net = ipaddress.IPv4Network(f'{current_ip}/{current_mask}', strict=False)
                            bcast = str(net.broadcast_address)
                        except Exception:
                            bcast = '255.255.255.255'
                        adapters.append({'name': current_adapter, 'ip': current_ip, 'broadcast': bcast})
                        current_ip = None
            except Exception:
                pass

    # 3. macOS: ifconfig
    elif 'darwin' in os_type:
        try:
            out = subprocess.check_output('ifconfig', shell=True, text=True, stderr=subprocess.DEVNULL)
            current_iface = 'en0'
            for line in out.splitlines():
                if line and not line.startswith('\t') and not line.startswith(' '):
                    current_iface = line.split(':')[0]
                elif 'inet ' in line:
                    parts = line.strip().split()
                    ip = parts[1]
                    bcast = '255.255.255.255'
                    if 'broadcast' in parts:
                        bcast = parts[parts.index('broadcast') + 1]
                    if ip != '127.0.0.1':
                        adapters.append({'name': current_iface, 'ip': ip, 'broadcast': bcast})
        except Exception:
            pass

    # 4. Linux: ip -4 -o addr show
    else:
        try:
            out = subprocess.check_output(['ip', '-4', '-o', 'addr', 'show'], text=True, stderr=subprocess.DEVNULL)
            for line in out.splitlines():
                parts = line.strip().split()
                if len(parts) >= 4:
                    iface = parts[1]
                    ip = parts[3].split('/')[0]
                    bcast = '255.255.255.255'
                    if 'brd' in parts:
                        bcast = parts[parts.index('brd') + 1]
                    if iface != 'lo' and ip != '127.0.0.1':
                        adapters.append({'name': iface, 'ip': ip, 'broadcast': bcast})
        except Exception:
            pass

    # 5. Standard library fallback
    if not adapters:
        try:
            host_ips = socket.gethostbyname_ex(socket.gethostname())[2]
            for i, ip in enumerate(host_ips):
                if ip != '127.0.0.1':
                    adapters.append({'name': f'Interface {i+1}', 'ip': ip, 'broadcast': '255.255.255.255'})
        except Exception:
            pass

    # Deduplicate by IP
    seen_ips = set()
    deduped = []
    for ad in adapters:
        if ad['ip'] not in seen_ips:
            seen_ips.add(ad['ip'])
            deduped.append(ad)
    return deduped

def select_network_adapter():
    """
    Presents an interactive menu to choose which network adapter to use for the UDP beacon.
    Also supports non-interactive execution and the DESKPULSE_BROADCAST_ADAPTER env variable.
    """
    adapters = detect_adapters()

    print("\n" + "=" * 60)
    print(" Network Adapter Selection for UDP Auto-Discovery Beacon")
    print("=" * 60)
    print("  [0] All Network Interfaces (Global Broadcast: 255.255.255.255) [Default]")
    for idx, ad in enumerate(adapters, 1):
        print(f"  [{idx}] {ad['name']} -> IP: {ad['ip']} (Broadcast: {ad['broadcast']})")
    print("=" * 60)

    # Check CLI argument or environment variable for headless/automated scripts
    env_choice = (cli_args.adapter or os.environ.get("DESKPULSE_BROADCAST_ADAPTER", "")).strip()
    if env_choice:
        if env_choice.isdigit():
            c = int(env_choice)
            if 1 <= c <= len(adapters):
                chosen = adapters[c - 1]
                print(f"[Selection] Selected via DESKPULSE_BROADCAST_ADAPTER: [{c}] {chosen['name']} ({chosen['ip']})\n")
                return chosen
        elif env_choice.lower() in ("0", "all"):
            print("[Selection] Selected All Interfaces via DESKPULSE_BROADCAST_ADAPTER\n")
            return None
        for ad in adapters:
            if env_choice.lower() in ad['name'].lower() or env_choice == ad['ip']:
                print(f"[Selection] Selected via DESKPULSE_BROADCAST_ADAPTER: {ad['name']} ({ad['ip']})\n")
                return ad

    # If running non-interactively (e.g. background service or daemon)
    if not sys.stdin or not sys.stdin.isatty():
        print("[Selection] Non-interactive shell detected: Defaulting to [0] All Network Interfaces\n")
        return None

    try:
        user_input = input("Enter adapter number to broadcast on (or press Enter for [0] All): ").strip()
        if user_input.isdigit():
            c = int(user_input)
            if 1 <= c <= len(adapters):
                chosen = adapters[c - 1]
                print(f"[Selection] Active Broadcaster: [{c}] {chosen['name']} -> IP: {chosen['ip']} (Broadcast: {chosen['broadcast']})\n")
                return chosen
    except (EOFError, KeyboardInterrupt):
        print("\n[Selection] Defaulting to [0] All Network Interfaces\n")
    except Exception:
        pass

    print("[Selection] Active Broadcaster: [0] All Network Interfaces (255.255.255.255)\n")
    return None

def start_discovery_beacon(adapter=None):
    """
    Broadcasts lightweight UDP beacons on port 5001 and listens for discovery pings
    from Lazy Assistant Android apps on the local network.
    - Uses the selected network adapter (or all interfaces).
    - Automatically stops broadcasting when a connection is made.
    - Automatically restarts broadcasting if no connection was made for more than 3 hours.
    """
    def beacon_worker():
        global IS_CONNECTED, LAST_CONNECTION_TIME
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        except Exception:
            pass
        try:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        except Exception:
            pass

        bound = False
        try:
            sock.bind(('', DISCOVERY_PORT))
            bound = True
        except Exception as e:
            print(f"[Discovery Warning] Could not bind UDP socket to port {DISCOVERY_PORT}: {e}")

        sock.settimeout(1.0)
        last_broadcast_time = 0

        # Configure broadcast targets based on selected adapter
        if adapter and adapter.get('broadcast'):
            broadcast_targets = [adapter['broadcast']]
            if adapter['broadcast'] != '255.255.255.255':
                broadcast_targets.append('255.255.255.255')
            adapter_ip = adapter.get('ip', '')
        else:
            broadcast_targets = ['255.255.255.255', '<broadcast>']
            adapter_ip = ''

        while True:
            now = time.time()

            # Check if 3 hours have elapsed without any connection activity
            if IS_CONNECTED and LAST_CONNECTION_TIME > 0:
                idle_duration = now - LAST_CONNECTION_TIME
                if idle_duration >= IDLE_RESTART_THRESHOLD:
                    IS_CONNECTED = False
                    hours_idle = idle_duration / 3600.0
                    print(f"\n[Auto-Discovery] No connection activity for {hours_idle:.1f} hours (> 3h threshold).")
                    print("  -> Restarting UDP auto-discovery beacon.")

            payload_dict = {
                "service": "lazyass",
                "app": "Lazy Assistant",
                "hostname": platform.node(),
                "os": OS_NAME,
                "port": cli_args.port,
                "authenticated": bool(AUTH_TOKEN),
                "e2ee_enabled": bool(HAS_CRYPTO and ENCRYPTION_KEY),
                "only_e2ee": bool(STRICT_E2EE or (HAS_CRYPTO and ENCRYPTION_KEY)),
                "version": "1.0"
            }
            if adapter_ip:
                payload_dict["ip"] = adapter_ip

            payload_bytes = json.dumps(payload_dict).encode('utf-8')

            # Periodic broadcast every 3 seconds ONLY IF NOT CONNECTED
            if not IS_CONNECTED:
                if now - last_broadcast_time >= 3.0:
                    for target_ip in broadcast_targets:
                        try:
                            sock.sendto(payload_bytes, (target_ip, DISCOVERY_PORT))
                        except Exception:
                            pass
                    last_broadcast_time = now

            # If bound to port, listen for active discovery probes from Android app
            if bound:
                try:
                    data, addr = sock.recvfrom(2048)
                    if data:
                        # Respond immediately to pinging Android device
                        sock.sendto(payload_bytes, addr)
                except socket.timeout:
                    pass
                except Exception as e:
                    time.sleep(0.2)
            else:
                time.sleep(1.0)

    t = threading.Thread(target=beacon_worker, daemon=True)
    t.start()
    target_desc = f"{adapter['name']} ({adapter['ip']}) -> {adapter['broadcast']}" if adapter else "All Interfaces (255.255.255.255)"
    print(f"[Discovery] UDP auto-discovery beacon running on port {DISCOVERY_PORT} [{target_desc}]")

if __name__ == '__main__':
    selected_adapter = select_network_adapter()
    server_port = cli_args.port

    print("=" * 60)
    print(" Lazy Assistant (Lazy Ass) Universal PC Companion Server")
    print(f" OS: {OS_NAME.capitalize()} | Host: {platform.node()}")
    if HAS_CRYPTO and ENCRYPTION_KEY:
        print(" Security Mode: [STRICT E2EE ONLY - AES-256-GCM ENFORCED]")
    elif AUTH_TOKEN:
        print(" Security Mode: [TOKEN AUTHENTICATED - HMAC-SHA256]")
    else:
        print(" Security Mode: [NON-SECURE - Open LAN]")
    print(f" Payload Encryption: {'[AES-256-GCM AEAD ENABLED]' if (HAS_CRYPTO and ENCRYPTION_KEY) else '[PLAINTEXT - None]'}")
    print(f" Local Auto-Discovery: UDP beacon active on port {DISCOVERY_PORT}")
    print(f" Broadcast Policy: Stops when connected | Restarts after 3h idle")
    if selected_adapter:
        print(f" Selected Adapter: {selected_adapter['name']} ({selected_adapter['ip']}) -> {selected_adapter['broadcast']}")
    else:
        print(" Selected Adapter: All Network Interfaces (Global Broadcast)")
    print(f" Listening on http://0.0.0.0:{server_port}")
    print("=" * 60)

    start_discovery_beacon(selected_adapter)
    app.run(host='0.0.0.0', port=server_port)
