#!/usr/bin/env python3
"""
Lazy Assistant Universal PC Companion Server
--------------------------------------------
Lightweight cross-platform companion server for the Lazy Assistant Android App.
Works on Windows, macOS, and Linux.

Supported Features:
- System Volume & Mute control (Pycaw on Windows, osascript on macOS, amixer on Linux)
- Power Control: Shutdown, Hibernate, Sleep, Restart, Lock, and Cancel Scheduled Shutdown (with configurable countdown delays)
- 3 Security Modes:
  1. Non-Secure Connection (Open LAN): Standard plain HTTP, zero credentials needed.
  2. Token Authentication: Bearer Token + HMAC-SHA256 timestamped request signing.
  3. End-to-End Encryption: AES-256-GCM AEAD encryption with fresh 96-bit random IVs.

Quick Start:
  pip install flask pycaw cryptography screen_brightness_control pyOpenSSL
  python lazy_assistant_server.py

Run in Authenticated Mode:
  Windows:
    set LAZY_ASSISTANT_AUTH_TOKEN=your_token
    python lazy_assistant_server.py
  Linux/macOS:
    export LAZY_ASSISTANT_AUTH_TOKEN="your_token"
    python3 lazy_assistant_server.py

Run in Strict End-to-End Encrypted Mode (AES-256-GCM):
  Method 1: Direct CLI flag (Easiest)
    python lazy_assistant_server.py --only-e2ee --key your_secret_key
    # or prompt for key securely without exposing it in terminal history:
    python lazy_assistant_server.py --only-e2ee

  Method 2: Environment Variable
    Windows (CMD):
      set LAZY_ASSISTANT_ENCRYPTION_KEY=your_secret_key
      python lazy_assistant_server.py
    Linux/macOS:
      export LAZY_ASSISTANT_ENCRYPTION_KEY="your_secret_key"
      python3 lazy_assistant_server.py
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
import datetime
import urllib.request
import urllib.parse
import ssl
import queue
import secrets
import copy
from flask import Flask, request, jsonify, Response, has_request_context, stream_with_context

# Pre-configuration profile slots (injected when exported from Lazy Assistant app)
DEFAULT_PORT = 5000
DEFAULT_TOKEN = ""
DEFAULT_KEY = ""
DEFAULT_STRICT_E2EE = False
DEFAULT_USE_HTTPS = True
ACTIVE_USE_HTTPS = False
DEFAULT_VLC_PORT = 8080
DEFAULT_VLC_PASSWORD = ""

app = Flask(__name__)
OS_NAME = platform.system().lower()
DISCOVERY_PORT = 5001

# Command-line Argument Parser
parser = argparse.ArgumentParser(description="Lazy Assistant Universal PC Companion Server")
parser.add_argument("--key", "-k", default="", help="AES-256 secret key for End-to-End Encryption (E2EE)")
parser.add_argument("--only-e2ee", "--e2ee", action="store_true", help="Start strictly in End-to-End Encrypted (E2EE) mode only")
parser.add_argument("--token", "-t", default="", help="Authentication token for HMAC-SHA256 request signing")
parser.add_argument("--pin", default="", help="4-digit pairing PIN for device pairing (defaults to auto-generated or saved in clients.json)")
parser.add_argument("--port", "-p", type=int, default=int(os.environ.get("LAZY_ASSISTANT_PORT", os.environ.get("LAZYASS_PORT", DEFAULT_PORT))), help="HTTP/HTTPS server port (default: 5000)")
parser.add_argument("--adapter", "-a", default="", help="Network adapter name, IP, or index for UDP broadcast")
parser.add_argument("--http", action="store_true", help="Disable HTTPS and run in plain unencrypted HTTP")
parser.add_argument("--https", action="store_true", help="Enable HTTPS (TLS encrypted) with auto-generated self-signed certificate")
parser.add_argument("--cert", default="cert.pem", help="SSL certificate file path (default: cert.pem)")
parser.add_argument("--keyfile", default="key.pem", help="SSL private key file path (default: key.pem)")
parser.add_argument("--vlc-port", type=int, default=int(os.environ.get("VLC_PORT", DEFAULT_VLC_PORT)), help="VLC media player HTTP port to proxy (default: 8080 or pre-configured)")
parser.add_argument("--vlc-password", "--vlc-pass", default=os.environ.get("VLC_PASSWORD", DEFAULT_VLC_PASSWORD), help="VLC media player HTTP web password (default: empty or pre-configured)")
cli_args, _ = parser.parse_known_args()

def detect_adapters():
    adapters = []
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

    if 'windows' in os_type:
        try:
            cmd = 'powershell -NoProfile -Command "Get-NetIPAddress -AddressFamily IPv4 | Select-Object -Property InterfaceAlias, IPAddress, PrefixLength | ConvertTo-Json"'
            raw = subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL, text=True).strip()
            if raw:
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

    if not adapters:
        try:
            host_ips = socket.gethostbyname_ex(socket.gethostname())[2]
            for i, ip in enumerate(host_ips):
                if ip != '127.0.0.1':
                    adapters.append({'name': f'Interface {i+1}', 'ip': ip, 'broadcast': '255.255.255.255'})
        except Exception:
            pass

    seen_ips = set()
    deduped = []
    for ad in adapters:
        if ad['ip'] not in seen_ips:
            seen_ips.add(ad['ip'])
            deduped.append(ad)
    return deduped

def ensure_self_signed_cert(cert_path="cert.pem", key_path="key.pem"):
    """Automatically generates a self-signed TLS/SSL certificate if one does not already exist."""
    if os.path.exists(cert_path) and os.path.exists(key_path):
        return cert_path, key_path

    print(f"[HTTPS] Automatically creating self-signed TLS certificate ({cert_path}, {key_path})...")

    # Collect SANs: localhost, hostname, and all detected network adapter IPs
    san_dns = ["localhost"]
    try:
        hname = socket.gethostname()
        if hname and hname not in san_dns:
            san_dns.append(hname)
    except Exception:
        pass

    seen_ips = {"127.0.0.1"}
    try:
        for ad in detect_adapters():
            a_ip = ad.get('ip')
            if a_ip and a_ip not in seen_ips:
                seen_ips.add(a_ip)
    except Exception:
        pass

    try:
        local_ip = socket.gethostbyname(socket.gethostname())
        if local_ip and local_ip not in seen_ips:
            seen_ips.add(local_ip)
    except Exception:
        pass

    # Method 1: Use Python cryptography package
    try:
        from cryptography import x509
        from cryptography.x509.oid import NameOID, ExtendedKeyUsageOID
        from cryptography.hazmat.primitives import hashes
        from cryptography.hazmat.primitives.asymmetric import rsa
        from cryptography.hazmat.primitives import serialization

        key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        subject = issuer = x509.Name([
            x509.NameAttribute(NameOID.COUNTRY_NAME, "US"),
            x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Lazy Assistant"),
            x509.NameAttribute(NameOID.COMMON_NAME, "LazyAssistant"),
        ])

        san_list = []
        for d in san_dns:
            san_list.append(x509.DNSName(d))
        for ip in seen_ips:
            san_list.append(x509.IPAddress(ipaddress.IPv4Address(ip)))

        now = datetime.datetime.now(datetime.timezone.utc)
        cert = (
            x509.CertificateBuilder()
            .subject_name(subject)
            .issuer_name(issuer)
            .public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - datetime.timedelta(days=1))
            .not_valid_after(now + datetime.timedelta(days=365))
            .add_extension(
                x509.BasicConstraints(ca=True, path_length=None),
                critical=True
            )
            .add_extension(
                x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]),
                critical=False
            )
            .add_extension(
                x509.KeyUsage(
                    digital_signature=True,
                    key_encipherment=True,
                    key_cert_sign=True,
                    content_commitment=False,
                    data_encipherment=False,
                    key_agreement=False,
                    crl_sign=False,
                    encipher_only=False,
                    decipher_only=False
                ),
                critical=True
            )
            .add_extension(x509.SubjectAlternativeName(san_list), critical=False)
            .sign(key, hashes.SHA256())
        )

        key_bytes = key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.TraditionalOpenSSL,
            encryption_algorithm=serialization.NoEncryption(),
        )
        fd = os.open(key_path, os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
        with open(fd, "wb") as f:
            f.write(key_bytes)
        with open(cert_path, "wb") as f:
            f.write(cert.public_bytes(serialization.Encoding.PEM))
        print(f"[HTTPS] Self-signed certificate created successfully: {cert_path}")
        return cert_path, key_path
    except Exception as e:
        # Method 2: Fall back to openssl command line if available
        try:
            san_entries = [f"DNS:{d}" for d in san_dns] + [f"IP:{ip}" for ip in seen_ips]
            san_ext_str = f"subjectAltName={','.join(san_entries)}"

            cmd = [
                "openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes",
                "-out", cert_path, "-keyout", key_path, "-days", "365",
                "-subj", "/CN=LazyAssistant",
                "-addext", san_ext_str
            ]
            subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            try:
                os.chmod(key_path, 0o600)
            except Exception:
                pass
            print(f"[HTTPS] OpenSSL CLI generated certificate successfully: {cert_path}")
            return cert_path, key_path
        except Exception as sub_err:
            print(f"[HTTPS Warning] Could not auto-generate certificate ({e} / {sub_err}).")
            return None, None

# Security & Authentication Configuration (Read from CLI args, env vars, or defaults)
AUTH_TOKEN = (cli_args.token or os.environ.get("LAZY_ASSISTANT_AUTH_TOKEN", "") or os.environ.get("LAZYASS_AUTH_TOKEN", "") or DEFAULT_TOKEN).strip()
ENCRYPTION_KEY = (cli_args.key or os.environ.get("LAZY_ASSISTANT_ENCRYPTION_KEY", "") or os.environ.get("LAZYASS_ENCRYPTION_KEY", "") or DEFAULT_KEY).strip()
STRICT_E2EE = cli_args.only_e2ee or (os.environ.get("LAZY_ASSISTANT_ONLY_E2EE", os.environ.get("LAZYASS_ONLY_E2EE", "")).lower() in ("1", "true", "yes")) or DEFAULT_STRICT_E2EE

# If strict E2EE mode was requested but key wasn't provided yet, prompt for it
if STRICT_E2EE and not ENCRYPTION_KEY:
    if sys.stdin and sys.stdin.isatty():
        try:
            ENCRYPTION_KEY = getpass.getpass("Enter AES-256 Secret Key for E2EE Mode: ").strip()
        except Exception:
            ENCRYPTION_KEY = ""
    if not ENCRYPTION_KEY:
        print("\n[Fatal Error] Server was ordered to start in ONLY E2EE mode, but no encryption key was provided.")
        print("Usage: python lazy_assistant_server.py --only-e2ee --key <YOUR_SECRET_KEY>")
        print("   or: export LAZY_ASSISTANT_ENCRYPTION_KEY=\"YOUR_SECRET_KEY\" && python3 lazy_assistant_server.py")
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

# Multi-Client State Synchronization, Versioning & Pub/Sub Event Broker
STATE_VERSION = 1
state_version_lock = threading.Lock()
subscribers_lock = threading.Lock()
system_event_subscribers = []

def next_state_version():
    global STATE_VERSION
    with state_version_lock:
        STATE_VERSION += 1
        return STATE_VERSION

def broadcast_system_event(event_type, payload, source_device_id=None):
    version = next_state_version()
    event_envelope = {
        "version": version,
        "event": event_type,
        "data": payload,
        "source_device_id": source_device_id,
        "timestamp": time.time()
    }
    msg_text = json.dumps(event_envelope)
    with subscribers_lock:
        stale = []
        for q in system_event_subscribers:
            try:
                q.put_nowait(msg_text)
            except queue.Full:
                pass
            except Exception:
                stale.append(q)
        for sq in stale:
            if sq in system_event_subscribers:
                system_event_subscribers.remove(sq)
    return version

# Multi-Client Token Management, Pairing & Active Client Table
CLIENTS_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "clients.json")
clients_lock = threading.Lock()
ACTIVE_CLIENTS = {}
active_clients_lock = threading.Lock()
CLIENTS_CACHE = None
CLIENTS_CACHE_MTIME = 0.0

def load_clients_data():
    global CLIENTS_CACHE, CLIENTS_CACHE_MTIME
    with clients_lock:
        if os.path.exists(CLIENTS_FILE):
            try:
                mtime = os.path.getmtime(CLIENTS_FILE)
                if CLIENTS_CACHE is not None and mtime == CLIENTS_CACHE_MTIME:
                    return copy.deepcopy(CLIENTS_CACHE)
                with open(CLIENTS_FILE, "r", encoding="utf-8") as f:
                    CLIENTS_CACHE = json.load(f)
                    CLIENTS_CACHE_MTIME = mtime
                    return copy.deepcopy(CLIENTS_CACHE)
            except Exception as e:
                print(f"[Clients Warning] Could not read clients.json: {e}")
                if CLIENTS_CACHE is not None:
                    return copy.deepcopy(CLIENTS_CACHE)
        return {"admin_pin": "", "devices": {}}

def save_clients_data(data):
    global CLIENTS_CACHE, CLIENTS_CACHE_MTIME
    with clients_lock:
        try:
            with open(CLIENTS_FILE, "w", encoding="utf-8") as f:
                json.dump(data, f, indent=2)
            CLIENTS_CACHE = copy.deepcopy(data)
            try:
                CLIENTS_CACHE_MTIME = os.path.getmtime(CLIENTS_FILE)
            except Exception:
                CLIENTS_CACHE_MTIME = time.time()
        except Exception as e:
            print(f"[Clients Warning] Could not save clients.json: {e}")

_clients_init = load_clients_data()
ADMIN_PIN = (
    getattr(cli_args, 'pin', '') or
    os.environ.get("LAZY_ASSISTANT_PIN", "") or
    os.environ.get("LAZYASS_PIN", "") or
    _clients_init.get("admin_pin", "")
).strip()

if not ADMIN_PIN:
    ADMIN_PIN = f"{secrets.randbelow(9000) + 1000}"
    _clients_init["admin_pin"] = ADMIN_PIN
    save_clients_data(_clients_init)

def record_client_activity(device_id, device_name, ip):
    now = time.time()
    with active_clients_lock:
        ACTIVE_CLIENTS[device_id] = {
            "device_id": device_id,
            "name": device_name,
            "ip": ip,
            "last_seen": now
        }
        cutoff = now - 120.0
        expired = [did for did, info in ACTIVE_CLIENTS.items() if info["last_seen"] < cutoff]
        for did in expired:
            ACTIVE_CLIENTS.pop(did, None)

def get_active_clients():
    now = time.time()
    cutoff = now - 120.0
    with active_clients_lock:
        return [c for c in ACTIVE_CLIENTS.values() if c["last_seen"] >= cutoff]

def get_device_role(device_id, provided_token=""):
    if AUTH_TOKEN and provided_token == AUTH_TOKEN:
        return "admin"
    cdata = load_clients_data()
    devs = cdata.get("devices", {})
    if device_id in devs:
        dev = devs[device_id]
        if not provided_token or dev.get("token") == provided_token:
            return dev.get("role", "guest")
    if provided_token:
        for did, dev in devs.items():
            if dev.get("token") == provided_token:
                return dev.get("role", "guest")
    if AUTH_TOKEN:
        return "guest"
    return "admin"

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
MONITORS_CACHE = []

def get_monitors_brightness():
    global CURRENT_BRIGHTNESS, MONITORS_CACHE
    monitors = []

    # 1. Primary approach: screen_brightness_control (supports multi-monitor on Windows and Linux)
    try:
        import screen_brightness_control as sbc
        try:
            detailed = sbc.get_brightness(detailed=True)
            if isinstance(detailed, list) and len(detailed) > 0:
                for idx, m in enumerate(detailed):
                    m_name = m.get('name') or m.get('model') or f"Display {idx + 1}"
                    m_val = m.get('brightness', 80)
                    monitors.append({
                        "id": str(idx),
                        "name": str(m_name),
                        "brightness": max(0, min(100, int(m_val)))
                    })
                if monitors:
                    CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                    MONITORS_CACHE = monitors
                    return {"supported": True, "brightness": CURRENT_BRIGHTNESS, "monitors": monitors}
        except Exception:
            pass

        b = sbc.get_brightness()
        if isinstance(b, list) and len(b) > 0:
            for idx, val in enumerate(b):
                monitors.append({
                    "id": str(idx),
                    "name": f"Display {idx + 1}",
                    "brightness": max(0, min(100, int(val)))
                })
            CURRENT_BRIGHTNESS = monitors[0]["brightness"]
            MONITORS_CACHE = monitors
            return {"supported": True, "brightness": CURRENT_BRIGHTNESS, "monitors": monitors}
        elif isinstance(b, (int, float)):
            CURRENT_BRIGHTNESS = int(b)
            monitors = [{"id": "0", "name": "Primary Display", "brightness": CURRENT_BRIGHTNESS}]
            MONITORS_CACHE = monitors
            return {"supported": True, "brightness": CURRENT_BRIGHTNESS, "monitors": monitors}
    except Exception:
        pass

    # 2. Windows WMI fallback (Get-CimInstance WmiMonitorBrightness)
    if 'windows' in OS_NAME:
        try:
            cmd = "powershell -Command \"Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightness | Select-Object -ExpandProperty CurrentBrightness\""
            out = subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode().strip()
            lines = [l.strip() for l in out.splitlines() if l.strip().isdigit()]
            if lines:
                for idx, line in enumerate(lines):
                    monitors.append({
                        "id": str(idx),
                        "name": f"Monitor {idx + 1}",
                        "brightness": max(0, min(100, int(line)))
                    })
                CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                MONITORS_CACHE = monitors
                return {"supported": True, "brightness": CURRENT_BRIGHTNESS, "monitors": monitors}
        except Exception:
            pass

    # 3. macOS 'brightness -l' fallback
    elif 'darwin' in OS_NAME:
        try:
            out = subprocess.check_output("brightness -l", shell=True, stderr=subprocess.DEVNULL).decode()
            display_count = 0
            for line in out.splitlines():
                line_lower = line.lower()
                if "brightness" in line_lower and ("=" in line or ":" in line):
                    val_str = line.split("=" if "=" in line else ":")[-1].strip()
                    try:
                        val = float(val_str)
                        monitors.append({
                            "id": str(display_count),
                            "name": f"Display {display_count + 1}",
                            "brightness": max(0, min(100, int(val * 100)))
                        })
                        display_count += 1
                    except Exception:
                        pass
                elif "display" in line_lower and "brightness" in line_lower:
                    try:
                        val = float(line.split()[-1].strip())
                        monitors.append({
                            "id": str(display_count),
                            "name": f"Display {display_count + 1}",
                            "brightness": max(0, min(100, int(val * 100)))
                        })
                        display_count += 1
                    except Exception:
                        pass
            if monitors:
                CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                MONITORS_CACHE = monitors
                return {"supported": True, "brightness": CURRENT_BRIGHTNESS, "monitors": monitors}
        except Exception:
            pass

    # 4. Linux 'brightnessctl' fallback
    elif 'linux' in OS_NAME:
        try:
            out = subprocess.check_output("brightnessctl g", shell=True, stderr=subprocess.DEVNULL).decode().strip()
            max_b = subprocess.check_output("brightnessctl m", shell=True, stderr=subprocess.DEVNULL).decode().strip()
            if out.isdigit() and max_b.isdigit() and int(max_b) > 0:
                val = int((int(out) / int(max_b)) * 100)
                CURRENT_BRIGHTNESS = val
                monitors = [{"id": "0", "name": "Built-in Display", "brightness": val}]
                MONITORS_CACHE = monitors
                return {"supported": True, "brightness": CURRENT_BRIGHTNESS, "monitors": monitors}
        except Exception:
            pass

    # If all detection methods fail, brightness control is unsupported on this PC hardware/monitor
    return {
        "supported": False,
        "brightness": 0,
        "monitors": [],
        "error": "Display brightness is not supported by this PC's hardware or display drivers."
    }

def get_system_brightness():
    res = get_monitors_brightness()
    return res.get("brightness", 0)

def set_system_brightness(percent, display_id=None):
    global CURRENT_BRIGHTNESS
    clamped = max(0, min(100, int(percent)))
    CURRENT_BRIGHTNESS = clamped

    # 1. Try screen_brightness_control
    try:
        import screen_brightness_control as sbc
        if display_id is not None and str(display_id).lower() != "all":
            try:
                target_idx = int(display_id)
                sbc.set_brightness(clamped, display=target_idx)
                return True
            except Exception:
                sbc.set_brightness(clamped, display=str(display_id))
                return True
        else:
            sbc.set_brightness(clamped)
            return True
    except Exception:
        pass

    # 2. Windows WMI fallback
    if 'windows' in OS_NAME:
        try:
            cmd = f"powershell -Command \"(Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightnessMethods).WmiSetBrightness(1, {clamped})\""
            subprocess.run(cmd, shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass

    # 3. macOS fallback
    elif 'darwin' in OS_NAME:
        try:
            if display_id is not None and str(display_id).isdigit():
                subprocess.run(f"brightness -d {display_id} {clamped / 100.0}", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            else:
                subprocess.run(f"brightness {clamped / 100.0}", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass

    # 4. Linux fallback
    elif 'linux' in OS_NAME:
        try:
            subprocess.run(f"brightnessctl set {clamped}%", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass

    return False

class DecryptionError(Exception):
    """Raised when E2EE payload decryption fails due to mismatched keys or malformed payload."""
    pass

@app.errorhandler(DecryptionError)
def handle_decryption_error(e):
    return jsonify({
        "error": f"Forbidden: {str(e)}"
    }), 403

@app.errorhandler(ValueError)
def handle_value_error(e):
    msg = str(e)
    status_code = 403 if ("E2EE" in msg or "Decryption" in msg or "InvalidTag" in msg) else 400
    return jsonify({"error": msg}), status_code

@app.errorhandler(403)
def handle_forbidden_error(e):
    return jsonify({"error": getattr(e, "description", "Forbidden: Access denied.")}), 403

@app.errorhandler(401)
def handle_unauthorized_error(e):
    return jsonify({"error": getattr(e, "description", "Unauthorized: Valid token or PIN required.")}), 401

@app.errorhandler(500)
def handle_internal_error(e):
    return jsonify({"error": "Internal server error occurred on PC companion."}), 500

def is_request_https():
    if ACTIVE_USE_HTTPS:
        return True
    if has_request_context():
        if request.is_secure or request.scheme == 'https' or request.environ.get('wsgi.url_scheme') == 'https':
            return True
    return False

def decrypt_payload_if_needed(raw_data):
    if hasattr(request, '_decrypted_payload') and request._decrypted_payload is not None:
        return request._decrypted_payload
    if is_request_https():
        # Under HTTPS (TLS), application-layer E2EE is disabled
        return raw_data if isinstance(raw_data, dict) else {}
    if not isinstance(raw_data, dict) or not raw_data.get('encrypted'):
        # Whitelisted onboarding endpoints like /pair allow initial plain PIN pairing even if server has E2EE enabled
        if request.path in ["/pair", "/health"]:
            return raw_data if isinstance(raw_data, dict) else {}
        if HAS_CRYPTO and ENCRYPTION_KEY:
            raise DecryptionError("Unencrypted payload rejected in E2EE mode")
        return raw_data if isinstance(raw_data, dict) else {}
    if not HAS_CRYPTO or not aes_gcm_cipher:
        return raw_data
    try:
        iv = base64.b64decode(raw_data['iv'])
        ciphertext = base64.b64decode(raw_data['ciphertext'])
        decrypted_bytes = aes_gcm_cipher.decrypt(iv, ciphertext, None)
        return json.loads(decrypted_bytes.decode('utf-8'))
    except Exception as e:
        print(f"[Security] E2EE Decryption error: {e}")
        raise DecryptionError("Decryption failed. The encryption key configured on your app profile does not match this PC server.")

def format_payload_str(data_dict, request_was_encrypted=False):
    if not is_request_https() and request_was_encrypted and HAS_CRYPTO and aes_gcm_cipher:
        try:
            plain_bytes = json.dumps(data_dict).encode('utf-8')
            iv = os.urandom(12)
            ciphertext = aes_gcm_cipher.encrypt(iv, plain_bytes, None)
            return json.dumps({
                "encrypted": True,
                "iv": base64.b64encode(iv).decode('utf-8'),
                "ciphertext": base64.b64encode(ciphertext).decode('utf-8')
            })
        except Exception as e:
            print(f"[Security] Payload encryption error: {e}")
    return json.dumps(data_dict)

def format_response(data_dict, request_was_encrypted=False):
    if not is_request_https() and request_was_encrypted and HAS_CRYPTO and aes_gcm_cipher:
        try:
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
IDLE_RESTART_THRESHOLD = int(os.environ.get("LAZY_ASSISTANT_IDLE_RESTART_SEC", os.environ.get("LAZYASS_IDLE_RESTART_SEC", 3 * 3600)))

@app.before_request
def authenticate_request():
    global LAST_CONNECTION_TIME, IS_CONNECTED

    # Whitelist onboarding and health endpoints from pre-request auth and E2EE enforcement
    if request.path in ["/health", "/pair"]:
        return None

    now = time.time()
    LAST_CONNECTION_TIME = now
    if not IS_CONNECTED:
        IS_CONNECTED = True
        print(f"\n[Auto-Discovery] Connection established with client {request.remote_addr} ({request.method} {request.path}).")
        print("  -> Stopping UDP broadcast beacon (device is now connected).")

    # Disable E2EE if HTTPS is enabled (TLS already encrypts all traffic)
    is_https = is_request_https()

    # 1. Enforce End-to-End Encryption (E2EE) and detect Mode Mismatches (HTTP only)
    is_client_encrypted = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )

    if is_https:
        # Transport-layer TLS is active; application-layer E2EE is bypassed
        pass
    elif (HAS_CRYPTO and ENCRYPTION_KEY) or STRICT_E2EE:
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
                    request._decrypted_payload = json.loads(decrypted_bytes.decode('utf-8'))
                except Exception as e:
                    print(f"[Security] E2EE Decryption failure in before_request: {e}")
                    return jsonify({
                        "error": "Forbidden: Decryption failed. The encryption key configured on your app profile does not match this PC server."
                    }), 403
    else:
        # Server is in Open LAN (unencrypted) mode
        if is_client_encrypted:
            return jsonify({
                "error": "Connection Mode Mismatch: App is sending encrypted requests, but the PC server is running in unencrypted (Open LAN) mode. Please disable E2EE in the PC profile or start the server in E2EE mode."
            }), 403

    # 2. Extract Device Identity and Track Activity
    device_id = (
        request.headers.get("X-LazyAss-Device-Id") or
        request.headers.get("X-LazyAssistant-Device-Id") or
        request.headers.get("X-DeskPulse-Device-Id") or
        request.headers.get("X-Device-Id") or
        "default_device"
    )
    device_name = (
        request.headers.get("X-LazyAss-Device-Name") or
        request.headers.get("X-LazyAssistant-Device-Name") or
        request.headers.get("X-DeskPulse-Device-Name") or
        request.headers.get("X-Device-Name") or
        request.remote_addr
    )
    record_client_activity(device_id, device_name, request.remote_addr)
    request._device_id = device_id
    request._device_name = device_name

    auth_header = request.headers.get("Authorization", "")
    custom_token = (
        request.headers.get("X-LazyAssistant-Token") or
        request.headers.get("X-LazyAss-Token", "") or
        request.headers.get("X-DeskPulse-Token", "")
    )
    token = ""
    if auth_header.startswith("Bearer "):
        token = auth_header[7:].strip()
    elif custom_token:
        token = custom_token.strip()

    client_role = get_device_role(device_id, provided_token=token)
    request._client_role = client_role

    cdata = load_clients_data()
    known_devices = cdata.get("devices", {})
    is_valid_device_token = False
    if token:
        if device_id in known_devices and known_devices[device_id].get("token") == token:
            is_valid_device_token = True
        else:
            for did, dinfo in known_devices.items():
                if dinfo.get("token") == token:
                    is_valid_device_token = True
                    if device_id and device_id != "default_device" and device_id != did:
                        known_devices[device_id] = dinfo
                        save_clients_data(cdata)
                    break

    # 3. Enforce Auth Token and HMAC signature if configured
    if AUTH_TOKEN:
        if token != AUTH_TOKEN and not is_valid_device_token:
            # Allow public unauthenticated onboarding/status queries
            if request.path not in ('/pair', '/status', '/events'):
                return jsonify({
                    "error": "Authentication Mismatch: PC server requires an Auth Token or paired device PIN, but your app profile has an invalid or missing token."
                }), 401

        # Check HMAC-SHA256 signature if present
        sig = (
            request.headers.get("X-LazyAssistant-Signature") or
            request.headers.get("X-LazyAss-Signature", "") or
            request.headers.get("X-DeskPulse-Signature", "")
        )
        ts = (
            request.headers.get("X-LazyAssistant-Timestamp") or
            request.headers.get("X-LazyAss-Timestamp", "") or
            request.headers.get("X-DeskPulse-Timestamp", "")
        )
        if sig and ts:
            body_str = request.get_data(as_text=True)
            payload = f"{ts}\n{request.method.upper()}\n{request.path}\n{body_str}"
            effective_key = token if is_valid_device_token else AUTH_TOKEN
            expected = hmac.new(effective_key.encode('utf-8'), payload.encode('utf-8'), hashlib.sha256).hexdigest()
            if not hmac.compare_digest(sig, expected):
                return jsonify({"error": "Forbidden: HMAC signature mismatch"}), 403

@app.route('/status', methods=['GET'])
def status():
    is_https = is_request_https()
    is_enc = not is_https and (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    cdata = load_clients_data()
    data = {
        "status": "online",
        "app": "Lazy Assistant",
        "hostname": platform.node(),
        "os": OS_NAME,
        "platform": platform.platform(),
        "authenticated": bool(AUTH_TOKEN),
        "e2ee_enabled": False if is_https else bool(HAS_CRYPTO and ENCRYPTION_KEY),
        "only_e2ee": False if is_https else bool(STRICT_E2EE or (HAS_CRYPTO and ENCRYPTION_KEY)),
        "use_https": bool(is_https or ACTIVE_USE_HTTPS),
        "state_version": STATE_VERSION,
        "device_role": getattr(request, "_client_role", "admin"),
        "device_id": getattr(request, "_device_id", "default_device"),
        "active_clients": len(get_active_clients()),
        "paired_clients": len(cdata.get("devices", {}))
    }
    return format_response(data, is_enc)

@app.route('/events', methods=['GET'])
def system_events_stream():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    client_queue = queue.Queue(maxsize=50)
    with subscribers_lock:
        system_event_subscribers.append(client_queue)

    def event_stream():
        try:
            init_vol = 50
            init_mute = False
            if 'windows' in OS_NAME:
                init_vol, init_mute = get_windows_audio()
            elif 'darwin' in OS_NAME:
                try:
                    out = subprocess.check_output("osascript -e 'output volume of (get volume settings)'", shell=True).decode().strip()
                    muted_out = subprocess.check_output("osascript -e 'output muted of (get volume settings)'", shell=True).decode().strip()
                    init_vol, init_mute = int(out), (muted_out == "true")
                except Exception:
                    init_vol, init_mute = 50, False
            else:
                init_vol, init_mute = 50, False

            b_info = get_monitors_brightness()
            snapshot = {
                "version": STATE_VERSION,
                "event": "initial_state",
                "data": {
                    "volume": init_vol,
                    "muted": init_mute,
                    "brightness": b_info.get("brightness", 80),
                    "brightness_supported": b_info.get("supported", False),
                    "monitors": b_info.get("monitors", []),
                    "active_clients": len(get_active_clients()),
                    "role": getattr(request, "_client_role", "guest")
                },
                "timestamp": time.time()
            }
            yield f"data: {format_payload_str(snapshot, is_enc)}\n\n"

            while True:
                try:
                    raw_msg = client_queue.get(timeout=15.0)
                    msg_obj = json.loads(raw_msg)
                    yield f"data: {format_payload_str(msg_obj, is_enc)}\n\n"
                except queue.Empty:
                    yield ": keep-alive\n\n"
        finally:
            with subscribers_lock:
                if client_queue in system_event_subscribers:
                    system_event_subscribers.remove(client_queue)

    return Response(stream_with_context(event_stream()), mimetype='text/event-stream', headers={
        'Cache-Control': 'no-cache',
        'X-Accel-Buffering': 'no',
        'Connection': 'keep-alive'
    })

def compute_qr_hmac(host, port, role, ts, secret):
    if not secret:
        return ""
    data_str = f"v=1&host={host}&port={port}&role={role.lower()}&ts={ts}"
    return hmac.new(secret.encode("utf-8"), data_str.encode("utf-8"), hashlib.sha256).hexdigest()

def verify_qr_signature(role, ts, sig, host="", port=0):
    if not sig or not ts:
        return False
    candidate_secrets = set()
    if AUTH_TOKEN:
        candidate_secrets.add(AUTH_TOKEN)
    if ENCRYPTION_KEY:
        candidate_secrets.add(ENCRYPTION_KEY)
    if ADMIN_PIN:
        candidate_secrets.add(ADMIN_PIN)

    cdata = load_clients_data()
    for dev in cdata.get("devices", {}).values():
        if dev.get("role") == "admin" and dev.get("token"):
            candidate_secrets.add(dev["token"])

    server_port = getattr(cli_args, 'port', DEFAULT_PORT)
    candidate_ports = [port] if port else []
    if server_port not in candidate_ports:
        candidate_ports.append(server_port)

    candidate_hosts = []
    if host:
        candidate_hosts.append(host)
    if has_request_context() and request and request.host:
        h = request.host.split(":")[0]
        if h and h not in candidate_hosts:
            candidate_hosts.append(h)
    try:
        for adapter in detect_adapters():
            ip = adapter.get("ip")
            if ip and ip not in candidate_hosts:
                candidate_hosts.append(ip)
    except Exception:
        pass

    for secret in candidate_secrets:
        for chost in candidate_hosts:
            for cport in candidate_ports:
                expected = compute_qr_hmac(chost, cport, role, ts, secret)
                if hmac.compare_digest(expected, sig.lower()):
                    return True
    return False

@app.route('/pair', methods=['POST'])
def pair_device():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    try:
        data = decrypt_payload_if_needed(raw_data)
    except Exception as e:
        print(f"[Pairing] Payload decryption warning: {e}, using raw data if dict")
        data = raw_data if isinstance(raw_data, dict) else {}
    req_pin = str(data.get("pin", "")).strip()
    dev_id = str(data.get("device_id", "")).strip() or getattr(request, "_device_id", "client")
    dev_name = str(data.get("device_name", "")).strip() or getattr(request, "_device_name", request.remote_addr)
    req_role = str(data.get("role", "")).strip().lower()
    req_sig = str(data.get("sig", "")).strip()
    try:
        req_ts = int(data.get("ts", 0))
    except (ValueError, TypeError):
        req_ts = 0
    server_port = getattr(cli_args, 'port', DEFAULT_PORT)
    req_host = str(data.get("host", "")).strip()
    try:
        req_port = int(data.get("port", server_port))
    except (ValueError, TypeError):
        req_port = server_port

    cdata = load_clients_data()
    devices = cdata.get("devices", {})

    is_valid_admin_sig = verify_qr_signature("admin", req_ts, req_sig, req_host, req_port)
    is_valid_guest_sig = verify_qr_signature("guest", req_ts, req_sig, req_host, req_port)

    # Detect escalation: signature was issued for guest, but client requested admin
    if req_role == "admin" and is_valid_guest_sig and not is_valid_admin_sig:
        return jsonify({
            "error": "Forbidden: Unauthorized admin escalation attempt. Valid 4-digit Admin PIN or verified Admin QR signature required."
        }), 403

    is_admin = False
    if req_pin and req_pin == ADMIN_PIN:
        is_admin = True
    elif is_valid_admin_sig:
        is_admin = True
    elif req_role == "admin":
        return jsonify({
            "error": "Forbidden: Unauthorized admin escalation attempt. Valid 4-digit Admin PIN or verified Admin QR signature required."
        }), 403
    elif is_valid_guest_sig or req_role == "guest" or req_pin in ("0000", "guest", ""):
        is_admin = False
    else:
        return jsonify({
            "error": "Invalid pairing PIN. Please enter the 4-digit PIN shown on the PC server console."
        }), 401

    role = "admin" if is_admin else "guest"
    dev_token = secrets.token_hex(16)
    devices[dev_id] = {
        "device_id": dev_id,
        "name": dev_name,
        "role": role,
        "token": dev_token,
        "paired_at": time.time(),
        "last_seen": time.time(),
        "last_ip": request.remote_addr
    }
    cdata["devices"] = devices
    save_clients_data(cdata)

    broadcast_system_event("client_paired", {
        "device_id": dev_id,
        "name": dev_name,
        "role": role,
        "active_clients": len(get_active_clients())
    }, source_device_id=dev_id)

    print(f"\n[Pairing] Successfully paired device '{dev_name}' (ID: {dev_id[:8]}...) as role [{role.upper()}].")
    res_payload = {
        "status": "paired",
        "device_id": dev_id,
        "device_name": dev_name,
        "role": role,
        "token": dev_token,
        "state_version": STATE_VERSION
    }
    is_https = is_request_https()
    if ENCRYPTION_KEY and not is_https:
        res_payload["e2ee_key"] = ENCRYPTION_KEY
        res_payload["e2ee_enabled"] = True
    else:
        res_payload["e2ee_enabled"] = False

    return format_response(res_payload, is_enc)

@app.route('/clients', methods=['GET'])
def list_clients():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    cdata = load_clients_data()
    devices = cdata.get("devices", {})
    client_list = []
    now = time.time()
    for did, dinfo in devices.items():
        client_list.append({
            "device_id": did,
            "name": dinfo.get("name", did),
            "role": dinfo.get("role", "guest"),
            "paired_at": dinfo.get("paired_at", 0),
            "last_seen": dinfo.get("last_seen", 0),
            "last_ip": dinfo.get("last_ip", ""),
            "is_active": (now - dinfo.get("last_seen", 0)) < 120.0
        })

    return format_response({
        "clients": client_list,
        "active_count": len(get_active_clients()),
        "state_version": STATE_VERSION,
        "your_role": getattr(request, "_client_role", "guest"),
        "admin_pin": ADMIN_PIN if getattr(request, "_client_role", "guest") == "admin" else None
    }, is_enc)

@app.route('/clients/revoke', methods=['POST'])
@app.route('/clients/<path:target_dev_id>/revoke', methods=['POST', 'DELETE'])
def revoke_client(target_dev_id=None):
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data = decrypt_payload_if_needed(raw_data)
    target_id = str(target_dev_id or data.get("device_id", "") or request.args.get("device_id", "")).strip()

    if getattr(request, "_client_role", "guest") != "admin":
        return jsonify({
            "error": "Forbidden: Only Admin devices can revoke connected clients."
        }), 403

    cdata = load_clients_data()
    devices = cdata.get("devices", {})

    found_key = None
    if target_id in devices:
        found_key = target_id
    else:
        for did, dinfo in devices.items():
            if did.lower() == target_id.lower() or dinfo.get("name", "").lower() == target_id.lower():
                found_key = did
                break

    device_name = target_id
    if found_key:
        removed = devices.pop(found_key)
        device_name = removed.get("name", found_key)
        cdata["devices"] = devices
        save_clients_data(cdata)

    with active_clients_lock:
        if found_key in ACTIVE_CLIENTS:
            act = ACTIVE_CLIENTS.pop(found_key)
            device_name = act.get("name", device_name)
        elif target_id in ACTIVE_CLIENTS:
            act = ACTIVE_CLIENTS.pop(target_id)
            device_name = act.get("name", device_name)
            found_key = target_id

    if found_key:
        broadcast_system_event("client_revoked", {
            "device_id": found_key,
            "name": device_name
        }, source_device_id=getattr(request, "_device_id", None))

        print(f"[Pairing] Revoked access for device '{device_name}' ({found_key}).")
        return format_response({"status": "revoked", "device_id": found_key}, is_enc)

    return jsonify({"error": "Device not found"}), 404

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

    result["state_version"] = STATE_VERSION
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    return format_response(result, is_enc)

@app.route('/audio/volume', methods=['POST'])
def set_volume():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data = decrypt_payload_if_needed(raw_data)
    vol = int(data.get('volume', 50))

    if 'windows' in OS_NAME:
        set_windows_volume(vol)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output volume {vol}'", shell=True)
    else:
        subprocess.run(f"amixer -D pulse sset Master {vol}%", shell=True)

    ver = broadcast_system_event("volume_change", {"volume": vol, "muted": False}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"volume": vol, "muted": False, "state_version": ver}, is_enc)

@app.route('/audio/mute', methods=['POST'])
def set_mute():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data = decrypt_payload_if_needed(raw_data)
    muted = bool(data.get('muted', False))

    if 'windows' in OS_NAME:
        set_windows_mute(muted)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output muted {str(muted).lower()}'", shell=True)
    else:
        state = "mute" if muted else "unmute"
        subprocess.run(f"amixer -D pulse sset Master {state}", shell=True)

    ver = broadcast_system_event("mute_change", {"muted": muted}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"muted": muted, "state_version": ver}, is_enc)

@app.route('/display/brightness', methods=['GET'])
def get_brightness_route():
    result = get_monitors_brightness()
    result["state_version"] = STATE_VERSION
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    return format_response(result, is_enc)

@app.route('/display/brightness', methods=['POST'])
def set_brightness_route():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data = decrypt_payload_if_needed(raw_data)
    b = int(data.get('brightness', 80))
    display_id = data.get('display')
    set_system_brightness(b, display_id=display_id)
    result = get_monitors_brightness()
    ver = broadcast_system_event("brightness_change", result, source_device_id=getattr(request, "_device_id", None))
    result["state_version"] = ver
    return format_response(result, is_enc)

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
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    send_system_media_key(
        0xB3,
        "osascript -e 'tell application \"System Events\" to key code 16'",
        "playerctl play-pause || xdotool key XF86AudioPlay"
    )
    ver = broadcast_system_event("media_action", {"action": "play_pause"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"action": "play_pause", "status": "ok", "state_version": ver}, is_enc)

@app.route('/media/next', methods=['POST'])
def media_next():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    send_system_media_key(
        0xB0,
        "osascript -e 'tell application \"Spotify\" to next track' 2>/dev/null || osascript -e 'tell application \"Music\" to next track'",
        "playerctl next || xdotool key XF86AudioNext"
    )
    ver = broadcast_system_event("media_action", {"action": "next"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"action": "next", "status": "ok", "state_version": ver}, is_enc)

@app.route('/media/previous', methods=['POST'])
def media_previous():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    send_system_media_key(
        0xB1,
        "osascript -e 'tell application \"Spotify\" to previous track' 2>/dev/null || osascript -e 'tell application \"Music\" to previous track'",
        "playerctl previous || xdotool key XF86AudioPrev"
    )
    ver = broadcast_system_event("media_action", {"action": "previous"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"action": "previous", "status": "ok", "state_version": ver}, is_enc)

@app.route('/media/stop', methods=['POST'])
def media_stop():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    send_system_media_key(
        0xB2,
        "osascript -e 'tell application \"Spotify\" to pause' 2>/dev/null",
        "playerctl stop || xdotool key XF86AudioStop"
    )
    ver = broadcast_system_event("media_action", {"action": "stop"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"action": "stop", "status": "ok", "state_version": ver}, is_enc)

# ==============================================================================
# VLC MEDIA PLAYER PROXY ENDPOINTS (All VLC traffic routed through Python server)
# ==============================================================================
def _proxy_to_vlc(subpath, params=None, port=None, password=None):
    req_headers = request.headers if has_request_context() else {}
    vlc_port = (
        port or
        req_headers.get("X-VLC-Port") or
        (params.get("vlc_port") if params else None) or
        (str(cli_args.vlc_port) if cli_args.vlc_port else None) or
        os.environ.get("VLC_PORT") or
        str(DEFAULT_VLC_PORT)
    )
    try:
        vlc_port = int(vlc_port)
    except Exception:
        vlc_port = DEFAULT_VLC_PORT if DEFAULT_VLC_PORT else 8080

    vlc_pass = (
        password if password is not None else (
            req_headers.get("X-VLC-Password") or
            (params.get("vlc_password") if params else None) or
            cli_args.vlc_password or
            DEFAULT_VLC_PASSWORD or
            os.environ.get("VLC_PASSWORD", "")
        )
    )

    query = ""
    if params:
        filtered = {k: v for k, v in params.items() if k not in ("vlc_port", "vlc_password")}
        if filtered:
            query = "?" + urllib.parse.urlencode(filtered)

    url = f"http://127.0.0.1:{vlc_port}/requests/{subpath}{query}"
    req = urllib.request.Request(url)
    if vlc_pass:
        auth_bytes = f":{vlc_pass}".encode('utf-8')
        req.add_header("Authorization", f"Basic {base64.b64encode(auth_bytes).decode('ascii')}")

    try:
        with urllib.request.urlopen(req, timeout=3.5) as resp:
            content = resp.read().decode('utf-8')
            try:
                return json.loads(content), resp.status
            except Exception:
                return {"raw": content}, resp.status
    except urllib.error.HTTPError as e:
        err_body = e.read().decode('utf-8')
        return {"error": f"VLC HTTP {e.code}: Check VLC web password in settings", "details": err_body}, e.code
    except Exception as e:
        return {"error": f"Cannot reach VLC at 127.0.0.1:{vlc_port} ({str(e)})"}, 502

@app.route('/vlc/status', methods=['GET'])
def vlc_proxy_status():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data, code = _proxy_to_vlc("status.json", params=dict(request.args))
    if code != 200:
        return jsonify(data), code
    return format_response(data, is_enc)

@app.route('/vlc/command', methods=['GET', 'POST'])
def vlc_proxy_command():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    req_params = dict(request.args)
    if request.is_json:
        body = decrypt_payload_if_needed(request.get_json(silent=True) or {})
        if isinstance(body, dict):
            req_params.update(body)

    data, code = _proxy_to_vlc("status.json", params=req_params)
    if code != 200:
        return jsonify(data), code
    return format_response(data, is_enc)

@app.route('/vlc/playlist', methods=['GET'])
def vlc_proxy_playlist():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data, code = _proxy_to_vlc("playlist.json", params=dict(request.args))
    if code != 200:
        return jsonify(data), code
    return format_response(data, is_enc)

@app.route('/vlc/events', methods=['GET'])
def vlc_proxy_events():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    vlc_port = (
        request.headers.get("X-VLC-Port") or
        request.args.get("vlc_port") or
        (str(cli_args.vlc_port) if cli_args.vlc_port else None) or
        os.environ.get("VLC_PORT") or
        str(DEFAULT_VLC_PORT)
    )
    try:
        vlc_port = int(vlc_port)
    except Exception:
        vlc_port = DEFAULT_VLC_PORT if DEFAULT_VLC_PORT else 8080

    vlc_pass = (
        request.headers.get("X-VLC-Password") or
        request.args.get("vlc_password") or
        cli_args.vlc_password or
        DEFAULT_VLC_PASSWORD or
        os.environ.get("VLC_PASSWORD", "")
    )

    def event_stream():
        last_state = None
        last_title = None
        last_length = None
        last_time = -1
        last_volume = -1
        last_push_time = 0.0

        while True:
            now = time.time()
            data, code = _proxy_to_vlc("status.json", port=vlc_port, password=vlc_pass)

            if code == 200 and isinstance(data, dict):
                curr_state = data.get("state")
                curr_title = data.get("information", {}).get("category", {}).get("meta", {}).get("title") or data.get("title")
                curr_length = data.get("length", 0)
                curr_time = data.get("time", 0)
                curr_vol = data.get("volume", 0)

                elapsed = now - last_push_time if last_push_time > 0 else 0
                expected_time = (last_time + int(elapsed)) if last_state == "playing" else last_time
                time_jump = abs(curr_time - expected_time) >= 3 if last_time >= 0 else True

                state_changed = (curr_state != last_state)
                track_changed = (curr_title != last_title or curr_length != last_length)
                vol_changed = (curr_vol != last_volume)
                first_push = (last_push_time == 0.0)

                if first_push or state_changed or track_changed or vol_changed or time_jump:
                    last_state = curr_state
                    last_title = curr_title
                    last_length = curr_length
                    last_time = curr_time
                    last_volume = curr_vol
                    last_push_time = now

                    payload_str = format_payload_str(data, is_enc)
                    yield f"data: {payload_str}\n\n"
                elif now - last_push_time >= 15.0:
                    last_push_time = now
                    yield ": keep-alive\n\n"
            else:
                if last_state != "offline":
                    last_state = "offline"
                    last_time = -1
                    last_push_time = now
                    err_dict = {"state": "stopped", "time": 0, "length": 0, "volume": 0, "error": data.get("error", "VLC not reachable") if isinstance(data, dict) else "VLC not reachable"}
                    payload_str = format_payload_str(err_dict, is_enc)
                    yield f"data: {payload_str}\n\n"
                elif now - last_push_time >= 15.0:
                    last_push_time = now
                    yield ": keep-alive\n\n"

            time.sleep(0.5)

    return Response(
        stream_with_context(event_stream()),
        mimetype="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no"
        }
    )

def _delayed_exec(cmd, delay_sec=1.5):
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
    is_enc = raw_data.get('encrypted', False) or (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data = decrypt_payload_if_needed(raw_data)
    delay = int(data.get('delay', 0))

    if getattr(request, "_client_role", "guest") != "admin":
        return jsonify({
            "error": "Forbidden: Destructive power actions (Shutdown) are restricted to Admin devices. Your device is connected as Guest."
        }), 403

    if 'windows' in OS_NAME:
        if delay > 0:
            subprocess.run(f"shutdown /s /t {delay}", shell=True)
        else:
            _delayed_exec("shutdown /s /t 0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("sudo shutdown -h now", 1.5 if delay == 0 else delay)
    else:
        _delayed_exec("systemctl poweroff", 1.5 if delay == 0 else delay)

    ver = broadcast_system_event("power_action", {"action": "shutdown", "delay": delay}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"result": "shutdown initiated", "delay": delay, "status": "scheduled", "state_version": ver}, is_enc)

@app.route('/power/restart', methods=['POST'])
def restart():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )
    data = decrypt_payload_if_needed(raw_data)
    delay = int(data.get('delay', 0))

    if getattr(request, "_client_role", "guest") != "admin":
        return jsonify({
            "error": "Forbidden: Destructive power actions (Restart) are restricted to Admin devices. Your device is connected as Guest."
        }), 403

    if 'windows' in OS_NAME:
        if delay > 0:
            subprocess.run(f"shutdown /r /t {delay}", shell=True)
        else:
            _delayed_exec("shutdown /r /t 0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("sudo shutdown -r now", 1.5 if delay == 0 else delay)
    else:
        _delayed_exec("systemctl reboot", 1.5 if delay == 0 else delay)

    ver = broadcast_system_event("power_action", {"action": "restart", "delay": delay}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"result": "restart initiated", "delay": delay, "status": "scheduled", "state_version": ver}, is_enc)

@app.route('/power/hibernate', methods=['POST'])
def hibernate():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )

    if getattr(request, "_client_role", "guest") != "admin":
        return jsonify({
            "error": "Forbidden: Destructive power actions (Hibernate) are restricted to Admin devices. Your device is connected as Guest."
        }), 403

    if 'windows' in OS_NAME:
        _delayed_exec("shutdown /h", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl hibernate", 1.5)

    ver = broadcast_system_event("power_action", {"action": "hibernate"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"result": "hibernate initiated", "status": "scheduled", "state_version": ver}, is_enc)

@app.route('/power/sleep', methods=['POST'])
def sleep():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )

    if getattr(request, "_client_role", "guest") != "admin":
        return jsonify({
            "error": "Forbidden: Power actions (Sleep) are restricted to Admin devices. Your device is connected as Guest."
        }), 403

    if 'windows' in OS_NAME:
        _delayed_exec("rundll32.exe powrprof.dll,SetSuspendState 0,1,0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl suspend", 1.5)

    ver = broadcast_system_event("power_action", {"action": "sleep"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"result": "sleep initiated", "status": "scheduled", "state_version": ver}, is_enc)

@app.route('/power/lock', methods=['POST'])
def lock():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )

    if getattr(request, "_client_role", "guest") != "admin":
        return jsonify({
            "error": "Forbidden: Power actions (Lock) are restricted to Admin devices. Your device is connected as Guest."
        }), 403

    if 'windows' in OS_NAME:
        subprocess.run("rundll32.exe user32.dll,LockWorkStation", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("pmset displaysleepnow", shell=True)
    else:
        subprocess.run("loginctl lock-session", shell=True)

    ver = broadcast_system_event("power_action", {"action": "lock"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"result": "lock initiated", "state_version": ver}, is_enc)

@app.route('/power/cancel', methods=['POST'])
def cancel_shutdown():
    is_enc = (
        request.headers.get("X-LazyAssistant-Encrypted") == "true" or
        request.headers.get("X-LazyAss-Encrypted") == "true"
    )

    if getattr(request, "_client_role", "guest") != "admin":
        return jsonify({
            "error": "Forbidden: Power actions (Cancel) are restricted to Admin devices. Your device is connected as Guest."
        }), 403

    if 'windows' in OS_NAME:
        subprocess.run("shutdown /a", shell=True)

    ver = broadcast_system_event("power_action", {"action": "cancel"}, source_device_id=getattr(request, "_device_id", None))
    return format_response({"result": "cancelled", "state_version": ver}, is_enc)

def select_network_adapter():
    adapters = detect_adapters()

    print("\n" + "=" * 60)
    print(" Network Adapter Selection for UDP Auto-Discovery Beacon")
    print("=" * 60)
    print("  [0] All Network Interfaces (Global Broadcast: 255.255.255.255) [Default]")
    for idx, ad in enumerate(adapters, 1):
        print(f"  [{idx}] {ad['name']} -> IP: {ad['ip']} (Broadcast: {ad['broadcast']})")
    print("=" * 60)

    env_choice = (cli_args.adapter or os.environ.get("LAZY_ASSISTANT_BROADCAST_ADAPTER", os.environ.get("LAZYASS_BROADCAST_ADAPTER", ""))).strip()
    if env_choice:
        if env_choice.isdigit():
            c = int(env_choice)
            if 1 <= c <= len(adapters):
                chosen = adapters[c - 1]
                print(f"[Selection] Selected via adapter setting: [{c}] {chosen['name']} ({chosen['ip']})\n")
                return chosen
        elif env_choice.lower() in ("0", "all"):
            print("[Selection] Selected All Interfaces\n")
            return None
        for ad in adapters:
            if env_choice.lower() in ad['name'].lower() or env_choice == ad['ip']:
                print(f"[Selection] Selected adapter: {ad['name']} ({ad['ip']})\n")
                return ad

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

        if adapter and adapter.get('broadcast'):
            broadcast_targets = [adapter['broadcast']]
            if adapter['broadcast'] != '255.255.255.255':
                broadcast_targets.append('255.255.255.255')
            adapter_ip = adapter.get('ip', '')
        else:
            broadcast_targets = ['255.255.255.255', '<broadcast>']
            all_ad = detect_adapters()
            adapter_ip = all_ad[0]['ip'] if all_ad else ''

        while True:
            now = time.time()

            if IS_CONNECTED and LAST_CONNECTION_TIME > 0:
                idle_duration = now - LAST_CONNECTION_TIME
                if idle_duration >= IDLE_RESTART_THRESHOLD:
                    IS_CONNECTED = False
                    hours_idle = idle_duration / 3600.0
                    print(f"\n[Auto-Discovery] No connection activity for {hours_idle:.1f} hours (> 3h threshold).")
                    print("  -> Restarting UDP auto-discovery beacon.")

            # UDP broadcast packet only broadcasts IP and port for privacy and security (no sensitive info)
            payload_dict = {
                "service": "lazyass",
                "port": cli_args.port
            }
            if adapter_ip:
                payload_dict["ip"] = adapter_ip

            payload_bytes = json.dumps(payload_dict).encode('utf-8')

            if not IS_CONNECTED:
                if now - last_broadcast_time >= 3.0:
                    for target_ip in broadcast_targets:
                        try:
                            sock.sendto(payload_bytes, (target_ip, DISCOVERY_PORT))
                        except Exception:
                            pass
                    last_broadcast_time = now

            if bound:
                try:
                    data, addr = sock.recvfrom(2048)
                    if data:
                        sock.sendto(payload_bytes, addr)
                except socket.timeout:
                    pass
                except Exception:
                    time.sleep(0.2)
            else:
                time.sleep(1.0)

    t = threading.Thread(target=beacon_worker, daemon=True)
    t.start()
    target_desc = f"{adapter['name']} ({adapter['ip']}) -> {adapter['broadcast']}" if adapter else "All Interfaces (255.255.255.255)"
    print(f"[Discovery] UDP auto-discovery beacon running on port {DISCOVERY_PORT} [{target_desc}]")

if __name__ == '__main__':
    # ==========================================================================
    # ADD THIS BLOCK HERE (Right after the __main__ check)
    # ==========================================================================
    import threading
    try:
        import comtypes

        _original_bootstrap = threading.Thread._bootstrap

        def _patched_bootstrap(self):
            # Dynamically fires right inside the background worker thread
            comtypes.CoInitialize()
            try:
                _original_bootstrap(self)
            finally:
                # Safely unloads COM when the thread terminates
                comtypes.CoUninitialize()

        # Apply the patch globally to all future background threads
        threading.Thread._bootstrap = _patched_bootstrap
    except ImportError:
        pass
    # ==========================================================================
    selected_adapter = select_network_adapter()
    server_port = cli_args.port

    ssl_context = None
    if cli_args.http:
        use_https = False
    elif cli_args.https:
        use_https = True
    else:
        use_https = DEFAULT_USE_HTTPS

    if use_https:
        cert_file, key_file = ensure_self_signed_cert(cli_args.cert, cli_args.keyfile)
        if cert_file and key_file:
            try:
                ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
                ctx.minimum_version = ssl.TLSVersion.TLSv1_2
                ctx.load_cert_chain(certfile=cert_file, keyfile=key_file)
                ssl_context = ctx
                ACTIVE_USE_HTTPS = True
            except Exception as ssl_err:
                print(f"[HTTPS Warning] Could not initialize TLS 1.2+ context ({ssl_err}), falling back to HTTP.")
                ssl_context = None
                ACTIVE_USE_HTTPS = False
        else:
            print("[HTTPS Warning] Certificate not available, falling back to HTTP.")
            ACTIVE_USE_HTTPS = False
    else:
        ACTIVE_USE_HTTPS = False

    protocol_str = "https" if ACTIVE_USE_HTTPS else "http"

    print("=" * 60)
    print(" Lazy Assistant Universal PC Companion Server")
    print(f" OS: {OS_NAME.capitalize()} | Host: {platform.node()}")
    if ACTIVE_USE_HTTPS:
        print(f" Transport Protocol: [HTTPS (Self-Signed TLS Enabled)]")
        print(f" Security Mode: [TLS TRANSPORT ENCRYPTED (E2EE Bypassed)]")
        print(f" Payload Encryption: [HTTPS/TLS Transport Layer]")
    elif HAS_CRYPTO and ENCRYPTION_KEY:
        print(f" Transport Protocol: [HTTP (Plain Unencrypted HTTP)]")
        print(" Security Mode: [STRICT E2EE ONLY - AES-256-GCM ENFORCED]")
        print(" Payload Encryption: [AES-256-GCM AEAD ENABLED]")
    elif AUTH_TOKEN:
        print(f" Transport Protocol: [HTTP (Plain Unencrypted HTTP)]")
        print(" Security Mode: [TOKEN AUTHENTICATED - HMAC-SHA256]")
        print(" Payload Encryption: [PLAINTEXT - None]")
    else:
        print(f" Transport Protocol: [HTTP (Plain Unencrypted HTTP)]")
        print(" Security Mode: [NON-SECURE - Open LAN]")
        print(" Payload Encryption: [PLAINTEXT - None]")
    print(f" Multi-Device Pairing: Active | 4-Digit Admin PIN: [ {ADMIN_PIN} ]")
    print(f" Multi-Client Sync: SSE Pub/Sub broker enabled at {protocol_str}://0.0.0.0:{server_port}/events")
    vlc_auth_str = "password configured" if (cli_args.vlc_password or DEFAULT_VLC_PASSWORD) else "no password"
    print(f" VLC Proxying: Active on {protocol_str}://0.0.0.0:{server_port}/vlc/ (proxies local VLC port {cli_args.vlc_port}, {vlc_auth_str})")
    print(f" Local Auto-Discovery: UDP beacon active on port {DISCOVERY_PORT}")
    print(f" Broadcast Policy: Stops when connected | Restarts after 3h idle")
    if selected_adapter:
        print(f" Selected Adapter: {selected_adapter['name']} ({selected_adapter['ip']}) -> {selected_adapter['broadcast']}")
    else:
        print(" Selected Adapter: All Network Interfaces (Global Broadcast)")
    print(f" Listening on {protocol_str}://0.0.0.0:{server_port}")
    print("=" * 60)

    start_discovery_beacon(selected_adapter)
    if ssl_context:
        app.run(host='0.0.0.0', port=server_port, ssl_context=ssl_context)
    else:
        app.run(host='0.0.0.0', port=server_port)
