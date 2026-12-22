import json
import os
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from urllib.error import URLError
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server"))
from orion_qwen_gateway import OrionAdaptiveQwenGateway


class Monitor:
    def __init__(self, available):
        self.available = available

    def snapshot(self):
        return SimpleNamespace(available_mib=self.available)


class FakeSupervisor:
    active_paths = set()
    fail_paths = set()

    def __init__(self, executable, model_path, **kwargs):
        self.model_path = model_path
        self.started = False

    def start(self):
        if self.model_path in self.fail_paths:
            raise RuntimeError("start failed")
        if self.active_paths:
            raise RuntimeError("more than one model active")
        self.active_paths.add(self.model_path)
        self.started = True

    def health(self):
        return self.started

    def stop(self):
        if self.started:
            self.active_paths.discard(self.model_path)
        self.started = False


class QwenGatewayTests(unittest.TestCase):
    def setUp(self):
        FakeSupervisor.active_paths.clear()
        FakeSupervisor.fail_paths.clear()
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        executable = root / "llama-server"
        executable.write_text("#!/bin/sh\nexit 0\n", encoding="utf-8")
        executable.chmod(0o700)
        primary = root / "primary.gguf"
        fallback = root / "fallback.gguf"
        primary.write_bytes(b"p" * (1024 * 1024))
        fallback.write_bytes(b"f" * (1024 * 1024))
        self.primary_path = str(primary)
        self.fallback_path = str(fallback)
        config = {
            "schema": "ORION-QWEN-MODELS-V1",
            "llama_server": str(executable),
            "primary": {
                "path": str(primary), "sha256": "a" * 64,
                "context_tokens": 1024, "threads": 2,
                "minimum_available_ram_mib": 1536
            },
            "fallback": {
                "path": str(fallback), "sha256": "b" * 64,
                "context_tokens": 2048, "threads": 3,
                "minimum_available_ram_mib": 900
            },
            "fallback_minimum_available_mib": 512,
            "downgrade_below_mib": 900,
            "upgrade_at_mib": 1792,
            "startup_timeout_seconds": 10
        }
        config_path = root / "qwen-models.json"
        config_path.write_text(json.dumps(config), encoding="utf-8")
        config_path.chmod(0o600)
        self.config_path = str(config_path)

    def tearDown(self):
        self.tmp.cleanup()
        FakeSupervisor.active_paths.clear()
        FakeSupervisor.fail_paths.clear()

    def gateway(self, available):
        return OrionAdaptiveQwenGateway(
            self.config_path,
            upstream_port=8082,
            monitor=Monitor(available),
            supervisor_factory=FakeSupervisor,
        )

    def test_primary_selected_when_ram_is_sufficient(self):
        gateway = self.gateway(1800)
        try:
            selected = gateway._ensure_model()
            self.assertEqual("qwen-1.5b", selected.name)
            self.assertEqual({self.primary_path}, FakeSupervisor.active_paths)
        finally:
            gateway.close()

    def test_fallback_selected_when_ram_is_below_primary_threshold(self):
        gateway = self.gateway(1200)
        try:
            selected = gateway._ensure_model()
            self.assertEqual("qwen-0.5b", selected.name)
            self.assertEqual({self.fallback_path}, FakeSupervisor.active_paths)
        finally:
            gateway.close()

    def test_no_model_is_loaded_below_safe_fallback_threshold(self):
        gateway = self.gateway(400)
        try:
            self.assertIsNone(gateway._ensure_model())
            self.assertFalse(FakeSupervisor.active_paths)
        finally:
            gateway.close()

    def test_primary_start_failure_uses_fallback(self):
        FakeSupervisor.fail_paths.add(self.primary_path)
        gateway = self.gateway(1800)
        try:
            selected = gateway._ensure_model()
            self.assertEqual("qwen-0.5b", selected.name)
            self.assertEqual({self.fallback_path}, FakeSupervisor.active_paths)
        finally:
            gateway.close()

    def test_runtime_primary_failure_restarts_fallback_once(self):
        gateway = self.gateway(1800)
        try:
            gateway._ensure_model()
            calls = []
            def fake_forward(_payload):
                calls.append(gateway._active.name)
                if gateway._active.name == "qwen-1.5b":
                    raise URLError("primary unavailable")
                return {"choices": [{"message": {"content": "fallback"}}]}
            gateway._forward = fake_forward
            result = gateway.complete({"messages": [{"role": "user", "content": "test"}]})
            self.assertEqual("fallback", result["choices"][0]["message"]["content"])
            self.assertEqual(["qwen-1.5b", "qwen-0.5b"], calls)
            self.assertEqual("qwen-0.5b", gateway.health()["activeModel"])
            self.assertEqual({self.fallback_path}, FakeSupervisor.active_paths)
        finally:
            gateway.close()

    def test_downgrades_after_available_memory_falls_below_threshold(self):
        monitor = Monitor(1800)
        gateway = OrionAdaptiveQwenGateway(
            self.config_path, monitor=monitor, supervisor_factory=FakeSupervisor
        )
        try:
            self.assertEqual("qwen-1.5b", gateway._ensure_model().name)
            monitor.available = 800
            self.assertEqual("qwen-0.5b", gateway._ensure_model().name)
            self.assertEqual({self.fallback_path}, FakeSupervisor.active_paths)
        finally:
            gateway.close()


if __name__ == "__main__":
    unittest.main()
