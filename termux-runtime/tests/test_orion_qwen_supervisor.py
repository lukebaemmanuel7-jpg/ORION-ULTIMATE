import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from orion_qwen_supervisor import OrionQwenSupervisor


class OrionQwenSupervisorTests(unittest.TestCase):
    def test_rejects_non_loopback_bind(self):
        with self.assertRaises(ValueError):
            OrionQwenSupervisor("/bin/true", "/tmp/model.gguf", host="0.0.0.0")

    def test_rejects_out_of_range_resources(self):
        with self.assertRaises(ValueError):
            OrionQwenSupervisor("/bin/true", "/tmp/model.gguf", threads=32)
        with self.assertRaises(ValueError):
            OrionQwenSupervisor("/bin/true", "/tmp/model.gguf", context=16384)

    def test_requires_explicit_environment_paths(self):
        old_exe = os.environ.pop("ORION_LLAMA_SERVER", None)
        old_model = os.environ.pop("ORION_GGUF_MODEL", None)
        old_hash = os.environ.pop("ORION_GGUF_SHA256", None)
        try:
            with self.assertRaises(RuntimeError):
                OrionQwenSupervisor.from_environment()
        finally:
            if old_exe is not None:
                os.environ["ORION_LLAMA_SERVER"] = old_exe
            if old_model is not None:
                os.environ["ORION_GGUF_MODEL"] = old_model
            if old_hash is not None:
                os.environ["ORION_GGUF_SHA256"] = old_hash

    def test_managed_launch_uses_single_slot_and_bounded_batches(self):
        import hashlib
        class FakeProcess:
            def __init__(self): self.returncode = None
            def poll(self): return self.returncode
            def terminate(self): self.returncode = 0
            def wait(self, timeout=None): return self.returncode
        with tempfile.TemporaryDirectory() as tmp:
            executable = Path(tmp) / "llama-server"
            executable.write_text("#!/bin/sh\\nexit 0\\n")
            executable.chmod(0o700)
            model = Path(tmp) / "model.gguf"
            model.write_bytes(b"x" * (1024 * 1024))
            digest = hashlib.sha256(model.read_bytes()).hexdigest()
            supervisor = OrionQwenSupervisor(str(executable), str(model), expected_model_sha256=digest)
            checks = iter([False, True])
            supervisor.health = lambda: next(checks)
            process = FakeProcess()
            with patch("orion_qwen_supervisor.subprocess.Popen", return_value=process) as popen:
                self.assertTrue(supervisor.start())
                command = popen.call_args.args[0]
                self.assertIn("--parallel", command)
                self.assertEqual("1", command[command.index("--parallel") + 1])
                self.assertEqual("128", command[command.index("--batch-size") + 1])
                self.assertEqual("64", command[command.index("--ubatch-size") + 1])
                self.assertTrue(popen.call_args.kwargs.get("start_new_session"))
                supervisor.stop()
    def test_rejects_model_hash_mismatch_before_spawning(self):
        with tempfile.TemporaryDirectory() as tmp:
            executable = Path(tmp) / "llama-server"
            executable.write_text("#!/bin/sh\nexit 0\n")
            executable.chmod(0o700)
            model = Path(tmp) / "model.gguf"
            model.write_bytes(b"x" * (1024 * 1024))
            supervisor = OrionQwenSupervisor(str(executable), str(model), expected_model_sha256="0" * 64)
            supervisor.health = lambda: True  # even a healthy port cannot bypass model verification
            with self.assertRaisesRegex(ValueError, "SHA-256"):
                supervisor.start()
            self.assertIsNone(supervisor.process)

    def test_refuses_unmanaged_healthy_inference_endpoint(self):
        import hashlib
        with tempfile.TemporaryDirectory() as tmp:
            executable = Path(tmp) / "llama-server"
            executable.write_text("#!/bin/sh\nexit 0\n")
            executable.chmod(0o700)
            model = Path(tmp) / "model.gguf"
            model.write_bytes(b"x" * (1024 * 1024))
            digest = hashlib.sha256(model.read_bytes()).hexdigest()
            supervisor = OrionQwenSupervisor(str(executable), str(model), expected_model_sha256=digest)
            supervisor.health = lambda: True
            with self.assertRaisesRegex(RuntimeError, "non géré"):
                supervisor.start()
            self.assertIsNone(supervisor.process)
    def test_rejects_malformed_expected_hash(self):
        with self.assertRaises(ValueError):
            OrionQwenSupervisor("/bin/true", "/tmp/model.gguf", expected_model_sha256="not-a-hash")
    def test_rejects_missing_model_without_spawning(self):
        with tempfile.TemporaryDirectory() as tmp:
            executable = Path(tmp) / "llama-server"
            executable.write_text("#!/bin/sh\nexit 0\n")
            executable.chmod(0o700)
            supervisor = OrionQwenSupervisor(str(executable), str(Path(tmp) / "missing.gguf"))
            with self.assertRaises(FileNotFoundError):
                supervisor.start()
            self.assertIsNone(supervisor.process)


if __name__ == "__main__":
    unittest.main()
