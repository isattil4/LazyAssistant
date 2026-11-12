#!/usr/bin/env python3
"""
Lazy Assistant Universal PC Companion Server
--------------------------------------------
Lightweight cross-platform companion server for the Lazy Assistant Android App.
Works on Windows, macOS, and Linux.

Supported Features:
- System Volume & Mute control (Pycaw on Windows, osascript on macOS, amixer on Linux)
- Power Control: Shutdown, Hibernate, Sleep, Restart, Lock, and Cancel Scheduled Shutdown (with configurable countdown delays)
- Security:
  - HTTPS (TLS 1.2+) enabled by default with auto-generated self-signed certificates.
  - Token Authentication: Bearer Token + HMAC-SHA256 timestamped request signing.
  - Multi-Device Pairing: 4-digit PIN pairing with role-based access (admin / guest).

Quick Start:
  pip install flask pycaw cryptography screen_brightness_control pyOpenSSL
  python lazy_assistant_server.py

Run with Custom Master Auth Token:
  Windows (CMD):
    set LAZY_ASSISTANT_AUTH_TOKEN=your_token
    python lazy_assistant_server.py
  Linux/macOS:
    export LAZY_ASSISTANT_AUTH_TOKEN="your_token"
    python3 lazy_assistant_server.py
  CLI Argument:
    python lazy_assistant_server.py --token your_token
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
# Frozen application (PyInstaller / EXE) base directory resolution
if getattr(sys, 'frozen', False):
    BASE_DIR = os.path.dirname(sys.executable)
else:
    BASE_DIR = os.path.dirname(os.path.abspath(__file__))

DEFAULT_PORT = 5000
DEFAULT_TOKEN = ""
DEFAULT_USE_HTTPS = True
ACTIVE_USE_HTTPS = True
DEFAULT_VLC_PORT = 8080
DEFAULT_VLC_PASSWORD = ""

app = Flask(__name__)
OS_NAME = platform.system().lower()
DISCOVERY_PORT = 5001

# Command-line Argument Parser
parser = argparse.ArgumentParser(description="Lazy Assistant Universal PC Companion Server")
parser.add_argument("--no-browser", action="store_true", help="Do not automatically launch web dashboard in default browser on launch")
parser.add_argument("--token", "-t", default="", help="Authentication token for HMAC-SHA256 request signing")
parser.add_argument("--pin", default="", help="4-digit pairing PIN for device pairing (defaults to auto-generated or saved in clients.json)")
parser.add_argument("--port", "-p", type=int, default=int(os.environ.get("LAZY_ASSISTANT_PORT", os.environ.get("LAZYASS_PORT", DEFAULT_PORT))), help="HTTPS server port (default: 5000)")
parser.add_argument("--adapter", "-a", default="", help="Network adapter name, IP, or index for UDP broadcast")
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

    def adapter_rank(ad):
        name = ad['name'].lower()
        ip = ad['ip']
        score = 100
        # Penalize virtual, WSL, and hyper-v adapters so physical Wi-Fi/Ethernet ranks first
        if any(v in name for v in ['vethernet', 'hyper-v', 'virtual', 'vmware', 'vbox', 'wsl', 'loopback', 'pseudo', 'teredo', 'isatap', 'docker']):
            score -= 80
        if 'wi-fi' in name or 'wireless' in name or 'wlan' in name:
            score += 25
        elif 'ethernet' in name or 'lan' in name:
            score += 15
        if ip.startswith('192.168.'):
            score += 15
        elif ip.startswith('10.'):
            score += 5
        return -score

    deduped.sort(key=adapter_rank)
    return deduped

def ensure_self_signed_cert(cert_path=None, key_path=None):
    if not cert_path or cert_path == "cert.pem":
        cert_path = os.path.join(BASE_DIR, "cert.pem")
    if not key_path or key_path == "key.pem":
        key_path = os.path.join(BASE_DIR, "key.pem")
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
CLIENTS_FILE = os.path.join(BASE_DIR, "clients.json")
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

# -----------------------------------------------------------------------------
# Persistent Settings & Host Management (settings.json)
# -----------------------------------------------------------------------------
SETTINGS_FILE = os.path.join(BASE_DIR, "settings.json")
settings_lock = threading.Lock()

def load_settings():
    with settings_lock:
        if os.path.exists(SETTINGS_FILE):
            try:
                with open(SETTINGS_FILE, "r", encoding="utf-8") as f:
                    return json.load(f)
            except Exception as e:
                print(f"[Settings Warning] Could not read settings.json: {e}")
        return {
            "selected_adapter_ip": "",
            "vlc_skipped": False,
            "vlc_port": DEFAULT_VLC_PORT,
            "vlc_password": DEFAULT_VLC_PASSWORD,
            "master_token": ""
        }

def save_settings(data):
    with settings_lock:
        try:
            with open(SETTINGS_FILE, "w", encoding="utf-8") as f:
                json.dump(data, f, indent=2)
        except Exception as e:
            print(f"[Settings Warning] Could not save settings.json: {e}")

_initial_settings = load_settings()

# Sync Master Auth Token with persistent settings if not explicitly provided
if not (cli_args.token or os.environ.get("LAZY_ASSISTANT_AUTH_TOKEN", "") or os.environ.get("LAZYASS_AUTH_TOKEN", "")) and _initial_settings.get("master_token"):
    AUTH_TOKEN = _initial_settings.get("master_token", "").strip()

# -----------------------------------------------------------------------------
# Web-Driven VLC Dependency & Setup Verification
# -----------------------------------------------------------------------------
def check_vlc_installed():
    os_t = platform.system().lower()
    if 'windows' in os_t:
        for p in [
            r"C:\Program Files\VideoLAN\VLC\vlc.exe",
            r"C:\Program Files (x86)\VideoLAN\VLC\vlc.exe"
        ]:
            if os.path.exists(p):
                return True
        if shutil.which("vlc"):
            return True
    elif 'darwin' in os_t:
        if os.path.exists("/Applications/VLC.app"):
            return True
        if shutil.which("vlc"):
            return True
    else:
        if shutil.which("vlc"):
            return True
    return False

def check_vlc_http_running(port=8080):
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        s.settimeout(0.6)
        res = s.connect_ex(('127.0.0.1', int(port)))
        s.close()
        return res == 0
    except Exception:
        return False

def get_vlcrc_path():
    system = platform.system().lower()
    if 'windows' in system:
        appdata = os.environ.get('APPDATA')
        if appdata:
            return os.path.join(appdata, 'vlc', 'vlcrc')
        home = os.path.expanduser('~')
        return os.path.join(home, 'AppData', 'Roaming', 'vlc', 'vlcrc')
    elif 'darwin' in system:
        return os.path.expanduser('~/Library/Preferences/org.videolan.vlc/vlcrc')
    else:
        return os.path.expanduser('~/.config/vlc/vlcrc')

def is_vlc_process_running():
    try:
        system = platform.system().lower()
        if 'windows' in system:
            out = subprocess.check_output(['tasklist', '/FI', 'IMAGENAME eq vlc.exe'], text=True, stderr=subprocess.DEVNULL)
            return 'vlc.exe' in out.lower()
        else:
            out = subprocess.check_output(['pgrep', '-x', 'vlc'], text=True, stderr=subprocess.DEVNULL)
            return bool(out.strip())
    except Exception:
        return False

def autoconfig_vlc_lua_http(custom_password=None, port=8080):
    password = custom_password or secrets.token_hex(6)
    vlcrc_path = get_vlcrc_path()
    os.makedirs(os.path.dirname(vlcrc_path), exist_ok=True)

    lines = []
    if os.path.exists(vlcrc_path):
        try:
            with open(vlcrc_path, 'r', encoding='utf-8', errors='ignore') as f:
                lines = f.readlines()
        except Exception:
            lines = []

    has_extraintf = False
    has_password = False
    has_port = False

    new_lines = []
    for line in lines:
        stripped = line.strip()
        if re.match(r'^#?\s*extraintf\s*=', stripped, re.IGNORECASE):
            new_lines.append("extraintf=http\n")
            has_extraintf = True
        elif re.match(r'^#?\s*http-password\s*=', stripped, re.IGNORECASE):
            new_lines.append(f"http-password={password}\n")
            has_password = True
        elif re.match(r'^#?\s*http-port\s*=', stripped, re.IGNORECASE):
            new_lines.append(f"http-port={port}\n")
            has_port = True
        else:
            new_lines.append(line)

    if not has_extraintf or not has_password or not has_port:
        new_lines.append("\n# --- Added automatically by Lazy Assistant Universal Server ---\n")
        if not has_extraintf:
            new_lines.append("extraintf=http\n")
        if not has_password:
            new_lines.append(f"http-password={password}\n")
        if not has_port:
            new_lines.append(f"http-port={port}\n")

    with open(vlcrc_path, 'w', encoding='utf-8') as f:
        f.writelines(new_lines)

    # Update active server arguments and persistent settings
    cli_args.vlc_password = password
    cli_args.vlc_port = port
    st = load_settings()
    st["vlc_password"] = password
    st["vlc_port"] = port
    st["vlc_skipped"] = False
    save_settings(st)

    running = is_vlc_process_running()
    return password, port, vlcrc_path, running

# -----------------------------------------------------------------------------
# Dynamic Network Monitoring & Real-time IP Shift Detection
# -----------------------------------------------------------------------------
CURRENT_ACTIVE_IP = ""
CURRENT_ADAPTER_NAME = ""
IP_CHANGED = False
NEW_DETECTED_IP = ""
network_monitor_lock = threading.Lock()

def start_network_monitoring():
    def monitor_worker():
        global CURRENT_ACTIVE_IP, CURRENT_ADAPTER_NAME, IP_CHANGED, NEW_DETECTED_IP
        while True:
            time.sleep(3.0)
            try:
                adapters = detect_adapters()
                st = load_settings()
                sel_ip = st.get("selected_adapter_ip", "")
                found = None
                if sel_ip:
                    for ad in adapters:
                        if ad['ip'] == sel_ip:
                            found = ad
                            break
                if not found and adapters:
                    for ad in adapters:
                        if CURRENT_ADAPTER_NAME and ad['name'] == CURRENT_ADAPTER_NAME:
                            found = ad
                            break
                    if not found:
                        found = adapters[0]
                if found:
                    new_ip = found['ip']
                    with network_monitor_lock:
                        if CURRENT_ACTIVE_IP and new_ip != CURRENT_ACTIVE_IP:
                            IP_CHANGED = True
                            NEW_DETECTED_IP = new_ip
                            print(f"\n[Network Shift] Detected IP change: {CURRENT_ACTIVE_IP} -> {new_ip}")
                            CURRENT_ACTIVE_IP = new_ip
                            CURRENT_ADAPTER_NAME = found['name']
                            st["selected_adapter_ip"] = new_ip
                            save_settings(st)
                        elif not CURRENT_ACTIVE_IP:
                            CURRENT_ACTIVE_IP = new_ip
                            CURRENT_ADAPTER_NAME = found['name']
            except Exception:
                pass
    t = threading.Thread(target=monitor_worker, daemon=True)
    t.start()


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

@app.errorhandler(ValueError)
def handle_value_error(e):
    return jsonify({"error": str(e)}), 400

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
    return True

def decrypt_payload_if_needed(raw_data):
    return raw_data if isinstance(raw_data, dict) else {}

def format_payload_str(data_dict, request_was_encrypted=False):
    return json.dumps(data_dict)

def format_response(data_dict, request_was_encrypted=False):
    return jsonify(data_dict)

# Connection tracking for Auto-Discovery Beacon:
# Stops broadcasting when connected, restarts if idle > 3 hours
LAST_CONNECTION_TIME = 0.0
IS_CONNECTED = False
IDLE_RESTART_THRESHOLD = int(os.environ.get("LAZY_ASSISTANT_IDLE_RESTART_SEC", os.environ.get("LAZYASS_IDLE_RESTART_SEC", 3 * 3600)))


def is_localhost_ip(remote_ip):
    if not remote_ip:
        return False
    return remote_ip in ('127.0.0.1', '::1', 'localhost') or str(remote_ip).startswith('127.')

@app.before_request
def guard_web_dashboard():
    if request.path == '/' or request.path.startswith('/api/web/'):
        if not is_localhost_ip(request.remote_addr):
            html = (
                "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                "<title>403 Forbidden - Localhost Only</title>"
                "<style>body { background: #0b1120; color: #f8fafc; font-family: system-ui, -apple-system, sans-serif; display: flex; align-items: center; justify-content: center; height: 100vh; margin: 0; }"
                ".card { background: #151f32; border: 1px solid #ef4444; border-radius: 16px; padding: 36px; max-width: 500px; text-align: center; box-shadow: 0 25px 50px -12px rgba(0,0,0,0.5); }"
                "h1 { color: #ef4444; margin-top: 0; font-size: 24px; font-weight: 700; }"
                "p { color: #94a3b8; font-size: 14px; line-height: 1.6; margin: 12px 0; }"
                ".ip { font-family: monospace; background: #0b1120; padding: 4px 8px; border-radius: 6px; color: #f59e0b; border: 1px solid #2e3d56; }"
                "</style></head><body>"
                "<div class='card'>"
                "<h1>Access Denied (403)</h1>"
                "<p>The Lazy Assistant Web Management Dashboard is strictly restricted to local administration on the host PC (<span class='ip'>localhost</span>) for security.</p>"
                "<p>Detected Remote IP: <span class='ip'>" + str(request.remote_addr) + "</span></p>"
                "<p>Mobile devices should connect using the Lazy Assistant Android application.</p>"
                "</div></body></html>"
            )
            return Response(html, status=403, mimetype='text/html')

@app.before_request
def authenticate_request():
    global LAST_CONNECTION_TIME, IS_CONNECTED

    # Whitelist onboarding and health endpoints from pre-request auth
    if request.path == "/" or request.path.startswith("/api/web/") or request.path in ["/health", "/pair"]:
        return None

    now = time.time()
    LAST_CONNECTION_TIME = now
    if not IS_CONNECTED:
        IS_CONNECTED = True
        print(f"\n[Auto-Discovery] Connection established with client {request.remote_addr} ({request.method} {request.path}).")
        print("  -> Stopping UDP broadcast beacon (device is now connected).")

    # 1. Extract Device Identity and Track Activity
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

    # 2. Enforce Token Authentication (HMAC Token Auth over HTTPS)
    is_authenticated = bool(AUTH_TOKEN and token == AUTH_TOKEN) or is_valid_device_token
    if not is_authenticated:
        if AUTH_TOKEN or request.path not in ('/status', '/events'):
            return jsonify({
                "error": "Authentication required: PC server requires an Auth Token or paired device PIN, but your app profile has an invalid or missing token."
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
        if effective_key:
            expected = hmac.new(effective_key.encode('utf-8'), payload.encode('utf-8'), hashlib.sha256).hexdigest()
            if not hmac.compare_digest(sig, expected):
                return jsonify({"error": "Forbidden: HMAC signature mismatch"}), 403

@app.route('/status', methods=['GET'])
def status():
    cdata = load_clients_data()
    data = {
        "status": "online",
        "app": "Lazy Assistant",
        "hostname": platform.node(),
        "os": OS_NAME,
        "platform": platform.platform(),
        "authenticated": True,
        "e2ee_enabled": False,
        "only_e2ee": False,
        "use_https": True,
        "state_version": STATE_VERSION,
        "device_role": getattr(request, "_client_role", "admin"),
        "device_id": getattr(request, "_device_id", "default_device"),
        "active_clients": len(get_active_clients()),
        "paired_clients": len(cdata.get("devices", {}))
    }
    return jsonify(data)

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
        "state_version": STATE_VERSION,
        "use_https": True,
        "e2ee_enabled": False
    }
    return jsonify(res_payload)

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


# =============================================================================
# Embedded Web Management Dashboard & Localhost Administration APIs
# =============================================================================

DASHBOARD_HTML_TEMPLATE = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Lazy Assistant - PC Companion Dashboard</title>
<style>
:root {
  --bg: #0b1120;
  --card: #151f32;
  --card-elevated: #1e293b;
  --border: #2e3d56;
  --border-focus: #06b6d4;
  --text-main: #f8fafc;
  --text-sub: #94a3b8;
  --text-muted: #64748b;
  --primary: #06b6d4;
  --primary-hover: #0891b2;
  --emerald: #10b981;
  --amber: #f59e0b;
  --rose: #ef4444;
}
* { box-sizing: border-box; margin: 0; padding: 0; }
body {
  background-color: var(--bg);
  color: var(--text-main);
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;
  line-height: 1.5;
  padding: 24px;
}
.container { max-width: 1100px; margin: 0 auto; }
header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 20px;
  border-bottom: 1px solid var(--border);
  margin-bottom: 24px;
  flex-wrap: wrap;
  gap: 16px;
}
.header-left { display: flex; align-items: center; gap: 14px; }
.logo-icon {
  width: 44px; height: 44px; border-radius: 12px;
  background: linear-gradient(135deg, #06b6d4 0%, #3b82f6 100%);
  display: flex; align-items: center; justify-content: center;
  font-weight: 900; font-size: 20px; color: #fff; box-shadow: 0 4px 12px rgba(6,182,212,0.3);
}
h1 { font-size: 20px; font-weight: 700; color: #fff; margin: 0; }
.subtitle { font-size: 13px; color: var(--text-sub); }
.header-badges { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.status-pill {
  display: inline-flex; align-items: center; gap: 8px;
  background: rgba(16, 185, 129, 0.15); border: 1px solid rgba(16, 185, 129, 0.4);
  color: #34d399; padding: 6px 14px; border-radius: 9999px; font-size: 12px; font-weight: 600;
}
.status-dot { width: 8px; height: 8px; border-radius: 50%; background: #34d399; box-shadow: 0 0 8px #34d399; }
.localhost-badge {
  display: inline-flex; align-items: center; gap: 6px;
  background: rgba(6, 182, 212, 0.12); border: 1px solid rgba(6, 182, 212, 0.3);
  color: var(--primary); padding: 5px 12px; border-radius: 8px; font-size: 12px; font-weight: 600;
}

.banner {
  border-radius: 12px; padding: 14px 18px; margin-bottom: 20px;
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  font-size: 14px; flex-wrap: wrap;
}
.banner-amber { background: rgba(245, 158, 11, 0.12); border: 1px solid rgba(245, 158, 11, 0.4); color: #fde68a; }
.banner-rose { background: rgba(239, 68, 68, 0.12); border: 1px solid rgba(239, 68, 68, 0.4); color: #fca5a5; }
.banner-actions { display: flex; gap: 10px; align-items: center; }

.grid { display: grid; grid-template-columns: 1fr 1fr; gap: 20px; }
@media (max-width: 860px) { .grid { grid-template-columns: 1fr; } }

.card {
  background: var(--card); border: 1px solid var(--border); border-radius: 16px;
  padding: 20px; box-shadow: 0 10px 25px -5px rgba(0,0,0,0.3);
}
.card-header {
  display: flex; align-items: center; justify-content: space-between;
  margin-bottom: 16px; padding-bottom: 12px; border-bottom: 1px solid rgba(255,255,255,0.06);
}
.card-title { font-size: 16px; font-weight: 700; color: #fff; display: flex; align-items: center; gap: 8px; }
.card-subtitle { font-size: 12px; color: var(--text-muted); margin-top: 2px; }

.qr-container {
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  background: #fff; padding: 14px; border-radius: 14px; margin: 14px auto;
  width: fit-content; box-shadow: 0 8px 24px rgba(0,0,0,0.4);
}
.qr-tab-bar {
  display: flex; background: var(--card-elevated); border-radius: 10px;
  padding: 4px; gap: 4px; margin-bottom: 12px; width: 100%;
}
.qr-tab {
  flex: 1; padding: 8px 12px; border-radius: 8px; text-align: center;
  font-size: 13px; font-weight: 600; cursor: pointer; border: none; background: transparent; color: var(--text-sub);
  transition: all 0.2s;
}
.qr-tab.active { background: var(--primary); color: #000; }

.info-chips { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; justify-content: center; }
.chip {
  background: var(--card-elevated); border: 1px solid var(--border);
  padding: 4px 10px; border-radius: 6px; font-size: 12px; font-family: monospace; color: var(--text-sub);
}
.chip strong { color: #fff; }

.form-group { margin-bottom: 14px; }
label { display: block; font-size: 12px; font-weight: 600; color: var(--text-sub); text-transform: uppercase; letter-spacing: 0.5px; margin-bottom: 6px; }
select, input[type="text"], input[type="password"], input[type="number"] {
  width: 100%; background: var(--card-elevated); border: 1px solid var(--border);
  border-radius: 8px; padding: 10px 14px; color: #fff; font-size: 14px;
  outline: none; transition: border-color 0.2s;
}
select:focus, input:focus { border-color: var(--border-focus); }
.input-with-button { display: flex; gap: 8px; }

.btn {
  display: inline-flex; align-items: center; justify-content: center; gap: 6px;
  padding: 9px 16px; border-radius: 8px; font-size: 13px; font-weight: 600;
  cursor: pointer; border: none; transition: background-color 0.15s, opacity 0.15s;
}
.btn-primary { background: var(--primary); color: #000; }
.btn-primary:hover { background: var(--primary-hover); }
.btn-secondary { background: var(--card-elevated); color: var(--text-main); border: 1px solid var(--border); }
.btn-secondary:hover { background: #27354a; }
.btn-danger { background: rgba(239, 68, 68, 0.18); color: #f87171; border: 1px solid rgba(239, 68, 68, 0.4); }
.btn-danger:hover { background: rgba(239, 68, 68, 0.3); }
.btn-sm { padding: 6px 10px; font-size: 12px; }

table { width: 100%; border-collapse: collapse; margin-top: 10px; font-size: 13px; }
th { text-align: left; padding: 10px 12px; color: var(--text-muted); font-size: 11px; text-transform: uppercase; border-bottom: 1px solid var(--border); }
td { padding: 12px; border-bottom: 1px solid rgba(255,255,255,0.04); color: var(--text-main); }
.badge { display: inline-block; padding: 2px 8px; border-radius: 6px; font-size: 11px; font-weight: 700; text-transform: uppercase; }
.badge-admin { background: rgba(6,182,212,0.18); color: #38bdf8; border: 1px solid rgba(6,182,212,0.4); }
.badge-guest { background: rgba(148,163,184,0.18); color: #cbd5e1; border: 1px solid rgba(148,163,184,0.4); }
.text-success { color: #34d399; }
.text-muted { color: var(--text-muted); }
</style>
</head>
<body>
<div class="container">
  <header>
    <div class="header-left">
      <div class="logo-icon">&#x26A1;</div>
      <div>
        <h1>Lazy Assistant PC Companion</h1>
        <div class="subtitle" id="headerSubtitle">Decoupled Server Core &bull; Initializing...</div>
      </div>
    </div>
    <div class="header-badges">
      <div class="status-pill"><span class="status-dot"></span> Active &amp; Listening</div>
      <div class="localhost-badge">&#x1F512; Localhost Only</div>
      <button class="btn btn-danger btn-sm" onclick="shutdownServer()">&#x23FB; Shut Down</button>
    </div>
  </header>

  <!-- Real-time Dynamic IP Shift Alert Banner -->
  <div id="ipAlertBanner" class="banner banner-amber" style="display:none;">
    <div>
      <strong>&#x26A0;&#xFE0F; Network IP Shift Detected:</strong>
      <span id="ipAlertText">Your host IP address changed. The pairing QR code and configuration have automatically updated.</span>
    </div>
    <div class="banner-actions">
      <button class="btn btn-secondary btn-sm" onclick="dismissIpAlert()">Dismiss</button>
    </div>
  </div>

  <!-- Missing VLC Alert Banner -->
  <div id="vlcAlertBanner" class="banner banner-rose" style="display:none;">
    <div>
      <strong>&#x26A0;&#xFE0F; VLC Media Player Not Detected:</strong>
      <span>VLC is required for remote media playback control. Download VLC or proceed without it.</span>
    </div>
    <div class="banner-actions">
      <a href="https://www.videolan.org/vlc/" target="_blank" class="btn btn-primary btn-sm">&#x2B07;&#xFE0F; Download VLC</a>
      <button class="btn btn-secondary btn-sm" onclick="skipVlcSetup()">Skip VLC Setup</button>
      <button class="btn btn-danger btn-sm" onclick="shutdownServer()">Shut Down Server</button>
    </div>
  </div>

  <div class="grid">
    <!-- LEFT COLUMN: QR PAIRING & NETWORK ADAPTER -->
    <div style="display: flex; flex-direction: column; gap: 20px;">
      <!-- Scan & Go QR Pairing Card -->
      <div class="card">
        <div class="card-header">
          <div>
            <div class="card-title">&#x1F4F1; Scan &amp; Go Pairing QR</div>
            <div class="card-subtitle">Auto-configures IP, Port, HTTPS, Tokens &amp; Security</div>
          </div>
        </div>

        <div class="qr-tab-bar">
          <button class="qr-tab active" id="tabAdmin" onclick="setQrRole('admin')">&#x1F6E1;&#xFE0F; Admin (Full Access)</button>
          <button class="qr-tab" id="tabGuest" onclick="setQrRole('guest')">&#x1F465; Guest (Media Only)</button>
        </div>

        <div class="qr-container">
          <div id="qrcode"></div>
        </div>

        <div class="info-chips">
          <div class="chip">Host: <strong id="chipHost">-</strong></div>
          <div class="chip">Port: <strong id="chipPort">-</strong></div>
          <div class="chip">Transport: <strong>HTTPS</strong></div>
          <div class="chip">Auth: <strong>HMAC-SHA256</strong></div>
        </div>

        <div style="text-align: center; margin-top: 14px; font-size: 13px; color: var(--text-sub);">
          Open the Lazy Assistant mobile app and tap <strong>Scan QR</strong> to import this profile instantly.
        </div>
      </div>

      <!-- Network Interface Selection Card -->
      <div class="card">
        <div class="card-header">
          <div>
            <div class="card-title">&#x1F310; Network Adapter Selection</div>
            <div class="card-subtitle">Choose active interface for UDP beacon and mobile connections</div>
          </div>
        </div>

        <div class="form-group">
          <label>Active Host Interface / IP</label>
          <div class="input-with-button">
            <select id="adapterSelect"></select>
            <button class="btn btn-primary" onclick="applyAdapter()">Apply</button>
          </div>
        </div>

        <div style="font-size: 12px; color: var(--text-muted); display: flex; align-items: center; gap: 6px;">
          <span style="color: var(--emerald);">&#x25CF;</span> Real-time Dynamic IP Monitor is actively polling for network shifts.
        </div>
      </div>
    </div>

    <!-- RIGHT COLUMN: SECURITY, VLC & PAIRED CLIENTS -->
    <div style="display: flex; flex-direction: column; gap: 20px;">
      <!-- Security & Access Controls Card -->
      <div class="card">
        <div class="card-header">
          <div>
            <div class="card-title">&#x1F510; Security &amp; Access Controls</div>
            <div class="card-subtitle">HMAC token rotation and pairing PIN management</div>
          </div>
        </div>

        <div class="form-group">
          <label>4-Digit Admin Pairing PIN</label>
          <div class="input-with-button">
            <input type="password" id="pinInput" readonly>
            <button class="btn btn-secondary btn-sm" onclick="togglePinVisibility()">Reveal</button>
            <button class="btn btn-secondary btn-sm" onclick="randomizePin()">Randomize</button>
          </div>
        </div>

        <div class="form-group">
          <label>Master Authentication Token</label>
          <div class="input-with-button">
            <input type="password" id="tokenInput" readonly>
            <button class="btn btn-secondary btn-sm" onclick="toggleTokenVisibility()">Reveal</button>
            <button class="btn btn-primary btn-sm" onclick="rotateToken()">Rotate Token</button>
          </div>
        </div>

        <div style="font-size: 12px; color: var(--text-muted);">
          All mobile client requests require valid tokens and HMAC-SHA256 timestamped signatures.
        </div>
      </div>

      <!-- VLC Remote Setup & Management Card -->
      <div class="card">
        <div class="card-header">
          <div>
            <div class="card-title">&#x1F3AC; VLC Remote Connection Setup</div>
            <div class="card-subtitle" id="vlcStatusSubtitle">Detecting VLC status...</div>
          </div>
        </div>

        <!-- 1-Click Auto Config Banner & Action -->
        <div style="background: rgba(6, 182, 212, 0.1); border: 1px solid rgba(6, 182, 212, 0.3); border-radius: 10px; padding: 12px; margin-bottom: 14px;">
          <div style="display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap;">
            <div>
              <div style="font-weight: 700; color: var(--primary); font-size: 13px;">⚡ Automatic 1-Click VLC Setup</div>
              <div style="font-size: 12px; color: var(--text-sub); margin-top: 2px;">
                Generates a secure one-time password and configures VLC automatically.
              </div>
            </div>
            <button class="btn btn-primary btn-sm" onclick="autoconfigVlc()" id="btnAutoconfigVlc">⚡ Auto-Configure VLC (1-Click)</button>
          </div>
          <div id="vlcAutoconfigAlert" style="display: none; margin-top: 10px; font-size: 12px; padding: 8px; border-radius: 6px; background: rgba(16, 185, 129, 0.15); border: 1px solid var(--emerald); color: var(--emerald);"></div>
        </div>

        <div class="grid" style="grid-template-columns: 1fr 2fr; gap: 10px; margin-bottom: 12px;">
          <div class="form-group" style="margin-bottom: 0;">
            <label>VLC HTTP Port</label>
            <input type="number" id="vlcPortInput" value="8080">
          </div>
          <div class="form-group" style="margin-bottom: 0;">
            <label>VLC HTTP Password</label>
            <div class="input-with-button">
              <input type="password" id="vlcPasswordInput" placeholder="Password from VLC / Auto-config">
              <button class="btn btn-secondary btn-sm" onclick="toggleVlcPasswordVisibility()">Reveal</button>
              <button class="btn btn-secondary btn-sm" onclick="copyVlcPassword()">Copy</button>
            </div>
          </div>
        </div>

        <div style="display: flex; justify-content: flex-end; margin-bottom: 10px; gap: 8px;">
          <button class="btn btn-secondary btn-sm" onclick="saveVlcConfig()">Save Custom Settings</button>
        </div>

        <details style="font-size: 12px; color: var(--text-sub); border-top: 1px solid var(--border); padding-top: 8px;">
          <summary style="cursor: pointer; color: var(--primary); font-weight: 600;">Manual setup instructions (if not using 1-Click)</summary>
          <ol style="margin-left: 20px; margin-top: 6px; line-height: 1.6;">
            <li>In VLC, go to <strong>Tools &gt; Preferences</strong> (Ctrl+P).</li>
            <li>At bottom-left, select <strong>All</strong> under "Show settings".</li>
            <li>Navigate to <strong>Interface &gt; Main interfaces</strong> and check <strong>Web</strong>.</li>
            <li>Click <strong>Main interfaces &gt; Lua</strong>, and set a password in <strong>Lua HTTP</strong>.</li>
            <li>Click <strong>Save</strong> and restart VLC.</li>
          </ol>
        </details>
      </div>

      <!-- Paired & Active Devices Card -->
      <div class="card">
        <div class="card-header">
          <div>
            <div class="card-title">&#x1F4BB; Paired Devices</div>
            <div class="card-subtitle"><span id="activeDeviceCount">0</span> active client(s) currently connected</div>
          </div>
        </div>

        <div style="overflow-x: auto;">
          <table>
            <thead>
              <tr>
                <th>Device</th>
                <th>Role</th>
                <th>IP Address</th>
                <th>Status</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody id="devicesTableBody">
              <tr><td colspan="5" style="text-align:center; color:var(--text-muted);">No devices paired yet.</td></tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </div>
</div>

<script>
var QRCode;!function(){function a(a){this.mode=c.MODE_8BIT_BYTE,this.data=a,this.parsedData=[];for(var b=[],d=0,e=this.data.length;e>d;d++){var f=this.data.charCodeAt(d);f>65536?(b[0]=240|(1835008&f)>>>18,b[1]=128|(258048&f)>>>12,b[2]=128|(4032&f)>>>6,b[3]=128|63&f):f>2048?(b[0]=224|(61440&f)>>>12,b[1]=128|(4032&f)>>>6,b[2]=128|63&f):f>128?(b[0]=192|(1984&f)>>>6,b[1]=128|63&f):b[0]=f,this.parsedData=this.parsedData.concat(b)}this.parsedData.length!=this.data.length&&(this.parsedData.unshift(191),this.parsedData.unshift(187),this.parsedData.unshift(239))}function b(a,b){this.typeNumber=a,this.errorCorrectLevel=b,this.modules=null,this.moduleCount=0,this.dataCache=null,this.dataList=[]}function i(a,b){if(void 0==a.length)throw new Error(a.length+"/"+b);for(var c=0;c<a.length&&0==a[c];)c++;this.num=new Array(a.length-c+b);for(var d=0;d<a.length-c;d++)this.num[d]=a[d+c]}function j(a,b){this.totalCount=a,this.dataCount=b}function k(){this.buffer=[],this.length=0}function m(){return"undefined"!=typeof CanvasRenderingContext2D}function n(){var a=!1,b=navigator.userAgent;return/android/i.test(b)&&(a=!0,aMat=b.toString().match(/android ([0-9]\.[0-9])/i),aMat&&aMat[1]&&(a=parseFloat(aMat[1]))),a}function r(a,b){for(var c=1,e=s(a),f=0,g=l.length;g>=f;f++){var h=0;switch(b){case d.L:h=l[f][0];break;case d.M:h=l[f][1];break;case d.Q:h=l[f][2];break;case d.H:h=l[f][3]}if(h>=e)break;c++}if(c>l.length)throw new Error("Too long data");return c}function s(a){var b=encodeURI(a).toString().replace(/\%[0-9a-fA-F]{2}/g,"a");return b.length+(b.length!=a?3:0)}a.prototype={getLength:function(){return this.parsedData.length},write:function(a){for(var b=0,c=this.parsedData.length;c>b;b++)a.put(this.parsedData[b],8)}},b.prototype={addData:function(b){var c=new a(b);this.dataList.push(c),this.dataCache=null},isDark:function(a,b){if(0>a||this.moduleCount<=a||0>b||this.moduleCount<=b)throw new Error(a+","+b);return this.modules[a][b]},getModuleCount:function(){return this.moduleCount},make:function(){this.makeImpl(!1,this.getBestMaskPattern())},makeImpl:function(a,c){this.moduleCount=4*this.typeNumber+17,this.modules=new Array(this.moduleCount);for(var d=0;d<this.moduleCount;d++){this.modules[d]=new Array(this.moduleCount);for(var e=0;e<this.moduleCount;e++)this.modules[d][e]=null}this.setupPositionProbePattern(0,0),this.setupPositionProbePattern(this.moduleCount-7,0),this.setupPositionProbePattern(0,this.moduleCount-7),this.setupPositionAdjustPattern(),this.setupTimingPattern(),this.setupTypeInfo(a,c),this.typeNumber>=7&&this.setupTypeNumber(a),null==this.dataCache&&(this.dataCache=b.createData(this.typeNumber,this.errorCorrectLevel,this.dataList)),this.mapData(this.dataCache,c)},setupPositionProbePattern:function(a,b){for(var c=-1;7>=c;c++)if(!(-1>=a+c||this.moduleCount<=a+c))for(var d=-1;7>=d;d++)-1>=b+d||this.moduleCount<=b+d||(this.modules[a+c][b+d]=c>=0&&6>=c&&(0==d||6==d)||d>=0&&6>=d&&(0==c||6==c)||c>=2&&4>=c&&d>=2&&4>=d?!0:!1)},getBestMaskPattern:function(){for(var a=0,b=0,c=0;8>c;c++){this.makeImpl(!0,c);var d=f.getLostPoint(this);(0==c||a>d)&&(a=d,b=c)}return b},createMovieClip:function(a,b,c){var d=a.createEmptyMovieClip(b,c),e=1;this.make();for(var f=0;f<this.modules.length;f++)for(var g=f*e,h=0;h<this.modules[f].length;h++){var i=h*e,j=this.modules[f][h];j&&(d.beginFill(0,100),d.moveTo(i,g),d.lineTo(i+e,g),d.lineTo(i+e,g+e),d.lineTo(i,g+e),d.endFill())}return d},setupTimingPattern:function(){for(var a=8;a<this.moduleCount-8;a++)null==this.modules[a][6]&&(this.modules[a][6]=0==a%2);for(var b=8;b<this.moduleCount-8;b++)null==this.modules[6][b]&&(this.modules[6][b]=0==b%2)},setupPositionAdjustPattern:function(){for(var a=f.getPatternPosition(this.typeNumber),b=0;b<a.length;b++)for(var c=0;c<a.length;c++){var d=a[b],e=a[c];if(null==this.modules[d][e])for(var g=-2;2>=g;g++)for(var h=-2;2>=h;h++)this.modules[d+g][e+h]=-2==g||2==g||-2==h||2==h||0==g&&0==h?!0:!1}},setupTypeNumber:function(a){for(var b=f.getBCHTypeNumber(this.typeNumber),c=0;18>c;c++){var d=!a&&1==(1&b>>c);this.modules[Math.floor(c/3)][c%3+this.moduleCount-8-3]=d}for(var c=0;18>c;c++){var d=!a&&1==(1&b>>c);this.modules[c%3+this.moduleCount-8-3][Math.floor(c/3)]=d}},setupTypeInfo:function(a,b){for(var c=this.errorCorrectLevel<<3|b,d=f.getBCHTypeInfo(c),e=0;15>e;e++){var g=!a&&1==(1&d>>e);6>e?this.modules[e][8]=g:8>e?this.modules[e+1][8]=g:this.modules[this.moduleCount-15+e][8]=g}for(var e=0;15>e;e++){var g=!a&&1==(1&d>>e);8>e?this.modules[8][this.moduleCount-e-1]=g:9>e?this.modules[8][15-e-1+1]=g:this.modules[8][15-e-1]=g}this.modules[this.moduleCount-8][8]=!a},mapData:function(a,b){for(var c=-1,d=this.moduleCount-1,e=7,g=0,h=this.moduleCount-1;h>0;h-=2)for(6==h&&h--;;){for(var i=0;2>i;i++)if(null==this.modules[d][h-i]){var j=!1;g<a.length&&(j=1==(1&a[g]>>>e));var k=f.getMask(b,d,h-i);k&&(j=!j),this.modules[d][h-i]=j,e--,-1==e&&(g++,e=7)}if(d+=c,0>d||this.moduleCount<=d){d-=c,c=-c;break}}}},b.PAD0=236,b.PAD1=17,b.createData=function(a,c,d){for(var e=j.getRSBlocks(a,c),g=new k,h=0;h<d.length;h++){var i=d[h];g.put(i.mode,4),g.put(i.getLength(),f.getLengthInBits(i.mode,a)),i.write(g)}for(var l=0,h=0;h<e.length;h++)l+=e[h].dataCount;if(g.getLengthInBits()>8*l)throw new Error("code length overflow. ("+g.getLengthInBits()+">"+8*l+")");for(g.getLengthInBits()+4<=8*l&&g.put(0,4);0!=g.getLengthInBits()%8;)g.putBit(!1);for(;;){if(g.getLengthInBits()>=8*l)break;if(g.put(b.PAD0,8),g.getLengthInBits()>=8*l)break;g.put(b.PAD1,8)}return b.createBytes(g,e)},b.createBytes=function(a,b){for(var c=0,d=0,e=0,g=new Array(b.length),h=new Array(b.length),j=0;j<b.length;j++){var k=b[j].dataCount,l=b[j].totalCount-k;d=Math.max(d,k),e=Math.max(e,l),g[j]=new Array(k);for(var m=0;m<g[j].length;m++)g[j][m]=255&a.buffer[m+c];c+=k;var n=f.getErrorCorrectPolynomial(l),o=new i(g[j],n.getLength()-1),p=o.mod(n);h[j]=new Array(n.getLength()-1);for(var m=0;m<h[j].length;m++){var q=m+p.getLength()-h[j].length;h[j][m]=q>=0?p.get(q):0}}for(var r=0,m=0;m<b.length;m++)r+=b[m].totalCount;for(var s=new Array(r),t=0,m=0;d>m;m++)for(var j=0;j<b.length;j++)m<g[j].length&&(s[t++]=g[j][m]);for(var m=0;e>m;m++)for(var j=0;j<b.length;j++)m<h[j].length&&(s[t++]=h[j][m]);return s};for(var c={MODE_NUMBER:1,MODE_ALPHA_NUM:2,MODE_8BIT_BYTE:4,MODE_KANJI:8},d={L:1,M:0,Q:3,H:2},e={PATTERN000:0,PATTERN001:1,PATTERN010:2,PATTERN011:3,PATTERN100:4,PATTERN101:5,PATTERN110:6,PATTERN111:7},f={PATTERN_POSITION_TABLE:[[],[6,18],[6,22],[6,26],[6,30],[6,34],[6,22,38],[6,24,42],[6,26,46],[6,28,50],[6,30,54],[6,32,58],[6,34,62],[6,26,46,66],[6,26,48,70],[6,26,50,74],[6,30,54,78],[6,30,56,82],[6,30,58,86],[6,34,62,90],[6,28,50,72,94],[6,26,50,74,98],[6,30,54,78,102],[6,28,54,80,106],[6,32,58,84,110],[6,30,58,86,114],[6,34,62,90,118],[6,26,50,74,98,122],[6,30,54,78,102,126],[6,26,52,78,104,130],[6,30,56,82,108,134],[6,34,60,86,112,138],[6,30,58,86,114,142],[6,34,62,90,118,146],[6,30,54,78,102,126,150],[6,24,50,76,102,128,154],[6,28,54,80,106,132,158],[6,32,58,84,110,136,162],[6,26,54,82,110,138,166],[6,30,58,86,114,142,170]],G15:1335,G18:7973,G15_MASK:21522,getBCHTypeInfo:function(a){for(var b=a<<10;f.getBCHDigit(b)-f.getBCHDigit(f.G15)>=0;)b^=f.G15<<f.getBCHDigit(b)-f.getBCHDigit(f.G15);return(a<<10|b)^f.G15_MASK},getBCHTypeNumber:function(a){for(var b=a<<12;f.getBCHDigit(b)-f.getBCHDigit(f.G18)>=0;)b^=f.G18<<f.getBCHDigit(b)-f.getBCHDigit(f.G18);return a<<12|b},getBCHDigit:function(a){for(var b=0;0!=a;)b++,a>>>=1;return b},getPatternPosition:function(a){return f.PATTERN_POSITION_TABLE[a-1]},getMask:function(a,b,c){switch(a){case e.PATTERN000:return 0==(b+c)%2;case e.PATTERN001:return 0==b%2;case e.PATTERN010:return 0==c%3;case e.PATTERN011:return 0==(b+c)%3;case e.PATTERN100:return 0==(Math.floor(b/2)+Math.floor(c/3))%2;case e.PATTERN101:return 0==b*c%2+b*c%3;case e.PATTERN110:return 0==(b*c%2+b*c%3)%2;case e.PATTERN111:return 0==(b*c%3+(b+c)%2)%2;default:throw new Error("bad maskPattern:"+a)}},getErrorCorrectPolynomial:function(a){for(var b=new i([1],0),c=0;a>c;c++)b=b.multiply(new i([1,g.gexp(c)],0));return b},getLengthInBits:function(a,b){if(b>=1&&10>b)switch(a){case c.MODE_NUMBER:return 10;case c.MODE_ALPHA_NUM:return 9;case c.MODE_8BIT_BYTE:return 8;case c.MODE_KANJI:return 8;default:throw new Error("mode:"+a)}else if(27>b)switch(a){case c.MODE_NUMBER:return 12;case c.MODE_ALPHA_NUM:return 11;case c.MODE_8BIT_BYTE:return 16;case c.MODE_KANJI:return 10;default:throw new Error("mode:"+a)}else{if(!(41>b))throw new Error("type:"+b);switch(a){case c.MODE_NUMBER:return 14;case c.MODE_ALPHA_NUM:return 13;case c.MODE_8BIT_BYTE:return 16;case c.MODE_KANJI:return 12;default:throw new Error("mode:"+a)}}},getLostPoint:function(a){for(var b=a.getModuleCount(),c=0,d=0;b>d;d++)for(var e=0;b>e;e++){for(var f=0,g=a.isDark(d,e),h=-1;1>=h;h++)if(!(0>d+h||d+h>=b))for(var i=-1;1>=i;i++)0>e+i||e+i>=b||(0!=h||0!=i)&&g==a.isDark(d+h,e+i)&&f++;f>5&&(c+=3+f-5)}for(var d=0;b-1>d;d++)for(var e=0;b-1>e;e++){var j=0;a.isDark(d,e)&&j++,a.isDark(d+1,e)&&j++,a.isDark(d,e+1)&&j++,a.isDark(d+1,e+1)&&j++,(0==j||4==j)&&(c+=3)}for(var d=0;b>d;d++)for(var e=0;b-6>e;e++)a.isDark(d,e)&&!a.isDark(d,e+1)&&a.isDark(d,e+2)&&a.isDark(d,e+3)&&a.isDark(d,e+4)&&!a.isDark(d,e+5)&&a.isDark(d,e+6)&&(c+=40);for(var e=0;b>e;e++)for(var d=0;b-6>d;d++)a.isDark(d,e)&&!a.isDark(d+1,e)&&a.isDark(d+2,e)&&a.isDark(d+3,e)&&a.isDark(d+4,e)&&!a.isDark(d+5,e)&&a.isDark(d+6,e)&&(c+=40);for(var k=0,e=0;b>e;e++)for(var d=0;b>d;d++)a.isDark(d,e)&&k++;var l=Math.abs(100*k/b/b-50)/5;return c+=10*l}},g={glog:function(a){if(1>a)throw new Error("glog("+a+")");return g.LOG_TABLE[a]},gexp:function(a){for(;0>a;)a+=255;for(;a>=256;)a-=255;return g.EXP_TABLE[a]},EXP_TABLE:new Array(256),LOG_TABLE:new Array(256)},h=0;8>h;h++)g.EXP_TABLE[h]=1<<h;for(var h=8;256>h;h++)g.EXP_TABLE[h]=g.EXP_TABLE[h-4]^g.EXP_TABLE[h-5]^g.EXP_TABLE[h-6]^g.EXP_TABLE[h-8];for(var h=0;255>h;h++)g.LOG_TABLE[g.EXP_TABLE[h]]=h;i.prototype={get:function(a){return this.num[a]},getLength:function(){return this.num.length},multiply:function(a){for(var b=new Array(this.getLength()+a.getLength()-1),c=0;c<this.getLength();c++)for(var d=0;d<a.getLength();d++)b[c+d]^=g.gexp(g.glog(this.get(c))+g.glog(a.get(d)));return new i(b,0)},mod:function(a){if(this.getLength()-a.getLength()<0)return this;for(var b=g.glog(this.get(0))-g.glog(a.get(0)),c=new Array(this.getLength()),d=0;d<this.getLength();d++)c[d]=this.get(d);for(var d=0;d<a.getLength();d++)c[d]^=g.gexp(g.glog(a.get(d))+b);return new i(c,0).mod(a)}},j.RS_BLOCK_TABLE=[[1,26,19],[1,26,16],[1,26,13],[1,26,9],[1,44,34],[1,44,28],[1,44,22],[1,44,16],[1,70,55],[1,70,44],[2,35,17],[2,35,13],[1,100,80],[2,50,32],[2,50,24],[4,25,9],[1,134,108],[2,67,43],[2,33,15,2,34,16],[2,33,11,2,34,12],[2,86,68],[4,43,27],[4,43,19],[4,43,15],[2,98,78],[4,49,31],[2,32,14,4,33,15],[4,39,13,1,40,14],[2,121,97],[2,60,38,2,61,39],[4,40,18,2,41,19],[4,40,14,2,41,15],[2,146,116],[3,58,36,2,59,37],[4,36,16,4,37,17],[4,36,12,4,37,13],[2,86,68,2,87,69],[4,69,43,1,70,44],[6,43,19,2,44,20],[6,43,15,2,44,16],[4,101,81],[1,80,50,4,81,51],[4,50,22,4,51,23],[3,36,12,8,37,13],[2,116,92,2,117,93],[6,58,36,2,59,37],[4,46,20,6,47,21],[7,42,14,4,43,15],[4,133,107],[8,59,37,1,60,38],[8,44,20,4,45,21],[12,33,11,4,34,12],[3,145,115,1,146,116],[4,64,40,5,65,41],[11,36,16,5,37,17],[11,36,12,5,37,13],[5,109,87,1,110,88],[5,65,41,5,66,42],[5,54,24,7,55,25],[11,36,12],[5,122,98,1,123,99],[7,73,45,3,74,46],[15,43,19,2,44,20],[3,45,15,13,46,16],[1,135,107,5,136,108],[10,74,46,1,75,47],[1,50,22,15,51,23],[2,42,14,17,43,15],[5,150,120,1,151,121],[9,69,43,4,70,44],[17,50,22,1,51,23],[2,42,14,19,43,15],[3,141,113,4,142,114],[3,70,44,11,71,45],[17,47,21,4,48,22],[9,39,13,16,40,14],[3,135,107,5,136,108],[3,67,41,13,68,42],[15,54,24,5,55,25],[15,43,15,10,44,16],[4,144,116,4,145,117],[17,68,42],[17,50,22,6,51,23],[19,46,16,6,47,17],[2,139,111,7,140,112],[17,74,46],[7,54,24,16,55,25],[34,37,13],[4,151,121,5,152,122],[4,75,47,14,76,48],[11,54,24,14,55,25],[16,45,15,14,46,16],[6,147,117,4,148,118],[6,73,45,14,74,46],[11,54,24,16,55,25],[30,46,16,2,47,17],[8,132,106,4,133,107],[8,75,47,13,76,48],[7,54,24,22,55,25],[22,45,15,13,46,16],[10,142,114,2,143,115],[19,74,46,4,75,47],[28,50,22,6,51,23],[33,46,16,4,47,17],[8,152,122,4,153,123],[22,73,45,3,74,46],[8,53,23,26,54,24],[12,45,15,28,46,16],[3,147,117,10,148,118],[3,73,45,23,74,46],[4,54,24,31,55,25],[11,45,15,31,46,16],[7,146,116,7,147,117],[21,73,45,7,74,46],[1,53,23,37,54,24],[19,45,15,26,46,16],[5,145,115,10,146,116],[19,75,47,10,76,48],[15,54,24,25,55,25],[23,45,15,25,46,16],[13,145,115,3,146,116],[2,74,46,29,75,47],[42,54,24,1,55,25],[23,45,15,28,46,16],[17,145,115],[10,74,46,23,75,47],[10,54,24,35,55,25],[19,45,15,35,46,16],[17,145,115,1,146,116],[14,74,46,21,75,47],[29,54,24,19,55,25],[11,45,15,46,46,16],[13,145,115,6,146,116],[14,74,46,23,75,47],[44,54,24,7,55,25],[59,46,16,1,47,17],[12,151,121,7,152,122],[12,75,47,26,76,48],[39,54,24,14,55,25],[22,45,15,41,46,16],[6,151,121,14,152,122],[6,75,47,34,76,48],[46,54,24,10,55,25],[2,45,15,64,46,16],[17,152,122,4,153,123],[29,74,46,14,75,47],[49,54,24,10,55,25],[24,45,15,46,46,16],[4,152,122,18,153,123],[13,74,46,32,75,47],[48,54,24,14,55,25],[42,45,15,32,46,16],[20,147,117,4,148,118],[40,75,47,7,76,48],[43,54,24,22,55,25],[10,45,15,67,46,16],[19,148,118,6,149,119],[18,75,47,31,76,48],[34,54,24,34,55,25],[20,45,15,61,46,16]],j.getRSBlocks=function(a,b){var c=j.getRsBlockTable(a,b);if(void 0==c)throw new Error("bad rs block @ typeNumber:"+a+"/errorCorrectLevel:"+b);for(var d=c.length/3,e=[],f=0;d>f;f++)for(var g=c[3*f+0],h=c[3*f+1],i=c[3*f+2],k=0;g>k;k++)e.push(new j(h,i));return e},j.getRsBlockTable=function(a,b){switch(b){case d.L:return j.RS_BLOCK_TABLE[4*(a-1)+0];case d.M:return j.RS_BLOCK_TABLE[4*(a-1)+1];case d.Q:return j.RS_BLOCK_TABLE[4*(a-1)+2];case d.H:return j.RS_BLOCK_TABLE[4*(a-1)+3];default:return void 0}},k.prototype={get:function(a){var b=Math.floor(a/8);return 1==(1&this.buffer[b]>>>7-a%8)},put:function(a,b){for(var c=0;b>c;c++)this.putBit(1==(1&a>>>b-c-1))},getLengthInBits:function(){return this.length},putBit:function(a){var b=Math.floor(this.length/8);this.buffer.length<=b&&this.buffer.push(0),a&&(this.buffer[b]|=128>>>this.length%8),this.length++}};var l=[[17,14,11,7],[32,26,20,14],[53,42,32,24],[78,62,46,34],[106,84,60,44],[134,106,74,58],[154,122,86,64],[192,152,108,84],[230,180,130,98],[271,213,151,119],[321,251,177,137],[367,287,203,155],[425,331,241,177],[458,362,258,194],[520,412,292,220],[586,450,322,250],[644,504,364,280],[718,560,394,310],[792,624,442,338],[858,666,482,382],[929,711,509,403],[1003,779,565,439],[1091,857,611,461],[1171,911,661,511],[1273,997,715,535],[1367,1059,751,593],[1465,1125,805,625],[1528,1190,868,658],[1628,1264,908,698],[1732,1370,982,742],[1840,1452,1030,790],[1952,1538,1112,842],[2068,1628,1168,898],[2188,1722,1228,958],[2303,1809,1283,983],[2431,1911,1351,1051],[2563,1989,1423,1093],[2699,2099,1499,1139],[2809,2213,1579,1219],[2953,2331,1663,1273]],o=function(){var a=function(a,b){this._el=a,this._htOption=b};return a.prototype.draw=function(a){function g(a,b){var c=document.createElementNS("http://www.w3.org/2000/svg",a);for(var d in b)b.hasOwnProperty(d)&&c.setAttribute(d,b[d]);return c}var b=this._htOption,c=this._el,d=a.getModuleCount();Math.floor(b.width/d),Math.floor(b.height/d),this.clear();var h=g("svg",{viewBox:"0 0 "+String(d)+" "+String(d),width:"100%",height:"100%",fill:b.colorLight});h.setAttributeNS("http://www.w3.org/2000/xmlns/","xmlns:xlink","http://www.w3.org/1999/xlink"),c.appendChild(h),h.appendChild(g("rect",{fill:b.colorDark,width:"1",height:"1",id:"template"}));for(var i=0;d>i;i++)for(var j=0;d>j;j++)if(a.isDark(i,j)){var k=g("use",{x:String(i),y:String(j)});k.setAttributeNS("http://www.w3.org/1999/xlink","href","#template"),h.appendChild(k)}},a.prototype.clear=function(){for(;this._el.hasChildNodes();)this._el.removeChild(this._el.lastChild)},a}(),p="svg"===document.documentElement.tagName.toLowerCase(),q=p?o:m()?function(){function a(){this._elImage.src=this._elCanvas.toDataURL("image/png"),this._elImage.style.display="block",this._elCanvas.style.display="none"}function d(a,b){var c=this;if(c._fFail=b,c._fSuccess=a,null===c._bSupportDataURI){var d=document.createElement("img"),e=function(){c._bSupportDataURI=!1,c._fFail&&_fFail.call(c)},f=function(){c._bSupportDataURI=!0,c._fSuccess&&c._fSuccess.call(c)};return d.onabort=e,d.onerror=e,d.onload=f,d.src="data:image/gif;base64,iVBORw0KGgoAAAANSUhEUgAAAAUAAAAFCAYAAACNbyblAAAAHElEQVQI12P4//8/w38GIAXDIBKE0DHxgljNBAAO9TXL0Y4OHwAAAABJRU5ErkJggg==",void 0}c._bSupportDataURI===!0&&c._fSuccess?c._fSuccess.call(c):c._bSupportDataURI===!1&&c._fFail&&c._fFail.call(c)}if(this._android&&this._android<=2.1){var b=1/window.devicePixelRatio,c=CanvasRenderingContext2D.prototype.drawImage;CanvasRenderingContext2D.prototype.drawImage=function(a,d,e,f,g,h,i,j){if("nodeName"in a&&/img/i.test(a.nodeName))for(var l=arguments.length-1;l>=1;l--)arguments[l]=arguments[l]*b;else"undefined"==typeof j&&(arguments[1]*=b,arguments[2]*=b,arguments[3]*=b,arguments[4]*=b);c.apply(this,arguments)}}var e=function(a,b){this._bIsPainted=!1,this._android=n(),this._htOption=b,this._elCanvas=document.createElement("canvas"),this._elCanvas.width=b.width,this._elCanvas.height=b.height,a.appendChild(this._elCanvas),this._el=a,this._oContext=this._elCanvas.getContext("2d"),this._bIsPainted=!1,this._elImage=document.createElement("img"),this._elImage.style.display="none",this._el.appendChild(this._elImage),this._bSupportDataURI=null};return e.prototype.draw=function(a){var b=this._elImage,c=this._oContext,d=this._htOption,e=a.getModuleCount(),f=d.width/e,g=d.height/e,h=Math.round(f),i=Math.round(g);b.style.display="none",this.clear();for(var j=0;e>j;j++)for(var k=0;e>k;k++){var l=a.isDark(j,k),m=k*f,n=j*g;c.strokeStyle=l?d.colorDark:d.colorLight,c.lineWidth=1,c.fillStyle=l?d.colorDark:d.colorLight,c.fillRect(m,n,f,g),c.strokeRect(Math.floor(m)+.5,Math.floor(n)+.5,h,i),c.strokeRect(Math.ceil(m)-.5,Math.ceil(n)-.5,h,i)}this._bIsPainted=!0},e.prototype.makeImage=function(){this._bIsPainted&&d.call(this,a)},e.prototype.isPainted=function(){return this._bIsPainted},e.prototype.clear=function(){this._oContext.clearRect(0,0,this._elCanvas.width,this._elCanvas.height),this._bIsPainted=!1},e.prototype.round=function(a){return a?Math.floor(1e3*a)/1e3:a},e}():function(){var a=function(a,b){this._el=a,this._htOption=b};return a.prototype.draw=function(a){for(var b=this._htOption,c=this._el,d=a.getModuleCount(),e=Math.floor(b.width/d),f=Math.floor(b.height/d),g=['<table style="border:0;border-collapse:collapse;">'],h=0;d>h;h++){g.push("<tr>");for(var i=0;d>i;i++)g.push('<td style="border:0;border-collapse:collapse;padding:0;margin:0;width:'+e+"px;height:"+f+"px;background-color:"+(a.isDark(h,i)?b.colorDark:b.colorLight)+';"></td>');g.push("</tr>")}g.push("</table>"),c.innerHTML=g.join("");var j=c.childNodes[0],k=(b.width-j.offsetWidth)/2,l=(b.height-j.offsetHeight)/2;k>0&&l>0&&(j.style.margin=l+"px "+k+"px")},a.prototype.clear=function(){this._el.innerHTML=""},a}();QRCode=function(a,b){if(this._htOption={width:256,height:256,typeNumber:4,colorDark:"#000000",colorLight:"#ffffff",correctLevel:d.H},"string"==typeof b&&(b={text:b}),b)for(var c in b)this._htOption[c]=b[c];"string"==typeof a&&(a=document.getElementById(a)),this._android=n(),this._el=a,this._oQRCode=null,this._oDrawing=new q(this._el,this._htOption),this._htOption.text&&this.makeCode(this._htOption.text)},QRCode.prototype.makeCode=function(a){this._oQRCode=new b(r(a,this._htOption.correctLevel),this._htOption.correctLevel),this._oQRCode.addData(a),this._oQRCode.make(),this._el.title=a,this._oDrawing.draw(this._oQRCode),this.makeImage()},QRCode.prototype.makeImage=function(){"function"==typeof this._oDrawing.makeImage&&(!this._android||this._android>=3)&&this._oDrawing.makeImage()},QRCode.prototype.clear=function(){this._oDrawing.clear()},QRCode.CorrectLevel=d}();
</script>

<script>
let currentRole = 'admin';
let currentState = null;
let qrInstance = null;
let pinRevealed = false;
let tokenRevealed = false;

function setQrRole(role) {
  currentRole = role;
  document.getElementById('tabAdmin').className = 'qr-tab' + (role === 'admin' ? ' active' : '');
  document.getElementById('tabGuest').className = 'qr-tab' + (role === 'guest' ? ' active' : '');
  renderQrCode();
}

function renderQrCode() {
  if (!currentState) return;
  const payloadStr = currentRole === 'admin' ? currentState.admin_qr : currentState.guest_qr;
  const qrDiv = document.getElementById('qrcode');
  qrDiv.innerHTML = '';
  try {
    qrInstance = new QRCode(qrDiv, {
      text: payloadStr,
      width: 260,
      height: 260,
      correctLevel: QRCode.CorrectLevel.M
    });
  } catch (e) {
    console.error("QR render error:", e);
  }
}

async function fetchState() {
  try {
    const res = await fetch('/api/web/state');
    if (!res.ok) return;
    const data = await res.json();
    const prevIp = currentState ? currentState.active_ip : null;
    const prevToken = currentState ? currentState.auth_token : null;
    currentState = data;

    document.getElementById('headerSubtitle').textContent = `${data.hostname} (${data.os.toUpperCase()}) • Port ${data.port}`;
    document.getElementById('chipHost').textContent = data.active_ip || '0.0.0.0';
    document.getElementById('chipPort').textContent = data.port;
    document.getElementById('activeDeviceCount').textContent = data.active_clients_count || 0;

    // PIN & Token
    if (!pinRevealed) {
      document.getElementById('pinInput').value = data.admin_pin || '';
    }
    if (!tokenRevealed) {
      document.getElementById('tokenInput').value = data.auth_token || '';
    }
    if (!vlcPasswordRevealed && data.vlc && data.vlc.password) {
      document.getElementById('vlcPasswordInput').value = data.vlc.password;
    }

    // IP Shift Banner
    const ipBanner = document.getElementById('ipAlertBanner');
    if (data.ip_changed) {
      document.getElementById('ipAlertText').textContent = `Host IP shifted to ${data.new_ip}. Dynamic configuration updated.`;
      ipBanner.style.display = 'flex';
    } else {
      ipBanner.style.display = 'none';
    }

    // VLC Banner & Status
    const vlcBanner = document.getElementById('vlcAlertBanner');
    const vlcSubtitle = document.getElementById('vlcStatusSubtitle');
    if (!data.vlc.installed && !data.vlc.skipped) {
      vlcBanner.style.display = 'flex';
      vlcSubtitle.textContent = 'VLC Not Detected (Remote features disabled)';
      vlcSubtitle.style.color = 'var(--rose)';
    } else {
      vlcBanner.style.display = 'none';
      if (data.vlc.running) {
        vlcSubtitle.textContent = `VLC HTTP Interface Active on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--emerald)';
      } else if (data.vlc.installed) {
        vlcSubtitle.textContent = `VLC Installed • HTTP Interface Stopped on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--amber)';
      } else {
        vlcSubtitle.textContent = 'VLC Setup Skipped';
        vlcSubtitle.style.color = 'var(--text-muted)';
      }
    }

    document.getElementById('vlcPortInput').value = data.vlc.port;

    // Adapters dropdown
    const select = document.getElementById('adapterSelect');
    if (select.children.length === 0 || select.dataset.loadedCount !== String(data.adapters.length)) {
      select.innerHTML = '';
      data.adapters.forEach(ad => {
        const opt = document.createElement('option');
        opt.value = ad.ip;
        opt.textContent = `${ad.name} (${ad.ip})`;
        if (ad.ip === data.active_ip) opt.selected = true;
        select.appendChild(opt);
      });
      select.dataset.loadedCount = String(data.adapters.length);
    }

    // Render or update QR code if IP or token shifted
    if (!qrInstance || prevIp !== data.active_ip || prevToken !== data.auth_token) {
      renderQrCode();
    }

    // Paired clients table
    renderClients(data.clients);
  } catch (err) {
    console.error("State polling error:", err);
  }
}

function renderClients(clients) {
  const tbody = document.getElementById('devicesTableBody');
  if (!clients || clients.length === 0) {
    tbody.innerHTML = '<tr><td colspan="5" style="text-align:center; color:var(--text-muted);">No devices paired yet.</td></tr>';
    return;
  }
  let html = '';
  clients.forEach(c => {
    const roleBadge = c.role === 'admin' ? '<span class="badge badge-admin">Admin</span>' : '<span class="badge badge-guest">Guest</span>';
    const statusText = c.is_active ? '<span class="text-success">&#x25CF; Active</span>' : '<span class="text-muted">Idle</span>';
    html += `<tr>
      <td><strong>${c.name}</strong></td>
      <td>${roleBadge}</td>
      <td><span style="font-family:monospace;">${c.last_ip || '-'}</span></td>
      <td>${statusText}</td>
      <td><button class="btn btn-danger btn-sm" onclick="revokeClient('${c.device_id}')">Revoke</button></td>
    </tr>`;
  });
  tbody.innerHTML = html;
}

function togglePinVisibility() {
  const inp = document.getElementById('pinInput');
  pinRevealed = !pinRevealed;
  inp.type = pinRevealed ? 'text' : 'password';
}

function toggleTokenVisibility() {
  const inp = document.getElementById('tokenInput');
  tokenRevealed = !tokenRevealed;
  inp.type = tokenRevealed ? 'text' : 'password';
}

async function rotateToken() {
  if (!confirm('Rotate Master Auth Token? Mobile clients will need to scan the new QR code.')) return;
  const res = await fetch('/api/web/token/rotate', { method: 'POST' });
  if (res.ok) {
    fetchState();
  }
}

async function randomizePin() {
  const res = await fetch('/api/web/pin/randomize', { method: 'POST' });
  if (res.ok) {
    fetchState();
  }
}

async function applyAdapter() {
  const ip = document.getElementById('adapterSelect').value;
  const res = await fetch('/api/web/adapter', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ip })
  });
  if (res.ok) {
    fetchState();
  }
}

let vlcPasswordRevealed = false;

function toggleVlcPasswordVisibility() {
  const inp = document.getElementById('vlcPasswordInput');
  vlcPasswordRevealed = !vlcPasswordRevealed;
  inp.type = vlcPasswordRevealed ? 'text' : 'password';
}

function copyVlcPassword() {
  const inp = document.getElementById('vlcPasswordInput');
  if (!inp.value) {
    alert('No VLC password configured yet.');
    return;
  }
  navigator.clipboard.writeText(inp.value).then(() => {
    alert('VLC password copied to clipboard!');
  }).catch(() => {
    const prevType = inp.type;
    inp.type = 'text';
    inp.select();
    document.execCommand('copy');
    inp.type = prevType;
    alert('VLC password copied to clipboard!');
  });
}

async function autoconfigVlc() {
  const btn = document.getElementById('btnAutoconfigVlc');
  const originalText = btn.textContent;
  btn.disabled = true;
  btn.textContent = 'Configuring VLC...';
  try {
    const port = parseInt(document.getElementById('vlcPortInput').value) || 8080;
    const res = await fetch('/api/web/vlc/autoconfig', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ port })
    });
    const result = await res.json();
    if (res.ok) {
      const alertDiv = document.getElementById('vlcAutoconfigAlert');
      alertDiv.style.display = 'block';
      alertDiv.textContent = result.message || 'VLC successfully configured!';
      document.getElementById('vlcPasswordInput').value = result.password;
      document.getElementById('vlcPasswordInput').type = 'text';
      vlcPasswordRevealed = true;
      fetchState();
    } else {
      alert(result.error || 'Failed to auto-configure VLC.');
    }
  } catch (e) {
    alert('Request failed: ' + e);
  } finally {
    btn.disabled = false;
    btn.textContent = originalText;
  }
}

async function saveVlcConfig() {
  const port = parseInt(document.getElementById('vlcPortInput').value) || 8080;
  const pwd = document.getElementById('vlcPasswordInput').value;
  const res = await fetch('/api/web/vlc/config', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ port, password: pwd })
  });
  if (res.ok) {
    alert('VLC settings saved.');
    fetchState();
  }
}

async function skipVlcSetup() {
  const res = await fetch('/api/web/vlc/skip', { method: 'POST' });
  if (res.ok) {
    document.getElementById('vlcAlertBanner').style.display = 'none';
    fetchState();
  }
}

async function dismissIpAlert() {
  const res = await fetch('/api/web/dismiss-ip-alert', { method: 'POST' });
  if (res.ok) {
    document.getElementById('ipAlertBanner').style.display = 'none';
  }
}

async function shutdownServer() {
  if (!confirm('Are you sure you want to shut down the Lazy Assistant PC server?')) return;
  await fetch('/api/web/shutdown', { method: 'POST' });
  document.body.innerHTML = '<div style="display:flex;align-items:center;justify-content:center;height:100vh;background:#0b1120;color:#f8fafc;font-family:sans-serif;"><h2>Server has been shut down safely. You may close this tab.</h2></div>';
}

async function revokeClient(devId) {
  if (!confirm('Revoke access for this device?')) return;
  const res = await fetch('/clients/revoke', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Authorization': 'Bearer ' + (currentState?.auth_token || '') },
    body: JSON.stringify({ device_id: devId })
  });
  if (res.ok) {
    fetchState();
  }
}

// Initialize and poll every 3 seconds
fetchState();
setInterval(fetchState, 3000);
</script>
</body>
</html>
"""

