import json
import os
import tempfile
import unittest
from unittest import mock
from pathlib import Path

from orion_termux_instance_lock import OrionTermuxInstanceLock


class TermuxInstanceLockTests(unittest.TestCase):
    def test_second_instance_is_rejected_until_first_releases(self):
        with tempfile.TemporaryDirectory() as tmp:
            first = OrionTermuxInstanceLock(tmp)
            try:
                with self.assertRaisesRegex(RuntimeError, "déjà active"):
                    OrionTermuxInstanceLock(tmp)
            finally:
                first.release()
            second = OrionTermuxInstanceLock(tmp)
            self.assertTrue(second.acquired)
            second.release()

    def test_lock_file_is_private_and_retained_after_release(self):
        with tempfile.TemporaryDirectory() as tmp:
            lock = OrionTermuxInstanceLock(tmp)
            path = Path(tmp) / "data" / ".orion-runtime.lock"
            self.assertEqual(0o600, path.stat().st_mode & 0o777)
            lock.release()
            self.assertTrue(path.is_file())
            again = OrionTermuxInstanceLock(tmp)
            again.release()

    def test_symlink_data_directory_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            outside = root / "outside"
            outside.mkdir()
            data = root / "data"
            data.symlink_to(outside, target_is_directory=True)
            with self.assertRaises(ValueError):
                OrionTermuxInstanceLock(root)


    def test_lock_metadata_contains_restartable_launch_arguments(self):
        with tempfile.TemporaryDirectory() as tmp:
            lock = OrionTermuxInstanceLock(tmp)
            try:
                payload = json.loads((Path(tmp) / "data" / ".orion-runtime.lock").read_text())
                self.assertEqual(os.getpid(), payload["pid"])
                self.assertIsInstance(payload["argv"], list)
                self.assertIn("environment", payload)
            finally:
                lock.release()


    def test_external_status_reports_active_lock_owner(self):
        from orion_termux_control import status
        with tempfile.TemporaryDirectory() as tmp:
            lock = OrionTermuxInstanceLock(tmp)
            try:
                self.assertEqual(
                    {"state": "running", "pid": os.getpid()},
                    status(tmp),
                )
            finally:
                lock.release()

    def test_external_status_reports_stopped_after_lock_release(self):
        from orion_termux_control import status
        with tempfile.TemporaryDirectory() as tmp:
            lock = OrionTermuxInstanceLock(tmp)
            lock.release()
            self.assertEqual({"state": "stopped", "pid": None}, status(tmp))


    def test_external_stop_signals_only_verified_process_and_waits_for_lock_release(self):
        from orion_termux_control import stop
        with tempfile.TemporaryDirectory() as tmp:
            lock = OrionTermuxInstanceLock(tmp)
            def simulated_sigterm(_pid, _signal):
                lock.release()
            with mock.patch("orion_termux_control._verified_process", return_value=True), \
                 mock.patch("orion_termux_control.os.kill", side_effect=simulated_sigterm) as send_signal:
                result = stop(tmp, timeout=2)
            self.assertEqual("stopped", result["state"])
            send_signal.assert_called_once()

    def test_external_stop_refuses_unverified_process_without_signalling(self):
        from orion_termux_control import stop
        with tempfile.TemporaryDirectory() as tmp:
            lock = OrionTermuxInstanceLock(tmp)
            try:
                with mock.patch("orion_termux_control._verified_process", return_value=False), \
                     mock.patch("orion_termux_control.os.kill") as send_signal:
                    with self.assertRaisesRegex(RuntimeError, "non authentifié"):
                        stop(tmp, timeout=1)
                    send_signal.assert_not_called()
            finally:
                lock.release()

    def test_external_control_fails_closed_on_corrupt_lock_metadata(self):
        from orion_termux_control import status
        with tempfile.TemporaryDirectory() as tmp:
            data = Path(tmp) / "data"
            data.mkdir()
            lock_file = data / ".orion-runtime.lock"
            lock_file.write_text("{not-json")
            lock_file.chmod(0o600)
            with self.assertRaisesRegex(RuntimeError, "invalides"):
                status(tmp)

if __name__ == "__main__":
    unittest.main()
