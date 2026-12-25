"""Read-only host resource profile for adaptive ORION capability planning.

This probe never changes CPU, memory, process, or power settings. It reports only
coarse capacity metadata; capability adapters remain responsible for their own
hard safety checks before allocating resources.
"""
from __future__ import annotations

import os
import platform
import shutil
from pathlib import Path


MIB = 1024 * 1024


class HostResourceMonitor:
    def __init__(self, data_dir: Path, meminfo_path: str = "/proc/meminfo"):
        self.data_dir = Path(data_dir)
        self.meminfo_path = Path(meminfo_path)

    def _memory(self) -> tuple[int | None, int | None]:
        values: dict[str, int] = {}
        try:
            for line in self.meminfo_path.read_text(encoding="ascii").splitlines():
                key, separator, rest = line.partition(":")
                if not separator:
                    continue
                fields = rest.strip().split()
                if not fields or not fields[0].isdigit():
                    continue
                value = int(fields[0])
                if len(fields) > 1 and fields[1].lower() == "kb":
                    value *= 1024
                values[key] = value
            total = values.get("MemTotal")
            available = values.get("MemAvailable", values.get("MemFree"))
            if total and available is not None and 0 <= available <= total:
                return total, available
        except (OSError, UnicodeError, ValueError):
            pass

        try:
            page_size = os.sysconf("SC_PAGE_SIZE")
            total_pages = os.sysconf("SC_PHYS_PAGES")
            available_pages = os.sysconf("SC_AVPHYS_PAGES")
            total = int(page_size * total_pages)
            available = int(page_size * available_pages)
            if total > 0 and 0 <= available <= total:
                return total, available
        except (AttributeError, OSError, ValueError):
            pass
        return None, None

    @staticmethod
    def _profile(available_mib: int | None, cpu_count: int) -> str:
        if available_mib is None:
            return "unknown"
        if available_mib < 768 or cpu_count < 2:
            return "minimal"
        if available_mib < 1536 or cpu_count < 4:
            return "constrained"
        if available_mib < 4096 or cpu_count < 6:
            return "balanced"
        return "high_capacity"

    def snapshot(self) -> dict:
        total, available = self._memory()
        available_mib = available // MIB if available is not None else None
        total_mib = total // MIB if total is not None else None
        cpu_count = max(1, os.cpu_count() or 1)
        try:
            disk_free_mib = shutil.disk_usage(self.data_dir).free // MIB
        except OSError:
            disk_free_mib = None
        try:
            load_average = [round(float(value), 2) for value in os.getloadavg()]
        except (AttributeError, OSError):
            load_average = None
        return {
            "platform": platform.system().lower() or "unknown",
            "architecture": platform.machine().lower() or "unknown",
            "cpu_count": cpu_count,
            "memory_total_mib": total_mib,
            "memory_available_mib": available_mib,
            "disk_free_mib": disk_free_mib,
            "load_average": load_average,
            "execution_profile": self._profile(available_mib, cpu_count),
            "sampling": "read_only_host_probe",
        }
