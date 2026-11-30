#!/usr/bin/env python3
"""Non-destructive acceptance checks for ORION on the target Infinix/Termux device.

The default run executes the full local Python test runner and collects device,
memory, lock, model, thermal and storage diagnostics. Microphone and notification
actions are opt-in because they invoke Android permissions or show a notification.
"""
from __future__ import annotations

import argparse
import json
import os
import platform
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from urllib.request import HTTPRedirectHandler


class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def command(args, timeout=8):
    try:
        result = subprocess.run(args, capture_output=True, text=True, timeout=timeout, check=False)
        return {"returncode": result.returncode, "stdout": result.stdout.strip()[:4000],
                "stderr": result.stderr.strip()[:1000]}
    except (OSError, subprocess.TimeoutExpired) as exc:
        return {"error": type(exc).__name__, "message": str(exc)[:500]}


def read_meminfo():
    values = {}
    try:
        for line in Path("/proc/meminfo").read_text().splitlines():
            key, _, rest = line.partition(":")
            fields = rest.strip().split()
            if fields and fields[0].isdigit():
                values[key] = int(fields[0]) * 1024
    except OSError:
        pass
    return values


def thermal_zones():
    readings = []
    for path in Path("/sys/class/thermal").glob("thermal_zone*/temp"):
        try:
            raw = int(path.read_text().strip())
            celsius = raw / 1000 if abs(raw) > 1000 else float(raw)
            if -20 <= celsius <= 150:
                readings.append({"zone": path.parent.name, "celsius": round(celsius, 1)})
        except (OSError, ValueError):
            continue
    return readings


def http_json(url, payload=None, timeout=4):
    opener = urllib.request.build_opener(_NoRedirect())
    data = None if payload is None else json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(
        url, data=data,
        headers={"Content-Type": "application/json"} if data is not None else {},
        method="POST" if data is not None else "GET",
    )
    with opener.open(request, timeout=timeout) as response:
        if response.status != 200:
            raise RuntimeError(f"HTTP {response.status}")
        raw = response.read(64 * 1024 + 1)
        if len(raw) > 64 * 1024:
            raise RuntimeError("Réponse HTTP trop volumineuse")
        return json.loads(raw.decode("utf-8"))


