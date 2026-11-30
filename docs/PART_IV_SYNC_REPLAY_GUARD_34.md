# Point 34 — anti-rejeu persistant

## Ajout
- `termux-runtime/orion_sync_replay_store.py` ajoute `SQLiteReplayGuard`, sous-classe compatible avec le contrat `ReplayGuard` attendu par le vérificateur ORION.
- Chaque acceptation de séquence est atomique (`BEGIN IMMEDIATE`), persistée avec `synchronous=FULL`, et restaurée au redémarrage.
- Refus des séquences répétées/anciennes, des sauts supérieurs à la fenêtre configurée, des sessions invalides et des nouvelles sessions au-delà de la capacité.
- Les suppressions de sessions ne sont volontairement pas exposées : effacer un état anti-rejeu pourrait réautoriser un ancien message.
- Permissions 0600, dossier 0700 et refus des chemins symboliques.

## Intégration requise
Le runtime doit instancier ce garde une fois par boîte déverrouillée et le conserver pour toutes les réceptions. Le caller actuel fournit encore un `ReplayGuard` externe; tant que ce raccordement n'est pas effectué, la persistance n'est pas automatiquement activée.

## Validation
- 4 tests ajoutés : reprise après redémarrage, séquence répétée, fenêtre de saut, capacité et chemin symbolique.
- Tests **ADDED / NOT RUN**; intégration runtime **NOT WIRED**; CI/build/appareil **NOT TESTED**.
