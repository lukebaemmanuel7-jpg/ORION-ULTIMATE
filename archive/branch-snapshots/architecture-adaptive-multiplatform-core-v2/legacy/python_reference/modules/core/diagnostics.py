"""Diagnostics locaux non intrusifs : aucune commande système n'est exécutée."""
from __future__ import annotations
import os, platform, shutil, sys
from pathlib import Path
from datetime import datetime, timezone

BASE = Path(__file__).resolve().parents[2]

def _ram_mb():
    try:
        pages = os.sysconf("SC_PHYS_PAGES")
        page_size = os.sysconf("SC_PAGE_SIZE")
        return round(pages * page_size / 1024 / 1024)
    except (ValueError, OSError, AttributeError):
        return None

def rapport():
    usage = shutil.disk_usage(BASE)
    return {
        "nom": "ORION CORE",
        "etat": "operationnel",
        "horodatage_utc": datetime.now(timezone.utc).isoformat(),
        "python": platform.python_version(),
        "systeme": platform.system(),
        "architecture": platform.machine(),
        "ram_totale_mo": _ram_mb(),
        "espace_total_mo": round(usage.total / 1024 / 1024),
        "espace_libre_mo": round(usage.free / 1024 / 1024),
        "repertoire_donnees_present": (BASE / "data").is_dir(),
        "serveur_local_uniquement": True,
        "mode_diagnostic": "lecture seule",
    }