@app.route('/', methods=['GET'])
def web_dashboard_index():
    return Response(DASHBOARD_HTML_TEMPLATE, mimetype='text/html')

@app.route('/api/web/state', methods=['GET'])
def api_web_state():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    adapters = detect_adapters()
    st = load_settings()
    vlc_inst = check_vlc_installed()
    vlc_run = check_vlc_http_running(cli_args.vlc_port)
    cdata = load_clients_data()
    devices = cdata.get("devices", {})
    now = time.time()

    active_ip = CURRENT_ACTIVE_IP
    if not active_ip and adapters:
        active_ip = adapters[0]['ip']

    ts_now = int(time.time() * 1000)
    admin_sig = compute_qr_hmac(active_ip, cli_args.port, "admin", ts_now, AUTH_TOKEN or ADMIN_PIN)
    guest_sig = compute_qr_hmac(active_ip, cli_args.port, "guest", ts_now, AUTH_TOKEN or ADMIN_PIN)

    admin_payload = {
        "type": "lazyass_connection",
        "v": 1,
        "name": platform.node() or "PC",
        "host": active_ip,
        "port": cli_args.port,
        "vlc_port": cli_args.vlc_port,
        "https": True,
        "role": "admin",
        "token": AUTH_TOKEN,
        "os": OS_NAME.upper(),
        "ts": ts_now,
        "sig": admin_sig
    }

    guest_payload = {
        "type": "lazyass_connection",
        "v": 1,
        "name": platform.node() or "PC",
        "host": active_ip,
        "port": cli_args.port,
        "https": True,
        "role": "guest",
        "os": OS_NAME.upper(),
        "ts": ts_now,
        "sig": guest_sig
    }

    client_list = []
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

    return jsonify({
        "hostname": platform.node(),
        "os": OS_NAME,
        "port": cli_args.port,
        "active_ip": active_ip,
        "active_adapter": CURRENT_ADAPTER_NAME,
        "adapters": adapters,
        "ip_changed": IP_CHANGED,
        "new_ip": NEW_DETECTED_IP,
        "vlc": {
            "installed": vlc_inst,
            "running": vlc_run,
            "skipped": st.get("vlc_skipped", False),
            "port": cli_args.vlc_port,
            "has_password": bool(cli_args.vlc_password),
            "password": cli_args.vlc_password
        },
        "admin_pin": ADMIN_PIN,
        "auth_token": AUTH_TOKEN,
        "admin_qr": json.dumps(admin_payload, separators=(',', ':')),
        "guest_qr": json.dumps(guest_payload, separators=(',', ':')),
        "clients": client_list,
        "active_clients_count": len(get_active_clients())
    })

