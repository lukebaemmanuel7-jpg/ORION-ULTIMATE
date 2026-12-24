#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""ORION OSCE Physical Device Verification Utility (v3.6.1-R1).

Strictly non-destructive script meant to be run manually by the user inside
Termux ARM64 (e.g. Infinix X6725). Executes 6 real independent native checks
against the installed scientific libraries without ever reporting fallback as
native execution.
"""

from __future__ import annotations

import json
import os
import platform
import sys
import time
from typing import Any, Callable, Dict


def _run_check(name: str, pkg: str, fn: Callable[[], Dict[str, Any]]) -> Dict[str, Any]:
    t0 = time.perf_counter()
    try:
        details = fn()
        latency_ms = round((time.perf_counter() - t0) * 1000, 2)
        return {
            "name": name,
            "package": pkg,
            "installed": True,
            "passed": bool(details["passed"]),
            "version": details["version"],
            "modulePath": details["modulePath"],
            "calculation": details["calculation"],
            "result": details["result"],
            "latencyMs": latency_ms,
            "error": None,
        }
    except ImportError as exc:
        latency_ms = round((time.perf_counter() - t0) * 1000, 2)
        return {
            "name": name,
            "package": pkg,
            "installed": False,
            "passed": False,
            "version": None,
            "modulePath": None,
            "calculation": None,
            "result": None,
            "latencyMs": latency_ms,
            "error": str(exc),
        }
    except Exception as exc:
        latency_ms = round((time.perf_counter() - t0) * 1000, 2)
        return {
            "name": name,
            "package": pkg,
            "installed": True,
            "passed": False,
            "version": None,
            "modulePath": None,
            "calculation": None,
            "result": None,
            "latencyMs": latency_ms,
            "error": str(exc),
        }


def check_numpy() -> Dict[str, Any]:
    import numpy as np  # type: ignore

    mat = np.array([[1.0, 2.0], [3.0, 4.0]], dtype=float)
    total = float(mat.sum())
    trace = float(np.trace(mat))
    return {
        "version": getattr(np, "__version__", "unknown"),
        "modulePath": getattr(np, "__file__", "builtin"),
        "calculation": "sum([[1,2],[3,4]])==10 & trace==5",
        "result": {"sum": total, "trace": trace},
        "passed": total == 10.0 and trace == 5.0,
    }


def check_sympy() -> Dict[str, Any]:
    import sympy as sp  # type: ignore

    x = sp.Symbol("x")
    factored = str(sp.factor(x**2 + 2 * x + 1))
    return {
        "version": getattr(sp, "__version__", "unknown"),
        "modulePath": getattr(sp, "__file__", "builtin"),
        "calculation": "factor(x^2 + 2x + 1) == (x + 1)**2",
        "result": {"factored": factored},
        "passed": factored == "(x + 1)**2",
    }


def check_scipy() -> Dict[str, Any]:
    import scipy  # type: ignore
    from scipy import integrate  # type: ignore

    val, err = integrate.quad(lambda v: v**2, 0.0, 1.0)
    return {
        "version": getattr(scipy, "__version__", "unknown"),
        "modulePath": getattr(scipy, "__file__", "builtin"),
        "calculation": "scipy.integrate.quad(x^2, 0, 1) ~= 1/3",
        "result": {"integral": float(val), "estimatedError": float(err)},
        "passed": abs(float(val) - (1.0 / 3.0)) < 1e-6,
    }


def check_pandas() -> Dict[str, Any]:
    import pandas as pd  # type: ignore

    df = pd.DataFrame([{"k": "a", "v": 10}, {"k": "a", "v": 20}, {"k": "b", "v": 5}])
    grouped = df.groupby("k")["v"].sum().to_dict()
    return {
        "version": getattr(pd, "__version__", "unknown"),
        "modulePath": getattr(pd, "__file__", "builtin"),
        "calculation": "groupby('k')['v'].sum() -> {a: 30, b: 5}",
        "result": grouped,
        "passed": grouped.get("a") == 30 and grouped.get("b") == 5,
    }


def check_statsmodels() -> Dict[str, Any]:
    import numpy as np  # type: ignore
    import statsmodels.api as sm  # type: ignore

    y = np.array([2.0, 4.0, 6.0, 8.0, 10.0])
    x = sm.add_constant(np.array([1.0, 2.0, 3.0, 4.0, 5.0]))
    res = sm.OLS(y, x).fit()
    return {
        "version": getattr(sm, "__version__", "unknown"),
        "modulePath": getattr(sm, "__file__", "builtin"),
        "calculation": "OLS(y=2x) -> intercept=0, slope=2, R2=1",
        "result": {"params": [float(p) for p in res.params], "r2": float(res.rsquared)},
        "passed": abs(float(res.rsquared) - 1.0) < 1e-6 and abs(float(res.params[1]) - 2.0) < 1e-5,
    }


def check_ortools() -> Dict[str, Any]:
    import ortools  # type: ignore
    from ortools.linear_solver import pywraplp  # type: ignore

    solver = pywraplp.Solver.CreateSolver("GLOP")
    if not solver:
        raise RuntimeError("GLOP_SOLVER_UNAVAILABLE")
    x = solver.NumVar(0, 10, "x")
    y = solver.NumVar(0, 10, "y")
    solver.Add(x + 2 * y <= 14)
    solver.Add(3 * x + y <= 18)
    solver.Maximize(3 * x + 4 * y)
    status = solver.Solve()
    obj = float(solver.Objective().Value())
    return {
        "version": getattr(ortools, "__version__", "unknown"),
        "modulePath": getattr(ortools, "__file__", "builtin"),
        "calculation": "GLOP Max(3x+4y) -> 32.4",
        "result": {"status": int(status), "objective": obj, "x": float(x.solution_value()), "y": float(y.solution_value())},
        "passed": status == pywraplp.Solver.OPTIMAL and abs(obj - 32.4) < 1e-3,
    }


def check_polars() -> Dict[str, Any]:
    import polars as pl  # type: ignore

    df = pl.DataFrame([{"k": "a", "v": 10}, {"k": "a", "v": 20}, {"k": "b", "v": 5}])
    grouped = {row["k"]: row["sum"] for row in df.group_by("k").agg(pl.col("v").sum().alias("sum")).to_dicts()}
    return {
        "version": getattr(pl, "__version__", "unknown"),
        "modulePath": getattr(pl, "__file__", "builtin"),
        "calculation": "Polars group_by('k').agg(sum) -> {a: 30, b: 5}",
        "result": grouped,
        "passed": grouped.get("a") == 30 and grouped.get("b") == 5,
    }


def check_sklearn() -> Dict[str, Any]:
    import sklearn  # type: ignore
    from sklearn.linear_model import Ridge  # type: ignore

    model = Ridge(alpha=1e-6).fit([[1.0], [2.0], [3.0]], [2.0, 4.0, 6.0])
    coef = float(model.coef_[0])
    return {
        "version": getattr(sklearn, "__version__", "unknown"),
        "modulePath": getattr(sklearn, "__file__", "builtin"),
        "calculation": "Ridge(y=2x) -> coef~=2.0",
        "result": {"coef": coef, "intercept": float(model.intercept_)},
        "passed": abs(coef - 2.0) < 1e-4,
    }


def check_matplotlib() -> Dict[str, Any]:
    import io
    import matplotlib  # type: ignore

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt  # type: ignore

    fig, ax = plt.subplots(figsize=(2, 1.5))
    ax.plot([0, 1, 2], [0, 1, 4])
    buf = io.StringIO()
    fig.savefig(buf, format="svg")
    plt.close(fig)
    svg = buf.getvalue()
    return {
        "version": getattr(matplotlib, "__version__", "unknown"),
        "modulePath": getattr(matplotlib, "__file__", "builtin"),
        "calculation": "Agg SVG render of y=x^2",
        "result": {"svgBytes": len(svg.encode("utf-8"))},
        "passed": "<svg" in svg,
    }


def check_plotly() -> Dict[str, Any]:
    import plotly  # type: ignore
    import plotly.graph_objects as go  # type: ignore

    fig = go.Figure(data=[go.Scatter(x=[1, 2, 3], y=[2, 4, 6])])
    raw = fig.to_json()
    return {
        "version": getattr(plotly, "__version__", "unknown"),
        "modulePath": getattr(plotly, "__file__", "builtin"),
        "calculation": "go.Figure(Scatter) JSON export",
        "result": {"jsonBytes": len(raw.encode("utf-8"))},
        "passed": '"data"' in raw and '"scatter"' in raw,
    }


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

    checks = [
        _run_check("NumPy", "numpy", check_numpy),
        _run_check("SymPy", "sympy", check_sympy),
        _run_check("SciPy", "scipy", check_scipy),
        _run_check("pandas", "pandas", check_pandas),
        _run_check("Polars", "polars", check_polars),
        _run_check("statsmodels", "statsmodels", check_statsmodels),
        _run_check("scikit-learn", "sklearn", check_sklearn),
        _run_check("OR-Tools", "ortools", check_ortools),
        _run_check("Matplotlib", "matplotlib", check_matplotlib),
        _run_check("Plotly", "plotly", check_plotly),
    ]
    installed = sum(1 for c in checks if c["installed"])
    passed = sum(1 for c in checks if c["passed"])

    payload = {
        "schema": "orion.osce.device_verify.v3.6.1-r2",
        "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "system": system_info,
        "summary": {
            "total": len(checks),
            "nativeInstalled": installed,
            "nativePassed": passed,
            "allNativeOperational": passed == len(checks),
        },
        "checks": checks,
    }

    if json_mode:
        sys.stdout.write(json.dumps(payload, indent=2, allow_nan=False) + "\n")
        return 0

    print("==================================================================")
    print(" ORION OSCE v3.6.1-R1 — VÉRIFICATION NATIVE SUR APPAREIL")
    print("==================================================================")
    print(f"OS / Arch     : {system_info['os']} ({system_info['arch']})")
    print(f"Python        : {system_info['pythonVersion']}")
    print(f"Environnement : {'Termux Android' if is_termux else 'Hôte POSIX / Développement'}")
    print("------------------------------------------------------------------")
    for item in checks:
        if item["passed"]:
            print(f"  [NATIF OK] {item['name']:12} v{item['version']} ({item['latencyMs']} ms) | {item['calculation']}")
        elif item["installed"]:
            print(f"  [ÉCHEC]    {item['name']:12} erreur: {item['error']}")
        else:
            print(f"  [ABSENT]   {item['name']:12} non installé ({item['error']})")
    print("------------------------------------------------------------------")
    print(f"Bilan natif   : {passed}/{len(checks)} calculs natifs exécutés et validés.")
    print("==================================================================")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
