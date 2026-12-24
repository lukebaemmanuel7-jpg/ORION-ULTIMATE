#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Independent native execution tests for the 6 OSCE scientific engines.

When a library is not installed on the current host, the corresponding test is
explicitly skipped (unittest.SkipTest) and NEVER reported as a native pass.
"""

import json
import subprocess
import sys
import unittest
from pathlib import Path

BRIDGE_SCRIPT = Path(__file__).resolve().parents[1] / "server" / "orion_osce_bridge.py"


class OrionOsceNativeEnginesTests(unittest.TestCase):
    def _run_bridge(self, req: dict) -> dict:
        proc = subprocess.run(
            [sys.executable, str(BRIDGE_SCRIPT)],
            input=json.dumps(req),
            text=True,
            capture_output=True,
            timeout=15,
            check=False,
        )
        self.assertEqual(0, proc.returncode, proc.stderr)
        data = json.loads(proc.stdout.strip())
        self.assertFalse(data["provenance"]["coreValidated"])
        return data

    def test_numpy_native(self):
        try:
            import numpy as np  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"NumPy absent sur cet hôte: {exc}")
        mat = np.array([[1.0, 2.0], [3.0, 4.0]])
        self.assertEqual(10.0, float(mat.sum()))
        data = self._run_bridge({"taskType": "matrix_operation", "inputs": {"matrix": [[1, 2], [3, 4]]}})
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])
        self.assertEqual(5.0, data["output"]["trace"])

    def test_sympy_native(self):
        try:
            import sympy as sp  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"SymPy absent sur cet hôte: {exc}")
        x = sp.Symbol("x")
        self.assertEqual("(x + 1)**2", str(sp.factor(x**2 + 2 * x + 1)))
        data = self._run_bridge({"taskType": "symbolic_simplify", "inputs": {"expression": "x + x"}})
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])
        self.assertEqual("2*x", data["output"]["simplified"])

    def test_scipy_native(self):
        try:
            from scipy import integrate  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"SciPy absent sur cet hôte: {exc}")
        val, _ = integrate.quad(lambda v: v**2, 0.0, 1.0)
        self.assertAlmostEqual(1.0 / 3.0, float(val), places=6)
        data = self._run_bridge({"taskType": "numerical_integration", "inputs": {"function": "x**2", "lowerBound": 0, "upperBound": 1}})
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])
        self.assertEqual("scipy.integrate.quad", data["output"]["method"])

    def test_pandas_native(self):
        try:
            import pandas as pd  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"pandas absent sur cet hôte: {exc}")
        df = pd.DataFrame([{"k": "a", "v": 10}, {"k": "a", "v": 20}])
        self.assertEqual(30, int(df.groupby("k")["v"].sum()["a"]))
        data = self._run_bridge(
            {"taskType": "data_aggregation", "inputs": {"records": [{"k": "a", "v": 10}, {"k": "a", "v": 20}], "groupBy": "k", "aggregateColumn": "v"}}
        )
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])

    def test_statsmodels_native(self):
        try:
            import numpy as np  # type: ignore
            import statsmodels.api as sm  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"statsmodels absent sur cet hôte: {exc}")
        res = sm.OLS(np.array([2.0, 4.0, 6.0]), sm.add_constant(np.array([1.0, 2.0, 3.0]))).fit()
        self.assertAlmostEqual(1.0, float(res.rsquared), places=5)
        data = self._run_bridge({"taskType": "statistical_regression", "inputs": {"y": [2, 4, 6], "x": [1, 2, 3]}})
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])

    def test_ortools_native(self):
        try:
            from ortools.linear_solver import pywraplp  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"OR-Tools absent sur cet hôte: {exc}")
        solver = pywraplp.Solver.CreateSolver("GLOP")
        self.assertIsNotNone(solver)
        data = self._run_bridge({"taskType": "optimization_linear", "inputs": {"objective": 3.0}})
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])
        self.assertEqual("GLOP", data["output"]["solver"])

    def test_polars_native(self):
        try:
            import polars as pl  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"Polars absent sur cet hôte: {exc}")
        _ = pl
        data = self._run_bridge(
            {"taskType": "polars_aggregation", "inputs": {"records": [{"k": "a", "v": 10}, {"k": "a", "v": 20}], "groupBy": "k", "aggregateColumn": "v"}}
        )
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])

    def test_sklearn_native(self):
        try:
            import sklearn  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"scikit-learn absent sur cet hôte: {exc}")
        _ = sklearn
        data = self._run_bridge(
            {"taskType": "ml_classification_regression", "inputs": {"mode": "supervised", "x": [[1], [2], [3]], "y": [2, 4, 6]}}
        )
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])

    def test_matplotlib_native(self):
        try:
            import matplotlib  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"Matplotlib absent sur cet hôte: {exc}")
        _ = matplotlib
        data = self._run_bridge(
            {"taskType": "visualization_matplotlib", "inputs": {"values": [1, 2, 3], "title": "Native"}}
        )
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])

    def test_plotly_native(self):
        try:
            import plotly  # type: ignore
        except ImportError as exc:
            raise unittest.SkipTest(f"Plotly absent sur cet hôte: {exc}")
        _ = plotly
        data = self._run_bridge(
            {"taskType": "visualization_plotly", "inputs": {"y": [1, 2, 3], "title": "Native"}}
        )
        self.assertTrue(data["ok"])
        self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])

    def test_fallback_never_impersonates_native_engine(self):
        data = self._run_bridge({"taskType": "matrix_operation", "inputs": {"matrix": [[1, 2], [3, 4]]}})
        self.assertTrue(data["ok"])
        try:
            import numpy  # noqa: F401
            self.assertEqual("PYTHON_EXTERNAL_ENGINE", data["executionMode"])
        except ImportError:
            self.assertEqual("PYTHON_FALLBACK_PURE", data["executionMode"])
            self.assertEqual("pure-python-fallback", data["provenance"]["modulePath"])


if __name__ == "__main__":
    unittest.main()