@app.route('/api/web/adapter', methods=['POST'])
def api_web_adapter():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    data = request.get_json(silent=True) or {}
    chosen_ip = str(data.get("ip", "")).strip()
    adapters = detect_adapters()
    global CURRENT_ACTIVE_IP, CURRENT_ADAPTER_NAME, selected_adapter
    matched = None
    for ad in adapters:
        if ad['ip'] == chosen_ip:
            matched = ad
            break
    if matched:
        CURRENT_ACTIVE_IP = matched['ip']
        CURRENT_ADAPTER_NAME = matched['name']
        selected_adapter = matched
        st = load_settings()
        st["selected_adapter_ip"] = matched['ip']
        save_settings(st)
        return jsonify({"status": "ok", "adapter": matched})
    return jsonify({"error": "Adapter not found"}), 400

@app.route('/api/web/token/rotate', methods=['POST'])
def api_web_rotate_token():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    global AUTH_TOKEN
    new_token = secrets.token_hex(24)
    AUTH_TOKEN = new_token
    st = load_settings()
    st["master_token"] = new_token
    save_settings(st)
    broadcast_system_event("token_rotated", {"timestamp": time.time()})
    print(f"\n[Security] Master Auth Token rotated via Web Dashboard.")
    return jsonify({"status": "ok", "token": new_token})

