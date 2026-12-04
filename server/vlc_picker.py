# Native OS folder picker dialog helpers for allowlisted VLC media folders.
import os
import shutil
import subprocess
import sys
import threading

from server.config import logger

_FOLDER_PICK_LOCK = threading.Lock()


def _pick_folder_via_tk_subprocess(timeout_seconds=90):
    """Run tkinter.filedialog.askdirectory in a separate process so Tk runs on its own main thread."""
    if getattr(sys, "frozen", False):
        cmd = [sys.executable, "--pick-folder"]
    else:
        tk_script = (
            "import sys, tkinter as tk; from tkinter import filedialog; "
            "r = tk.Tk(); r.withdraw(); "
            "\ntry:\n r.attributes('-topmost', True); r.lift(); r.focus_force()\nexcept Exception:\n pass\n"
            "p = filedialog.askdirectory(parent=r, title='Select a media folder for Lazy Assistant', mustexist=True); "
            "\ntry:\n r.destroy()\nexcept Exception:\n pass\n"
            "p = str(p or '').strip(); "
            "sys.stdout.buffer.write(p.encode('utf-8')) if p else None; "
            "sys.exit(0 if p else 1)"
        )
        cmd = [sys.executable, "-c", tk_script]

    run_kwargs = {
        "stdin": subprocess.DEVNULL,
        "capture_output": True,
        "text": True,
        "encoding": "utf-8",
        "errors": "replace",
        "timeout": timeout_seconds,
    }
    if os.name == "nt":
        run_kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0)

    proc = subprocess.run(cmd, **run_kwargs)
    if proc.returncode == 0:
        return (proc.stdout or "").strip() or None
    if proc.returncode == 1:
        return None
    err_detail = (proc.stderr or "").strip() or f"exit code {proc.returncode}"
    raise RuntimeError(f"Tk folder dialog unavailable ({err_detail})")


def pick_media_folder_dialog():
    """Open a native OS folder selection dialog on the PC and return the chosen folder path, or None if cancelled."""
    if not _FOLDER_PICK_LOCK.acquire(blocking=False):
        raise ValueError("A folder selection dialog is already open on this PC. Check your taskbar or Alt+Tab.")

    try:
        if sys.platform.startswith("win") or os.name == "nt":
            ps_script = (
                "$ErrorActionPreference = 'Stop'; "
                "try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch {}; "
                "Add-Type -AssemblyName System.Windows.Forms; "
                "Add-Type -AssemblyName System.Drawing; "
                "[System.Windows.Forms.Application]::SetUnhandledExceptionMode([System.Windows.Forms.UnhandledExceptionMode]::ThrowException); "
                "[System.Windows.Forms.Application]::EnableVisualStyles(); "
                "$owner = New-Object System.Windows.Forms.Form; "
                "$owner.Text = 'Lazy Assistant - Select Folder'; "
                "$owner.Size = New-Object System.Drawing.Size(1, 1); "
                "$owner.StartPosition = 'CenterScreen'; "
                "$owner.FormBorderStyle = 'FixedToolWindow'; "
                "$owner.ShowInTaskbar = $true; "
                "$owner.TopMost = $true; "
                "$owner.Opacity = 0.01; "
                "$script:chosenPath = $null; "
                "$owner.Add_Shown({ "
                "$this.Activate(); "
                "$this.BringToFront(); "
                "$dlg = New-Object System.Windows.Forms.FolderBrowserDialog; "
                "$dlg.Description = 'Select a media folder for Lazy Assistant'; "
                "$dlg.ShowNewFolderButton = $false; "
                "try { "
                "if ($dlg.ShowDialog($this) -eq [System.Windows.Forms.DialogResult]::OK) { $script:chosenPath = $dlg.SelectedPath } "
                "} finally { $dlg.Dispose(); $this.Close() } "
                "}); "
                "[System.Windows.Forms.Application]::Run($owner); "
                "$owner.Dispose(); "
                "if ($script:chosenPath) { [System.Console]::Out.Write($script:chosenPath) }"
            )
            ps_exe = shutil.which("powershell") or shutil.which("pwsh")
            if not ps_exe:
                sys_root = os.environ.get("SystemRoot", r"C:\Windows")
                candidate_ps = os.path.join(sys_root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe")
                ps_exe = candidate_ps if os.path.exists(candidate_ps) else "powershell"
            create_no_window = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            ps_err = None
            try:
                proc = subprocess.run(
                    [ps_exe, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-STA", "-Command", ps_script],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                    creationflags=create_no_window,
                )
                if proc.returncode == 0:
                    return (proc.stdout or "").strip() or None
                ps_err = (proc.stderr or "").strip() or f"exit code {proc.returncode}"
                logger.warning("[VLC] PowerShell folder picker exited %s: %s", proc.returncode, ps_err)
            except FileNotFoundError as exc:
                ps_err = str(exc)
            except subprocess.TimeoutExpired:
                logger.warning("[VLC] PowerShell folder picker timed out after 90s.")
                return None
            except Exception as exc:
                ps_err = str(exc)
                logger.warning("[VLC] PowerShell folder picker failed: %s", exc)

            try:
                return _pick_folder_via_tk_subprocess(timeout_seconds=90)
            except subprocess.TimeoutExpired:
                return None
            except Exception as tk_exc:
                raise RuntimeError(
                    f"Native folder selection dialog is unavailable (PowerShell: {ps_err}; Tk: {tk_exc})"
                ) from tk_exc

        if sys.platform == "darwin":
            try:
                proc = subprocess.run(
                    ["osascript", "-e", 'POSIX path of (choose folder with prompt "Select a media folder for Lazy Assistant")'],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                )
                if proc.returncode == 0:
                    return (proc.stdout or "").strip().rstrip("/") or None
                if "user canceled" in (proc.stderr or "").lower():
                    return None
            except subprocess.TimeoutExpired:
                return None
            except Exception:
                pass
            try:
                return _pick_folder_via_tk_subprocess(timeout_seconds=90)
            except subprocess.TimeoutExpired:
                return None
            except Exception as exc:
                raise RuntimeError(f"Native folder selection dialog is unavailable: {exc}") from exc

        for cmd in (
            ["zenity", "--file-selection", "--directory", "--title=Select a media folder for Lazy Assistant"],
            ["kdialog", "--getexistingdirectory", os.path.expanduser("~"), "--title", "Select a media folder for Lazy Assistant"],
        ):
            try:
                proc = subprocess.run(
                    cmd,
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                )
                if proc.returncode == 0:
                    return (proc.stdout or "").strip() or None
                if proc.returncode == 1:
                    return None
            except subprocess.TimeoutExpired:
                return None
            except Exception:
                continue

        if not (os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY")):
            raise RuntimeError("Native folder selection dialog is unavailable in a headless session.")

        try:
            return _pick_folder_via_tk_subprocess(timeout_seconds=90)
        except subprocess.TimeoutExpired:
            return None
        except Exception as exc:
            raise RuntimeError(f"Native folder selection dialog is unavailable: {exc}") from exc
    finally:
        _FOLDER_PICK_LOCK.release()
