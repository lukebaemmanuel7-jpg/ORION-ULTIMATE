# ORION — intégration du CORE conversationnel central
Date : 2026-12-01
Branche : `audit/foundation-0.5.0-integration-status-20261201`

## Modifications réelles
- Ajout de `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt` dans le source set Android existant, sans créer un second module Gradle.
- Le CORE centralise désormais la normalisation du message, la limitation du contexte conversationnel, l'interrogation des ports mémoire/connaissances, l'appel au port de modèle et la classification explicite du résultat.
- Les interfaces `OrionModelGateway`, `OrionMemoryRepository` et `OrionKnowledgeRepository` définissent les points d'intégration des fournisseurs sans imposer une technologie concurrente.
- Les recherches mémoire et connaissances sont isolées : une panne d'un dépôt ne bloque pas le traitement du message.
- Le contexte est borné par défaut à 24 messages, 1 600 caractères par message et 8 000 caractères au total.
- Le résultat distingue réponse modèle, modèle indisponible, erreur fournisseur et entrée vide.
- `MainActivity.processMessage` transmet désormais les échanges précédents au CORE au lieu de produire directement une réponse générique. Les commandes de navigation déjà existantes sont conservées.\n- L'historique est maintenant sérialisé en JSON ordonné (au lieu d'un `StringSet` non ordonné), avec migration de lecture de l'ancien format et plafond de 200 entrées conservées.

## Validation effectuée
- Compilation Kotlin/JVM isolée du nouveau CORE avec `kotlinc` : PASS.
- Test exécutable local : PASS — normalisation, contexte borné, récupération de connaissances, réponse du modèle simulé, modèle indisponible, entrée vide et panne fournisseur.\n- La logique d'historique Android a été revue statiquement ; aucun build Android/Gradle n'a été lancé.
- La source Android utilise le package `com.orion.assistant.core` depuis le source set standard de l'application.

## Limites non masquées
- Le `UnavailableOrionModelGateway` est volontairement utilisé comme adaptateur par défaut : aucun modèle GGUF/Qwen ou fournisseur distant n'est encore connecté à ce CORE.
- Les dépôts mémoire et connaissances par défaut sont vides ; les adaptateurs durables partagés DATA restent à raccorder.
- La recherche Web unifiée 2.6 et le planificateur 2.7 ne sont pas prétendus intégrés par ce changement.
- La compilation Gradle/APK n'a pas été exécutée ; la validation sur appareil est reportée à la phase finale, selon la consigne utilisateur.

## Décision d'architecture
Le CORE est ajouté dans le module Android déjà déclaré, plutôt que d'activer le répertoire `orion-core` incomplet. Cette approche évite d'introduire un deuxième CORE ou de rendre le build dépendant de contrats absents. Les ports sont prévus pour recevoir les adaptateurs de la fondation complète lorsqu'elle sera disponible.