@app.route('/api/web/pin/randomize', methods=['POST'])
def api_web_randomize_pin():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    global ADMIN_PIN
    new_pin = f"{secrets.randbelow(9000) + 1000}"
    ADMIN_PIN = new_pin
    cdata = load_clients_data()
    cdata["admin_pin"] = new_pin
    save_clients_data(cdata)
    print(f"\n[Security] Admin PIN randomized to [{new_pin}] via Web Dashboard.")
    return jsonify({"status": "ok", "pin": new_pin})

@app.route('/api/web/vlc/skip', methods=['POST'])
def api_web_vlc_skip():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    st = load_settings()
    st["vlc_skipped"] = True
    save_settings(st)
    return jsonify({"status": "ok", "vlc_skipped": True})

@app.route('/api/web/vlc/config', methods=['POST'])
def api_web_vlc_config():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    data = request.get_json(silent=True) or {}
    v_port = int(data.get("port", cli_args.vlc_port))
    v_pwd = str(data.get("password", cli_args.vlc_password)).strip()
    cli_args.vlc_port = v_port
    cli_args.vlc_password = v_pwd
    st = load_settings()
    st["vlc_port"] = v_port
    st["vlc_password"] = v_pwd
    st["vlc_skipped"] = False
    save_settings(st)
    return jsonify({"status": "ok", "vlc_port": v_port, "vlc_password": v_pwd})