def main():
    parser = argparse.ArgumentParser(description="Validation d'acceptation ORION sur Infinix X6725")
    parser.add_argument("--data", default=os.environ.get("ORION_DATA_ROOT", str(Path.home() / "ORION_DATA")))
    parser.add_argument("--model", action="store_true", help="Tester aussi la génération Qwen locale")
    parser.add_argument("--voice", action="store_true", help="Demander une écoute unique puis tester la synthèse vocale")
    parser.add_argument("--notifications", action="store_true", help="Afficher une notification Android de test")
    parser.add_argument("--web", action="store_true", help="Tester l'interface JARVIS déjà démarrée sur localhost:8002")
    parser.add_argument("--skip-tests", action="store_true", help="Ne pas exécuter la suite Python complète")
    args = parser.parse_args()

    root = Path(args.data).expanduser()
    report = {
        "timestamp": int(time.time()),
        "device": {},
        "resources": {},
        "checks": {},
        "limitations": [],
    }
    getprop_model = command(["getprop", "ro.product.model"])
    getprop_android = command(["getprop", "ro.build.version.release"])
    report["device"] = {
        "model": getprop_model.get("stdout"),
        "android": getprop_android.get("stdout"),
        "machine": platform.machine(),
        "system": platform.platform(),
        "expected_infinix_x6725": "X6725" in (getprop_model.get("stdout") or "").upper(),
        "android_15": (getprop_android.get("stdout") or "").startswith("15"),
    }

    memory = read_meminfo()
    disk = shutil.disk_usage(root if root.exists() else root.parent)
    report["resources"] = {
        "ram_total_bytes": memory.get("MemTotal"),
        "ram_available_bytes": memory.get("MemAvailable"),
        "storage_total_bytes": disk.total,
        "storage_free_bytes": disk.free,
        "thermal_zones": thermal_zones(),
        "battery": command(["termux-battery-status"], timeout=8),
    }

    if not args.skip_tests:
        runner = Path(__file__).resolve().with_name("run_termux_checks.sh")
        report["checks"]["python_full_suite"] = command(["bash", str(runner)], timeout=900)
    else:
        report["checks"]["python_full_suite"] = {"state": "SKIPPED"}

    try:
        from orion_memory import PortableMemoryRepository
        memory_repo = PortableMemoryRepository(root)
        report["checks"]["memory_integrity"] = memory_repo.inspect_integrity()
    except Exception as exc:
        report["checks"]["memory_integrity"] = {"error": type(exc).__name__, "message": str(exc)[:500]}

    try:
        from orion_termux_control import status
        report["checks"]["runtime_lifecycle"] = status(root)
    except Exception as exc:
        report["checks"]["runtime_lifecycle"] = {"error": type(exc).__name__, "message": str(exc)[:500]}

    port = int(os.environ.get("ORION_QWEN_PORT", "8080"))
    base = f"http://127.0.0.1:{port}"
    try:
        report["checks"]["qwen_health"] = http_json(base + "/health")
        if args.model:
            completion = http_json(base + "/v1/chat/completions", {
                "model": "local",
                "messages": [{"role": "user", "content": "Réponds exactement ORION_OK."}],
                "temperature": 0,
                "max_tokens": 24,
            }, timeout=45)
            choices = completion.get("choices") or []
            answer = ""
            if choices and isinstance(choices[0], dict):
                answer = str((choices[0].get("message") or {}).get("content", ""))
            report["checks"]["qwen_generation"] = {
                "response_received": bool(choices),
                "expected_marker": "ORION_OK" in answer.upper(),
                "model": str(completion.get("model", ""))[:100],
            }
    except Exception as exc:
        report["checks"]["qwen_health"] = {"error": type(exc).__name__, "message": str(exc)[:500]}
        if args.model:
            report["checks"]["qwen_generation"] = {"state": "BLOCKED"}

    if args.web:
        try:
            report["checks"]["jarvis_web"] = {
                "health": http_json("http://127.0.0.1:8002/health"),
                "status": http_json("http://127.0.0.1:8002/api/status"),
            }
            with urllib.request.urlopen("http://127.0.0.1:8002/", timeout=5) as response:
                page = response.read(256 * 1024).decode("utf-8", "replace")
            report["checks"]["jarvis_web"]["page_has_orion_title"] = "ORION" in page
        except Exception as exc:
            report["checks"]["jarvis_web"] = {"error": type(exc).__name__, "message": str(exc)[:500]}

    if args.voice:
        report["checks"]["voice"] = {
            "speech_to_text": command(["termux-speech-to-text"], timeout=35),
            "tts": command(["termux-tts-speak", "Test ORION. Synthèse vocale opérationnelle."], timeout=15),
        }
    else:
        report["limitations"].append("Voix non testée: relancer avec --voice après autorisation microphone.")

    if args.notifications:
        report["checks"]["notification"] = command([
            "termux-notification", "--id", "8025", "--title", "ORION — test",
            "--content", "Notification de validation ORION.",
        ], timeout=10)
    else:
        report["limitations"].append("Notification Android non envoyée: relancer avec --notifications.")

    required = ["python_full_suite", "memory_integrity", "runtime_lifecycle", "qwen_health"]
    if args.model:
        required.append("qwen_generation")
    if args.web:
        required.append("jarvis_web")
    if args.voice:
        required.append("voice")
    if args.notifications:
        required.append("notification")
    failures = []
    if not report["device"]["expected_infinix_x6725"]:
        failures.append("device_model_mismatch")
    if not report["device"]["android_15"]:
        failures.append("android_version_mismatch")
    for key in required:
        item = report["checks"].get(key, {})
        if item.get("error"):
            failures.append(key)
            continue
        if key == "python_full_suite" and item.get("returncode") != 0:
            failures.append(key)
        elif key == "memory_integrity" and (
            not isinstance(item.get("corrupt_records"), int) or item.get("corrupt_records", 0) != 0
        ):
            failures.append(key)
        elif key == "qwen_generation" and (
            not item.get("response_received") or not item.get("expected_marker")
        ):
            failures.append(key)
        elif key == "jarvis_web" and not item.get("page_has_orion_title"):
            failures.append(key)
        elif key == "voice" and (
            item.get("speech_to_text", {}).get("error")
            or item.get("speech_to_text", {}).get("returncode") != 0
            or not item.get("speech_to_text", {}).get("stdout")
            or item.get("tts", {}).get("error")
            or item.get("tts", {}).get("returncode") != 0
        ):
            failures.append(key)
        elif key == "notification" and item.get("returncode") != 0:
            failures.append(key)

    full_profile = (
        not args.skip_tests and args.model and args.web and args.voice and args.notifications
    )
    report["summary"] = {
        "state": "FAIL" if failures else ("PASS" if full_profile else "PARTIAL"),
        "failed_checks": failures,
        "device_match": report["device"]["expected_infinix_x6725"],
        "full_profile": full_profile,
    }

    output_dir = root / "data" / "reports"
    output_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
    os.chmod(output_dir, 0o700)
    output = output_dir / f"infinix-acceptance-{report['timestamp']}.json"
    temporary = output.with_suffix(".tmp")
    temporary.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    os.chmod(temporary, 0o600)
    os.replace(temporary, output)
    print(json.dumps(report["summary"], ensure_ascii=False, indent=2))
    print(f"Rapport complet : {output}")
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
