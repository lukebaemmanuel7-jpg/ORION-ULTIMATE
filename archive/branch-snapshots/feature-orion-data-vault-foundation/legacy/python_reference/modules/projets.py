"""Consultation des projets et requêtes antérieurs à reprendre."""
import json
from pathlib import Path
BASE = Path(__file__).resolve().parents[1]
FICHIER = BASE / "data" / "projets_en_attente.json"

def charger():
    if not FICHIER.exists(): return {"projets": [], "requetes_interrompues": []}
    try: return json.loads(FICHIER.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError): return {"projets": [], "requetes_interrompues": []}

def resume():
    d=charger(); projets=d.get("projets", []); requetes=d.get("requetes_interrompues", [])
    lignes=["PROJETS À REPRENDRE"]
    for p in projets: lignes.append(f"{p['id']} — {p['titre']} [{p['statut']}]")
    lignes.append(f"\nRequêtes interrompues détectées dans l'ancien historique : {len(requetes)}")
    for r in requetes[:20]: lignes.append(f"- {r['requete']} ({r.get('date','date inconnue')})")
    if len(requetes)>20: lignes.append(f"… et {len(requetes)-20} autres.")
    return "\n".join(lignes)