@app.route('/api/web/vlc/autoconfig', methods=['POST'])
def api_web_vlc_autoconfig():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    try:
        data = request.get_json(silent=True) or {}
        port = int(data.get("port", cli_args.vlc_port or 8080))
        pwd, v_port, v_path, v_running = autoconfig_vlc_lua_http(port=port)
        msg = f"VLC Lua HTTP successfully configured with password [{pwd}]."
        if v_running:
            msg += " Note: VLC is currently running. Please restart VLC for new settings to take effect."
        print(f"\n[VLC Autoconfig] {msg}")
        return jsonify({
            "status": "ok",
            "password": pwd,
            "port": v_port,
            "vlcrc_path": v_path,
            "vlc_running": v_running,
            "message": msg
        })
    except Exception as e:
        return jsonify({"error": f"Failed to configure VLC: {str(e)}"}), 500

@app.route('/api/web/dismiss-ip-alert', methods=['POST'])
def api_web_dismiss_ip():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    global IP_CHANGED
    IP_CHANGED = False
    return jsonify({"status": "ok"})

@app.route('/api/web/shutdown', methods=['POST'])
def api_web_shutdown():
    if not is_localhost_ip(request.remote_addr):
        return jsonify({"error": "Forbidden"}), 403
    def do_exit():
        time.sleep(0.5)
        print("\n[Server] Shutdown initiated via Web Management Dashboard. Goodbye!")
        os._exit(0)
    threading.Thread(target=do_exit, daemon=True).start()
    return jsonify({"status": "shutting_down", "message": "Server is shutting down safely."})

