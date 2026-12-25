import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from adapters.resource_monitor import HostResourceMonitor, MIB


class HostResourceMonitorTests(unittest.TestCase):
    def test_reads_linux_memory_and_reports_capacity_without_mutation(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            meminfo = root / "meminfo"
            meminfo.write_text(
                "MemTotal:       8192000 kB\nMemAvailable:   2048000 kB\n",
                encoding="ascii",
            )
            monitor = HostResourceMonitor(root, str(meminfo))
            with patch("adapters.resource_monitor.os.cpu_count", return_value=8):
                snapshot = monitor.snapshot()
            self.assertEqual(snapshot["memory_total_mib"], 8000)
            self.assertEqual(snapshot["memory_available_mib"], 2000)
            self.assertEqual(snapshot["execution_profile"], "balanced")
            self.assertEqual(snapshot["sampling"], "read_only_host_probe")
            self.assertGreaterEqual(snapshot["disk_free_mib"], 0)

    def test_resource_profile_thresholds_are_conservative(self):
        profile = HostResourceMonitor._profile
        self.assertEqual(profile(500, 8), "minimal")
        self.assertEqual(profile(1000, 8), "constrained")
        self.assertEqual(profile(2000, 8), "balanced")
        self.assertEqual(profile(6000, 8), "high_capacity")
        self.assertEqual(profile(None, 8), "unknown")
        self.assertEqual(profile(6000, 1), "minimal")

    def test_falls_back_when_proc_meminfo_is_unavailable(self):
        with tempfile.TemporaryDirectory() as directory:
            monitor = HostResourceMonitor(Path(directory), str(Path(directory) / "missing"))
            with patch("adapters.resource_monitor.os.sysconf", side_effect=OSError):
                total, available = monitor._memory()
            self.assertIsNone(total)
            self.assertIsNone(available)


if __name__ == "__main__":
    unittest.main()
