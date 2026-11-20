# ORION ULTIMATE 0.8.2-dev — Journal des modifications

## Fiabilité du moteur local
- Ajustement des paramètres llama.cpp : `n_batch=1024` et `n_ubatch=128`. Le batch logique peut désormais accueillir le prompt complet dans la limite du contexte natif, tandis que les micro-batches restent bornés.
- La validation finale dépend toujours d'une compilation contre la révision llama.cpp `b5600` et d'un essai sur appareil ARM64.

## Protection du stockage
- Import GGUF limité à 2 Go sur cette version mobile.
- Vérification de la taille annoncée, de la taille réellement copiée et de l'espace disponible pendant la copie.
- Conservation d'une réserve minimale de 512 Mo ; un import interrompu ne remplace pas le modèle actif.

## Intégration continue
- Nom de l'artefact GitHub Actions mis à jour en `ORION-ULTIMATE-0.8.2-DEV-APK`.

## Statut
Version de développement non encore compilée par Android SDK/NDK dans l'environnement de travail et non validée sur le téléphone cible.