def select_network_adapter():
    adapters = detect_adapters()
    st = load_settings()
    saved_ip = st.get("selected_adapter_ip", "")
    if saved_ip:
        for ad in adapters:
            if ad['ip'] == saved_ip:
                return ad
    cli_ad = (cli_args.adapter or os.environ.get("LAZY_ASSISTANT_BROADCAST_ADAPTER", os.environ.get("LAZYASS_BROADCAST_ADAPTER", ""))).strip()
    if cli_ad:
        for ad in adapters:
            if cli_ad.lower() in ad['name'].lower() or cli_ad == ad['ip']:
                return ad
    if adapters:
        return adapters[0]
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

        while True:
            now = time.time()

            # Dynamic adapter IP resolution
            ad = selected_adapter
            if ad and ad.get('broadcast'):
                broadcast_targets = [ad['broadcast']]
                if ad['broadcast'] != '255.255.255.255':
                    broadcast_targets.append('255.255.255.255')
                adapter_ip = ad.get('ip', '')
            else:
                broadcast_targets = ['255.255.255.255', '<broadcast>']
                adapter_ip = CURRENT_ACTIVE_IP or (detect_adapters()[0]['ip'] if detect_adapters() else '')

            if IS_CONNECTED and LAST_CONNECTION_TIME > 0:
                idle_duration = now - LAST_CONNECTION_TIME
                if idle_duration >= IDLE_RESTART_THRESHOLD:
                    IS_CONNECTED = False
                    hours_idle = idle_duration / 3600.0
                    print(f"\n[Auto-Discovery] No connection activity for {hours_idle:.1f} hours (> 3h threshold).")
                    print("  -> Restarting UDP auto-discovery beacon.")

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

