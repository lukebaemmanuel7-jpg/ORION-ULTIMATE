# ORION — fondation de sélection des modèles selon les ressources

Date : 2026-12-02  
Branche : `audit/foundation-0.5.0-integration-status-20261201`

## Intégration réalisée

Ajout de contrats Kotlin indépendants d'Android pour :
- représenter les ressources observées (RAM disponible/totale, stockage libre, cœurs CPU, ABI, batterie, état thermique, réseau) ;
- déclarer les contraintes d'exécution d'un modèle ;
- évaluer l'éligibilité d'un modèle avec des motifs explicites ;
- classer les modèles compatibles, en privilégiant les candidats locaux et préférés ;
- préserver l'ordre configuré si aucune mesure matérielle n'est fournie.

Fichiers :
- `android-app/app/src/main/java/com/orion/assistant/core/OrionRuntimeProfile.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionModelSelectionPolicyTest.kt`

## Tests

Quatre tests JUnit ajoutés : ressources insuffisantes, ABI/réseau incompatibles, priorité local/préféré, absence de profil.  
État d'exécution : **NOT RUN** (Gradle/Wrapper indisponibles dans l'environnement courant).

## Limites exactes

- Cette étape fournit la politique de sélection et la raccorde au routeur, mais pas encore la sonde Android qui collecte les mesures réelles.
- Elle n'ajoute ni ne télécharge de modèle et ne modifie pas la passerelle Qwen actuellement raccordée.
- Le routeur de passerelles accepte maintenant les contraintes de chaque candidat et applique cette politique lorsqu'un fournisseur de profil est injecté. Sans profil, il conserve l'ordre historique.
- La sonde Android réelle n'est pas encore raccordée ; le routeur ne reçoit donc pas encore automatiquement les mesures de l'appareil.
- Aucun test APK ni test sur Infinix X6725 n'a été réalisé.

## Suite d'intégration

Prochaine étape immédiate : raccorder une sonde Android non bloquante et injecter les mesures réelles dans le routeur, puis déclarer les contraintes des passerelles réellement disponibles. Les champs batterie et état thermique sont exposés mais ne déclenchent pas encore de seuil d'exclusion. Poursuivre ensuite les intégrations multimodales, recherche multi-fournisseurs, DATA portable partagé, documents avancés, outils et automatisations.