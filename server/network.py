# Network adapter detection, self-signed TLS certificate management, encrypted UDP auto-reconnect responder, and dual HTTP/HTTPS WSGI server.
import datetime
import ipaddress
import json
import os
import re
import socket
import ssl
import sys
import threading
import time

from server.config import (
    CERT_FILE,
    CERT_RENEW_BEFORE_DAYS,
    DISCOVERY_PORT,
    HOST_NAME,
    KEY_FILE,
    OS_NAME,
    USER_DATA_DIR,
    _check_output_quiet,
    _run_cmd_quiet,
    cli_args,
    get_clients_revision,
    get_clients_snapshot,
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_settings,
)
from server.discovery_crypto import (
    DiscoveryLookupCache,
    DiscoveryRateLimiter,
    DiscoveryReplayCache,
    decrypt_and_verify_probe,
    encrypt_reply,
    is_discovery_crypto_available,
)


def parse_port_from_argv(default_port=5000):
    port = default_port
    try:
        for idx, arg in enumerate(sys.argv):
            if arg in ("--port", "-p") and idx + 1 < len(sys.argv):
                port = int(sys.argv[idx + 1])
                break
            if arg.startswith("--port="):
                port = int(arg.split("=", 1)[1])
                break
        else:
            port = int(os.environ.get("LAZY_ASSISTANT_PORT", os.environ.get("LAZYASS_PORT", str(default_port))))
    except Exception:
        port = default_port
    return max(1, min(65535, port))


def open_dashboard_and_exit(port, reason=None, no_browser=None):
    if no_browser is None:
        no_browser = "--no-browser" in sys.argv
    msg = reason or f"Lazy Assistant Companion Server is already active on port {port}."
    if sys.stdout is not None:
        try:
            print("=" * 60)
            print(f" [Launcher] {msg}")
            print(f" [Launcher] Opening management dashboard at http://localhost:{port} and exiting.")
            print("=" * 60)
        except Exception:
            pass
    if not no_browser:
        try:
            import webbrowser

            webbrowser.open(f"http://localhost:{port}")
        except Exception:
            pass
    sys.exit(0)


def check_already_running_early():
    """Detect before heavy imports if an instance is already listening on the configured port."""
    port = parse_port_from_argv(5000)
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.settimeout(0.5)
            if s.connect_ex(("127.0.0.1", port)) == 0:
                open_dashboard_and_exit(
                    port,
                    reason=f"Lazy Assistant Companion Server is already active on port {port}.",
                )
    except SystemExit:
        raise
    except Exception:
        pass


# =============================================================================
# Network Adapter Discovery (Cached + shell=False)
# =============================================================================

