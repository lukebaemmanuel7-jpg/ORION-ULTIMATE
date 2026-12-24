#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Tests for read-only diagnose and device verification JSON outputs."""

import json
import subprocess
import sys
import unittest
from pathlib import Path

RUNTIME_DIR = Path(__file__).resolve().parents[1] / "server"


class OrionOsceDiagnoseTests(unittest.TestCase):
    def test_diagnose_json_schema_and_read_only(self):
        script = RUNTIME_DIR / "orion_osce_diagnose.py"
        proc = subprocess.run([sys.executable, str(script), "--json"], text=True, capture_output=True, timeout=15, check=False)
        self.assertEqual(0, proc.returncode, proc.stderr)
        data = json.loads(proc.stdout)
        self.assertEqual("orion.osce.diagnose.v3.6.1-r2", data["schema"])
        self.assertTrue(data["system"]["readOnlyMode"])
        self.assertEqual(10, data["summary"]["totalEngines"])
        self.assertEqual(
            10,
            data["summary"]["nativeAvailableCount"]
            + data["summary"]["fallbackOnlyCount"]
            + data["summary"]["unavailableCount"],
        )
        self.assertTrue(data["bridgeProbe"]["ok"])
        self.assertFalse(data["bridgeProbe"]["coreValidated"])

    def test_verify_device_json_schema(self):
        script = RUNTIME_DIR / "orion_osce_verify_device.py"
        proc = subprocess.run([sys.executable, str(script), "--json"], text=True, capture_output=True, timeout=15, check=False)
        self.assertEqual(0, proc.returncode, proc.stderr)
        data = json.loads(proc.stdout)
        self.assertEqual("orion.osce.device_verify.v3.6.1-r2", data["schema"])
        self.assertTrue(data["system"]["readOnlyMode"])
        self.assertEqual(10, data["summary"]["total"])
        self.assertEqual(10, len(data["checks"]))


if __name__ == "__main__":
    unittest.main()