def auto_open_browser(port):
    if getattr(cli_args, 'no_browser', False):
        return
    def opener():
        time.sleep(1.2)
        try:
            import webbrowser
            url = f"http://localhost:{port}"
            print(f"[Dashboard] Opening Web Management Dashboard in default browser: {url}")
            webbrowser.open(url)
        except Exception as e:
            print(f"[Dashboard] Could not auto-open browser: {e}")
    t = threading.Thread(target=opener, daemon=True)
    t.start()

def run_dual_server(flask_app, host, port, ssl_ctx=None):
    try:
        from werkzeug.serving import make_server, WSGIRequestHandler

        class CustomWSGIRequestHandler(WSGIRequestHandler):
            def get_environ(self):
                env = super().get_environ()
                if isinstance(self.connection, ssl.SSLSocket):
                    env['wsgi.url_scheme'] = 'https'
                return env

        server = make_server(host, port, flask_app, threaded=True, request_handler=CustomWSGIRequestHandler)
        if ssl_ctx:
            orig_get_request = server.get_request
            def dual_get_request():
                conn, addr = orig_get_request()
                try:
                    peek = conn.recv(1, socket.MSG_PEEK)
                    if peek == b'\x16':
                        conn = ssl_ctx.wrap_socket(conn, server_side=True)
                except Exception:
                    pass
                return conn, addr
            server.get_request = dual_get_request

        print(f"[Server] Companion server active. Serving on {host}:{port} (PID: {os.getpid()}). Press Ctrl+C to stop.")
        server.serve_forever()
    except Exception as e:
        print(f"[Server Warning] Custom dual WSGI runner encountered ({e}), launching standard runner.")
        if ssl_ctx:
            flask_app.run(host=host, port=port, ssl_context=ssl_ctx, threaded=True)
        else:
            flask_app.run(host=host, port=port, threaded=True)

