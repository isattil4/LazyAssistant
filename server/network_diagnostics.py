# Cached LAN adapter, port reachability, and OS firewall diagnostics for the PC companion dashboard.
import socket
import threading
import time

from server.config import DISCOVERY_PORT, OS_NAME, _check_output_quiet
from server.network_adapters import detect_adapters

NETWORK_CHECK_CACHE_TTL_SECONDS = 15.0

_check_lock = threading.Lock()
_last_check_result = None
_last_check_ts = 0.0


def _probe_tcp_port(host, port, timeout=0.65):
    try:
        with socket.create_connection((str(host), int(port)), timeout=timeout):
            return True
    except OSError:
        return False


def _detect_windows_network_categories():
    """Return lowercase active Windows network categories (e.g. {'private'}, {'public'})."""
    try:
        out = _check_output_quiet(
            [
                "powershell",
                "-NoProfile",
                "-NonInteractive",
                "-Command",
                "Get-NetConnectionProfile -ErrorAction SilentlyContinue | Select-Object -ExpandProperty NetworkCategory",
            ],
            timeout=2.5,
        )
    except Exception:
        return set()
    if not out:
        return set()
    return {line.strip().lower() for line in out.splitlines() if line.strip()}


def _check_windows_firewall_rule(port):
    """Best-effort check for an enabled Windows Firewall inbound rule covering port or Lazy Assistant."""
    port_str = str(int(port))
    try:
        out = _check_output_quiet(
            [
                "netsh",
                "advfirewall",
                "firewall",
                "show",
                "rule",
                "name=all",
                "dir=in",
            ],
            timeout=3.5,
        )
    except Exception:
        return "unknown", "Could not query Windows Firewall rules."

    if not out:
        return "not_configured", f"No inbound Windows Firewall rule detected for port {port_str}."

    blocks = out.replace("\r\n", "\n").split("\n\n")
    matched_block = False
    matched_allow = False
    allow_profiles = ""
    for block in blocks:
        lower = block.lower()
        name_match = "lazy" in lower or "lazyassistant" in lower
        port_match = f" {port_str}" in lower or f":{port_str}" in lower or f"\t{port_str}" in lower or lower.endswith(port_str)
        has_enabled = False
        has_allow = False
        has_block = False
        has_localport = False
        profiles_val = ""
        for line in block.splitlines():
            ls = line.strip().lower()
            if ls.startswith("enabled:") and "yes" in ls:
                has_enabled = True
            elif ls.startswith("action:") and "allow" in ls:
                has_allow = True
            elif ls.startswith("action:") and "block" in ls:
                has_block = True
            elif ls.startswith("profiles:"):
                profiles_val = ls.split(":", 1)[1].strip()
            elif ls.startswith("localport:"):
                raw_ports = ls.split(":", 1)[1].replace(" ", "")
                ports_list = [p for p in raw_ports.split(",") if p]
                if port_str in ports_list or raw_ports == "any":
                    has_localport = True
        if has_enabled and (name_match or has_localport or (port_match and ("python" in lower or "lazy" in lower))):
            if has_allow:
                matched_allow = True
                allow_profiles = profiles_val
                break
            if has_block:
                matched_block = True

    categories = _detect_windows_network_categories()
    public_only = "public" in categories and "private" not in categories and "domainauthenticated" not in categories

    if matched_allow:
        if public_only and allow_profiles and "public" not in allow_profiles and "any" not in allow_profiles:
            return (
                "not_configured",
                f"Firewall rule for port {port_str} only applies to Private/Domain networks, but this PC's active Wi-Fi/LAN profile is Public.",
            )
        return "allowed", f"Inbound Windows Firewall allow rule active for port {port_str}."
    if matched_block:
        return "blocked", f"A blocking Windows Firewall rule matches port {port_str}."
    if public_only:
        return (
            "not_configured",
            f"Active Windows network is set to Public and no allow rule was found for port {port_str}. Switch the network to Private or allow port {port_str}.",
        )
    return "not_configured", f"No explicit allow rule found for port {port_str} (check Private network firewall)."


def _check_linux_firewall_rule(port):
    port_str = str(int(port))
    try:
        ufw_out = _check_output_quiet(["ufw", "status"], timeout=2.0)
    except Exception:
        ufw_out = ""
    if ufw_out:
        lower = ufw_out.lower()
        if "status: inactive" in lower:
            return "allowed", "UFW firewall is inactive."
        if "status: active" in lower:
            for line in lower.splitlines():
                if port_str in line:
                    if "allow" in line:
                        return "allowed", f"UFW allows inbound port {port_str}."
                    if "deny" in line or "reject" in line:
                        return "blocked", f"UFW blocks inbound port {port_str}."
            return "not_configured", f"UFW is active without an explicit rule for port {port_str}/tcp."

    try:
        fw_state = (_check_output_quiet(["firewall-cmd", "--state"], timeout=2.0) or "").strip().lower()
    except Exception:
        fw_state = ""
    if fw_state == "running":
        try:
            ports_out = _check_output_quiet(["firewall-cmd", "--list-ports"], timeout=2.0) or ""
        except Exception:
            ports_out = ""
        if f"{port_str}/tcp" in ports_out.lower():
            return "allowed", f"firewalld allows inbound port {port_str}/tcp."
        return "not_configured", f"firewalld is active without {port_str}/tcp in allowed ports."

    return "unsupported", "No active ufw or firewalld firewall service detected."


