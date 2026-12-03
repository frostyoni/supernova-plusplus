#!/usr/bin/env python3
import argparse
import datetime as dt
import os
import re
import statistics
import subprocess
import sys
import time
from pathlib import Path

PKG = "com.frostyoni.supernovaplusplus"
LAUNCHER = "com.frostyoni.supernovaplusplus/com.supernova.launcher.LauncherActivity"
SETTINGS = "com.frostyoni.supernovaplusplus/com.supernova.launcher.SettingsLauncherAlias"


def adb(args, serial, host, timeout=60):
    cmd = ["adb"]
    if host:
        cmd += ["-H", host]
    if serial:
        cmd += ["-s", serial]
    cmd += ["shell", *args]
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)


def adb_capture(args, serial, host, timeout=60):
    result = adb(args, serial, host, timeout)
    return result.stdout if result.returncode == 0 else result.stdout + result.stderr


def screen_size(serial, host):
    text = adb_capture(["wm", "size"], serial, host)
    match = re.search(r"(\d+)x(\d+)", text)
    return (int(match.group(1)), int(match.group(2))) if match else (1080, 2316)


def swipe(serial, host, x, y1, y2, duration=260):
    adb(["input", "swipe", str(x), str(y1), str(x), str(y2), str(duration)], serial, host)
    time.sleep(0.12)


def key(serial, host, name):
    adb(["input", "keyevent", name], serial, host)
    time.sleep(0.4)


def start_home(serial, host, cold):
    power = adb_capture(["dumpsys", "power"], serial, host)
    if "mWakefulness=Dozing" in power or "mWakefulness=Asleep" in power:
        raise RuntimeError("phone screen is off; unlock it before measuring")
    if cold:
        adb(["am", "force-stop", PKG], serial, host)
    adb(["am", "start", "-W", "-n", LAUNCHER], serial, host)
    time.sleep(1.0)
    key(serial, host, "KEYCODE_BACK")
    key(serial, host, "KEYCODE_BACK")
    time.sleep(0.8)
    window = adb_capture(["dumpsys", "window"], serial, host)
    focus = re.search(r"mCurrentFocus=([^\n]+)", window)
    if focus and "NotificationShade" in focus.group(1):
        raise RuntimeError("notification shade is open; close it before measuring")


def top_package(serial, host):
    activity = adb_capture(["dumpsys", "activity", "activities"], serial, host)
    match = re.search(r"(?:topResumedActivity=|ResumedActivity: )ActivityRecord\{[^}]*? u\d+ ([^/]+)/", activity)
    if match:
        return match.group(1)
    window = adb_capture(["dumpsys", "window"], serial, host)
    match = re.search(r"mFocusedApp=ActivityRecord\{[^}]*? u\d+ ([^/]+)/", window)
    return match.group(1) if match else None


def ensure_launcher(serial, host):
    package = top_package(serial, host)
    if package != PKG:
        start_home(serial, host, False)
        raise RuntimeError(f"left the launcher for {package}")


def scenario(serial, host, width, height, settings):
    x = width // 2
    for _ in range(5):
        adb(["input", "swipe", str(int(width * 0.8)), str(int(height * 0.55)),
             str(int(width * 0.2)), str(int(height * 0.55)), "260"], serial, host)
        time.sleep(0.12)
    ensure_launcher(serial, host)
    if settings:
        opened = adb(["am", "start", "-W", "-n", SETTINGS], serial, host)
        if opened.returncode == 0:
            time.sleep(1.0)
            for _ in range(5):
                swipe(serial, host, x, int(height * 0.76), int(height * 0.30))
            key(serial, host, "KEYCODE_BACK")
            time.sleep(0.5)
    start_home(serial, host, False)
    ensure_launcher(serial, host)


def parse_gfx(text):
    def num(pattern, cast=float, default=None):
        match = re.search(pattern, text, re.MULTILINE)
        return cast(match.group(1)) if match else default

    return {
        "frames": num(r"Total frames rendered:\s*(\d+)", int, 0),
        "janky_pct": num(r"Janky frames:\s*\d+\s*\(([\d.]+)%\)"),
        "legacy_pct": num(r"Janky frames \(legacy\):\s*\d+\s*\(([\d.]+)%\)"),
        "p50_ms": num(r"50th percentile:\s*(\d+)ms", int),
        "p90_ms": num(r"90th percentile:\s*(\d+)ms", int),
        "p95_ms": num(r"95th percentile:\s*(\d+)ms", int),
        "p99_ms": num(r"99th percentile:\s*(\d+)ms", int),
        "slow_ui": num(r"Number Slow UI thread:\s*(\d+)", int, 0),
        "slow_draw": num(r"Number Slow issue draw commands:\s*(\d+)", int, 0),
        "slow_bitmap": num(r"Number Slow bitmap uploads:\s*(\d+)", int, 0),
        "gpu_mb": num(r"Total GPU memory usage:\s*\n?\s*\d+ bytes, ([\d.]+) MB"),
    }


