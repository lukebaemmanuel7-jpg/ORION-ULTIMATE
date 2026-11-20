# ORION ULTIMATE — état du développement 0.5.0

Date : 6 novembre 2026

## Intégration réalisée

- Ajout de `OrionCore`, point d'entrée central partagé entre `MainActivity` et `VoiceService`.
- Les demandes écrites et vocales utilisent désormais le même circuit de traitement.
- Le circuit centralise le chargement du GGUF, l'accès à la mémoire chiffrée, la recherche dans les documents importés et la génération locale.
- L'historique des demandes vocales et écrites est enregistré dans la même mémoire chiffrée.
- Le moteur natif n'est plus déchargé automatiquement à la fermeture de `MainActivity`, ce qui évite de couper le service vocal partageant le processus.
- Import/remplacement du GGUF vérifie maintenant aussi l'état réel du pont JNI partagé.
- Version Android portée à 0.5.0 (versionCode 8).

## Limites toujours présentes

- La recherche Internet reste une ouverture de navigateur; ORION ne récupère pas encore les pages ni leurs sources.
- Les commandes système Android avancées ne sont pas intégrées; aucune action sensible ne doit être exécutée sans confirmation et permission.
- Les rappels sont ponctuels; la persistance après redémarrage et les récurrences ne sont pas finalisées.
- L'écoute permanente dépend du support de reconnaissance hors ligne fourni par Android et du maintien du service au premier plan. La disponibilité du français hors ligne varie selon l'appareil.
- L'OCR est limité au moteur Latin et aux dix premières pages; les PDF chiffrés ou sans rendu exploitable restent non traités.
- Le moteur GGUF doit encore être compilé et essayé avec un modèle adapté à la mémoire du téléphone cible.
- Aucun APK ne peut être déclaré validé avant compilation CI et installation sur l'Infinix X6725.

## Contrôles réalisés dans cet environnement

À compléter après exécution des tests statiques et des tests Python de référence. La compilation Gradle/NDK et les essais instrumentés Android ne sont pas disponibles dans cet environnement.
