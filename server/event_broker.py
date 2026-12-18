# Thread-safe SSE event broker for web dashboard and mobile system event subscribers.
import json
import queue
import threading
import time

_web_subscribers_lock = threading.Lock()
_web_event_subscribers = []

_subscribers_lock = threading.Lock()
_system_event_subscribers = []

_version_lock = threading.Lock()
_fallback_version = 1
_state_version_provider = None


def register_state_version_provider(provider):
    """Register the callable used to obtain monotonically increasing state versions."""
    global _state_version_provider
    with _version_lock:
        _state_version_provider = provider


def _next_version():
    global _fallback_version
    with _version_lock:
        provider = _state_version_provider
        if provider is None:
            _fallback_version += 1
            return _fallback_version
    return provider()


def subscribe_web(maxsize=32):
    sub_queue = queue.Queue(maxsize=maxsize)
    with _web_subscribers_lock:
        _web_event_subscribers.append(sub_queue)
    return sub_queue


def unsubscribe_web(sub_queue):
    with _web_subscribers_lock:
        if sub_queue in _web_event_subscribers:
            _web_event_subscribers.remove(sub_queue)


def subscribe_system(maxsize=50):
    client_queue = queue.Queue(maxsize=maxsize)
    with _subscribers_lock:
        _system_event_subscribers.append(client_queue)
    return client_queue


def unsubscribe_system(client_queue):
    with _subscribers_lock:
        if client_queue in _system_event_subscribers:
            _system_event_subscribers.remove(client_queue)


def notify_web_subscribers(event_type="state_changed", payload=None):
    msg_text = json.dumps(
        {
            "event": event_type,
            "data": payload if payload is not None else {},
            "timestamp": time.time(),
        }
    )
    with _web_subscribers_lock:
        stale = []
        for q in _web_event_subscribers:
            try:
                q.put_nowait(msg_text)
            except queue.Full:
                try:
                    q.get_nowait()
                    q.put_nowait(msg_text)
                except Exception:
                    pass
            except Exception:
                stale.append(q)
        for sq in stale:
            if sq in _web_event_subscribers:
                _web_event_subscribers.remove(sq)
    _notify_tray_async()


def _notify_tray_async():
    try:
        from server.tray import notify_tray_state_changed

        notify_tray_state_changed()
    except Exception:
        pass


def broadcast_system_event(event_type, payload, source_device_id=None):
    version = _next_version()
    event_envelope = {
        "version": version,
        "event": event_type,
        "data": payload,
        "source_device_id": source_device_id,
        "timestamp": time.time(),
    }
    msg_text = json.dumps(event_envelope)
    with _subscribers_lock:
        stale = []
        for q in _system_event_subscribers:
            try:
                q.put_nowait(msg_text)
            except queue.Full:
                pass
            except Exception:
                stale.append(q)
        for sq in stale:
            if sq in _system_event_subscribers:
                _system_event_subscribers.remove(sq)
    if event_type in (
        "client_paired",
        "client_revoked",
        "client_role_changed",
        "client_renamed",
        "guest_policy_changed",
        "token_rotated",
    ):
        notify_web_subscribers(event_type, payload)
    elif event_type in ("power_action", "vlc_end_action"):
        _notify_tray_async()
    return version


def wake_all_web_subscribers():
    """Push a wake sentinel to every web SSE subscriber so generators notice shutdown immediately."""
    with _web_subscribers_lock:
        queues = list(_web_event_subscribers)
    for q in queues:
        try:
            q.put_nowait(None)
        except Exception:
            pass


def wake_all_system_subscribers():
    """Push a wake sentinel to every mobile /events subscriber so generators notice shutdown immediately."""
    with _subscribers_lock:
        queues = list(_system_event_subscribers)
    for q in queues:
        try:
            q.put_nowait(None)
        except Exception:
            pass
