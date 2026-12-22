import tempfile
import unittest
from pathlib import Path
import sys
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server"))
from orion_resource_monitor import OrionResourceMonitor

class ResourceMonitorTests(unittest.TestCase):
    def test_converts_kib_and_prefers_memavailable(self):
        with tempfile.TemporaryDirectory() as root:
            path=Path(root)/"meminfo"
            path.write_text("MemTotal: 4000 kB\nMemAvailable: 1500 kB\nMemFree: 500 kB\n")
            result=OrionResourceMonitor(str(path)).snapshot()
            self.assertEqual(4000*1024,result.total_bytes)
            self.assertEqual(1500*1024,result.available_bytes)
    def test_falls_back_to_memfree(self):
        with tempfile.TemporaryDirectory() as root:
            path=Path(root)/"meminfo"; path.write_text("MemTotal: 1000 kB\nMemFree: 250 kB\n")
            self.assertEqual(250*1024,OrionResourceMonitor(str(path)).snapshot().available_bytes)
    def test_rejects_missing_or_inconsistent_memory(self):
        with tempfile.TemporaryDirectory() as root:
            path=Path(root)/"meminfo"; path.write_text("MemAvailable: 200 kB\n")
            with self.assertRaises(RuntimeError): OrionResourceMonitor(str(path)).snapshot()

if __name__ == "__main__": unittest.main()