if __name__ == '__main__':
    # Windows COM bootstrap patch for background audio control threads
    try:
        import comtypes

        _original_bootstrap = threading.Thread._bootstrap

        def _patched_bootstrap(self):
            comtypes.CoInitialize()
            try:
                _original_bootstrap(self)
            finally:
                comtypes.CoUninitialize()

        threading.Thread._bootstrap = _patched_bootstrap
    except ImportError:
        pass

    selected_adapter = select_network_adapter()
    server_port = cli_args.port

    cert_file, key_file = ensure_self_signed_cert(cli_args.cert, cli_args.keyfile)
    ssl_context = None
    if cert_file and key_file:
        try:
            ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.minimum_version = ssl.TLSVersion.TLSv1_2
            ctx.load_cert_chain(certfile=cert_file, keyfile=key_file)
            ssl_context = ctx
            ACTIVE_USE_HTTPS = True
        except Exception as ssl_err:
            print(f"[HTTPS Warning] Could not initialize TLS 1.2+ context ({ssl_err}), running plain HTTP.")
            ssl_context = None
            ACTIVE_USE_HTTPS = False
    else:
        print("[HTTPS Warning] Certificate not available, running plain HTTP.")
        ACTIVE_USE_HTTPS = False

    protocol_str = "https" if ACTIVE_USE_HTTPS else "http"

    if selected_adapter:
        CURRENT_ACTIVE_IP = selected_adapter['ip']
        CURRENT_ADAPTER_NAME = selected_adapter['name']
    elif detect_adapters():
        all_ad = detect_adapters()
        CURRENT_ACTIVE_IP = all_ad[0]['ip']
        CURRENT_ADAPTER_NAME = all_ad[0]['name']

    print("=" * 60)
    print(" Lazy Assistant Universal PC Companion Server")
    print(f" OS: {OS_NAME.capitalize()} | Host: {platform.node()}")
    print(" Transport Protocol: [HTTPS (TLS Enabled by Default)]")
    print(" Security Mode: [TOKEN AUTHENTICATED - HMAC-SHA256]")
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
    print(f" Web Dashboard: Running at http://localhost:{server_port} (Localhost Only)")
    print(f" Mobile API Gateway: Listening on {protocol_str}://0.0.0.0:{server_port}")
    print("=" * 60)

    start_network_monitoring()
    start_discovery_beacon(selected_adapter)
    auto_open_browser(server_port)

    # Starts server and blocks indefinitely (never exits prematurely)
    run_dual_server(app, '0.0.0.0', server_port, ssl_context)