def _check_macos_firewall_rule():
    try:
        out = _check_output_quiet(
            ["/usr/libexec/ApplicationFirewall/socketfilterfw", "--getglobalstate"],
            timeout=2.0,
        )
    except Exception:
        return "unsupported", "Could not query macOS Application Firewall status."
    lower = (out or "").lower()
    if "disabled" in lower:
        return "allowed", "macOS Application Firewall is disabled."
    if "enabled" in lower:
        return "not_configured", "macOS Application Firewall is enabled; allow Lazy Assistant / Python if prompted."
    return "unsupported", "Could not determine macOS Application Firewall status."


def _check_firewall_status(port):
    if "windows" in OS_NAME:
        return _check_windows_firewall_rule(port)
    if "linux" in OS_NAME:
        return _check_linux_firewall_rule(port)
    if "darwin" in OS_NAME:
        return _check_macos_firewall_rule()
    return "unsupported", f"Automatic firewall inspection is not supported on {OS_NAME}."


def run_network_reachability_check(port, active_ip="", adapters=None, vlc_port=None, force=False, udp_discovery_ok=None):
    """Run and cache LAN adapter, companion TCP/UDP listeners, VLC HTTP bridge, and firewall checks."""
    global _last_check_result, _last_check_ts
    now_mono = time.monotonic()
    with _check_lock:
        if not force and _last_check_result is not None and (now_mono - _last_check_ts) < NETWORK_CHECK_CACHE_TTL_SECONDS:
            return dict(_last_check_result)

    adapter_list = list(adapters) if adapters is not None else detect_adapters(force=force)
    clean_ip = str(active_ip or "").strip()
    matched_adapter = next((ad for ad in adapter_list if ad.get("ip") == clean_ip), None)
    adapter_ok = bool(
        clean_ip
        and not clean_ip.startswith("127.")
        and not clean_ip.startswith("169.254.")
        and matched_adapter is not None
    )

    probe_host = clean_ip if adapter_ok else "127.0.0.1"
    server_port_ok = _probe_tcp_port(probe_host, port)
    if not server_port_ok and probe_host != "127.0.0.1":
        server_port_ok = _probe_tcp_port("127.0.0.1", port)

    vlc_port_ok = _probe_tcp_port("127.0.0.1", vlc_port) if vlc_port else None
    fw_status, fw_detail = _check_firewall_status(port)

    hints = []
    if not adapter_ok:
        if not adapter_list:
            hints.append("No active physical Wi-Fi or Ethernet interface detected.")
        elif clean_ip.startswith("169.254."):
            hints.append("Current interface has a link-local 169.254.x.x IP; check router DHCP.")
        else:
            hints.append("Selected interface IP does not match any active physical adapter.")
    if not server_port_ok:
        hints.append(f"Companion port {port} did not accept a local TCP probe.")
    if udp_discovery_ok is False:
        hints.append(
            f"UDP discovery beacon on port {DISCOVERY_PORT} is not bound; paired phones may need manual reconnect if your PC IP changes."
        )
    if fw_status == "blocked":
        hints.append(fw_detail or f"OS Firewall appears to block inbound connections on port {port}.")
    elif fw_status == "not_configured":
        hints.append(
            fw_detail
            or f"Allow inbound TCP port {port} (and UDP {DISCOVERY_PORT} for auto-reconnect) if phones cannot connect."
        )

    if not adapter_ok or not server_port_ok or fw_status == "blocked":
        overall = "error"
        summary = hints[0] if hints else "LAN reachability issue detected."
    elif fw_status == "not_configured" or udp_discovery_ok is False:
        overall = "warn"
        if udp_discovery_ok is False and fw_status != "not_configured":
            summary = f"Endpoint {clean_ip or 'localhost'}:{port} reachable; UDP discovery port {DISCOVERY_PORT} inactive."
        else:
            summary = f"Endpoint {clean_ip or 'localhost'}:{port} reachable; firewall allow rule not confirmed."
    else:
        overall = "ok"
        summary = f"LAN endpoint {clean_ip or '127.0.0.1'}:{port} is reachable and ready for mobile pairing."

    result = {
        "checked_at": time.time(),
        "overall": overall,
        "summary": summary,
        "active_ip": clean_ip,
        "port": int(port),
        "udp_discovery_port": int(DISCOVERY_PORT),
        "udp_discovery_ok": udp_discovery_ok,
        "adapter_ok": adapter_ok,
        "adapter_name": (matched_adapter or {}).get("name", ""),
        "server_port_ok": server_port_ok,
        "vlc_port_ok": vlc_port_ok,
        "firewall_status": fw_status,
        "firewall_detail": fw_detail,
        "hints": hints,
    }
    with _check_lock:
        _last_check_result = result
        _last_check_ts = time.monotonic()
    return dict(result)


def get_cached_network_check():
    with _check_lock:
        return dict(_last_check_result) if _last_check_result is not None else None


def reset_network_diagnostics_cache_for_tests():
    global _last_check_result, _last_check_ts
    with _check_lock:
        _last_check_result = None
        _last_check_ts = 0.0
