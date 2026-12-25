# VLC HTTP connection pooling, target resolution, TCP_NODELAY tuning, and request helpers.
import base64
import http.client
import json
import queue
import socket
import sys
import threading
import urllib.parse

from server.config import logger, runtime_state

_VLC_POOL_LOCK = threading.Lock()
_VLC_CONN_POOLS = {}
_VLC_POOL_MAX_PER_PORT = 4


def _resolve_vlc_target(port=None, password=None):
    default_port, default_pass = runtime_state.get_vlc_config()
    raw_port = port if port is not None else default_port
    try:
        vlc_port = max(1, min(65535, int(raw_port)))
    except (TypeError, ValueError) as exc:
        logger.debug("[VLC Pool] Invalid port %r; using default: %s", raw_port, exc)
        vlc_port = default_port or 8080
    vlc_pass = str(password) if password is not None else default_pass
    return vlc_port, str(vlc_pass or "")


def _build_vlc_headers(vlc_pass):
    headers = {"Connection": "keep-alive"}
    if vlc_pass:
        auth_bytes = f":{vlc_pass}".encode("utf-8")
        headers["Authorization"] = f"Basic {base64.b64encode(auth_bytes).decode('ascii')}"
    return headers


def _build_vlc_query(params):
    if not params:
        return ""
    filtered = {k: v for k, v in params.items() if k not in ("vlc_port", "vlc_password")}
    return ("?" + urllib.parse.urlencode(filtered, doseq=True, quote_via=urllib.parse.quote)) if filtered else ""


def _set_tcp_nodelay(conn):
    sock = getattr(conn, "sock", None)
    if sock is not None:
        try:
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        except OSError as exc:
            logger.debug("[VLC Pool] Failed setting TCP_NODELAY: %s", exc)


def _borrow_vlc_conn(vlc_port):
    port_key = int(vlc_port)
    with _VLC_POOL_LOCK:
        q = _VLC_CONN_POOLS.get(port_key)
        if q is not None:
            try:
                return q.get_nowait()
            except queue.Empty:
                pass
    return http.client.HTTPConnection("127.0.0.1", port_key, timeout=3.5)


def _return_vlc_conn(vlc_port, conn):
    port_key = int(vlc_port)
    with _VLC_POOL_LOCK:
        q = _VLC_CONN_POOLS.get(port_key)
        if q is None:
            q = queue.LifoQueue(maxsize=_VLC_POOL_MAX_PER_PORT)
            _VLC_CONN_POOLS[port_key] = q
        try:
            q.put_nowait(conn)
            return
        except queue.Full:
            pass
    _close_quiet(conn)


def _close_quiet(conn):
    if conn is not None:
        try:
            conn.close()
        except (OSError, http.client.HTTPException) as exc:
            logger.debug("[VLC Pool] Failed closing VLC socket cleanly: %s", exc)


def _send_on_conn(active_conn, path, headers):
    if getattr(active_conn, "sock", None) is None:
        active_conn.connect()
        _set_tcp_nodelay(active_conn)
    active_conn.request("GET", path, headers=headers)
    _set_tcp_nodelay(active_conn)
    return active_conn.getresponse()


def _execute_pooled_vlc_request(vlc_port, path, headers, read_response_fn, error_result_fn, conn=None):
    if conn is not None:
        try:
            resp = _send_on_conn(conn, path, headers)
            return read_response_fn(resp)
        except (http.client.HTTPException, OSError, ValueError) as exc:
            logger.debug("[VLC Pool] Direct VLC request failed: %s", exc)
            _close_quiet(conn)
            return error_result_fn(exc)

    last_err = None
    for attempt in range(2):
        pooled_conn = _borrow_vlc_conn(vlc_port)
        try:
            resp = _send_on_conn(pooled_conn, path, headers)
            will_close = bool(getattr(resp, "will_close", True))
            result = read_response_fn(resp)
            if will_close:
                _close_quiet(pooled_conn)
            else:
                _return_vlc_conn(vlc_port, pooled_conn)
            return result
        except (http.client.HTTPException, OSError) as exc:
            last_err = exc
            _close_quiet(pooled_conn)
            if attempt == 0:
                continue
        except (ValueError, RuntimeError) as exc:
            logger.debug("[VLC Pool] Pooled VLC request failed: %s", exc)
            last_err = exc
            _close_quiet(pooled_conn)
            break
    return error_result_fn(last_err)


def _fetch_vlc_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
    path = f"/requests/{subpath}{_build_vlc_query(params)}"
    headers = _build_vlc_headers(vlc_pass)

    def _read_json(resp):
        status = resp.status
        body = resp.read().decode("utf-8", errors="replace")
        if status >= 400:
            return {"error": f"VLC HTTP {status}: Check VLC web password in settings", "details": body}, status
        try:
            return json.loads(body), status
        except (ValueError, TypeError) as exc:
            logger.debug("[VLC Pool] Non-JSON VLC response on %s: %s", subpath, exc)
            return {"raw": body}, status

    return _execute_pooled_vlc_request(
        vlc_port=vlc_port,
        path=path,
        headers=headers,
        read_response_fn=_read_json,
        error_result_fn=lambda exc: ({"error": f"Cannot reach VLC at 127.0.0.1:{vlc_port} ({exc})"}, 502),
        conn=conn,
    )


def _resolve_active_fetch_vlc_http():
    for mod_name in ("server.vlc", "server.vlc_state"):
        mod = sys.modules.get(mod_name)
        candidate = getattr(mod, "_fetch_vlc_http", None) if mod is not None else None
        if candidate is not None and candidate is not _fetch_vlc_http:
            return candidate
    return _fetch_vlc_http


def _proxy_to_vlc(subpath, params=None, port=None, password=None):
    vlc_port, vlc_pass = _resolve_vlc_target(port=port, password=password)
    fetch_fn = _resolve_active_fetch_vlc_http()
    return fetch_fn(subpath, params=params, vlc_port=vlc_port, vlc_pass=vlc_pass)


def _fetch_vlc_binary(subpath="art", params=None, vlc_port=8080, vlc_pass="", max_bytes=5 * 1024 * 1024):
    path = f"/{str(subpath).lstrip('/')}{_build_vlc_query(params)}"
    headers = _build_vlc_headers(vlc_pass)

    def _read_binary(resp):
        status = resp.status
        content_type = resp.getheader("Content-Type") or "image/jpeg"
        raw_bytes = resp.read(max_bytes + 1)
        if status >= 400:
            return None, f"VLC HTTP {status}", status
        if len(raw_bytes) > max_bytes:
            return None, "Artwork exceeds size limit", 413
        if not raw_bytes:
            return None, "Empty artwork response", 404
        return raw_bytes, content_type, status

    return _execute_pooled_vlc_request(
        vlc_port=vlc_port,
        path=path,
        headers=headers,
        read_response_fn=_read_binary,
        error_result_fn=lambda exc: (None, f"Cannot reach VLC at 127.0.0.1:{vlc_port} ({exc})", 502),
    )
