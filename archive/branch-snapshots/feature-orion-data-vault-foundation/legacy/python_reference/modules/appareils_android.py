"""Adaptateur Android facultatif pour Termux:API, avec liste blanche stricte."""
import shutil
import subprocess

COMMANDES_INFO = {'termux-battery-status': ['termux-battery-status'],
                  'termux-wifi-connectioninfo': ['termux-wifi-connectioninfo']}


def capacites():
    return {nom: shutil.which(nom) is not None for nom in COMMANDES_INFO}


def information(nom):
    if nom not in COMMANDES_INFO:
        raise ValueError('Fonction appareil non autorisée.')
    commande = shutil.which(COMMANDES_INFO[nom][0])
    if not commande:
        return {'disponible': False, 'message': 'Installe Termux:API et le paquet termux-api dans Termux.'}
    try:
        resultat = subprocess.run([commande], capture_output=True, text=True, timeout=8, check=True)
        return {'disponible': True, 'resultat': resultat.stdout[:4000]}
    except (subprocess.SubprocessError, OSError) as exc:
        return {'disponible': False, 'message': str(exc)[:300]}


def notifier(titre, message):
    commande = shutil.which('termux-notification')
    if not commande:
        return False
    try:
        subprocess.run([commande, '--title', str(titre)[:80], '--content', str(message)[:500]],
                       capture_output=True, timeout=8, check=True)
        return True
    except (subprocess.SubprocessError, OSError):
        return False
