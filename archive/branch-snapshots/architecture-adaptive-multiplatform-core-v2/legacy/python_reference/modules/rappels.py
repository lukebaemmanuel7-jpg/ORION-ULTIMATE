"""Surveille les échéances tant que le serveur ORION reste actif."""
import threading
import time
from modules.taches import rappels_a_notifier
from modules.appareils_android import notifier

_demarre = False
_verrou = threading.Lock()


def _boucle():
    while True:
        try:
            for tache in rappels_a_notifier():
                notifier('ORION — Rappel', tache['title'])
                print('[ORION RAPPEL]', tache['title'])
        except Exception as exc:
            print('[ORION RAPPEL] erreur:', exc)
        time.sleep(20)


def demarrer():
    global _demarre
    with _verrou:
        if _demarre:
            return
        thread = threading.Thread(target=_boucle, name='orion-reminders', daemon=True)
        thread.start()
        _demarre = True
