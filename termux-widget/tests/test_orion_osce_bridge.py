#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Comprehensive protocol, security and fallback test suite for orion_osce_bridge.py."""

import json
import subprocess
import sys
import unittest
from pathlib import Path

BRIDGE_SCRIPT = Path(__file__).resolve().parents[1] / "server" / "orion_osce_bridge.py"


class OrionOsceBridgeTests(unittest.TestCase):
    def _run_bridge(self, stdin_text: str):
        return subprocess.run(
            [sys.executable, str(BRIDGE_SCRIPT)],
            input=stdin_text,
            text=True,
            capture_output=True,
            timeout=10,
            check=False,
        )

    def _expected_mode(self, pkg: str) -> str:
        try:
            __import__(pkg)
            return "PYTHON_EXTERNAL_ENGINE"
        except ImportError:
            return "PYTHON_FALLBACK_PURE"

    def test_numpy_matrix_operation(self):
        req = {"taskType": "matrix_operation", "inputs": {"matrix": [[1, 2], [3, 4]]}}
        proc = self._run_bridge(json.dumps(req))
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertTrue(data["ok"])
        self.assertEqual("numpy", data["engineUsed"])
        self.assertEqual(self._expected_mode("numpy"), data["executionMode"])
        self.assertEqual([2, 2], data["output"]["shape"])
        self.assertEqual(10.0, data["output"]["sum"])
        self.assertEqual(2.5, data["output"]["mean"])
        self.assertEqual(5.0, data["output"]["trace"])
        self.assertFalse(data["provenance"]["coreValidated"])
        self.assertTrue(data["provenance"]["requiresCoreValidation"])

    def test_sympy_symbolic_simplify(self):
        req = {"taskType": "symbolic_simplify", "inputs": {"expression": "x + x"}}
        proc = self._run_bridge(json.dumps(req))
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertTrue(data["ok"])
        self.assertEqual("sympy", data["engineUsed"])
        self.assertEqual(self._expected_mode("sympy"), data["executionMode"])
        self.assertEqual("2*x", data["output"]["simplified"])
        self.assertFalse(data["provenance"]["coreValidated"])

    def test_scipy_numerical_integration(self):
        req = {"taskType": "numerical_integration", "inputs": {"function": "x**2", "lowerBound": 0, "upperBound": 1}}
        proc = self._run_bridge(json.dumps(req))
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertTrue(data["ok"])
        self.assertEqual("scipy", data["engineUsed"])
        self.assertEqual(self._expected_mode("scipy"), data["executionMode"])
        self.assertAlmostEqual(1.0 / 3.0, data["output"]["integral"], places=4)
        self.assertFalse(data["provenance"]["coreValidated"])

    def test_pandas_data_aggregation(self):
        req = {
            "taskType": "data_aggregation",
            "inputs": {
                "records": [
                    {"dept": "R&D", "salary": 5000},
                    {"dept": "R&D", "salary": 6000},
                    {"dept": "Sales", "salary": 4000},
                ],
                "groupBy": "dept",
                "aggregateColumn": "salary",
            },
        }
        proc = self._run_bridge(json.dumps(req))
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertTrue(data["ok"])
        self.assertEqual("pandas", data["engineUsed"])
        self.assertEqual(self._expected_mode("pandas"), data["executionMode"])
        self.assertEqual(3, data["output"]["rowCount"])
        agg = {row["dept"]: row["sum"] for row in data["output"]["aggregation"]}
        self.assertEqual(11000, agg["R&D"])
        self.assertEqual(4000, agg["Sales"])
        self.assertFalse(data["provenance"]["coreValidated"])

    def test_statsmodels_statistical_regression(self):
        req = {
            "taskType": "statistical_regression",
            "inputs": {"y": [2.0, 4.0, 6.0, 8.0, 10.0], "x": [1.0, 2.0, 3.0, 4.0, 5.0]},
        }
        proc = self._run_bridge(json.dumps(req))
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertTrue(data["ok"])
        self.assertEqual("statsmodels", data["engineUsed"])
        self.assertEqual(self._expected_mode("statsmodels"), data["executionMode"])
        self.assertAlmostEqual(0.0, data["output"]["params"][0], places=5)
        self.assertAlmostEqual(2.0, data["output"]["params"][1], places=5)
        self.assertAlmostEqual(1.0, data["output"]["rvalue_sq"], places=5)
        self.assertFalse(data["provenance"]["coreValidated"])

    def test_ortools_optimization_linear(self):
        req = {"taskType": "optimization_linear", "inputs": {"objective": 3.0}}
        proc = self._run_bridge(json.dumps(req))
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertTrue(data["ok"])
        self.assertEqual("ortools", data["engineUsed"])
        self.assertEqual(self._expected_mode("ortools"), data["executionMode"])
        self.assertIn("OPTIMAL", data["output"]["status"])
        self.assertAlmostEqual(32.4, data["output"]["objective_value"], places=4)
        self.assertFalse(data["provenance"]["coreValidated"])

    def test_stream_malformed_followed_by_valid_and_no_state_leak(self):
        bad_line = "{invalid-json"
        req1 = json.dumps({"taskType": "matrix_operation", "inputs": {"matrix": [[10, 20]]}})
        req2 = json.dumps({"taskType": "matrix_operation", "inputs": {"matrix": [[1, 1]]}})
        proc = self._run_bridge(f"{bad_line}\n{req1}\n{req2}\n")
        self.assertEqual(0, proc.returncode)
        lines = [ln.strip() for ln in proc.stdout.strip().splitlines() if ln.strip()]
        self.assertEqual(3, len(lines))
        r0, r1, r2 = (json.loads(ln) for ln in lines)
        self.assertFalse(r0["ok"])
        self.assertIn("MALFORMED_JSON_REQUEST", r0["error"])
        self.assertTrue(r1["ok"])
        self.assertEqual(30.0, r1["output"]["sum"])
        self.assertTrue(r2["ok"])
        self.assertEqual(2.0, r2["output"]["sum"])
        self.assertIn("[OSCE-BRIDGE-DEBUG]", proc.stderr)

    def test_empty_input_buffer(self):
        proc = self._run_bridge("   \n\t  ")
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertFalse(data["ok"])
        self.assertEqual("EMPTY_INPUT_BUFFER", data["error"])
        self.assertFalse(data["provenance"]["coreValidated"])

    def test_unknown_task_rejected(self):
        proc = self._run_bridge(json.dumps({"taskType": "unknown_task", "inputs": {}}))
        self.assertEqual(0, proc.returncode)
        data = json.loads(proc.stdout.strip())
        self.assertFalse(data["ok"])
        self.assertIn("UNSUPPORTED_TASK_TYPE", data["error"])
        self.assertFalse(data["provenance"]["coreValidated"])

    def test_security_limits_and_injection_rejection(self):
        oversized = {"taskType": "matrix_operation", "inputs": {"matrix": [[1.0] for _ in range(1001)]}}
        p1 = self._run_bridge(json.dumps(oversized))
        d1 = json.loads(p1.stdout.strip())
        self.assertFalse(d1["ok"])
        self.assertIn("MATRIX_ROWS_EXCEED_LIMIT", d1["error"])

        unsafe_expr = {"taskType": "symbolic_simplify", "inputs": {"expression": "__import__('os').system('id')"}}
        p2 = self._run_bridge(json.dumps(unsafe_expr))
        d2 = json.loads(p2.stdout.strip())
        self.assertFalse(d2["ok"])
        self.assertIn("UNSAFE_CHARACTERS_IN_EXPRESSION", d2["error"])

        disallowed_id = {"taskType": "symbolic_simplify", "inputs": {"expression": "eval(x)"}}
        p3 = self._run_bridge(json.dumps(disallowed_id))
        d3 = json.loads(p3.stdout.strip())
        self.assertFalse(d3["ok"])
        self.assertIn("DISALLOWED_IDENTIFIER_IN_EXPRESSION", d3["error"])

        bad_func = {"taskType": "numerical_integration", "inputs": {"function": "os.system('x')", "lowerBound": 0, "upperBound": 1}}
        p4 = self._run_bridge(json.dumps(bad_func))
        d4 = json.loads(p4.stdout.strip())
        self.assertFalse(d4["ok"])
        self.assertIn("UNSUPPORTED_INTEGRATION_FUNCTION", d4["error"])

        non_standard_nan = '{"taskType":"matrix_operation","inputs":{"matrix":[[NaN]]}}'
        p5 = self._run_bridge(non_standard_nan)
        d5 = json.loads(p5.stdout.strip())
        self.assertFalse(d5["ok"])
        self.assertIn("NON_STANDARD_JSON_CONSTANT", d5["error"])

        ragged = {"taskType": "matrix_operation", "inputs": {"matrix": [[1, 2], [3]]}}
        p6 = self._run_bridge(json.dumps(ragged))
        d6 = json.loads(p6.stdout.strip())
        self.assertFalse(d6["ok"])
        self.assertIn("MATRIX_RAGGED_ROWS", d6["error"])

    def test_stdout_purity_strict_json_only(self):
        req = {"taskType": "statistical_regression", "inputs": {"y": [1, 2, 3], "x": [1, 2, 3]}}
        proc = self._run_bridge(json.dumps(req))
        self.assertEqual(0, proc.returncode)
        lines = proc.stdout.strip().splitlines()
        self.assertEqual(1, len(lines))
        parsed = json.loads(
            lines[0],
            parse_constant=lambda c: (_ for _ in ()).throw(AssertionError(f"Non-standard JSON constant {c}")),
        )
        self.assertIsInstance(parsed, dict)
        self.assertFalse(parsed["provenance"]["coreValidated"])



    def test_r11_bounded_stdin_oversized_and_invalid_utf8(self):
        oversized = '{"taskType":"optimization_linear","inputs":{"pad":"' + ("a" * 2_000_100) + '"}}\n'
        valid = json.dumps({"taskType": "optimization_linear", "inputs": {"objective": 3}}) + "\n"
        proc = self._run_bridge(oversized + valid)
        self.assertEqual(0, proc.returncode)
        lines = [l for l in proc.stdout.splitlines() if l.strip()]
        self.assertEqual(2, len(lines))
        d1, d2 = json.loads(lines[0]), json.loads(lines[1])
        self.assertFalse(d1["ok"])
        self.assertIn("REQUEST_LINE_TOO_LARGE", d1["error"])
        self.assertTrue(d2["ok"])
        self.assertFalse(d2["provenance"]["coreValidated"])

        raw_proc = subprocess.run(
            [sys.executable, str(BRIDGE_SCRIPT)],
            input=b"\xff\xfe\xfd\n",
            capture_output=True,
            timeout=10,
            check=False,
        )
        self.assertEqual(0, raw_proc.returncode)
        utf8_res = json.loads(raw_proc.stdout.decode("utf-8").strip())
        self.assertFalse(utf8_res["ok"])
        self.assertEqual("INVALID_UTF8_REQUEST", utf8_res["error"])

    def test_r11_strict_matrix_sympy_data_regression_and_overflow(self):
        cases = [
            ({"taskType": "matrix_operation", "inputs": {"matrix": [1, 2, 3]}}, "MATRIX_MUST_BE_2D"),
            ({"taskType": "matrix_operation", "inputs": {"matrix": [[1], 2]}}, "MATRIX_MUST_BE_2D"),
            ({"taskType": "matrix_operation", "inputs": {"matrix": [[1e308, 1e308]]}}, "NON_FINITE_NUMERICAL_VALUE"),
            ({"taskType": "symbolic_simplify", "inputs": {"expression": "x.y"}}, "DISALLOWED_SYNTAX_IN_EXPRESSION"),
            ({"taskType": "symbolic_simplify", "inputs": {"expression": "1..2"}}, "INVALID_EXPRESSION_SYNTAX"),
            ({"taskType": "symbolic_simplify", "inputs": {"expression": "sin(x,y)"}}, "UNSAFE_CHARACTERS_IN_EXPRESSION"),
            ({"taskType": "symbolic_simplify", "inputs": {"expression": "x**999999999"}}, "EXPRESSION_EXPONENT_TOO_LARGE"),
            ({"taskType": "symbolic_simplify", "inputs": {"expression": "((x**2)**2)**2"}}, "EXPRESSION_POW_NESTING_EXCEEDED"),
            ({"taskType": "numerical_integration", "inputs": {"function": "x", "lowerBound": True, "upperBound": 2}}, "NON_NUMERIC_VALUE"),
            ({"taskType": "numerical_integration", "inputs": {"function": "exp(x)", "lowerBound": 0, "upperBound": 1000}}, "NUMERIC_OVERFLOW_ERROR"),
            ({"taskType": "data_aggregation", "inputs": {"records": [{"g": "a", "v": 10}, {"g": "a"}], "groupBy": "g", "aggregateColumn": "v"}}, "MISSING_AGGREGATE_COLUMN_VALUE"),
            ({"taskType": "data_aggregation", "inputs": {"records": [{"g": "a", "v": True}], "groupBy": "g", "aggregateColumn": "v"}}, "NON_NUMERIC_VALUE"),
            ({"taskType": "data_aggregation", "inputs": {"records": [{"g": "a", "nested": {"x": 1}}], "groupBy": "g"}}, "RECORD_VALUE_UNSUPPORTED_TYPE"),
            ({"taskType": "statistical_regression", "inputs": {"x": [[1, 2], [3]], "y": [1, 2]}}, "REGRESSION_RAGGED_ROWS"),
            ({"taskType": "statistical_regression", "inputs": {"x": [[], []], "y": [1, 2]}}, "REGRESSION_EMPTY_FEATURE_ROW"),
            ({"taskType": "statistical_regression", "inputs": {"x": [[1, 2], 3], "y": [1, 2]}}, "REGRESSION_X_MUST_BE_UNIFORM"),
            ({"taskType": "optimization_linear", "inputs": {"objective": True}}, "NON_NUMERIC_VALUE"),
            ({"taskType": "optimization_linear", "inputs": {"objective": 1e308}}, "NON_FINITE_NUMERICAL_VALUE"),
        ]
        for payload, expected_err in cases:
            with self.subTest(expected_err=expected_err, payload=payload):
                proc = self._run_bridge(json.dumps(payload))
                self.assertEqual(0, proc.returncode)
                data = json.loads(proc.stdout.strip())
                self.assertFalse(data["ok"])
                self.assertIn(expected_err, data["error"])
                self.assertFalse(data["provenance"]["coreValidated"])

    def test_r11_regression_degenerate_and_multivariate_fallback(self):
        deg_x = self._run_bridge(json.dumps({"taskType": "statistical_regression", "inputs": {"x": [2, 2, 2], "y": [1, 2, 3]}}))
        res_x = json.loads(deg_x.stdout.strip())
        self.assertTrue(res_x["ok"])
        self.assertTrue(res_x["output"]["degenerate"])
        self.assertIn("CONSTANT_PREDICTOR_X", res_x["output"]["warnings"])

        deg_y = self._run_bridge(json.dumps({"taskType": "statistical_regression", "inputs": {"x": [1, 2, 3], "y": [5, 5, 5]}}))
        res_y = json.loads(deg_y.stdout.strip())
        self.assertTrue(res_y["ok"])
        self.assertTrue(res_y["output"]["degenerate"])
        self.assertIn("CONSTANT_RESPONSE_Y", res_y["output"]["warnings"])

        multi = self._run_bridge(json.dumps({"taskType": "statistical_regression", "inputs": {"x": [[1, 999], [2, 888], [3, 777]], "y": [2, 4, 6]}}))
        res_multi = json.loads(multi.stdout.strip())
        if res_multi["executionMode"] == "PYTHON_FALLBACK_PURE":
            self.fail("Multivariate fallback must not succeed silently without statsmodels")
        if not res_multi["ok"]:
            self.assertEqual("MULTIVARIATE_REGRESSION_REQUIRES_STATSMODELS", res_multi["error"])

    def test_r11_ortools_status_mapping_and_safe_error_codes(self):
        sys.path.insert(0, str(BRIDGE_SCRIPT.parent))
        try:
            import orion_osce_bridge as bridge_mod  # type: ignore

            class FakeSolver:
                OPTIMAL = 0
                FEASIBLE = 1
                INFEASIBLE = 2
                UNBOUNDED = 3
                ABNORMAL = 4
                MODEL_INVALID = 5
                NOT_SOLVED = 6

            class FakePywraplp:
                Solver = FakeSolver

            self.assertEqual(("OPTIMAL", True), bridge_mod._map_ortools_status(FakePywraplp, 0))
            self.assertEqual(("FEASIBLE", True), bridge_mod._map_ortools_status(FakePywraplp, 1))
            self.assertEqual(("INFEASIBLE", False), bridge_mod._map_ortools_status(FakePywraplp, 2))
            self.assertEqual(("UNBOUNDED", False), bridge_mod._map_ortools_status(FakePywraplp, 3))
            self.assertEqual(("ABNORMAL", False), bridge_mod._map_ortools_status(FakePywraplp, 4))
            self.assertEqual(("MODEL_INVALID", False), bridge_mod._map_ortools_status(FakePywraplp, 5))
            self.assertEqual(("NOT_SOLVED", False), bridge_mod._map_ortools_status(FakePywraplp, 6))
            self.assertEqual("ENGINE_RUNTIME_ERROR:RuntimeError", bridge_mod._safe_error_code(RuntimeError("secret /internal/path details")))
            self.assertEqual("MATRIX_RAGGED_ROWS", bridge_mod._safe_error_code(ValueError("MATRIX_RAGGED_ROWS")))
        finally:
            sys.path.pop(0)

    def test_r2_extended_engines_and_domains(self):
        cases = [
            (
                "polars_aggregation",
                "polars",
                {"records": [{"k": "A", "v": 10}, {"k": "A", "v": 30}], "groupBy": "k", "aggregateColumn": "v"},
            ),
            (
                "ml_classification_regression",
                "sklearn",
                {"mode": "cluster", "k": 2, "x": [[0, 0], [0.1, 0.1], [10, 10], [10.2, 9.8]]},
            ),
            (
                "visualization_matplotlib",
                "matplotlib",
                {"values": [1, 3, 2, 5], "title": "Graph <safe>", "kind": "bar"},
            ),
            (
                "visualization_plotly",
                "plotly",
                {"y": [2, 4, 6], "title": "Série", "kind": "scatter"},
            ),
            (
                "signal_processing",
                "numpy",
                {"samples": [0, 1, 0, -1, 0, 1, 0, -1], "sampleRateHz": 1000, "rOhm": 1000, "cFarad": 1e-6},
            ),
            (
                "quantitative_finance",
                "numpy",
                {"cashFlows": [-1000, 400, 500, 600], "discountRate": 0.1, "returns": [0.02, 0.04, 0.01]},
            ),
        ]
        for task_type, pkg, inputs in cases:
            with self.subTest(task_type=task_type):
                proc = self._run_bridge(json.dumps({"taskType": task_type, "inputs": inputs}))
                self.assertEqual(0, proc.returncode)
                data = json.loads(proc.stdout.strip())
                self.assertTrue(data["ok"], data)
                self.assertEqual(self._expected_mode(pkg), data["executionMode"])
                self.assertFalse(data["provenance"]["coreValidated"])

        # XSS escape check in fallback SVG
        svg_proc = self._run_bridge(json.dumps({
            "taskType": "visualization_matplotlib",
            "inputs": {"values": [1, 2], "title": "<script>alert(1)</script>"},
        }))
        svg_data = json.loads(svg_proc.stdout.strip())
        self.assertTrue(svg_data["ok"])
        self.assertNotIn("<script>", svg_data["output"]["svg"])


if __name__ == "__main__":
    unittest.main()