class AdapterManager:
    """Detects and ranks IPv4 network adapters with a short TTL cache."""

    def __init__(self, ttl_seconds=8.0):
        self.ttl_seconds = ttl_seconds
        self._lock = threading.Lock()
        self._cache = []
        self._last_scan = 0.0

    @staticmethod
    def _is_wifi_name(name_lower):
        if any(k in name_lower for k in ("wi-fi", "wifi", "wireless", "wlan", "802.11", "airport")):
            return True
        return name_lower.startswith(("wl", "wlan", "wlp", "wlo", "wlx"))

    @staticmethod
    def _is_virtual_adapter(ad):
        name = (ad.get("name") or "").lower()
        virtual_keywords = (
            "vethernet",
            "hyper-v",
            "virtual",
            "vmware",
            "vmnet",
            "vbox",
            "wsl",
            "loopback",
            "pseudo",
            "teredo",
            "isatap",
            "docker",
            "tailscale",
            "zerotier",
            "wireguard",
            "openvpn",
            "nordlynx",
            "protonvpn",
            "mullvad",
            "cloudflare",
            "warp",
            "anyconnect",
            "pangp",
            "globalprotect",
            "fortinet",
            "hamachi",
            "radmin",
            "softether",
            "bluetooth",
            "npcap",
            "wi-fi direct",
            "hosted network",
            "wintun",
            "tap-windows",
            "tun-windows",
            "tunnel",
            "virbr",
            "br-",
            "veth",
            "utun",
        )
        if any(v in name for v in virtual_keywords):
            return True
        if name.startswith(("local area connection*", "tun", "tap", "wg", "zt", "awdl", "llw", "feth")):
            return True
        if re.search(r"\b(tun|tap|wg|zt|veth|virbr)\d*\b", name):
            return True
        return False

    @classmethod
    def _adapter_rank(cls, ad):
        name = ad["name"].lower()
        ip = ad["ip"]
        score = 100

        if cls._is_virtual_adapter(ad):
            score -= 120
        elif cls._is_wifi_name(name):
            score += 100
        elif "ethernet" in name or re.search(r"\blan\b", name) or name.startswith(("eth", "enp", "eno", "ens", "en")):
            score += 25

        if ip.startswith("169.254."):
            score -= 150
        elif ip.startswith("192.168."):
            score += 15
        elif ip.startswith("10.") or re.match(r"^172\.(1[6-9]|2\d|3[0-1])\.", ip):
            score += 10
        return -score

    @staticmethod
    def _clamp_prefix(value, default=24):
        try:
            prefix = int(value)
            return prefix if 1 <= prefix <= 32 else default
        except (TypeError, ValueError):
            return default

    def _scan_adapters(self):
        adapters = []
        try:
            import psutil

            for iface_name, addrs in psutil.net_if_addrs().items():
                for addr in addrs:
                    if addr.family == socket.AF_INET and addr.address != "127.0.0.1":
                        bcast = addr.broadcast
                        prefix = 24
                        if addr.netmask:
                            try:
                                net = ipaddress.IPv4Network(f"{addr.address}/{addr.netmask}", strict=False)
                                prefix = self._clamp_prefix(net.prefixlen)
                                if not bcast:
                                    bcast = str(net.broadcast_address)
                            except Exception:
                                pass
                        adapters.append({
                            "name": iface_name,
                            "ip": addr.address,
                            "broadcast": bcast or "255.255.255.255",
                            "subnet_prefix": prefix,
                        })
            if adapters:
                return self._finalize(adapters)
        except Exception:
            pass

        if "windows" in OS_NAME:
            try:
                raw = _check_output_quiet(
                    [
                        "powershell",
                        "-NoProfile",
                        "-NonInteractive",
                        "-Command",
                        "Get-NetIPAddress -AddressFamily IPv4 | Select-Object -Property InterfaceAlias, IPAddress, PrefixLength | ConvertTo-Json",
                    ],
                    timeout=3.0,
                ).strip()
                if raw:
                    items = json.loads(raw)
                    if isinstance(items, dict):
                        items = [items]
                    for item in items:
                        ip = item.get("IPAddress")
                        alias = item.get("InterfaceAlias", "Adapter")
                        prefix = self._clamp_prefix(item.get("PrefixLength", 24))
                        if ip and ip != "127.0.0.1" and "loopback" not in alias.lower():
                            try:
                                net = ipaddress.IPv4Network(f"{ip}/{prefix}", strict=False)
                                bcast = str(net.broadcast_address)
                                prefix = self._clamp_prefix(net.prefixlen, prefix)
                            except Exception:
                                bcast = "255.255.255.255"
                            adapters.append({
                                "name": alias,
                                "ip": ip,
                                "broadcast": bcast,
                                "subnet_prefix": prefix,
                            })
            except Exception:
                pass

            if not adapters:
                try:
                    out = _check_output_quiet(["ipconfig", "/all"], timeout=3.0)
                    current_adapter = "Ethernet/Wi-Fi"
                    current_ip = None
                    current_mask = "255.255.255.0"
                    for line in out.splitlines():
                        line_s = line.strip()
                        if line and not line.startswith(" ") and ":" in line:
                            current_adapter = line.split(":")[0].strip()
                            current_ip = None
                        elif "IPv4 Address" in line_s or "IP Address" in line_s:
                            m = re.search(r"(\d+\.\d+\.\d+\.\d+)", line_s)
                            if m:
                                current_ip = m.group(1)
                        elif "Subnet Mask" in line_s:
                            m = re.search(r"(\d+\.\d+\.\d+\.\d+)", line_s)
                            if m:
                                current_mask = m.group(1)
                        if current_ip and current_ip != "127.0.0.1":
                            prefix = 24
                            try:
                                net = ipaddress.IPv4Network(f"{current_ip}/{current_mask}", strict=False)
                                bcast = str(net.broadcast_address)
                                prefix = self._clamp_prefix(net.prefixlen)
                            except Exception:
                                bcast = "255.255.255.255"
                            adapters.append({
                                "name": current_adapter,
                                "ip": current_ip,
                                "broadcast": bcast,
                                "subnet_prefix": prefix,
                            })
                            current_ip = None
                except Exception:
                    pass

        elif "darwin" in OS_NAME:
            try:
                out = _check_output_quiet(["ifconfig"], timeout=3.0)
                current_iface = "en0"
                for line in out.splitlines():
                    if line and not line.startswith("\t") and not line.startswith(" "):
                        current_iface = line.split(":")[0]
                    elif "inet " in line:
                        parts = line.strip().split()
                        if len(parts) >= 2:
                            ip = parts[1]
                            bcast = "255.255.255.255"
                            if "broadcast" in parts and parts.index("broadcast") + 1 < len(parts):
                                bcast = parts[parts.index("broadcast") + 1]
                            prefix = 24
                            if "netmask" in parts and parts.index("netmask") + 1 < len(parts):
                                mask_tok = parts[parts.index("netmask") + 1]
                                try:
                                    mask_str = (
                                        str(ipaddress.IPv4Address(int(mask_tok, 16)))
                                        if mask_tok.startswith("0x")
                                        else mask_tok
                                    )
                                    net = ipaddress.IPv4Network(f"{ip}/{mask_str}", strict=False)
                                    prefix = self._clamp_prefix(net.prefixlen)
                                    if bcast == "255.255.255.255":
                                        bcast = str(net.broadcast_address)
                                except Exception:
                                    pass
                            if ip != "127.0.0.1":
                                adapters.append({
                                    "name": current_iface,
                                    "ip": ip,
                                    "broadcast": bcast,
                                    "subnet_prefix": prefix,
                                })
            except Exception:
                pass

        else:
            try:
                out = _check_output_quiet(["ip", "-4", "-o", "addr", "show"], timeout=3.0)
                for line in out.splitlines():
                    parts = line.strip().split()
                    if len(parts) >= 4:
                        iface = parts[1]
                        cidr = parts[3]
                        ip = cidr.split("/")[0]
                        prefix = 24
                        bcast = "255.255.255.255"
                        try:
                            net = ipaddress.IPv4Network(cidr, strict=False)
                            prefix = self._clamp_prefix(net.prefixlen)
                            bcast = str(net.broadcast_address)
                        except Exception:
                            pass
                        if "brd" in parts and parts.index("brd") + 1 < len(parts):
                            bcast = parts[parts.index("brd") + 1]
                        if iface != "lo" and ip != "127.0.0.1":
                            adapters.append({
                                "name": iface,
                                "ip": ip,
                                "broadcast": bcast,
                                "subnet_prefix": prefix,
                            })
            except Exception:
                pass

        if not adapters:
            try:
                host_ips = socket.gethostbyname_ex(socket.gethostname())[2]
                for i, ip in enumerate(host_ips):
                    if ip != "127.0.0.1":
                        adapters.append({
                            "name": f"Interface {i + 1}",
                            "ip": ip,
                            "broadcast": "255.255.255.255",
                            "subnet_prefix": 24,
                        })
            except Exception:
                pass

        return self._finalize(adapters)

    def _finalize(self, adapters):
        seen_ips = set()
        filtered = []
        for ad in adapters:
            if ad["ip"] in seen_ips:
                continue
            seen_ips.add(ad["ip"])
            if not self._is_virtual_adapter(ad):
                normalized = dict(ad)
                normalized["subnet_prefix"] = self._clamp_prefix(ad.get("subnet_prefix", 24))
                filtered.append(normalized)
        filtered.sort(key=self._adapter_rank)
        return filtered

    def get_adapters(self, force=False):
        with self._lock:
            now = time.monotonic()
            if not force and self._cache and (now - self._last_scan) < self.ttl_seconds:
                return [dict(ad) for ad in self._cache]
            scanned = self._scan_adapters()
            self._cache = scanned
            self._last_scan = now
            return [dict(ad) for ad in scanned]


