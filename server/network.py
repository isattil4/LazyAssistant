# Encrypted UDP auto-reconnect responder, network monitor worker, dual HTTP/HTTPS WSGI server, and adapter/TLS re-exports.
import os
import socket
import ssl
import sys
import threading
import time

from server.config import (
    DISCOVERY_PORT,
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
from server.network_adapters import (  # noqa: F401
    AdapterManager,
    adapter_manager,
    detect_adapters,
    select_network_adapter,
)
from server.network_diagnostics import (  # noqa: F401
    get_cached_network_check,
    reset_network_diagnostics_cache_for_tests,
    run_network_reachability_check,
)
from server.tls_cert import (  # noqa: F401
    TlsCertManager,
    ensure_self_signed_cert,
    get_cert_sha256_fingerprint,
)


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
        except OSError as exc:
            logger.debug("[Launcher] Could not print status banner: %s", exc)
    if not no_browser:
        try:
            import webbrowser

            webbrowser.open(f"http://localhost:{port}")
        except Exception as exc:
            logger.debug("[Launcher] Could not open browser: %s", exc)
    sys.exit(0)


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
                        notify_shift, shifted_from_prev = runtime_state.apply_monitored_adapter(found)
                        if shifted_from_prev:
                            logger.info("[Network Shift] Detected IP change -> %s", new_ip)
                            st["selected_adapter_ip"] = new_ip
                            save_settings(st)
                        if notify_shift:
                            notify_web_subscribers("network_change", {"active_ip": new_ip})
                            run_and_report_network_check(
                                trigger="network_shift",
                                force=True,
                                notify_tray_on_issue=True,
                            )
                except Exception as exc:
                    logger.debug("[Network Monitor] Polling iteration skipped: %s", exc)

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
                runtime_state.set_udp_discovery_listening(False)
                logger.warning(
                    "[Discovery Warning] 'cryptography' library unavailable; encrypted UDP auto-reconnect disabled."
                )
                return

            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            try:
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            except OSError as exc:
                logger.debug("[Discovery] SO_REUSEADDR skipped: %s", exc)

            try:
                sock.bind(("", DISCOVERY_PORT))
            except OSError as e:
                runtime_state.set_udp_discovery_listening(False)
                logger.warning("[Discovery Warning] Could not bind UDP socket to port %s: %s", DISCOVERY_PORT, e)
                try:
                    sock.close()
                except OSError as close_exc:
                    logger.debug("[Discovery] Socket close after bind error failed: %s", close_exc)
                return

            runtime_state.set_udp_discovery_listening(True)
            sock.settimeout(1.0)
            try:
                while not runtime_state.shutdown_event.is_set():
                    try:
                        data, addr = sock.recvfrom(2048)
                    except socket.timeout:
                        continue
                    except OSError as exc:
                        logger.debug("[Discovery] UDP recv failed: %s", exc)
                        if runtime_state.shutdown_event.wait(timeout=0.2):
                            break
                        continue

                    if not data or not addr:
                        continue
                    reply_bytes = NetworkDiscoveryService.handle_encrypted_probe_packet(data, addr[0])
                    if reply_bytes:
                        try:
                            sock.sendto(reply_bytes, addr)
                        except OSError as exc:
                            logger.debug("[Discovery] UDP reply send failed: %s", exc)
            finally:
                runtime_state.set_udp_discovery_listening(False)
                try:
                    sock.close()
                except OSError as exc:
                    logger.debug("[Discovery] UDP socket close failed: %s", exc)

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


def run_and_report_network_check(trigger="startup", force=True, notify_tray_on_issue=True):
    """Execute LAN/firewall diagnostics, log problems, notify tray on error, and push SSE update."""
    adapters = detect_adapters(force=force)
    net = runtime_state.get_network_snapshot()
    active_ip = net.get("active_ip") or (adapters[0]["ip"] if adapters else "")
    server_port, vlc_port = runtime_state.get_port_config()
    result = run_network_reachability_check(
        port=server_port,
        active_ip=active_ip,
        adapters=adapters,
        vlc_port=vlc_port,
        force=force,
        udp_discovery_ok=runtime_state.is_udp_discovery_listening(),
    )
    overall = str(result.get("overall") or "ok").lower()
    summary = result.get("summary") or "Network reachability check finished."
    hints = result.get("hints") or []
    if overall == "error":
        logger.error("[Network Check] (%s) %s", trigger, summary)
        for hint in hints:
            logger.warning("[Network Check] Hint: %s", hint)
        if notify_tray_on_issue:
            try:
                from server.tray import notify_tray

                notify_tray("Network Reachability Issue", summary)
            except Exception as exc:
                logger.debug("[Network Check] Tray notification failed: %s", exc)
    elif overall == "warn":
        logger.warning("[Network Check] (%s) %s", trigger, summary)
        for hint in hints:
            logger.warning("[Network Check] Hint: %s", hint)
    else:
        logger.info("[Network Check] (%s) %s", trigger, summary)

    notify_web_subscribers("network_check", {"overall": overall, "trigger": trigger})
    return result


def start_startup_network_check(timeout_wait_bind=2.5):
    """Run startup reachability & firewall diagnostics in background once WSGI sockets bind."""
    def _worker():
        deadline = time.monotonic() + max(0.0, float(timeout_wait_bind))
        while not runtime_state.shutdown_event.is_set():
            if runtime_state.has_wsgi_server() or time.monotonic() >= deadline:
                break
            if runtime_state.shutdown_event.wait(timeout=0.15):
                return
        if runtime_state.shutdown_event.is_set():
            return
        try:
            run_and_report_network_check(trigger="startup", force=True, notify_tray_on_issue=True)
        except Exception as exc:
            logger.warning("[Network Check] Startup diagnostic failed: %s", exc)

    threading.Thread(target=_worker, daemon=True, name="StartupNetworkCheck").start()


def auto_open_browser(port):
    if getattr(cli_args, "no_browser", False):
        return

    def opener():
        if runtime_state.shutdown_event.wait(timeout=1.2):
            return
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

        TLS_PEEK_TIMEOUT_SEC = 2.0
        TLS_HANDSHAKE_TIMEOUT_SEC = 5.0
        SOCKET_IO_TIMEOUT_SEC = 30.0

        class CustomWSGIRequestHandler(WSGIRequestHandler):
            protocol_version = "HTTP/1.1"
            disable_nagle_algorithm = True
            timeout = SOCKET_IO_TIMEOUT_SEC

            def setup(self):
                super().setup()
                try:
                    self.connection.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                except OSError as exc:
                    logger.debug("[Server] TCP_NODELAY skipped on handler socket: %s", exc)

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
                except OSError as exc:
                    logger.debug("[Server] TCP_NODELAY skipped on accepted socket: %s", exc)
                if self._tls_context is not None:
                    try:
                        active_sock.settimeout(TLS_PEEK_TIMEOUT_SEC)
                        peek = active_sock.recv(1, socket.MSG_PEEK)
                        if peek == b"\x16":
                            active_sock.settimeout(TLS_HANDSHAKE_TIMEOUT_SEC)
                            active_sock = self._tls_context.wrap_socket(active_sock, server_side=True)
                        active_sock.settimeout(SOCKET_IO_TIMEOUT_SEC)
                    except (OSError, ssl.SSLError) as exc:
                        logger.debug("[Server] TLS peek/wrap aborted for %s: %s", client_address, exc)
                        try:
                            active_sock.close()
                        except OSError:
                            pass
                        return
                else:
                    try:
                        active_sock.settimeout(SOCKET_IO_TIMEOUT_SEC)
                    except OSError as exc:
                        logger.debug("[Server] Socket timeout skipped for %s: %s", client_address, exc)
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
