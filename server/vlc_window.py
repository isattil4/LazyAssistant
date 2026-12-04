# Windows ctypes helpers for locating VLC processes and promoting visible VLC windows to the foreground.


def _collect_vlc_pids(preferred_pid=None):
    pids = set()
    if isinstance(preferred_pid, int) and preferred_pid > 0:
        pids.add(preferred_pid)
    try:
        import psutil  # type: ignore

        for proc in psutil.process_iter(["pid", "name"]):
            try:
                pname = (proc.info.get("name") or "").lower()
                if pname in ("vlc.exe", "vlc"):
                    pid = proc.info.get("pid")
                    if isinstance(pid, int) and pid > 0:
                        pids.add(pid)
            except Exception:
                continue
    except Exception:
        pass
    return pids


def _bring_vlc_window_to_front_windows_impl(preferred_pid=None, collect_pids_fn=_collect_vlc_pids):
    """Find visible VLC top-level window(s) and raise them to the top of Z-order on Windows."""
    import ctypes
    from ctypes import wintypes

    user32 = ctypes.windll.user32
    kernel32 = ctypes.windll.kernel32
    enum_proc_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    user32.IsWindowVisible.argtypes = [wintypes.HWND]
    user32.IsWindowVisible.restype = wintypes.BOOL
    user32.GetWindow.argtypes = [wintypes.HWND, wintypes.UINT]
    user32.GetWindow.restype = wintypes.HWND
    user32.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
    user32.GetWindowThreadProcessId.restype = wintypes.DWORD
    user32.GetWindowTextLengthW.argtypes = [wintypes.HWND]
    user32.GetWindowTextLengthW.restype = ctypes.c_int
    user32.GetWindowTextW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
    user32.GetWindowTextW.restype = ctypes.c_int
    user32.EnumWindows.argtypes = [enum_proc_type, wintypes.LPARAM]
    user32.EnumWindows.restype = wintypes.BOOL
    user32.GetForegroundWindow.argtypes = []
    user32.GetForegroundWindow.restype = wintypes.HWND
    user32.AttachThreadInput.argtypes = [wintypes.DWORD, wintypes.DWORD, wintypes.BOOL]
    user32.AttachThreadInput.restype = wintypes.BOOL
    user32.IsIconic.argtypes = [wintypes.HWND]
    user32.IsIconic.restype = wintypes.BOOL
    user32.ShowWindow.argtypes = [wintypes.HWND, ctypes.c_int]
    user32.ShowWindow.restype = wintypes.BOOL
    user32.BringWindowToTop.argtypes = [wintypes.HWND]
    user32.BringWindowToTop.restype = wintypes.BOOL
    user32.SetWindowPos.argtypes = [
        wintypes.HWND,
        wintypes.HWND,
        ctypes.c_int,
        ctypes.c_int,
        ctypes.c_int,
        ctypes.c_int,
        wintypes.UINT,
    ]
    user32.SetWindowPos.restype = wintypes.BOOL
    user32.SetForegroundWindow.argtypes = [wintypes.HWND]
    user32.SetForegroundWindow.restype = wintypes.BOOL
    kernel32.GetCurrentThreadId.argtypes = []
    kernel32.GetCurrentThreadId.restype = wintypes.DWORD

    target_pids = collect_pids_fn(preferred_pid=preferred_pid)
    matched_hwnds = []

    def _enum_cb(hwnd, _lparam):
        try:
            if not user32.IsWindowVisible(hwnd):
                return True
            if user32.GetWindow(hwnd, 4):
                return True
            pid_val = wintypes.DWORD(0)
            user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid_val))
            length = user32.GetWindowTextLengthW(hwnd)
            title = ""
            if length > 0:
                buf = ctypes.create_unicode_buffer(length + 1)
                user32.GetWindowTextW(hwnd, buf, length + 1)
                title = buf.value or ""
            is_vlc_pid = bool(target_pids and pid_val.value in target_pids)
            is_vlc_title = "vlc media player" in title.lower()
            if (is_vlc_pid and (length > 0 or not target_pids)) or is_vlc_title:
                matched_hwnds.append(hwnd)
        except Exception:
            pass
        return True

    user32.EnumWindows(enum_proc_type(_enum_cb), 0)
    if not matched_hwnds:
        return False

    sw_show_maximized = 3
    sw_restore = 9
    hwnd_topmost = wintypes.HWND(-1)
    hwnd_notopmost = wintypes.HWND(-2)
    swp_flags = 0x0002 | 0x0001 | 0x0040

    fg_hwnd = user32.GetForegroundWindow()
    fg_tid = user32.GetWindowThreadProcessId(fg_hwnd, None) if fg_hwnd else 0
    cur_tid = kernel32.GetCurrentThreadId()

    raised = False
    for hwnd in matched_hwnds:
        target_tid = user32.GetWindowThreadProcessId(hwnd, None)
        attached_fg = False
        attached_target = False
        try:
            if fg_tid and fg_tid != cur_tid:
                attached_fg = bool(user32.AttachThreadInput(cur_tid, fg_tid, True))
            if target_tid and target_tid != cur_tid and target_tid != fg_tid:
                attached_target = bool(user32.AttachThreadInput(cur_tid, target_tid, True))

            if user32.IsIconic(hwnd):
                user32.ShowWindow(hwnd, sw_restore)
            user32.ShowWindow(hwnd, sw_show_maximized)

            user32.BringWindowToTop(hwnd)
            user32.SetWindowPos(hwnd, hwnd_topmost, 0, 0, 0, 0, swp_flags)
            user32.SetWindowPos(hwnd, hwnd_notopmost, 0, 0, 0, 0, swp_flags)
            user32.SetForegroundWindow(hwnd)
            raised = True
        except Exception:
            pass
        finally:
            for tid, attached in ((target_tid, attached_target), (fg_tid, attached_fg)):
                if attached:
                    try:
                        user32.AttachThreadInput(cur_tid, tid, False)
                    except Exception:
                        pass
    return raised