def parse_pss(text):
    match = re.search(r"^\s*TOTAL\s+(\d+)", text, re.MULTILINE)
    return int(match.group(1)) if match else None


def run_once(args, index, width, height, results_dir):
    serial, host = args.serial, args.host
    start_home(serial, host, args.cold)
    pid = adb_capture(["pidof", PKG], serial, host).strip()
    before = adb_capture(["dumpsys", "meminfo", PKG], serial, host)
    adb(["dumpsys", "gfxinfo", PKG, "reset"], serial, host)
    time.sleep(0.4)
    scenario(serial, host, width, height, not args.no_settings)
    time.sleep(args.settle)
    gfx = adb_capture(["dumpsys", "gfxinfo", PKG], serial, host)
    mem = adb_capture(["dumpsys", "meminfo", PKG], serial, host)
    (results_dir / f"{args.label}-{index}-before-meminfo.txt").write_text(before)
    (results_dir / f"{args.label}-{index}-gfxinfo.txt").write_text(gfx)
    (results_dir / f"{args.label}-{index}-meminfo.txt").write_text(mem)
    metrics = parse_gfx(gfx)
    metrics["pid"] = pid
    metrics["pss_before_kb"] = parse_pss(before)
    metrics["pss_kb"] = parse_pss(mem)
    metrics["run"] = index
    return metrics


def median(values):
    values = [v for v in values if v is not None]
    return statistics.median(values) if values else None


def main():
    parser = argparse.ArgumentParser(description="Measure Supernova++ home/drawer/settings rendering.")
    parser.add_argument("--label", default="render", help="result label")
    parser.add_argument("--runs", type=int, default=3)
    parser.add_argument("--serial", default=os.environ.get("ADB_SERIAL", ""))
    parser.add_argument("--host", default=os.environ.get("ADB_HOST") or None)
    parser.add_argument("--out", default="perf-results")
    parser.add_argument("--cold", action="store_true", help="force-stop before each run")
    parser.add_argument("--no-settings", action="store_true", help="skip the Settings scroll leg")
    parser.add_argument("--settle", type=float, default=20.0, help="seconds before the final memory read")
    args = parser.parse_args()
    if not args.serial:
        parser.error("set ADB_SERIAL or pass --serial")

    width, height = screen_size(args.serial, args.host)
    results_dir = Path(args.out)
    results_dir.mkdir(parents=True, exist_ok=True)
    rows = []
    for index in range(1, args.runs + 1):
        print(f"run {index}/{args.runs} ({width}x{height})", flush=True)
        rows.append(run_once(args, index, width, height, results_dir))

    keys = ["janky_pct", "legacy_pct", "p95_ms", "p99_ms", "slow_ui", "slow_draw", "slow_bitmap", "gpu_mb", "pss_before_kb", "pss_kb"]
    med = {key: median([row[key] for row in rows]) for key in keys}
    stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
    stem = f"{args.label}-{stamp}"
    md = results_dir / f"{stem}.md"
    csv = results_dir / f"{stem}.csv"
    lines = [
        f"# Render measurement: {args.label}",
        "",
        f"- device: `{args.serial}`",
        f"- screen: {width}x{height}",
        f"- runs: {args.runs}",
        f"- cold start: {args.cold}",
        "",
        "| run | pid | frames | janky % | legacy % | p50 | p90 | p95 | p99 | slow UI | slow draw | slow bitmap | GPU MB | PSS before | PSS after |",
        "|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for row in rows:
        lines.append(
            f"| {row['run']} | {row['pid'] or '-'} | {row['frames']} | {row['janky_pct']} | {row['legacy_pct']} | "
            f"{row['p50_ms']} | {row['p90_ms']} | {row['p95_ms']} | {row['p99_ms']} | "
            f"{row['slow_ui']} | {row['slow_draw']} | {row['slow_bitmap']} | {row['gpu_mb']} | "
            f"{row['pss_before_kb']} | {row['pss_kb']} |"
        )
    lines += ["", "## Median", ""]
    lines += [f"- {key}: {value}" for key, value in med.items()]
    lines += ["", "Raw gfxinfo/meminfo captures are beside this report."]
    md.write_text("\n".join(lines) + "\n")
    header = ["run", "pid", "frames", "janky_pct", "legacy_pct", "p50_ms", "p90_ms", "p95_ms", "p99_ms", "slow_ui", "slow_draw", "slow_bitmap", "gpu_mb", "pss_before_kb", "pss_kb"]
    csv.write_text("\n".join([",".join(header)] + [",".join(str(row.get(k, "")) for k in header) for row in rows]) + "\n")
    print(md.read_text())
    return 0


if __name__ == "__main__":
    sys.exit(main())
