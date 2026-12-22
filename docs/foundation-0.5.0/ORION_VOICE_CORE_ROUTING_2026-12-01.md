# ORION — raccordement des demandes vocales au CORE unique

Date : 2026-12-01

## Modification réalisée

Dans `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`, les demandes vocales générales qui ne correspondent pas aux commandes de navigation/contrôle explicites passent maintenant par le même pipeline conversationnel que les messages écrits :

1. ouverture de l'écran Conversation ;
2. transmission de la transcription à `processMessage(command)` ;
3. récupération du contexte conversationnel ;
4. traitement par `OrionCore.respond(...)`, avec les dépôts mémoire/connaissances et la recherche configurés ;
5. restitution de la réponse par synthèse vocale Android (TTS).

Le mécanisme de navigation existant pour Paramètres, Modules, Messages et Mémoire est conservé. La commande d'arrêt continue d'arrêter la synthèse vocale. Les messages écrits gardent leur parcours existant.

## Pourquoi ce changement

Avant ce raccordement, une demande vocale générale prononcée hors de l'écran Conversation ne rejoignait pas le CORE : ORION répondait systématiquement que le moteur IA complet n'était pas connecté. Cela créait deux comportements concurrents entre voix et texte, contrairement à l'architecture validée.

## Vérifications après commit

- PASS — relecture du fichier depuis GitHub et vérification du nouveau blob SHA.
- PASS — ancien message de repli vocal supprimé.
- PASS — chemin vocal général appelle `showChat()` puis `processMessage(command)`.
- PASS — restitution TTS activée pour la réponse du tour vocal.
- PASS — le chemin écrit continue d'appeler `orionCore.respond(trimmed, previousTurns)`.
- PASS — persistance de l'historique ordonné toujours présente.
- NOT TESTED — compilation Kotlin Android complète : nécessite le build Android/APK, actuellement bloqué par le quota consommé.
- NOT TESTED — reconnaissance vocale et TTS sur Infinix X6725.
- NOT TESTED — réponse réelle du modèle Qwen ; le serveur Termux doit être disponible pour ce test.
- NOT TESTED — exécution du script complet `tools/orion-core-smoke/verify.sh` dans un clone local complet.

## Limites conservées

- La reconnaissance vocale dépend du service Android de reconnaissance configuré sur l'appareil.
- Les commandes explicites de navigation restent des actions locales ciblées ; les demandes générales sont traitées par le CORE.
- Aucune action sensible du téléphone n'est exécutée automatiquement par ce raccordement.

## Git

Branche : `audit/foundation-0.5.0-integration-status-20261201`

Commit de code : `8eb4011f9bb95d24866250899ddedd4961748181`

Blob vérifié de `MainActivity.kt` : `533872924c56d2f6f66f142b0406b69fa881c119`
