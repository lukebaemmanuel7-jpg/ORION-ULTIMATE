# ORION ULTIMATE — feuille de route maîtresse

**Référence : 1.13.2 — versionCode 40.** Cible : Android 15, arm64-v8a, local prioritaire.

Une ligne « en place » signifie que du code existe ; elle ne signifie pas que l'intégration ou le fonctionnement sur téléphone est validé.

## 1. Unification Android — P0
État : architecture principale identifiable, consolidation à poursuivre. Composants présents : MainActivity, OrionBridge, Commander, OfflineAssistant, KnowledgeEngine, MemoryDb, MemoryEngine, LocalModelManager, LocalLlamaEngine, SecurityGuard, ProactiveWorker et ReminderWorker.
Travaux : une source de référence, séparation UI/cas d'usage/stockage/moteurs/adaptateurs, interfaces de services, permissions centralisées, aucune dépendance runtime à Termux/Python/serveur.
Acceptation : build propre, tests d'intégration, pas de doublon critique, pas d'origine WebView non fiable avec accès natif.

## 2. Cerveau IA local — P0
État : llama.cpp/JNI et import GGUF présents ; build natif et essai réel non certifiés.
Travaux : build arm64 NDK/CMake, cycles load/unload/génération interrompue, adaptation RAM/contexte/threads, commandes Android séparées de la sortie libre du modèle, contexte documentaire, mesures sur Infinix X6725.
Acceptation : génération hors ligne confirmée sur appareil, tests de charge et aucune action externe issue d'une sortie de modèle non validée.

## 3. Mémoire intelligente — P1
État : base locale, historique, souvenirs, importance, expiration et conflits présents.
Travaux : consentement explicite, apprentissage désactivable, provenance et durée de conservation visibles, export/suppression, tests de migration et d'effacement, exclusion des secrets.
Acceptation : tests SQLite et démonstration du respect des choix utilisateur.

## 4. Interface JARVIS — P1
État : thèmes, Studio de composants et profils présents ; réglages de profondeur/appellations ajoutés en 1.13.2.
Travaux : JARVIS par défaut vérifié, tests petits/grands écrans, déplacement/masquage/restauration/persistance, actions de chaque carte, accessibilité et états de chargement.
Acceptation : parcours UI testés et validation sur appareil.

## 5. Voix — P1
État : synthèse vocale et dictée à la demande présentes ; mot de réveil permanent non implémenté/validé.
Travaux : distinguer dictée, TTS et mot-clé ; service de premier plan explicite pour mains libres, notification persistante, arrêt immédiat, activation/permission claires, mesures batterie et confidentialité.
Acceptation : tests permissions, interruptions, batterie et arrière-plan. Ne pas annoncer le réveil permanent avant validation.

## 6. Automatisations — P1
État : rappels et travailleurs planifiés présents ; périmètre complet à auditer.
Travaux : inventaire des tâches, historique, limites de fréquence, fenêtres silencieuses, confirmation des actions externes, idempotence, annulation et reprise après redémarrage.
Acceptation : tests WorkManager, redémarrage, annulation, réseau absent et confirmations.

## 7. Sécurité — P0
État : Keystore/chiffrement, validation de commandes, confirmations, restrictions WebView et audit indicatif présents ; revue indépendante non réalisée.
Travaux : origine locale unique, réduire la surface du pont JS, moindre privilège sur permissions, documenter limites de SecurityGuard, vérifier clés/logs/données temporaires, tests négatifs sur URL/JSON/commandes/contenu non fiable.
Acceptation : revue de sécurité, tests négatifs et contrôle Android 15.

## 8. Validation/livraison — P0
État : tests JS et Kotlin isolés présents ; APK/NDK et téléphone non validés.
Pipeline : lint/compilation Kotlin, tests unitaires/intégration, JS/manifeste, assembleRelease NDK/CMake, inspection ABI/permissions/signature/taille, installation Android 15, ZIP et SHA-256.
Une compilation verte ne prouve pas le bon fonctionnement sur téléphone.

## Principes
Local d'abord ; permissions minimales et révocables ; confirmations avant actions sensibles ; les validateurs natifs autorisent les actions ; aucune réussite annoncée sans preuve ; les limites matérielles du téléphone priment sur la taille du modèle.
