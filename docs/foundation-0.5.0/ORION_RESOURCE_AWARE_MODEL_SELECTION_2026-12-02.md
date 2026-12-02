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

- Cette étape fournit la politique de sélection, pas encore la sonde Android qui collecte les mesures réelles.
- Elle n'ajoute ni ne télécharge de modèle et ne modifie pas la passerelle Qwen actuellement raccordée.
- Le routeur existant n'est pas encore relié à cette politique : il faut raccorder une sonde réelle et déclarer les contraintes des fournisseurs avant de modifier l'ordre d'exécution.
- Aucun test APK ni test sur Infinix X6725 n'a été réalisé.

## Suite d'intégration

Raccorder une sonde Android non bloquante à ce profil, puis appliquer la politique au routeur de passerelles. Continuer ensuite les intégrations multimodales, recherche multi-fournisseurs, DATA portable partagé, documents avancés, outils et automatisations.