#!/usr/bin/env python3
# Backward-compatibility launcher that forwards execution to lazy_assistant_server.py.
"""
DeskPulse Compatibility Wrapper -> Lazy Assistant Server
---------------------------------------------------------
This file exists for backward compatibility with previous setups.
It forwards execution directly to `lazy_assistant_server.py`.
"""
import os
import sys

script_dir = os.path.dirname(os.path.abspath(__file__))
target_script = os.path.join(script_dir, "lazy_assistant_server.py")

print("[Notice] 'deskpulse_server.py' has been renamed to 'lazy_assistant_server.py'.")
print(f"[Notice] Launching {target_script}...\n")

if os.path.exists(target_script):
    # Execute the updated lazy_assistant_server.py with the same arguments
    with open(target_script, "r", encoding="utf-8") as f:
        code = f.read()
    exec(compile(code, target_script, "exec"))
else:
    print(f"[Error] Could not find {target_script}")
    sys.exit(1)
