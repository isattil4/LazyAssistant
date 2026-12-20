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


def _fanout_event(lock, subscribers, msg_text):
    with lock:
        stale = []
        for q in subscribers:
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
            if sq in subscribers:
                subscribers.remove(sq)


def _wake_subscribers(lock, subscribers):
    with lock:
        queues = list(subscribers)
    for q in queues:
        try:
            q.put_nowait(None)
        except Exception:
            pass


def notify_web_subscribers(event_type="state_changed", payload=None):
    msg_text = json.dumps(
        {
            "event": event_type,
            "data": payload if payload is not None else {},
            "timestamp": time.time(),
        }
    )
    _fanout_event(_web_subscribers_lock, _web_event_subscribers, msg_text)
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
    _fanout_event(_subscribers_lock, _system_event_subscribers, msg_text)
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
    _wake_subscribers(_web_subscribers_lock, _web_event_subscribers)


def wake_all_system_subscribers():
    """Push a wake sentinel to every mobile /events subscriber so generators notice shutdown immediately."""
    _wake_subscribers(_subscribers_lock, _system_event_subscribers)
