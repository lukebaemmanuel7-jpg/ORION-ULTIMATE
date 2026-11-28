"""Chemins persistants ORION hors du dépôt et hors du stockage partagé."""
from pathlib import Path

# Termux stocke les données sensibles dans son HOME privé, jamais à côté
# des sources qui peuvent se trouver dans Download / stockage partagé.
DATA_ROOT = (Path.home() / ".orion_runtime" / "data").resolve()
SECURITY_DIR = DATA_ROOT / "security"
TASKS_DIR = DATA_ROOT / "task_engine"
MEMORY_DIR = DATA_ROOT / "memory"
DOCUMENTS_DIR = DATA_ROOT / "documents"
KNOWLEDGE_DIR = DATA_ROOT / "knowledge"
