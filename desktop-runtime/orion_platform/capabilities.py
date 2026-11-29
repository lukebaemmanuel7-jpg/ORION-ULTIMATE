from __future__ import annotations

import os
import platform
import shutil
import socket
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Optional


@dataclass(frozen=True)
class CapabilityProfile:
    os_name: str
    os_release: str
    machine: str
    cpu_model: str
    logical_cpus: int
    total_memory_bytes: int
    available_memory_bytes: int
    free_storage_bytes: int
    gpu_name: Optional[str]
    npu_status: str
    battery_percent: Optional[int]
    charging: Optional[bool]
    thermal_celsius: Optional[float]
    network_state: str
    low_memory: bool
    collected_at: float

    def to_public_dict(self) -> dict:
        """Return a serializable profile without paths, usernames or hardware IDs."""
        return {
            "os_name": self.os_name,
            "os_release": self.os_release,
            "machine": self.machine,
            "cpu_model": self.cpu_model,
            "logical_cpus": self.logical_cpus,
            "total_memory_bytes": self.total_memory_bytes,
            "available_memory_bytes": self.available_memory_bytes,
            "free_storage_bytes": self.free_storage_bytes,
            "gpu_name": self.gpu_name,
            "npu_status": self.npu_status,
            "battery_percent": self.battery_percent,
            "charging": self.charging,
            "thermal_celsius": self.thermal_celsius,
            "network_state": self.network_state,
            "low_memory": self.low_memory,
            "collected_at": self.collected_at,
        }


def _linux_memory() -> tuple[int, int]:
    values: dict[str, int] = {}
    try:
        for line in Path("/proc/meminfo").read_text(encoding="ascii").splitlines():
            key, _, rest = line.partition(":")
            if key in {"MemTotal", "MemAvailable", "MemFree", "Buffers", "Cached"}:
                token = rest.strip().split()[0]
                values[key] = int(token) * 1024
    except (OSError, ValueError, IndexError):
        return 0, 0
    total = values.get("MemTotal", 0)
    available = values.get("MemAvailable")
    if available is None:
        available = values.get("MemFree", 0) + values.get("Buffers", 0) + values.get("Cached", 0)
    return total, available


def _windows_memory() -> tuple[int, int]:
    if sys.platform != "win32":
        return 0, 0
    try:
        import ctypes
        from ctypes import wintypes

        class MEMORYSTATUSEX(ctypes.Structure):
            _fields_ = [
                ("dwLength", wintypes.DWORD),
                ("dwMemoryLoad", wintypes.DWORD),
                ("ullTotalPhys", ctypes.c_ulonglong),
                ("ullAvailPhys", ctypes.c_ulonglong),
                ("ullTotalPageFile", ctypes.c_ulonglong),
                ("ullAvailPageFile", ctypes.c_ulonglong),
                ("ullTotalVirtual", ctypes.c_ulonglong),
                ("ullAvailVirtual", ctypes.c_ulonglong),
                ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
            ]

        status = MEMORYSTATUSEX()
        status.dwLength = ctypes.sizeof(MEMORYSTATUSEX)
        if not ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)):
            return 0, 0
        return int(status.ullTotalPhys), int(status.ullAvailPhys)
    except Exception:
        return 0, 0


def _memory() -> tuple[int, int]:
    if sys.platform == "win32":
        total, available = _windows_memory()
        if total:
            return total, available
    if Path("/proc/meminfo").is_file():
        return _linux_memory()
    try:
        page = int(os.sysconf("SC_PAGE_SIZE"))
        total = int(os.sysconf("SC_PHYS_PAGES")) * page
        available = int(os.sysconf("SC_AVPHYS_PAGES")) * page
        return total, available
    except (AttributeError, OSError, ValueError):
        return 0, 0


def _cpu_model() -> str:
    candidate = platform.processor().strip()
    if candidate:
        return candidate[:160]
    if sys.platform.startswith("linux"):
        try:
            for line in Path("/proc/cpuinfo").read_text(errors="replace").splitlines():
                key, sep, value = line.partition(":")
                if sep and key.strip().lower() in {"model name", "hardware", "processor"}:
                    if value.strip():
                        return value.strip()[:160]
        except OSError:
            pass
    return "inconnu"


