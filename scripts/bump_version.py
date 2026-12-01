#!/usr/bin/env python3
"""Bump or sync Lazy Assistant versions across Android and PC companion files.

Single source of truth lives in ``version.json`` at the repository root:
  - Android: ``app/build.gradle.kts`` (reads ``version.json`` dynamically + synced fallback)
  - Server:  ``server/config.py`` (reads ``version.json`` + synced fallback),
             ``version_info.txt`` (Windows PE metadata), and ``installer.iss``

Examples:
  python3 scripts/bump_version.py --show
  python3 scripts/bump_version.py --both 1.0.5
  python3 scripts/bump_version.py --both --patch
  python3 scripts/bump_version.py --app --patch
  python3 scripts/bump_version.py --server 1.0.5
  python3 scripts/bump_version.py --sync
"""

import argparse
import json
from pathlib import Path
import re
import sys

SEMVER_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:[-+][0-9A-Za-z.-]+)?$")


def parse_semver(version_str):
    cleaned = (version_str or "").strip()
    match = SEMVER_RE.match(cleaned)
    if not match:
        raise ValueError(f"Invalid semantic version '{version_str}'. Expected MAJOR.MINOR.PATCH (e.g. 1.0.5).")
    return tuple(int(part) for part in match.groups())


def increment_semver(version_str, part):
    major, minor, patch = parse_semver(version_str)
    if part == "major":
        return f"{major + 1}.0.0"
    if part == "minor":
        return f"{major}.{minor + 1}.0"
    if part == "patch":
        return f"{major}.{minor}.{patch + 1}"
    raise ValueError(f"Unsupported increment part: {part}")


def _replace_once(content, pattern, replacement, label):
    updated, count = re.subn(pattern, replacement, content, count=1, flags=re.MULTILINE)
    if count != 1:
        raise ValueError(f"Could not locate {label} (matched {count} times)")
    return updated


def apply_version_updates(
    root_dir,
    android_version=None,
    android_code=None,
    server_version=None,
    sync_only=False,
    dry_run=False,
):
    root = Path(root_dir)
    version_json_path = root / "version.json"
    if not version_json_path.is_file():
        raise FileNotFoundError(f"Missing {version_json_path}")

    data = json.loads(version_json_path.read_text(encoding="utf-8"))
    android_data = data.setdefault("android", {})
    server_data = data.setdefault("server", {})

    cur_android_name = str(android_data.get("versionName", "1.0.4"))
    cur_android_code = int(android_data.get("versionCode", 4))
    cur_server_ver = str(server_data.get("version", "1.0.4"))

    new_android_name = android_version if android_version is not None else cur_android_name
    parse_semver(new_android_name)

    if android_code is not None:
        new_android_code = int(android_code)
    elif not sync_only and android_version is not None and android_version != cur_android_name:
        new_android_code = cur_android_code + 1
    else:
        new_android_code = cur_android_code

    if new_android_code < 1:
        raise ValueError("Android versionCode must be >= 1")

    new_server_ver = server_version if server_version is not None else cur_server_ver
    srv_major, srv_minor, srv_patch = parse_semver(new_server_ver)

    data["android"] = {
        "versionName": new_android_name,
        "versionCode": new_android_code,
    }
    data["server"] = {
        "version": new_server_ver,
    }

    updates = {}
    updates[version_json_path] = json.dumps(data, indent=2) + "\n"

    # 1. Update fallback defaults in app/build.gradle.kts
    gradle_path = root / "app" / "build.gradle.kts"
    if gradle_path.is_file():
        gradle_text = gradle_path.read_text(encoding="utf-8")
        if "resolvedVersionCode" in gradle_text:
            gradle_text = _replace_once(
                gradle_text,
                r'(val resolvedVersionCode = .*\?: )\d+',
                rf"\g<1>{new_android_code}",
                "app/build.gradle.kts resolvedVersionCode fallback",
            )
            gradle_text = _replace_once(
                gradle_text,
                r'(val resolvedVersionName = .*\?: )"[^"]+"',
                rf'\g<1>"{new_android_name}"',
                "app/build.gradle.kts resolvedVersionName fallback",
            )
        else:
            gradle_text = _replace_once(
                gradle_text,
                r'(\bversionCode\s*=\s*)\d+',
                rf"\g<1>{new_android_code}",
                "app/build.gradle.kts versionCode",
            )
            gradle_text = _replace_once(
                gradle_text,
                r'(\bversionName\s*=\s*)"[^"]+"',
                rf'\g<1>"{new_android_name}"',
                "app/build.gradle.kts versionName",
            )
        updates[gradle_path] = gradle_text

    # 2. Update server/config.py fallback version constant
    config_path = root / "server" / "config.py"
    if config_path.is_file():
        config_text = config_path.read_text(encoding="utf-8")
        if "_DEFAULT_SERVER_VERSION" in config_text:
            config_text = _replace_once(
                config_text,
                r'^(_DEFAULT_SERVER_VERSION\s*=\s*)"[^"]+"',
                rf'\g<1>"{new_server_ver}"',
                "server/config.py _DEFAULT_SERVER_VERSION",
            )
        else:
            config_text = _replace_once(
                config_text,
                r'^(SERVER_VERSION\s*=\s*)"[^"]+"',
                rf'\g<1>"{new_server_ver}"',
                "server/config.py SERVER_VERSION",
            )
        updates[config_path] = config_text

    # 3. Update Windows PE version_info.txt
    ver_info_path = root / "version_info.txt"
    if ver_info_path.is_file():
        ver_tuple = f"({srv_major}, {srv_minor}, {srv_patch}, 0)"
        ver_quad = f"{srv_major}.{srv_minor}.{srv_patch}.0"
        vi_text = ver_info_path.read_text(encoding="utf-8")
        vi_text = _replace_once(
            vi_text,
            r'^(\s*filevers=)\(\d+,\s*\d+,\s*\d+,\s*\d+\)',
            rf"\g<1>{ver_tuple}",
            "version_info.txt filevers",
        )
        vi_text = _replace_once(
            vi_text,
            r'^(\s*prodvers=)\(\d+,\s*\d+,\s*\d+,\s*\d+\)',
            rf"\g<1>{ver_tuple}",
            "version_info.txt prodvers",
        )
        vi_text = _replace_once(
            vi_text,
            r"^(\s*StringStruct\('FileVersion',\s*)'[^']+'",
            rf"\g<1>'{ver_quad}'",
            "version_info.txt FileVersion",
        )
        vi_text = _replace_once(
            vi_text,
            r"^(\s*StringStruct\('ProductVersion',\s*)'[^']+'",
            rf"\g<1>'{ver_quad}'",
            "version_info.txt ProductVersion",
        )
        updates[ver_info_path] = vi_text

    # 4. Update Inno Setup installer.iss
    iss_path = root / "installer.iss"
    if iss_path.is_file():
        iss_text = iss_path.read_text(encoding="utf-8")
        iss_text = _replace_once(
            iss_text,
            r'^(\s*#define MyAppVersion\s+)"[^"]+"',
            rf'\g<1>"{new_server_ver}"',
            "installer.iss MyAppVersion",
        )
        updates[iss_path] = iss_text

    if not dry_run:
        for path, new_content in updates.items():
            path.write_text(new_content, encoding="utf-8")

    return {
        "android": {"versionName": new_android_name, "versionCode": new_android_code},
        "server": {"version": new_server_ver},
        "updatedFiles": [str(p.relative_to(root)) for p in updates],
    }


