from __future__ import annotations
import json
from pathlib import Path

BASE = Path(__file__).resolve().parents[2]
FICHIER = BASE / "data" / "studio_preferences.json"
THEMES = {"jarvis", "minimal", "cyberpunk", "clair", "terminal"}
ACCENTS = {"cyan", "bleu", "violet", "vert", "ambre"}
DEFAULT = {"theme": "jarvis", "accent": "cyan", "animations": True}

def lire():
    try:
        data = json.loads(FICHIER.read_text(encoding="utf-8"))
        if not isinstance(data, dict):
            return DEFAULT.copy()
    except (OSError, ValueError):
        return DEFAULT.copy()
    return {
        "theme": data.get("theme") if data.get("theme") in THEMES else DEFAULT["theme"],
        "accent": data.get("accent") if data.get("accent") in ACCENTS else DEFAULT["accent"],
        "animations": data.get("animations") if isinstance(data.get("animations"), bool) else True,
    }

def enregistrer(data):
    if not isinstance(data, dict):
        raise ValueError("Préférences invalides.")
    theme = data.get("theme", DEFAULT["theme"])
    accent = data.get("accent", DEFAULT["accent"])
    animations = data.get("animations", True)
    if theme not in THEMES or accent not in ACCENTS or not isinstance(animations, bool):
        raise ValueError("Thème, couleur ou option d'animation non autorisé.")
    resultat = {"theme": theme, "accent": accent, "animations": animations}
    FICHIER.parent.mkdir(parents=True, exist_ok=True)
    temporaire = FICHIER.with_suffix(".tmp")
    temporaire.write_text(json.dumps(resultat, ensure_ascii=False, indent=2), encoding="utf-8")
    temporaire.replace(FICHIER)
    return resultat
