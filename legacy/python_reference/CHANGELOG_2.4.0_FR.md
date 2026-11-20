# ORION ULTIMATE 2.4.0

## ORION CORE
- Ajout d'un diagnostic local en lecture seule : environnement Python, système, architecture, RAM totale estimée et espace disque.
- Exposition du rapport via `/api/core`.

## ORION STUDIO
- Personnalisation depuis l'interface web : cinq thèmes, cinq couleurs d'accent et option d'animations.
- Préférences validées côté serveur et enregistrées dans `data/studio_preferences.json`.

## ORION CONNECT
- Registre manuel des appareils : Android, Windows, Linux, Raspberry Pi, Arduino et ESP32.
- Suppression/révocation d'une fiche depuis l'interface.
- Sécurité : les appareils inscrits ne sont pas appairés et aucune commande distante n'est possible dans cette version. Pas de scan réseau.

## Android
- Version Android déclarée 2.4.0 (versionCode 2).
- La compilation APK est fournie via le workflow GitHub Actions ; APK non précompilée.

## Validation
- Tests Python et compilation à exécuter avant livraison finale.
- L'APK doit être compilée puis testée sur le téléphone réel. Le service vocal reste soumis aux restrictions Android.