def _resolve_target_version(explicit_or_flag, bump_part, current_version):
    if explicit_or_flag and explicit_or_flag != "__AUTO__":
        parse_semver(explicit_or_flag)
        return explicit_or_flag
    if bump_part:
        return increment_semver(current_version, bump_part)
    raise ValueError("Specify an explicit version (e.g. 1.0.5) or one of --patch / --minor / --major.")


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Unified version manager for Lazy Assistant (Android + PC Companion Server)."
    )
    target = parser.add_mutually_exclusive_group()
    target.add_argument(
        "--both",
        "--all",
        nargs="?",
        const="__AUTO__",
        metavar="VERSION",
        help="Bump both Android and Server versions (provide VERSION or combine with --patch/--minor/--major).",
    )
    target.add_argument(
        "--app",
        "--android",
        nargs="?",
        const="__AUTO__",
        metavar="VERSION",
        help="Bump Android version only (provide VERSION or combine with --patch/--minor/--major).",
    )
    target.add_argument(
        "--server",
        nargs="?",
        const="__AUTO__",
        metavar="VERSION",
        help="Bump PC Companion Server version only (provide VERSION or combine with --patch/--minor/--major).",
    )
    target.add_argument(
        "--sync",
        action="store_true",
        help="Sync all derived files from version.json without changing version numbers.",
    )
    target.add_argument(
        "--show",
        action="store_true",
        help="Show current Android and Server versions from version.json and exit.",
    )

    bump_group = parser.add_mutually_exclusive_group()
    bump_group.add_argument("--patch", action="store_true", help="Increment patch segment (x.y.Z).")
    bump_group.add_argument("--minor", action="store_true", help="Increment minor segment (x.Y.0).")
    bump_group.add_argument("--major", action="store_true", help="Increment major segment (X.0.0).")

    parser.add_argument(
        "--version-code",
        type=int,
        default=None,
        help="Explicit Android versionCode override (default: previous versionCode + 1 when Android version changes).",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Preview version changes without writing files.",
    )
    args = parser.parse_args(argv)

    root = Path(__file__).resolve().parent.parent
    version_json_path = root / "version.json"
    current = json.loads(version_json_path.read_text(encoding="utf-8"))
    cur_android = current["android"]["versionName"]
    cur_code = int(current["android"]["versionCode"])
    cur_server = current["server"]["version"]

    if args.show or not any([args.both is not None, args.app is not None, args.server is not None, args.sync]):
        print(f"Android: {cur_android} (versionCode={cur_code})")
        print(f"Server:  {cur_server}")
        if not args.show and args.version_code is None:
            return 0

    bump_part = "major" if args.major else ("minor" if args.minor else ("patch" if args.patch else None))

    next_android = None
    next_server = None
    if args.both is not None:
        next_android = _resolve_target_version(args.both, bump_part, cur_android)
        next_server = _resolve_target_version(args.both, bump_part, cur_server)
    elif args.app is not None:
        next_android = _resolve_target_version(args.app, bump_part, cur_android)
    elif args.server is not None:
        next_server = _resolve_target_version(args.server, bump_part, cur_server)

    result = apply_version_updates(
        root_dir=root,
        android_version=next_android,
        android_code=args.version_code,
        server_version=next_server,
        sync_only=args.sync,
        dry_run=args.dry_run,
    )
    prefix = "[DRY RUN] " if args.dry_run else ""
    print(
        f"{prefix}Android -> {result['android']['versionName']} (versionCode={result['android']['versionCode']})"
    )
    print(f"{prefix}Server  -> {result['server']['version']}")
    print(f"{prefix}Files   -> {', '.join(result['updatedFiles'])}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
