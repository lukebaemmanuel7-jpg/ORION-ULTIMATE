# ORION ULTIMATE — référence officielle du projet

Date de référence : 6 novembre 2026.

Cette version consolidée devient la base de travail de référence pour les prochaines évolutions d'ORION ULTIMATE.

## Sources réunies
- `ORION-ULTIMATE-main.zip` : socle Android récent et package `com.orion.assistant`.
- `ORION_ULTIMATE_3.0.0_ALPHA03.zip` : composants Android et références historiques (Python/web).
- Développements de consolidation : intégration préparatoire llama.cpp/GGUF, bridge JNI/Kotlin, import de modèle, configuration CMake et workflow CI.

## Règles de continuité
- Toujours repartir de cette base consolidée, pas des archives antérieures isolément.
- Conserver `legacy/` comme référence de migration; ce n'est pas une dépendance d'exécution Android.
- Ne pas supprimer ni remplacer les archives sources originales.
- Ne pas déclarer l'application opérationnelle avant compilation, test d'un modèle GGUF réel et validation sur appareil.
- Pas de ZIP de livraison final avant la fin du développement et la demande de l'utilisateur.

## État au moment de l'archivage
Sources réunies et contrôles statiques partiels. Compilation APK, test JNI/llama.cpp, génération GGUF et essais Android 15 restent à effectuer.

Chemin de travail : `/mnt/data/orion_work/ORION_CONSOLIDATED`.


## Version 0.6.2 — interface ORION

Accueil natif refondu, navigation vers les modules existants, profil conversationnel français et référence visuelle inclus. Voir `docs/INTERFACE_ORION_FONCTIONNELLE.md`.
