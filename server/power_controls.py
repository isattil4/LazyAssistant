# Scheduled power actions, timer cancellation, sleep/hibernate/lock dispatch across Windows, macOS, and Linux.
import sys
import threading
import time

from flask import has_request_context, request

from server.config import (
    OS_NAME,
    _run_cmd_quiet,
    broadcast_system_event,
    logger,
    notify_web_subscribers,
)

_POWER_TIMER_LOCK = threading.Lock()
_PENDING_POWER_TIMER = None
_POWER_TIMER_GEN = 0
_SCHEDULED_POWER_STATE = None


def _sc_os_name():
    mod = sys.modules.get("server.system_controls")
    return getattr(mod, "OS_NAME", OS_NAME) if mod is not None else OS_NAME


def _sc_run_cmd(cmd, **kwargs):
    mod = sys.modules.get("server.system_controls")
    fn = getattr(mod, "_run_cmd_quiet", _run_cmd_quiet) if mod is not None else _run_cmd_quiet
    return fn(cmd, **kwargs)


def get_scheduled_power_state():
    with _POWER_TIMER_LOCK:
        if not _SCHEDULED_POWER_STATE:
            return None
        remaining = int(round(_SCHEDULED_POWER_STATE["execute_at"] - time.monotonic()))
        if remaining <= 0:
            return None
        return {"action": _SCHEDULED_POWER_STATE["action"], "seconds_remaining": remaining}


def _cancel_pending_power_timer(abort_windows=False):
    global _PENDING_POWER_TIMER, _POWER_TIMER_GEN, _SCHEDULED_POWER_STATE
    with _POWER_TIMER_LOCK:
        had_schedule = _SCHEDULED_POWER_STATE is not None
        _POWER_TIMER_GEN += 1
        timer = _PENDING_POWER_TIMER
        _PENDING_POWER_TIMER = None
        _SCHEDULED_POWER_STATE = None
    if timer is not None:
        timer.cancel()
    if abort_windows and "windows" in _sc_os_name():
        _sc_run_cmd(["shutdown", "/a"])
    return had_schedule


def _schedule_power_command(args=None, delay_sec=1.5, action_name=None, track_schedule=False):
    global _PENDING_POWER_TIMER, _POWER_TIMER_GEN, _SCHEDULED_POWER_STATE
    clamped_delay = max(0.0, min(86400.0, float(delay_sec)))

    with _POWER_TIMER_LOCK:
        old_timer = _PENDING_POWER_TIMER
        _POWER_TIMER_GEN += 1
        my_gen = _POWER_TIMER_GEN
        _SCHEDULED_POWER_STATE = (
            {"action": action_name, "execute_at": time.monotonic() + clamped_delay}
            if (track_schedule and action_name and clamped_delay > 0)
            else None
        )

        def worker():
            global _PENDING_POWER_TIMER, _SCHEDULED_POWER_STATE
            with _POWER_TIMER_LOCK:
                if _POWER_TIMER_GEN != my_gen:
                    return
                _PENDING_POWER_TIMER = None
                if track_schedule:
                    _SCHEDULED_POWER_STATE = None
            if args:
                try:
                    _sc_run_cmd(args, timeout=5.0)
                except Exception as e:
                    logger.warning("[Power Error] Delayed command execution failed: %s", e)

        new_timer = threading.Timer(clamped_delay, worker)
        new_timer.daemon = True
        _PENDING_POWER_TIMER = new_timer

    if old_timer is not None:
        old_timer.cancel()
    new_timer.start()


def _dispatch_power_action(action, delay=0, source_device_id=None, cancel_vlc_end_action_flag=True):
    clamped_delay = max(0, min(86400, int(delay)))
    source_id = (
        source_device_id
        if source_device_id is not None
        else (getattr(request, "_device_id", None) if has_request_context() else None)
    )
    os_name = _sc_os_name()

    if action not in ("shutdown", "restart", "hibernate", "sleep", "lock", "cancel"):
        raise ValueError(f"Unsupported power action: {action}")

    if cancel_vlc_end_action_flag:
        try:
            from server.vlc_end_action import cancel_vlc_end_action

            cancel_vlc_end_action(source_device_id=source_id, quiet_if_idle=True)
        except Exception:
            pass

    if action in ("shutdown", "restart"):
        had_pending = get_scheduled_power_state() is not None
        _cancel_pending_power_timer(abort_windows=had_pending)
        if "windows" in os_name:
            win_flag = "/s" if action == "shutdown" else "/r"
            if clamped_delay > 0:
                _sc_run_cmd(["shutdown", win_flag, "/t", str(clamped_delay)])
                _schedule_power_command(args=None, delay_sec=clamped_delay, action_name=action, track_schedule=True)
            else:
                _schedule_power_command(["shutdown", win_flag, "/t", "0"], 1.5)
        elif "darwin" in os_name:
            darwin_flag = "-h" if action == "shutdown" else "-r"
            _schedule_power_command(
                ["sudo", "shutdown", darwin_flag, "now"],
                1.5 if clamped_delay == 0 else clamped_delay,
                action_name=action,
                track_schedule=(clamped_delay > 0),
            )
        else:
            linux_verb = "poweroff" if action == "shutdown" else "reboot"
            _schedule_power_command(
                ["systemctl", linux_verb],
                1.5 if clamped_delay == 0 else clamped_delay,
                action_name=action,
                track_schedule=(clamped_delay > 0),
            )
        ver = broadcast_system_event(
            "power_action",
            {"action": action, "delay": clamped_delay},
            source_device_id=source_id,
        )
        notify_web_subscribers("power_action", {"action": action, "delay": clamped_delay})
        return {"result": f"{action} initiated", "delay": clamped_delay, "status": "scheduled", "state_version": ver}

    delayed_commands = {
        "hibernate": (["shutdown", "/h"], ["pmset", "sleepnow"], ["systemctl", "hibernate"]),
        "sleep": (
            [
                "powershell.exe",
                "-WindowStyle",
                "Hidden",
                "-Command",
                "Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.Application]::SetSuspendState('Suspend', $false, $false)",
            ],
            ["pmset", "sleepnow"],
            ["systemctl", "suspend"],
        ),
    }
    if action in delayed_commands:
        win_cmd, mac_cmd, linux_cmd = delayed_commands[action]
        target_cmd = win_cmd if "windows" in os_name else (mac_cmd if "darwin" in os_name else linux_cmd)
        _schedule_power_command(target_cmd, 1.5)
        ver = broadcast_system_event("power_action", {"action": action}, source_device_id=source_id)
        notify_web_subscribers("power_action", {"action": action})
        return {"result": f"{action} initiated", "status": "scheduled", "state_version": ver}

    if action == "lock":
        if "windows" in os_name:
            _sc_run_cmd(["rundll32.exe", "user32.dll,LockWorkStation"])
        elif "darwin" in os_name:
            _sc_run_cmd(["pmset", "displaysleepnow"])
        else:
            _sc_run_cmd(["loginctl", "lock-session"])
        ver = broadcast_system_event("power_action", {"action": "lock"}, source_device_id=source_id)
        return {"result": "lock initiated", "state_version": ver}

    _cancel_pending_power_timer(abort_windows=True)
    ver = broadcast_system_event("power_action", {"action": "cancel"}, source_device_id=source_id)
    notify_web_subscribers("power_action", {"action": "cancel"})
    return {"result": "cancelled", "state_version": ver}
