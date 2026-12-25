"""Safe, read-only resource monitoring for adaptive ORION model selection."""
from __future__ import annotations
from dataclasses import dataclass
from pathlib import Path

@dataclass(frozen=True)
class ResourceSnapshot:
    total_bytes: int
    available_bytes: int
    available_ratio: float
    @property
    def available_mib(self) -> int:
        return self.available_bytes // (1024 * 1024)

class OrionResourceMonitor:
    """Read Linux memory information without changing system settings."""
    def __init__(self, meminfo_path: str = "/proc/meminfo"):
        self.meminfo_path = Path(meminfo_path)
    def snapshot(self) -> ResourceSnapshot:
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
                unit = fields[1].lower() if len(fields) > 1 else ""
                if unit == "kb":
                    value *= 1024
                elif unit not in ("", "b"):
                    continue
                values[key] = value
        except OSError as exc:
            raise RuntimeError(f"Impossible de lire les ressources système : {exc}") from exc
        total = values.get("MemTotal", 0)
        available = values.get("MemAvailable", values.get("MemFree", 0))
        if total <= 0 or available < 0 or available > total:
            raise RuntimeError("Informations mémoire système invalides.")
        return ResourceSnapshot(total, available, available / total)
