# Pure status label and visual-state formatters for the desktop system tray menu.


def format_status_header(server_port, runtime_state_obj):
    net = runtime_state_obj.get_network_snapshot()
    ip = net.get("active_ip") or "127.0.0.1"
    return f"Lazy Assistant • {ip}:{server_port}"


def format_pin_and_clients_label(runtime_state_obj, get_active_clients_fn):
    pin = runtime_state_obj.get_admin_pin() or "------"
    active_cnt = len(get_active_clients_fn())
    return f"Admin code: {pin} • {active_cnt} active"


def format_vlc_status_label(runtime_state_obj):
    from server.vlc import check_vlc_http_running, check_vlc_installed, get_vlc_instance_info

    vlc_port, _ = runtime_state_obj.get_vlc_config()
    if not check_vlc_installed():
        return "VLC: Not Installed"
    running = check_vlc_http_running(vlc_port)
    diag = get_vlc_instance_info(vlc_port=vlc_port, http_reachable=running)
    count = diag.get("vlc_instance_count", 0)
    if running and count > 1:
        return f"VLC: Active :{vlc_port} ({count} windows open)"
    if running:
        return f"VLC: Active on port {vlc_port}"
    if count > 0:
        return f"VLC: {count} window(s), HTTP off"
    return f"VLC: Idle (port {vlc_port})"


def format_vlc_end_action_label():
    from server.vlc import get_vlc_end_action_state

    st = get_vlc_end_action_state()
    if not st.get("armed"):
        return "No Sleep/Shutdown Timer Armed"
    action_name = (st.get("action") or "sleep").capitalize()
    cd = st.get("countdown_remaining")
    if cd is not None:
        return f"Cancel {action_name} ({cd}s left)"
    mode_lbl = "After Track" if st.get("mode") == "after_track" else "After Playlist"
    return f"Cancel {action_name} ({mode_lbl})"


def format_power_timer_label():
    from server.system_controls import get_scheduled_power_state

    st = get_scheduled_power_state()
    if not st:
        return "No Power Timer Scheduled"
    action_name = str(st.get("action") or "shutdown").capitalize()
    rem = max(0, int(st.get("seconds_remaining") or 0))
    mins, secs = divmod(rem, 60)
    return f"Cancel {action_name} ({mins:02d}:{secs:02d} left)"


def format_updates_menu_label(is_update_checking):
    from server.updates import update_checker

    st = update_checker.get_status()
    if is_update_checking or st.get("status") == "checking":
        return "Checking for Updates..."
    avail = st.get("available_update") if st.get("update_available") else None
    if avail and avail.get("version"):
        return f"Update Ready: v{avail['version']} (Recheck)"
    return "Check for Updates"


def compute_tray_visual_state(server_port, get_active_clients_fn):
    from server.system_controls import get_scheduled_power_state
    from server.updates import update_checker
    from server.vlc import get_vlc_end_action_state

    power_st = get_scheduled_power_state()
    vlc_end = get_vlc_end_action_state()
    active_cnt = len(get_active_clients_fn())
    upd = update_checker.get_status()
    avail = upd.get("available_update") if upd.get("update_available") else None
    avail_ver = str((avail or {}).get("version") or "").strip()

    if power_st is not None:
        act = str(power_st.get("action") or "timer").capitalize()
        return (245, 158, 11, 255), f"Lazy Assistant • {act} Scheduled"
    if vlc_end.get("armed"):
        act = str(vlc_end.get("action") or "timer").capitalize()
        return (245, 158, 11, 255), f"Lazy Assistant • VLC Finish {act} Armed"
    if active_cnt > 0:
        suffix = "client" if active_cnt == 1 else "clients"
        upd_note = f" • Update v{avail_ver} ready" if avail_ver else ""
        return (16, 185, 129, 255), f"Lazy Assistant • {active_cnt} {suffix} active{upd_note}"
    if avail_ver:
        return (59, 130, 246, 255), f"Lazy Assistant • Update v{avail_ver} available"
    return None, f"Lazy Assistant Companion (Port {server_port})"
