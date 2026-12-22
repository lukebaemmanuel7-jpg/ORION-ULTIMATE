"""Chargement idempotent du catalogue pédagogique local ORION."""
import json
from pathlib import Path
from modules.knowledge import ajouter

BASE = Path(__file__).resolve().parents[1]
CATALOGUE = BASE / "data" / "catalogue_connaissances.json"

def initialiser_catalogue():
    if not CATALOGUE.exists():
        return {"ajoutees": 0, "catalogue": 0}
    donnees = json.loads(CATALOGUE.read_text(encoding="utf-8"))
    ajoutees = 0
    for item in donnees:
        resultat = ajouter(item["domaine"], item["sujet"], item["contenu"], item.get("source", ""))
        if resultat == "Connaissance enregistrée avec succès.":
            ajoutees += 1
    return {"ajoutees": ajoutees, "catalogue": len(donnees)}
