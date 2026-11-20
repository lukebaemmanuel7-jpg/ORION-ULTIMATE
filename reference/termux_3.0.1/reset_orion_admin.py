#!/usr/bin/env python3
"""Réinitialise le mot de passe admin ORION sans effacer les données."""
import getpass
import os
from modules.security_gateway.gateway import update_user_password

username = os.environ.get("ORION_ADMIN_USER", "admin")
print(f"Réinitialisation du compte : {username}")
password = getpass.getpass("Nouveau mot de passe (12 caractères minimum) : ")
confirm = getpass.getpass("Confirmer le nouveau mot de passe : ")
if password != confirm:
    raise SystemExit("Les deux saisies ne correspondent pas. Aucun changement effectué.")
try:
    changed = update_user_password(username, password)
except ValueError as exc:
    raise SystemExit(str(exc))
if not changed:
    raise SystemExit("Compte introuvable : aucun changement effectué.")
print("Mot de passe mis à jour. Mémoire, modèle Qwen et clés de chiffrement conservés.")
