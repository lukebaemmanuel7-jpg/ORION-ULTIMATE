# ORION — authentification du journal de mémoire structurée (2026-12-02)

## Réalisation

Le journal de mémoire structurée (`memory/facts.enc`) utilisait un chiffrement AES-GCM distinct du magasin mémoire/connaissances/historique. Il est désormais lié cryptographiquement à son emplacement logique :

- Les nouvelles écritures utilisent l'enveloppe `ORIONMEM2`.
- L'AAD AES-GCM inclut le contexte stable `memory/facts.tsv`.
- Un payload copié vers un autre emplacement logique ne peut pas être authentifié comme le journal attendu.
- Les journaux `ORIONMEM1` existants restent lisibles afin de préserver les installations déjà créées ; ils seront réécrits en v2 lors de la prochaine persistance.

## Fichier modifié

- `android-app/app/src/main/java/com/orion/assistant/AndroidEncryptedOrionMemoryRepository.kt`

## Vérification et limites

- Le code a été relu après publication sur la branche d'intégration.
- Aucun test Android/Keystore réel n'a été exécuté dans cet environnement.
- Aucun APK ni appareil n'a été validé.
- La compatibilité v1 est maintenue ; l'authentification du contexte est effective pour les nouvelles écritures v2.
- Les clés restent propres à l'installation Android. Le transfert entre appareils doit passer par la sauvegarde portable chiffrée, et non par la copie directe des fichiers Keystore.

Ce changement complète le durcissement contextuel des fichiers DATA mémoire, connaissances, conversations et mémoire structurée, sans prétendre terminer l'ensemble du chantier sécurité ORION.
