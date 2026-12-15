#!/usr/bin/env python3
"""TuZhi GitHub Actions build helper.

This script is committed to the user's default branch. It never changes
the application package name. It only applies the app label and version selected
in the TuZhi wizard, then detects/builds the project.
"""

import argparse
import glob
import json
import os
import re
import sys
from pathlib import Path
from xml.sax.saxutils import escape


PRESETS = {"android_gradle", "flutter", "react_native", "rust", "custom"}


def load_config(path):
    with open(path, "r", encoding="utf-8") as handle:
        return json.load(handle)


def write_output(name, value):
    output = os.environ.get("GITHUB_OUTPUT")
    if not output:
        return
    with open(output, "a", encoding="utf-8") as handle:
        handle.write(f"{name}={value}\n")


def resolve_workdir(root, config):
    root = Path(root).resolve()
    project_path = str(config.get("project_path") or "").strip().strip("/")
    workdir = (root / project_path).resolve() if project_path else root
    if not workdir.exists():
        workdir = root
    if not project_path and workdir.is_dir():
        entries = [p for p in workdir.iterdir() if p.name not in (".git", ".github")]
        if len(entries) == 1 and entries[0].is_dir():
            workdir = entries[0].resolve()
    return workdir


def detect_preset(workdir):
    if (workdir / "pubspec.yaml").exists():
        return "flutter"
    if (workdir / "package.json").exists() and (workdir / "android").is_dir():
        return "react_native"
    if (workdir / "Cargo.toml").exists():
        return "rust"
    if (workdir / "settings.gradle").exists() or (workdir / "settings.gradle.kts").exists() or (workdir / "gradlew").exists():
        return "android_gradle"
    if list(workdir.glob("build.gradle*")):
        return "android_gradle"
    return "custom"


def normalize_preset(value, workdir):
    preset = (value or "auto").strip().lower()
    if preset in ("android", "android_gradle", "gradle"):
        return "android_gradle"
    if preset in ("flutter",):
        return "flutter"
    if preset in ("react_native", "react-native", "rn", "expo"):
        return "react_native"
    if preset in ("rust", "cargo"):
        return "rust"
    if preset in ("custom", "command"):
        return "custom"
    return detect_preset(workdir)


def replace_gradle_versions(text, version_name, version_code):
    text = re.sub(r'versionName\s+(["\']).*?\1', f'versionName "{version_name}"', text)
    text = re.sub(r'versionName\s*=\s*(["\']).*?\1', f'versionName = "{version_name}"', text)
    text = re.sub(r"versionCode\s+\d+", f"versionCode {version_code}", text)
    text = re.sub(r"versionCode\s*=\s*\d+", f"versionCode = {version_code}", text)
    return text


def patch_android_gradle(workdir, version_name, version_code):
    candidates = []
    for name in ("app/build.gradle.kts", "app/build.gradle"):
        path = workdir / name
        if path.exists():
            candidates.append(path)
    if not candidates:
        for path in workdir.rglob("build.gradle*"):
            text = path.read_text(encoding="utf-8", errors="ignore")
            if "applicationId" in text or "com.android.application" in text:
                candidates.append(path)
    changed = 0
    for path in candidates:
        text = path.read_text(encoding="utf-8")
        updated = replace_gradle_versions(text, version_name, version_code)
        if updated != text:
            path.write_text(updated, encoding="utf-8")
            changed += 1
            print(f"Patched version in {path}")
    if changed == 0:
        print("WARNING: could not find Gradle versionName/versionCode to patch", file=sys.stderr)


def patch_android_manifest(workdir, app_name):
    changed = 0
    escaped = escape(app_name)
    for path in workdir.rglob("AndroidManifest.xml"):
        if "src/main" not in path.as_posix():
            continue
        text = path.read_text(encoding="utf-8", errors="ignore")
        updated = re.sub(r'android:label\s*=\s*"[^"]*"', f'android:label="{escaped}"', text)
        if updated != text:
            path.write_text(updated, encoding="utf-8")
            changed += 1
            print(f"Patched app label in {path}")
    for path in workdir.rglob("strings.xml"):
        if "src/main/res/values" not in path.as_posix():
            continue
        text = path.read_text(encoding="utf-8", errors="ignore")
        updated = re.sub(
            r'(<string\s+name="app_name"[^>]*>).*?(</string>)',
            lambda m: m.group(1) + escaped + m.group(2),
            text,
            flags=re.S,
        )
        if updated != text:
            path.write_text(updated, encoding="utf-8")
            changed += 1
            print(f"Patched app_name in {path}")
    if changed == 0:
        print("WARNING: could not find Android app label to patch", file=sys.stderr)


