# ORION ULTIMATE 2.2.3

## Maintenance et sauvegardes de données
- Ajout de `modules.maintenance` pour créer des sauvegardes cohérentes des bases SQLite avec l'API native SQLite.
- Contrôle `quick_check` avant copie et `integrity_check` après copie.
- Archive ZIP créée de manière atomique, puis testée avant publication.
- Manifeste JSON avec taille et empreinte SHA-256 pour chaque fichier.
- Commande de vérification d'archive sans extraction.
- Sauvegarde des bases SQLite du projet et du registre `data/projets_en_attente.json`.
- Aucun effacement automatique et aucune restauration destructive automatique.

## Commandes
- `python -m modules.maintenance backup`
- `python -m modules.maintenance verify CHEMIN_VERS_ARCHIVE.zip`

## Limites
- Les archives ne sont pas chiffrées.
- Le périmètre est limité aux bases SQLite et au registre JSON explicitement listé.
- La restauration doit être faite manuellement après vérification et arrêt d'ORION.
- Cette version ne prétend pas fournir une mise à jour auto-modifiante ni une sécurité absolue.
