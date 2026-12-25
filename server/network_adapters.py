# Cached cross-platform IPv4 network adapter discovery and ranking (Wi-Fi prioritized, virtual adapters excluded).
import ipaddress
import json
import os
import re
import socket
import threading
import time

from server.config import OS_NAME, _check_output_quiet, cli_args, load_settings, logger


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
        return bool(re.search(r"\b(tun|tap|wg|zt|veth|virbr)\d*\b", name))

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

    def _compute_broadcast_and_prefix(self, ip, mask_or_prefix, default_prefix=24, default_bcast="255.255.255.255"):
        prefix = self._clamp_prefix(default_prefix)
        bcast = default_bcast
        if mask_or_prefix:
            try:
                net = ipaddress.IPv4Network(f"{ip}/{mask_or_prefix}", strict=False)
                prefix = self._clamp_prefix(net.prefixlen, prefix)
                bcast = str(net.broadcast_address)
            except Exception:
                pass
        return bcast, prefix

    def _scan_psutil(self):
        adapters = []
        import psutil

        for iface_name, addrs in psutil.net_if_addrs().items():
            for addr in addrs:
                if addr.family == socket.AF_INET and addr.address != "127.0.0.1":
                    bcast, prefix = self._compute_broadcast_and_prefix(
                        addr.address,
                        addr.netmask,
                        default_bcast=addr.broadcast or "255.255.255.255",
                    )
                    if addr.broadcast:
                        bcast = addr.broadcast
                    adapters.append({
                        "name": iface_name,
                        "ip": addr.address,
                        "broadcast": bcast,
                        "subnet_prefix": prefix,
                    })
        return adapters

    def _scan_windows(self):
        adapters = []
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
                    prefix_in = self._clamp_prefix(item.get("PrefixLength", 24))
                    if ip and ip != "127.0.0.1" and "loopback" not in alias.lower():
                        bcast, prefix = self._compute_broadcast_and_prefix(ip, prefix_in, default_prefix=prefix_in)
                        adapters.append({
                            "name": alias,
                            "ip": ip,
                            "broadcast": bcast,
                            "subnet_prefix": prefix,
                        })
        except Exception as exc:
            logger.debug("[Adapters] Windows PowerShell adapter scan skipped: %s", exc)

        if adapters:
            return adapters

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
                    bcast, prefix = self._compute_broadcast_and_prefix(current_ip, current_mask)
                    adapters.append({
                        "name": current_adapter,
                        "ip": current_ip,
                        "broadcast": bcast,
                        "subnet_prefix": prefix,
                    })
                    current_ip = None
        except Exception as exc:
            logger.debug("[Adapters] Windows ipconfig adapter scan failed: %s", exc)
        return adapters

    def _scan_darwin(self):
        adapters = []
        try:
            out = _check_output_quiet(["ifconfig"], timeout=3.0)
            current_iface = "en0"
            for line in out.splitlines():
                if line and not line.startswith("\t") and not line.startswith(" "):
                    current_iface = line.split(":")[0]
                elif "inet " in line:
                    parts = line.strip().split()
                    if len(parts) < 2:
                        continue
                    ip = parts[1]
                    bcast = (
                        parts[parts.index("broadcast") + 1]
                        if "broadcast" in parts and parts.index("broadcast") + 1 < len(parts)
                        else "255.255.255.255"
                    )
                    mask_str = None
                    if "netmask" in parts and parts.index("netmask") + 1 < len(parts):
                        mask_tok = parts[parts.index("netmask") + 1]
                        try:
                            mask_str = (
                                str(ipaddress.IPv4Address(int(mask_tok, 16)))
                                if mask_tok.startswith("0x")
                                else mask_tok
                            )
                        except Exception:
                            mask_str = None
                    calc_bcast, prefix = self._compute_broadcast_and_prefix(ip, mask_str)
                    if bcast == "255.255.255.255":
                        bcast = calc_bcast
                    if ip != "127.0.0.1":
                        adapters.append({
                            "name": current_iface,
                            "ip": ip,
                            "broadcast": bcast,
                            "subnet_prefix": prefix,
                        })
        except Exception as exc:
            logger.debug("[Adapters] macOS ifconfig adapter scan failed: %s", exc)
        return adapters

    def _scan_linux(self):
        adapters = []
        try:
            out = _check_output_quiet(["ip", "-4", "-o", "addr", "show"], timeout=3.0)
            for line in out.splitlines():
                parts = line.strip().split()
                if len(parts) < 4:
                    continue
                iface, cidr = parts[1], parts[3]
                ip = cidr.split("/")[0]
                prefix_tok = cidr.split("/")[1] if "/" in cidr else "24"
                bcast, prefix = self._compute_broadcast_and_prefix(ip, prefix_tok)
                if "brd" in parts and parts.index("brd") + 1 < len(parts):
                    bcast = parts[parts.index("brd") + 1]
                if iface != "lo" and ip != "127.0.0.1":
                    adapters.append({
                        "name": iface,
                        "ip": ip,
                        "broadcast": bcast,
                        "subnet_prefix": prefix,
                    })
        except Exception as exc:
            logger.debug("[Adapters] Linux ip addr scan failed: %s", exc)
        return adapters

    def _scan_adapters(self):
        try:
            adapters = self._scan_psutil()
            if adapters:
                return self._finalize(adapters)
        except Exception as exc:
            logger.debug("[Adapters] psutil scan unavailable: %s", exc)

        if "windows" in OS_NAME:
            adapters = self._scan_windows()
        elif "darwin" in OS_NAME:
            adapters = self._scan_darwin()
        else:
            adapters = self._scan_linux()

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
            except Exception as exc:
                logger.debug("[Adapters] gethostbyname_ex fallback failed: %s", exc)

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
