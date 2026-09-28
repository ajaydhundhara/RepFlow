#!/usr/bin/env python3
"""External debug-device lifecycle driver. No instrumentation runs during termination/recovery.
All subprocess arguments are literal arrays; no arbitrary shell commands or production packages.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sqlite3
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.repflow.app.debug"
LABELS = {"HOLD": "Hold", "PREPARE_EXERCISE": "Get ready", "REP_GAP": "Rest between reps",
          "SET_REST": "Rest between sets", "EXERCISE_REST": "Next exercise in",
          "PAUSED": "Paused", "COMPLETED": "Workout complete"}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="Explicit designated emulator/test-phone serial")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--package", required=True, choices=[PACKAGE])
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--mechanism", required=True, choices=["process-death", "force-stop", "system-stop", "reboot"])
    parser.add_argument("--phase", choices=LABELS, default="HOLD")
    parser.add_argument("--seed-test-routine", action="store_true", help="Replace debug test data BEFORE the scenario; never between termination and recovery")
    parser.add_argument("--allow-reboot", action="store_true", help="Explicit opt-in for rebooting this designated device")
    parser.add_argument("--lock-seconds", type=int, choices=range(0, 21), default=0, help="Optional short screen-lock smoke before termination; use HOLD")
    parser.add_argument("--background-seconds", type=int, choices=range(0, 21), default=0, help="Optional app-switch smoke before termination; use HOLD")
    parser.add_argument("--notification-permission", choices=["granted", "denied"], default="granted")
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if args.mechanism == "reboot" and not args.allow_reboot:
        parser.error("Reboot requires --allow-reboot on a designated test device")
    def adb(*parts, binary=False, check=True):
        result = subprocess.run([args.adb, "-s", args.serial, *parts], capture_output=True, timeout=90)
        if check and result.returncode:
            raise RuntimeError(f"ADB {parts[0]} failed: {result.stderr.decode(errors='replace')}")
        return result.stdout if binary else result.stdout.decode(errors="replace").strip()
    def shell(*parts): return adb("shell", *parts)
    def pid(): return adb("shell", "pidof", PACKAGE, check=False)
    def ui():
        shell("uiautomator", "dump", "/sdcard/repflow-m4-window.xml")
        return ET.fromstring(shell("cat", "/sdcard/repflow-m4-window.xml"))
    def node(label, timeout=40):
        until = time.monotonic() + timeout
        while time.monotonic() < until:
            root = ui()
            for item in root.iter("node"):
                if item.get("text") in ((label,) if isinstance(label, str) else label) and item.get("enabled") == "true": return item
            time.sleep(.25)
        raise AssertionError(f"Expected visible control/phase: {label}")
    def tap(label):
        item = node(label)
        bounds = list(map(int, re.findall(r"\d+", item.get("bounds"))))
        shell("input", "tap", str((bounds[0]+bounds[2])//2), str((bounds[1]+bounds[3])//2))
    def launch(): shell("am", "start", "-W", "-n", PACKAGE + "/com.repflow.app.MainActivity")
    def stopped_checkpoint():
        # The process is stopped: copy database + WAL as one quiescent snapshot. Never store names.
        assert not pid(), "Database snapshot requires the target process to be stopped"
        with tempfile.TemporaryDirectory(prefix="repflow-m4-") as folder:
            for name in ("repflow.db", "repflow.db-wal"):
                content = adb("exec-out", "run-as", PACKAGE, "cat", "databases/" + name, binary=True, check=False)
                if content and not content.startswith(b"cat:"): Path(folder, name).write_bytes(content)
            with sqlite3.connect(str(Path(folder, "repflow.db"))) as db:
                row = db.execute("select checkpointJson from checkpoints order by updatedAt desc limit 1").fetchone()
                assert row, "A durable checkpoint must exist"
                data = json.loads(row[0])
                # Explicit allowlist: exclude snapshot, session identity and exercise content.
                return {key: data[key] for key in ("phase", "revision", "remainingMs", "completedReps", "completedSets", "completedExercises", "deliberatelyPaused", "saved")}
    report = {"mechanism": args.mechanism, "phase": args.phase, "result": "FAIL", "physical_validation": False}
    args.output.mkdir(parents=True, exist_ok=True)
    try:
        assert shell("run-as", PACKAGE, "id").startswith("uid="), "Requires the debuggable package"
        installed = shell("pm", "path", PACKAGE).splitlines()[0].removeprefix("package:")
        digest = hashlib.sha256(adb("exec-out", "cat", installed, binary=True)).hexdigest()
        assert digest == hashlib.sha256(args.apk.read_bytes()).hexdigest(), "Installed APK differs from --apk"
        report.update(guidance="Tones; voice disabled by fixture" if args.seed_test_routine else "Manually configured; record voice separately", battery_saver=shell("settings", "get", "global", "low_power"), apk_sha256=digest, model=shell("getprop", "ro.product.model"), build=shell("getprop", "ro.build.fingerprint"), api=shell("getprop", "ro.build.version.sdk"))
        if args.seed_test_routine:
            shell("am", "force-stop", PACKAGE)  # Setup only, not the tested termination.
            output = shell("am", "instrument", "-w", "-e", "class", "com.repflow.app.LifecycleDriverSetup", "-e", "m4Seed", "replace-debug-test-data", "-e", "m4Phase", args.phase, PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner")
            assert "OK (1 test)" in output, "Driver seeding failed"
        if int(report["api"]) >= 33:
            shell("pm", "grant" if args.notification_permission == "granted" else "revoke", PACKAGE, "android.permission.POST_NOTIFICATIONS")
        report["notification_permission"] = args.notification_permission
        launch(); tap("Start workout")
        if args.notification_permission == "denied" and int(report["api"]) >= 33:
            tap(("Don't allow", "Don’t allow"))
            node("Notifications are off. Use the in-app workout controls.")
        if args.phase == "PAUSED": node("Hold"); tap("Pause")
        node(LABELS[args.phase]); time.sleep(.5)
        if args.lock_seconds or args.background_seconds:
            assert args.phase == "HOLD" and args.lock_seconds + args.background_seconds <= 20
            original_pid = pid()
            if args.background_seconds:
                shell("input", "keyevent", "KEYCODE_HOME"); time.sleep(args.background_seconds); launch(); node("Hold")
            if args.lock_seconds:
                shell("input", "keyevent", "KEYCODE_SLEEP"); time.sleep(args.lock_seconds)
                shell("input", "keyevent", "KEYCODE_WAKEUP"); shell("wm", "dismiss-keyguard"); node("Hold")
            assert pid() == original_pid, "The live process changed during the continuity smoke"
            report.update(lock_seconds=args.lock_seconds, background_seconds=args.background_seconds, continuity_same_process=True)
        power = shell("dumpsys", "power")
        report["wake_lock_before_interruption"] = any("PARTIAL_WAKE_LOCK" in line and "RepFlow:Workout" in line for line in power.splitlines())
        report["termination_started_from"] = LABELS[args.phase]
        # Instrumentation has already exited. Only the real app/service process is terminated here.
        if args.mechanism == "process-death":
            target_pid = pid()
            assert re.fullmatch(r"\d+", target_pid), "Expected exactly one target process"
            shell("run-as", PACKAGE, "kill", "-9", target_pid)
        elif args.mechanism == "force-stop": shell("am", "force-stop", PACKAGE)
        elif args.mechanism == "system-stop": shell("cmd", "activity", "stop-app", PACKAGE)
        else:
            adb("reboot"); adb("wait-for-device")
            until = time.monotonic() + 120
            while shell("getprop", "sys.boot_completed") != "1":
                if time.monotonic() > until: raise TimeoutError("Device boot did not finish")
                time.sleep(1)
        time.sleep(2)
        assert not pid(), "App unexpectedly restarted without a user action"
        report["stored_before_reopen"] = stopped_checkpoint()
        assert report["stored_before_reopen"]["phase"] == args.phase
        launch()
        if args.phase == "COMPLETED":
            node("Workout complete")
            if args.seed_test_routine:
                (args.output / "terminal.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
        else:
            node("Paused")
            if args.seed_test_routine:
                (args.output / "recovery.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
            tap("Resume"); node("Ready to resume", timeout=6)
            # End immediately after the observed preparation, before another configured hold finishes.
            tap("Pause"); node("Paused")
        time.sleep(1)
        power = shell("dumpsys", "power")
        report["wake_lock_after_pause_or_terminal"] = any("PARTIAL_WAKE_LOCK" in line and "RepFlow:Workout" in line for line in power.splitlines())
        assert not report["wake_lock_after_pause_or_terminal"], "RepFlow retained CPU wakefulness after pausing"
        # This explicit cleanup termination permits a quiescent post-recovery DB snapshot.
        shell("am", "force-stop", PACKAGE); time.sleep(.5)
        report["stored_after_recovery"] = stopped_checkpoint()
        for key in ("completedReps", "completedSets", "completedExercises"):
            assert report["stored_after_recovery"][key] == report["stored_before_reopen"][key], "Recovery credited unobserved work"
        report["result"] = "PASS"
    except Exception as error:
        report["error"] = str(error)
        raise
    finally:
        (args.output / "result.json").write_text(json.dumps(report, indent=2) + "\n")

if __name__ == "__main__": main()
