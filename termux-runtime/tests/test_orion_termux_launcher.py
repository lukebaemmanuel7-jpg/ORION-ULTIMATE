import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from start_orion_termux import cleanup_resources


class CleanupResourcesTests(unittest.TestCase):
    def test_script_main_guard_runs_after_all_helpers(self):
        source = Path(__file__).resolve().parents[1] / "start_orion_termux.py"
        text = source.read_text(encoding="utf-8")
        guard = text.index('if __name__ == "__main__":')
        self.assertGreater(guard, text.index("def cleanup_resources("))
        self.assertGreater(guard, text.index("def json_status("))
        self.assertGreater(guard, text.index("class OfflineProvider:"))

    def test_home_shortcut_passes_supervisor_port_to_local_qwen_client(self):
        shortcut = Path(__file__).resolve().parents[1] / "install_orion_shortcut.sh"
        source = shortcut.read_text(encoding="utf-8")
        self.assertIn('--model-url "http://127.0.0.1:\\${ORION_QWEN_PORT:-8080}"', source)
        self.assertIn('--manage-model', source)
    def test_supervisor_and_lock_are_released_if_runtime_close_fails(self):
        events = []
        class Runtime:
            def close(self):
                events.append("runtime")
                raise RuntimeError("close failed")
        class Supervisor:
            def stop(self):
                events.append("supervisor")
        class Lock:
            def release(self):
                events.append("lock")
        with self.assertRaisesRegex(RuntimeError, "close failed"):
            cleanup_resources(Runtime(), Supervisor(), Lock())
        self.assertEqual(["runtime", "supervisor", "lock"], events)

    def test_lock_is_released_if_supervisor_stop_fails(self):
        events = []
        class Supervisor:
            def stop(self):
                events.append("supervisor")
                raise RuntimeError("stop failed")
        class Lock:
            def release(self):
                events.append("lock")
        with self.assertRaisesRegex(RuntimeError, "stop failed"):
            cleanup_resources(None, Supervisor(), Lock())
        self.assertEqual(["supervisor", "lock"], events)


if __name__ == "__main__":
    unittest.main()