adapter_manager = AdapterManager(ttl_seconds=8.0)


def detect_adapters(force=False):
    return adapter_manager.get_adapters(force=force)


def select_network_adapter():
    adapters = detect_adapters(force=True)
    st = load_settings()
    saved_ip = st.get("selected_adapter_ip", "")
    if saved_ip:
        for ad in adapters:
            if ad["ip"] == saved_ip:
                return ad
    cli_ad = (
        cli_args.adapter
        or os.environ.get("LAZY_ASSISTANT_BROADCAST_ADAPTER", os.environ.get("LAZYASS_BROADCAST_ADAPTER", ""))
    ).strip()
    if cli_ad:
        for ad in adapters:
            if cli_ad.lower() in ad["name"].lower() or cli_ad == ad["ip"]:
                return ad
    return adapters[0] if adapters else None


# =============================================================================
# Self-Signed TLS Certificate Manager (with Expiry Renewal)
# =============================================================================

class TlsCertManager:
    """Manages self-signed TLS SAN certificate generation and expiration renewal."""

    @staticmethod
    def _resolve_paths(cert_path=None, key_path=None):
        resolved_cert = CERT_FILE if (not cert_path or cert_path == "cert.pem") else cert_path
        resolved_key = KEY_FILE if (not key_path or key_path == "key.pem") else key_path
        return resolved_cert, resolved_key

    @staticmethod
    def _is_cert_valid(cert_path):
        try:
            from cryptography import x509

            with open(cert_path, "rb") as f:
                cert = x509.load_pem_x509_certificate(f.read())
            now = datetime.datetime.now(datetime.timezone.utc)
            not_after = getattr(cert, "not_valid_after_utc", None)
            if not_after is None:
                not_after = cert.not_valid_after.replace(tzinfo=datetime.timezone.utc)
            remaining = not_after - now
            if remaining < datetime.timedelta(days=CERT_RENEW_BEFORE_DAYS):
                logger.info("[HTTPS] Existing certificate expired or expiring soon; regenerating.")
                return False
            return True
        except ImportError:
            return os.path.getsize(cert_path) > 0
        except Exception as e:
            logger.warning("[HTTPS] Could not validate existing cert.pem (%s); regenerating.", e)
            return False

    @classmethod
    def get_cert_sha256_fingerprint(cls, cert_path=None):
        """Return lowercase SHA-256 hex digest of the DER-encoded server certificate, or empty string."""
        resolved_cert, _ = cls._resolve_paths(cert_path, None)
        if not resolved_cert or not os.path.isfile(resolved_cert):
            return ""
        try:
            with open(resolved_cert, "r", encoding="utf-8") as f:
                pem_text = f.read()
            der_bytes = ssl.PEM_cert_to_DER_cert(pem_text)
            import hashlib

            return hashlib.sha256(der_bytes).hexdigest().lower()
        except Exception:
            try:
                from cryptography import x509
                from cryptography.hazmat.primitives import hashes, serialization

                with open(resolved_cert, "rb") as f:
                    cert = x509.load_pem_x509_certificate(f.read())
                return cert.fingerprint(hashes.SHA256()).hex().lower()
            except Exception:
                return ""

    @classmethod
    def ensure_self_signed_cert(cls, cert_path=None, key_path=None):
        cert_path, key_path = cls._resolve_paths(cert_path, key_path)
        if os.path.exists(cert_path) and os.path.exists(key_path) and cls._is_cert_valid(cert_path):
            return cert_path, key_path

        for path in (cert_path, key_path):
            parent = os.path.dirname(path)
            if parent:
                os.makedirs(parent, exist_ok=True)

        logger.info("[HTTPS] Creating self-signed TLS certificate (%s, %s)...", cert_path, key_path)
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
                a_ip = ad.get("ip")
                if a_ip:
                    seen_ips.add(a_ip)
        except Exception:
            pass
        try:
            local_ip = socket.gethostbyname(socket.gethostname())
            if local_ip:
                seen_ips.add(local_ip)
        except Exception:
            pass

        try:
            from cryptography import x509
            from cryptography.hazmat.primitives import hashes, serialization
            from cryptography.hazmat.primitives.asymmetric import ec, rsa
            from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

            try:
                key = ec.generate_private_key(ec.SECP256R1())
                is_rsa = False
            except Exception:
                key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
                is_rsa = True
            subject = issuer = x509.Name(
                [
                    x509.NameAttribute(NameOID.COUNTRY_NAME, "US"),
                    x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Lazy Assistant"),
                    x509.NameAttribute(NameOID.COMMON_NAME, "LazyAssistant"),
                ]
            )
            san_list = [x509.DNSName(d) for d in san_dns]
            for ip in seen_ips:
                try:
                    san_list.append(x509.IPAddress(ipaddress.IPv4Address(ip)))
                except Exception:
                    pass

            now = datetime.datetime.now(datetime.timezone.utc)
            cert = (
                x509.CertificateBuilder()
                .subject_name(subject)
                .issuer_name(issuer)
                .public_key(key.public_key())
                .serial_number(x509.random_serial_number())
                .not_valid_before(now - datetime.timedelta(days=1))
                .not_valid_after(now + datetime.timedelta(days=365))
                .add_extension(x509.BasicConstraints(ca=True, path_length=None), critical=True)
                .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
                .add_extension(
                    x509.KeyUsage(
                        digital_signature=True,
                        key_encipherment=is_rsa,
                        key_cert_sign=True,
                        content_commitment=False,
                        data_encipherment=False,
                        key_agreement=False,
                        crl_sign=False,
                        encipher_only=False,
                        decipher_only=False,
                    ),
                    critical=True,
                )
                .add_extension(x509.SubjectAlternativeName(san_list), critical=False)
                .sign(key, hashes.SHA256())
            )

            key_format = (
                serialization.PrivateFormat.TraditionalOpenSSL
                if is_rsa
                else serialization.PrivateFormat.PKCS8
            )
            key_bytes = key.private_bytes(
                encoding=serialization.Encoding.PEM,
                format=key_format,
                encryption_algorithm=serialization.NoEncryption(),
            )
            fd = os.open(key_path, os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "wb") as f:
                f.write(key_bytes)
            with open(cert_path, "wb") as f:
                f.write(cert.public_bytes(serialization.Encoding.PEM))
            logger.info("[HTTPS] Self-signed certificate created successfully: %s", cert_path)
            return cert_path, key_path
        except Exception as e:
            try:
                san_entries = [f"DNS:{d}" for d in san_dns] + [f"IP:{ip}" for ip in seen_ips]
                cmd = [
                    "openssl",
                    "req",
                    "-x509",
                    "-newkey",
                    "rsa:2048",
                    "-nodes",
                    "-out",
                    cert_path,
                    "-keyout",
                    key_path,
                    "-days",
                    "365",
                    "-subj",
                    "/CN=LazyAssistant",
                    "-addext",
                    f"subjectAltName={','.join(san_entries)}",
                ]
                _run_cmd_quiet(cmd, timeout=10.0)
                if os.name == "posix":
                    try:
                        os.chmod(key_path, 0o600)
                    except Exception:
                        pass
                logger.info("[HTTPS] OpenSSL CLI generated certificate successfully: %s", cert_path)
                return cert_path, key_path
            except Exception as sub_err:
                logger.warning("[HTTPS Warning] Could not auto-generate certificate (%s / %s).", e, sub_err)
                return None, None


