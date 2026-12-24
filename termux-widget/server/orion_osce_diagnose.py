#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""ORION OSCE Diagnostic Utility (v3.6.1-R1).

Strictly READ-ONLY environment audit for the 6 prioritized OSCE engines.
- Never writes files, never executes pkg/apt/pip, makes no network calls.
- Detects OS, architecture, Python version, executable and Termux prefix.
- Tests each library import individually and captures exact version/path/latency.
- Distinguishes NATIVE_AVAILABLE, FALLBACK_AVAILABLE and UNAVAILABLE.
- Runs a single read-only probe against orion_osce_bridge.py.
- Supports --json output for programmatic consumption by ORION CORE.
"""

from __future__ import annotations

import json
import os
import platform
import subprocess
import sys
import time
from pathlib import Path
from typing import Any, Dict, List

TARGET_ENGINES: List[Dict[str, Any]] = [
    {
        "id": "numpy",
        "name": "NumPy",
        "taskType": "matrix_operation",
        "fallbackSupported": True,
        "termuxNote": "pkg install python-numpy (à vérifier selon la version Python Termux)",
    },
    {
        "id": "sympy",
        "name": "SymPy",
        "taskType": "symbolic_simplify",
        "fallbackSupported": True,
        "termuxNote": "Pur Python : pkg install python-sympy ou pip install sympy",
    },
    {
        "id": "scipy",
        "name": "SciPy",
        "taskType": "numerical_integration",
        "fallbackSupported": True,
        "termuxNote": "pkg install python-scipy (à vérifier selon la version Python Termux)",
    },
    {
        "id": "pandas",
        "name": "pandas",
        "taskType": "data_aggregation",
        "fallbackSupported": True,
        "termuxNote": "pkg install python-pandas (dépend de NumPy ; à vérifier sur appareil)",
    },
    {
        "id": "polars",
        "name": "Polars",
        "taskType": "polars_aggregation",
        "fallbackSupported": True,
        "termuxNote": "pip install polars (roue ARM64 ; repli pur Python actif)",
    },
    {
        "id": "statsmodels",
        "name": "statsmodels",
        "taskType": "statistical_regression",
        "fallbackSupported": True,
        "termuxNote": "pip install statsmodels (requiert NumPy/SciPy compatibles)",
    },
    {
        "id": "sklearn",
        "name": "scikit-learn",
        "taskType": "ml_classification_regression",
        "fallbackSupported": True,
        "termuxNote": "pip install scikit-learn (requiert NumPy/SciPy ; repli pur Python actif)",
    },
    {
        "id": "ortools",
        "name": "OR-Tools",
        "taskType": "optimization_linear",
        "fallbackSupported": True,
        "termuxNote": "Pas de paquet Termux officiel garanti ; roue ARM64 bionic rare",
    },
    {
        "id": "matplotlib",
        "name": "Matplotlib",
        "taskType": "visualization_matplotlib",
        "fallbackSupported": True,
        "termuxNote": "pkg install python-matplotlib ou pip install matplotlib (backend Agg)",
    },
    {
        "id": "plotly",
        "name": "Plotly",
        "taskType": "visualization_plotly",
        "fallbackSupported": True,
        "termuxNote": "Pur Python : pip install plotly (spécification JSON déclarative)",
    },
]


def inspect_engine(spec: Dict[str, Any]) -> Dict[str, Any]:
    mod_id = spec["id"]
    t0 = time.perf_counter()
    try:
        mod = __import__(mod_id)
        latency_ms = round((time.perf_counter() - t0) * 1000, 2)
        return {
            "id": mod_id,
            "name": spec["name"],
            "taskType": spec["taskType"],
            "nativeAvailable": True,
            "nativeVersion": getattr(mod, "__version__", "unknown"),
            "modulePath": getattr(mod, "__file__", "builtin"),
            "importLatencyMs": latency_ms,
            "fallbackAvailable": bool(spec["fallbackSupported"]),
            "status": "NATIVE_AVAILABLE",
            "termuxNote": spec["termuxNote"],
            "error": None,
        }
    except Exception as exc:
        latency_ms = round((time.perf_counter() - t0) * 1000, 2)
        status = "FALLBACK_AVAILABLE" if spec["fallbackSupported"] else "UNAVAILABLE"
        return {
            "id": mod_id,
            "name": spec["name"],
            "taskType": spec["taskType"],
            "nativeAvailable": False,
            "nativeVersion": None,
            "modulePath": None,
            "importLatencyMs": latency_ms,
            "fallbackAvailable": bool(spec["fallbackSupported"]),
            "status": status,
            "termuxNote": spec["termuxNote"],
            "error": str(exc),
        }


def run_bridge_probe() -> Dict[str, Any]:
    bridge_path = Path(__file__).resolve().parent / "orion_osce_bridge.py"
    if not bridge_path.is_file():
        return {"bridgeFound": False, "ok": False, "error": "BRIDGE_SCRIPT_NOT_FOUND"}
    req = json.dumps({"taskType": "matrix_operation", "inputs": {"matrix": [[1, 2], [3, 4]]}})
    t0 = time.perf_counter()
    try:
        proc = subprocess.run(
            [sys.executable, str(bridge_path)],
            input=req,
            text=True,
            capture_output=True,
            timeout=10,
            check=False,
        )
        duration_ms = round((time.perf_counter() - t0) * 1000, 2)
        if proc.returncode != 0:
            return {
                "bridgeFound": True,
                "ok": False,
                "durationMs": duration_ms,
                "error": proc.stderr.strip() or f"exitCode={proc.returncode}",
            }
        data = json.loads(proc.stdout.strip())
        prov = data.get("provenance", {})
        return {
            "bridgeFound": True,
            "ok": bool(data.get("ok", False)),
            "executionMode": data.get("executionMode"),
            "engineUsed": data.get("engineUsed"),
            "durationMs": duration_ms,
            "coreValidated": bool(prov.get("coreValidated", False)),
            "requiresCoreValidation": bool(prov.get("requiresCoreValidation", True)),
            "stderrPresent": bool(proc.stderr.strip()),
        }
    except Exception as exc:
        return {"bridgeFound": True, "ok": False, "error": str(exc)}


def main() -> int:
    json_mode = "--json" in sys.argv
    prefix = os.environ.get("PREFIX", "")
    is_termux = prefix.startswith("/data/data/com.termux/files/usr")
    system_info = {
        "os": platform.system(),
        "arch": platform.machine(),
        "pythonVersion": platform.python_version(),
        "pythonExecutable": sys.executable,
        "isTermuxEnvironment": is_termux,
        "prefix": prefix or "standard-posix",
        "readOnlyMode": True,
    }

    engines = [inspect_engine(spec) for spec in TARGET_ENGINES]
    native_count = sum(1 for e in engines if e["nativeAvailable"])
    fallback_count = sum(1 for e in engines if not e["nativeAvailable"] and e["fallbackAvailable"])
    unavailable_count = sum(1 for e in engines if e["status"] == "UNAVAILABLE")
    probe = run_bridge_probe()

    if not probe.get("ok"):
        global_status = "DEGRADED_BRIDGE_ERROR"
    elif native_count == len(TARGET_ENGINES):
        global_status = "FULL_NATIVE_AVAILABLE"
    elif native_count > 0:
        global_status = "HYBRID_NATIVE_AND_FALLBACK"
    else:
        global_status = "FALLBACK_ONLY_READY"

    report = {
        "schema": "orion.osce.diagnose.v3.6.1-r2",
        "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "system": system_info,
        "globalStatus": global_status,
        "summary": {
            "totalEngines": len(TARGET_ENGINES),
            "nativeAvailableCount": native_count,
            "fallbackOnlyCount": fallback_count,
            "unavailableCount": unavailable_count,
        },
        "engines": engines,
        "bridgeProbe": probe,
    }

    if json_mode:
        sys.stdout.write(json.dumps(report, indent=2, allow_nan=False) + "\n")
        return 0

    print("=================================================================")
    print(" ORION OSCE v3.6.1-R1 — DIAGNOSTIC LECTURE SEULE")
    print("=================================================================")
    print(f"Système       : {system_info['os']} ({system_info['arch']})")
    print(f"Python        : {system_info['pythonVersion']} ({system_info['pythonExecutable']})")
    print(f"Environnement : {'Termux Android' if is_termux else 'Hôte POSIX / Développement'}")
    print(f"Statut global : {global_status}")
    print(f"Bilan         : {native_count} natifs, {fallback_count} fallback seul, {unavailable_count} indisponibles")
    print("-----------------------------------------------------------------")
    for eng in engines:
        if eng["nativeAvailable"]:
            print(f"  [NATIF]    {eng['name']:12} v{eng['nativeVersion']:10} ({eng['importLatencyMs']} ms)")
        else:
            print(f"  [FALLBACK] {eng['name']:12} module absent -> {eng['termuxNote']}")
    print("-----------------------------------------------------------------")
    print(f"Sonde bridge  : {'OK' if probe.get('ok') else 'ÉCHEC'} | mode={probe.get('executionMode')} | coreValidated={probe.get('coreValidated')}")
    print("=================================================================")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