def patch_flutter_pubspec(workdir, version_name, version_code):
    path = workdir / "pubspec.yaml"
    if not path.exists():
        print("WARNING: pubspec.yaml not found", file=sys.stderr)
        return
    text = path.read_text(encoding="utf-8")
    updated = re.sub(r"(?m)^version:\s*.*$", f"version: {version_name}+{version_code}", text)
    if updated != text:
        path.write_text(updated, encoding="utf-8")
        print(f"Patched version in {path}")


def patch_cargo_toml(workdir, version_name, version_code):
    path = workdir / "Cargo.toml"
    if not path.exists():
        print("WARNING: Cargo.toml not found", file=sys.stderr)
        return
    lines = path.read_text(encoding="utf-8").splitlines()
    in_package = False
    changed = False
    for index, line in enumerate(lines):
        stripped = line.strip()
        if stripped == "[package]":
            in_package = True
            continue
        if stripped.startswith("[") and in_package:
            in_package = False
        if in_package and re.match(r"^version\s*=", stripped):
            lines[index] = f'version = "{version_name}"'
            changed = True
    if changed:
        path.write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"Patched version in {path}")
    else:
        print("WARNING: could not patch Cargo.toml package version", file=sys.stderr)


def apply_metadata(config, root):
    workdir = resolve_workdir(root, config)
    preset = normalize_preset(config.get("preset"), workdir)
    app_name = str(config.get("app_name") or "").strip()
    version_name = str(config.get("version_name") or "1.0.0").strip()
    try:
        version_code = int(config.get("version_code") or 1)
    except (TypeError, ValueError):
        version_code = 1

    print(f"Metadata target: preset={preset}, workdir={workdir}")
    if preset == "custom":
        print("WARNING: custom projects block app name/version overrides", file=sys.stderr)
        return

    patch_android_manifest(workdir, app_name)
    patch_android_gradle(workdir, version_name, version_code)
    if preset == "flutter":
        patch_flutter_pubspec(workdir, version_name, version_code)
    if preset == "rust":
        patch_cargo_toml(workdir, version_name, version_code)


def find_apk(root, pattern):
    root = str(Path(root).resolve())
    pattern = pattern or "**/*.apk"
    patterns = [pattern]
    if not pattern.startswith("**"):
        patterns.append("**/" + pattern)
    found = []
    for current in patterns:
        for path in glob.glob(os.path.join(root, current), recursive=True):
            if os.path.isfile(path) and path.lower().endswith(".apk"):
                found.append(path)
        if found:
            break
    if not found:
        raise SystemExit("No APK found under " + root)
    found.sort(key=lambda p: ("unsigned" in p.lower(), "unaligned" in p.lower(), len(p)))
    print(found[0])


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)

    detect = sub.add_parser("detect")
    detect.add_argument("--config", required=True)
    detect.add_argument("--root", required=True)

    metadata = sub.add_parser("metadata")
    metadata.add_argument("--config", required=True)
    metadata.add_argument("--root", required=True)

    apk = sub.add_parser("find-apk")
    apk.add_argument("--root", required=True)
    apk.add_argument("--glob", default="**/*.apk")

    args = parser.parse_args()

    if args.command == "find-apk":
        find_apk(args.root, args.glob)
        return

    config = load_config(args.config)
    workdir = resolve_workdir(args.root, config)
    preset = normalize_preset(config.get("preset"), workdir)

    if args.command == "detect":
        if not workdir.exists():
            raise SystemExit(f"Project directory not found: {workdir}")
        write_output("preset", preset)
        write_output("workdir", str(workdir))
        write_output("variant", str(config.get("variant") or "DEBUG").upper())
        write_output("project_path", str(config.get("project_path") or ""))
        print(f"Detected preset={preset}, workdir={workdir}")
        return

    if args.command == "metadata":
        apply_metadata(config, args.root)
        return


if __name__ == "__main__":
    main()