def ensure_self_signed_cert(cert_path=None, key_path=None):
    return TlsCertManager.ensure_self_signed_cert(cert_path, key_path)


def get_cert_sha256_fingerprint(cert_path=None):
    return TlsCertManager.get_cert_sha256_fingerprint(cert_path)


# =============================================================================
# Network Discovery Service (Monitor Worker & UDP Auto-Discovery Beacon)
# =============================================================================

class NetworkDiscoveryService:
    """Keeps active network interface current and runs the silent encrypted UDP rebind responder."""

    _lookup_cache = DiscoveryLookupCache()
    _replay_cache = DiscoveryReplayCache()
    _rate_limiter = DiscoveryRateLimiter()

    @staticmethod
    def start_network_monitoring():
        def monitor_worker():
            while not runtime_state.shutdown_event.wait(timeout=8.0):
                try:
                    # Uses AdapterManager cache when fresh instead of spawning subprocesses every 4s
                    adapters = detect_adapters(force=False)
                    if not adapters:
                        continue
                    st = load_settings()
                    sel_ip = st.get("selected_adapter_ip", "")
                    net = runtime_state.get_network_snapshot()

                    found = None
                    if sel_ip:
                        found = next((ad for ad in adapters if ad["ip"] == sel_ip), None)
                    if not found and net["adapter_name"]:
                        found = next((ad for ad in adapters if ad["name"] == net["adapter_name"]), None)
                    if not found:
                        found = adapters[0]

                    if found:
                        new_ip = found["ip"]
                        notify_shift = False
                        with runtime_state._lock:
                            prev_ip = runtime_state.current_active_ip
                            if prev_ip and new_ip != prev_ip:
                                runtime_state.ip_changed = True
                                runtime_state.new_detected_ip = new_ip
                                runtime_state.set_adapter(found)
                                logger.info("[Network Shift] Detected IP change: %s -> %s", prev_ip, new_ip)
                                st["selected_adapter_ip"] = new_ip
                                save_settings(st)
                                notify_shift = True
                            elif not prev_ip:
                                runtime_state.set_adapter(found)
                                notify_shift = True
                        if notify_shift:
                            notify_web_subscribers("network_change", {"active_ip": new_ip})
                except Exception:
                    pass

        threading.Thread(target=monitor_worker, daemon=True).start()

    @staticmethod
    def _current_subnet_prefix():
        net = runtime_state.get_network_snapshot()
        ad = net["selected_adapter"]
        if ad and ad.get("subnet_prefix"):
            return AdapterManager._clamp_prefix(ad.get("subnet_prefix", 24))
        cached_ads = detect_adapters()
        adapter_ip = net["active_ip"] or (cached_ads[0]["ip"] if cached_ads else "")
        matched_ad = next((c for c in cached_ads if c.get("ip") == adapter_ip), None)
        return AdapterManager._clamp_prefix(
            (matched_ad or (cached_ads[0] if cached_ads else {})).get("subnet_prefix", 24)
        )

    @classmethod
    def handle_encrypted_probe_packet(
        cls,
        data,
        sender_ip,
        now=None,
        lookup_cache=None,
        replay_cache=None,
        rate_limiter=None,
    ):
        """
        Validate an incoming UDP datagram against paired device keys in O(1) and return
        an AES-256-GCM encrypted unicast reply packet, or None to silently drop.
        """
        if not is_discovery_crypto_available():
            return None
        limiter = rate_limiter or cls._rate_limiter
        if not limiter.allow(sender_ip, now=now):
            return None

        lcache = lookup_cache or cls._lookup_cache
        rcache = replay_cache or cls._replay_cache
        lookup_index = lcache.get_index(get_clients_snapshot(), get_clients_revision(), now=now)
        verified = decrypt_and_verify_probe(data, lookup_index, replay_cache=rcache, now=now)
        if verified is None:
            return None

        _dev_id, key_bytes, lookup_id, probe_nonce = verified
        identity = runtime_state.get_discovery_identity()
        subnet_prefix = cls._current_subnet_prefix()
        return encrypt_reply(
            key_bytes=key_bytes,
            lookup_id=lookup_id,
            probe_nonce=probe_nonce,
            server_id=identity["server_id"],
            port=identity["port"],
            use_https=identity["use_https"],
            subnet_prefix=subnet_prefix,
        )

    @staticmethod
    def start_discovery_beacon(initial_adapter=None):
        """Start silent UDP port 5001 listener for paired encrypted auto-reconnect probes."""
        def responder_worker():
            if not is_discovery_crypto_available():
                logger.warning(
                    "[Discovery Warning] 'cryptography' library unavailable; encrypted UDP auto-reconnect disabled."
                )
                return

            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            try:
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            except Exception:
                pass

            try:
                sock.bind(("", DISCOVERY_PORT))
            except Exception as e:
                logger.warning("[Discovery Warning] Could not bind UDP socket to port %s: %s", DISCOVERY_PORT, e)
                try:
                    sock.close()
                except Exception:
                    pass
                return

            sock.settimeout(1.0)
            try:
                while not runtime_state.shutdown_event.is_set():
                    try:
                        data, addr = sock.recvfrom(2048)
                    except socket.timeout:
                        continue
                    except Exception:
                        time.sleep(0.2)
                        continue

                    if not data or not addr:
                        continue
                    reply_bytes = NetworkDiscoveryService.handle_encrypted_probe_packet(data, addr[0])
                    if reply_bytes:
                        try:
                            sock.sendto(reply_bytes, addr)
                        except Exception:
                            pass
            finally:
                try:
                    sock.close()
                except Exception:
                    pass

        threading.Thread(target=responder_worker, daemon=True).start()
        target_desc = (
            f"{initial_adapter['name']} ({initial_adapter['ip']})"
            if initial_adapter
            else "All Interfaces"
        )
        logger.info(
            "[Discovery] Silent encrypted UDP auto-reconnect responder active on port %s [%s]",
            DISCOVERY_PORT,
            target_desc,
        )