def _gpu_name() -> Optional[str]:
    """Best-effort read-only detection. Never installs drivers or changes GPU settings."""
    executable = shutil.which("nvidia-smi")
    if executable:
        try:
            result = subprocess.run(
                [executable, "--query-gpu=name", "--format=csv,noheader"],
                capture_output=True, text=True, timeout=2, check=False,
            )
            names = [line.strip() for line in result.stdout.splitlines() if line.strip()]
            if result.returncode == 0 and names:
                return "; ".join(names)[:240]
        except (OSError, subprocess.TimeoutExpired):
            pass

    if sys.platform.startswith("linux"):
        vendors: set[str] = set()
        for vendor_file in Path("/sys/class/drm").glob("card*/device/vendor"):
            try:
                value = vendor_file.read_text(encoding="ascii").strip().lower()
                vendors.add({
                    "0x8086": "Intel",
                    "0x10de": "NVIDIA",
                    "0x1002": "AMD",
                }.get(value, "GPU inconnu"))
            except OSError:
                continue
        if vendors:
            return " / ".join(sorted(vendors)) + " (modèle non identifié)"
    return None


def _battery() -> tuple[Optional[int], Optional[bool]]:
    if sys.platform == "win32":
        try:
            import ctypes

            class SYSTEM_POWER_STATUS(ctypes.Structure):
                _fields_ = [
                    ("ACLineStatus", ctypes.c_ubyte),
                    ("BatteryFlag", ctypes.c_ubyte),
                    ("BatteryLifePercent", ctypes.c_ubyte),
                    ("SystemStatusFlag", ctypes.c_ubyte),
                    ("BatteryLifeTime", ctypes.c_ulong),
                    ("BatteryFullLifeTime", ctypes.c_ulong),
                ]

            status = SYSTEM_POWER_STATUS()
            if ctypes.windll.kernel32.GetSystemPowerStatus(ctypes.byref(status)):
                percent = None if status.BatteryLifePercent == 255 else int(status.BatteryLifePercent)
                charging = bool(status.BatteryFlag & 8) if status.BatteryFlag != 255 else None
                return percent, charging
        except Exception:
            pass

    if sys.platform.startswith("linux"):
        for battery_dir in Path("/sys/class/power_supply").glob("BAT*"):
            try:
                raw = (battery_dir / "capacity").read_text(encoding="ascii").strip()
                percent = max(0, min(100, int(raw)))
                state = (battery_dir / "status").read_text(encoding="ascii").strip().lower()
                return percent, state in {"charging", "full"}
            except (OSError, ValueError):
                continue
    return None, None


def _thermal_celsius() -> Optional[float]:
    if not sys.platform.startswith("linux"):
        return None
    readings: list[float] = []
    for path in Path("/sys/class/thermal").glob("thermal_zone*/temp"):
        try:
            value = float(path.read_text(encoding="ascii").strip())
            if value > 1000:
                value /= 1000.0
            if -20.0 <= value <= 150.0:
                readings.append(value)
        except (OSError, ValueError):
            continue
    return max(readings) if readings else None


def _free_storage(data_dir: Optional[Path]) -> int:
    target = data_dir or (Path.home() / ".orion_runtime" / "data")
    while not target.exists() and target != target.parent:
        target = target.parent
    try:
        return int(shutil.disk_usage(target).free)
    except OSError:
        return 0


def collect_profile(data_dir: Optional[str | Path] = None) -> CapabilityProfile:
    """Collect a best-effort local profile; this function does not contact the network."""
    total, available = _memory()
    battery_percent, charging = _battery()
    try:
        interfaces = socket.if_nameindex()
        network = "interface(s) détectée(s), connectivité non vérifiée" if interfaces else "aucune interface détectée"
    except OSError:
        network = "état réseau inconnu"

    data_path = Path(data_dir).expanduser() if data_dir is not None else None
    low_memory = total <= 0 or available <= 0 or available < 768 * 1024 * 1024 or available < total // 10
    return CapabilityProfile(
        os_name=platform.system() or "unknown",
        os_release=platform.release() or "unknown",
        machine=platform.machine() or "unknown",
        cpu_model=_cpu_model(),
        logical_cpus=max(1, os.cpu_count() or 1),
        total_memory_bytes=total,
        available_memory_bytes=available,
        free_storage_bytes=_free_storage(data_path),
        gpu_name=_gpu_name(),
        npu_status="non détectable de façon portable par la bibliothèque standard",
        battery_percent=battery_percent,
        charging=charging,
        thermal_celsius=_thermal_celsius(),
        network_state=network,
        low_memory=low_memory,
        collected_at=time.time(),
    )
