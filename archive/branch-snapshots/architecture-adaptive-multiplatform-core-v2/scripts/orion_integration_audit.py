#!/usr/bin/env python3
"""Read-only structural integration audit for ORION.

This checks repository wiring only. It never compiles, runs device code, reads
user data, generates an APK, or claims that runtime integrations work.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys


REQUIRED_FILES = (
    "settings.gradle.kts",
    "build.gradle.kts",
    "orion-core/build.gradle.kts",
    "android-app/app/build.gradle.kts",
    "termux-runtime/orion_termux_runtime.py",
    "termux-runtime/start_orion_termux.py",
    "termux-runtime/orion_memory_service.py",
    "termux-runtime/orion_federation.py",
    "termux-runtime/orion_voice_adapter.py",
    "docs/POINT_14_INTEGRATION_AND_RELEASE_VALIDATION.md",
    ".github/workflows/orion-core-jvm.yml",
    ".github/workflows/orion-termux-python.yml",
)

def check(root: Path) -> dict:
    errors: list[str] = []
    warnings: list[str] = []
    checks: dict[str, str] = {}

    def read(relative: str) -> str:
        path = root / relative
        if not path.is_file():
            errors.append(f"missing required file: {relative}")
            return ""
        try:
            return path.read_text(encoding="utf-8")
        except (OSError, UnicodeError) as exc:
            errors.append(f"cannot read {relative}: {type(exc).__name__}")
            return ""

    for relative in REQUIRED_FILES:
        if (root / relative).is_file():
            checks[f"file:{relative}"] = "PASS"
        else:
            errors.append(f"missing required file: {relative}")
            checks[f"file:{relative}"] = "FAIL"

    settings = read("settings.gradle.kts")
    core_build = read("orion-core/build.gradle.kts")
    android_build = read("android-app/app/build.gradle.kts")
    runtime = read("termux-runtime/orion_termux_runtime.py")
    launcher = read("termux-runtime/start_orion_termux.py")
    brain = read("reference/termux_3.0.1/brain.py")
    core_sources = list((root / "orion-core/src/main").rglob("*.kt")) if (root / "orion-core/src/main").exists() else []

    def expect(name: str, condition: bool, message: str, *, warning: bool = False) -> None:
        if condition:
            checks[name] = "PASS"
        else:
            checks[name] = "WARN" if warning else "FAIL"
            (warnings if warning else errors).append(message)

    expect("gradle:core-included", 'include(":orion-core"' in settings or '":orion-core"' in settings,
           "Gradle settings do not visibly include :orion-core.")
    expect("gradle:core-jvm", 'org.jetbrains.kotlin.jvm' in core_build and "jvmToolchain(17)" in core_build,
           "Shared CORE is not visibly configured as Kotlin/JVM with Java 17.")
    expect("android:depends-on-core", 'implementation(project(":orion-core"))' in android_build,
           "Android app does not visibly depend on the shared CORE.")
    expect("termux:facade", "OfflineConversationOrchestrator" in runtime and "OrionMemoryService" in runtime,
           "Termux facade is missing expected conversation or memory integration.")
    expect("termux:shared-data-root", "ORION_DATA_ROOT" in launcher and "ORION_DATA_ROOT" in brain,
           "Launcher and historical bridge do not both expose ORION_DATA_ROOT.")
    expect("termux:opt-in-bridge", "ORION_RUNTIME_V2" in brain,
           "Historical brain.py has no visible opt-in v2 switch.")
    expect("termux:no-daemon-default", '"background_daemon": False' in runtime,
           "Termux runtime does not explicitly report background daemon disabled.")
    expect("ci:core-workflow", " :orion-core:check" in read(".github/workflows/orion-core-jvm.yml"),
           "CORE workflow does not visibly execute :orion-core:check.")
    py_workflow = read(".github/workflows/orion-termux-python.yml")
    expect("ci:python-tests", "unittest discover" in py_workflow,
           "Termux workflow does not visibly discover Python unit tests.")
    expect("ci:no-apk-job", "assembleDebug" not in py_workflow and "assembleRelease" not in py_workflow,
           "Termux validation workflow unexpectedly contains an APK assembly task.")

    android_workflow_path = root / ".github/workflows/orion-android-compile.yml"
    expect("ci:android-workflow", android_workflow_path.is_file(),
           "Android compile/unit-test workflow is absent.", warning=True)

    forbidden = []
    for source in core_sources:
        try:
            text = source.read_text(encoding="utf-8")
        except (OSError, UnicodeError):
            errors.append(f"cannot inspect CORE source: {source.relative_to(root)}")
            continue
        if any(line.lstrip().startswith("import android.") or line.lstrip().startswith("import androidx.")
               for line in text.splitlines()):
            forbidden.append(str(source.relative_to(root)))
    expect("architecture:core-platform-neutral", not forbidden,
           "CORE imports Android APIs: " + ", ".join(forbidden))

    wrapper = (root / "gradlew").is_file() and (root / "gradle/wrapper/gradle-wrapper.properties").is_file()
    expect("build:gradle-wrapper", wrapper,
           "Gradle Wrapper is absent; local builds currently depend on an installed Gradle.", warning=True)

    if not (root / "reference/termux_3.0.1/brain.py").is_file():
        warnings.append("historical Termux brain.py not present; opt-in bridge check could not be confirmed.")
    return {
        "audit": "ORION structural integration audit",
        "scope": "read-only repository wiring; not compilation or runtime validation",
        "root": str(root),
        "checks": checks,
        "errors": errors,
        "warnings": warnings,
        "result": "FAIL" if errors else ("PASS_WITH_WARNINGS" if warnings else "PASS"),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--json", action="store_true", help="emit machine-readable JSON")
    args = parser.parse_args()
    report = check(args.root.resolve())
    if args.json:
        print(json.dumps(report, ensure_ascii=False, indent=2))
    else:
        print(report["audit"])
        print(f"Résultat : {report['result']}")
        for name, status in report["checks"].items():
            print(f"[{status}] {name}")
        for item in report["warnings"]:
            print(f"[WARN] {item}")
        for item in report["errors"]:
            print(f"[FAIL] {item}")
        print("Ce rapport ne valide ni build, ni tests, ni appareil, ni transport réseau.")
    return 1 if report["errors"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