# =============================================================================
# Dual HTTP/HTTPS WSGI Server (Worker-Thread TLS Peek)
# =============================================================================

def auto_open_browser(port):
    if getattr(cli_args, "no_browser", False):
        return

    def opener():
        time.sleep(1.2)
        try:
            import webbrowser

            url = f"http://localhost:{port}"
            logger.info("[Dashboard] Opening Web Management Dashboard: %s", url)
            webbrowser.open(url)
        except Exception as e:
            logger.warning("[Dashboard] Could not auto-open browser: %s", e)

    threading.Thread(target=opener, daemon=True).start()


def run_dual_server(flask_app, host, port, ssl_ctx=None):
    try:
        from werkzeug.serving import ThreadedWSGIServer, WSGIRequestHandler

        class CustomWSGIRequestHandler(WSGIRequestHandler):
            protocol_version = "HTTP/1.1"
            disable_nagle_algorithm = True

            def setup(self):
                super().setup()
                try:
                    self.connection.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                except Exception:
                    pass

            def log_request(self, code="-", size="-"):
                path = getattr(self, "path", "") or ""
                if str(code) == "200" and path.startswith(("/status", "/vlc/status", "/audio/status")):
                    return
                super().log_request(code, size)

            def _apply_tls_environ(self, env):
                sock = getattr(self, "connection", None) or getattr(self, "request", None)
                is_tls = isinstance(sock, ssl.SSLSocket) or callable(getattr(sock, "cipher", None))
                if is_tls:
                    env["wsgi.url_scheme"] = "https"
                env["LAZYASS_TLS"] = "1" if is_tls else "0"
                env["LAZYASS_TLS_REQUIRED"] = (
                    "1" if getattr(self.server, "_tls_context", None) is not None else "0"
                )
                return env

            def make_environ(self):
                return self._apply_tls_environ(super().make_environ())

            def get_environ(self):
                return self._apply_tls_environ(super().get_environ())

        class DualProtocolWSGIServer(ThreadedWSGIServer):
            allow_reuse_address = True
            daemon_threads = True
            request_queue_size = 64

            def __init__(self, server_address, app_arg, tls_context=None):
                self._tls_context = tls_context
                super().__init__(
                    server_address[0],
                    server_address[1],
                    app_arg,
                    handler=CustomWSGIRequestHandler,
                )

            def process_request_thread(self, client_socket, client_address):
                active_sock = client_socket
                try:
                    active_sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                except Exception:
                    pass
                if self._tls_context is not None:
                    try:
                        active_sock.settimeout(2.0)
                        peek = active_sock.recv(1, socket.MSG_PEEK)
                        active_sock.settimeout(None)
                        if peek == b"\x16":
                            active_sock = self._tls_context.wrap_socket(active_sock, server_side=True)
                    except Exception:
                        try:
                            active_sock.close()
                        except Exception:
                            pass
                        return
                super().process_request_thread(active_sock, client_address)

        server = DualProtocolWSGIServer((host, port), flask_app, tls_context=ssl_ctx)
        runtime_state.set_wsgi_server(server)
        runtime_state.set_tls_serving(ssl_ctx is not None)
        logger.info("[Server] Companion server active on %s:%s (PID: %s). Press Ctrl+C to stop.", host, port, os.getpid())
        try:
            server.serve_forever()
        finally:
            runtime_state.set_tls_serving(False)
            runtime_state.set_wsgi_server(None)
    except OSError as e:
        if getattr(e, "errno", None) in (98, 10048) or "address already in use" in str(e).lower():
            open_dashboard_and_exit(port, reason=f"Port {port} is already in use by another running instance.")
        raise
    except Exception as e:
        logger.warning("[Server Warning] Dual WSGI server fallback (%s); launching standard runner.", e)
        runtime_state.set_tls_serving(ssl_ctx is not None)
        try:
            if ssl_ctx:
                flask_app.run(host=host, port=port, ssl_context=ssl_ctx, threaded=True)
            else:
                flask_app.run(host=host, port=port, threaded=True)
        except OSError as e2:
            if getattr(e2, "errno", None) in (98, 10048) or "address already in use" in str(e2).lower():
                open_dashboard_and_exit(port, reason=f"Port {port} is already in use by another running instance.")
            raise
        finally:
            runtime_state.set_tls_serving(False)
