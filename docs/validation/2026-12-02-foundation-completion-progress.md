# ORION — progression de réalisation du premier pilier

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Travail ajouté dans cette tranche

### 1. Décomposition multi-tâches
- Le découpage reconnaît maintenant les connecteurs « troisièmement », « quatrièmement », « cinquièmement » et « de plus ».
- Lorsqu'une demande dépasse le nombre maximal de sous-tâches, les clauses restantes sont regroupées dans la dernière sous-tâche au lieu d'être abandonnées ou de faire retomber la demande entière en une tâche unique.
- Un test couvre une demande de six clauses avec une limite de quatre sous-tâches et vérifie que les six éléments restent présents dans le bon ordre.
- La limite est toujours bornée pour empêcher un nombre arbitraire d'appels modèle.

### 2. Évaluation des preuves
- Le vérificateur refuse désormais d'agréger des sources qui soutiennent des propositions différentes dans un même score.
- Les propositions sont normalisées (casse, accents, ponctuation et espaces) avant comparaison.
- Un mélange d'affirmations renvoie `INSUFFICIENT` et demande une évaluation séparée, plutôt que de produire un verdict trompeur.
- Deux tests couvrent le mélange de propositions et les variantes d'accents/espaces.

### 3. Mémoire intelligente
- Ajout des paires d'états français courants à la détection des contradictions : actif/inactif, activé/désactivé, connecté/déconnecté, autorisé/interdit, disponible/indisponible, ouvert/fermé, vrai/faux, présent/absent et oui/non.
- Ajout de tests sur les contradictions françaises, les doublons, la recherche lexicale de secours et la restauration d'un instantané.

### 4. Documents Office
- Ajout de tests ciblés pour l'extraction DOCX, XLSX (chaînes partagées) et PPTX (ordre numérique des diapositives).
- Ajout de tests de rejet des anciens formats binaires non pris en charge, des entrées vides/surdimensionnées et du XML avec DOCTYPE/entité externe.
- Le code d'extraction demeure limité aux formats Office Open XML et ne lance ni macro ni contenu externe.

### 5. Lots précédents conservés
- Référentiel exact des 50 capacités Phase 1 et des 14 sous-capacités Phase 2.
- Durcissement de l'export/restauration DATA : destination hors DATA, liens symboliques, contrôle de taille pendant export, publication de secours synchronisée.
- Tests associés ajoutés dans les répertoires de tests.

## État du dépôt et chaîne de compilation
- Le dépôt courant `settings.gradle.kts` inclut uniquement `:android-app:app`.
- Le module partagé `orion-core` est ajouté aux source sets de l'application dans `android-app/app/build.gradle.kts`; il n'est pas un module Gradle autonome dans le dépôt courant.
- Aucun `gradlew` ni `gradle/wrapper/gradle-wrapper.properties` n'est présent à la racine dans la branche examinée.
- Gradle et l'Android SDK ne sont pas disponibles dans l'environnement d'exécution actuel. Par conséquent, les tests JUnit ajoutés ne sont pas déclarés exécutés et aucun APK n'est déclaré compilé.
- Aucun résultat CI exploitable n'a encore été retourné pour les nouveaux commits.
- Le matériel Infinix X6725 n'est pas connecté à cet environnement ; les validations sur appareil et les mesures de performances restent à faire.

## Matrice d'état honnête
- Le catalogue de 64 exigences est complet et traçable.
- Audit statique préliminaire après cette tranche : 42 capacités sont classées PARTIAL (29 en Phase 1 et 13 en Phase 2) parce qu'un chemin de code pertinent existe mais que le comportement complet n'est pas encore démontré.
- Les 22 autres capacités restent AUDIT_REQUIRED, notamment la capacité d'initiatives/suggestions pertinentes (Phase 2, n°13) et plusieurs comportements sans implémentation identifiable.
- Aucune capacité n'est classée IMPLEMENTED, TESTED ou VALIDATED_ON_DEVICE dans ce lot.
- Les améliorations de cette tranche sont du code et des tests ciblés, mais les tests n'ont pas été exécutés.
- Les capacités qui reposent sur un modèle (raisonnement profond, reformulation, compréhension multilingue, argumentation) dépendent toujours d'un gateway réellement connecté et d'un modèle présent. Le code CORE ne télécharge pas de modèle et ne garantit pas qu'un modèle local est installé.
- Les actions Android, l'OCR/PDF, l'intégration SAF, les adaptateurs de synchronisation Android–Termux–PC et les tests d'appareil ne sont pas validés par cette tranche.

## Prochain seuil de validation obligatoire
1. Exécuter `testDebugUnitTest` et `assembleDebug` dans un environnement avec JDK 17, Gradle compatible, Android SDK 35 et dépendances accessibles.
2. Corriger chaque erreur de compilation/test, sans masquer les tests échoués.
3. Exécuter des tests d'intégration sur les vrais gateways local/Termux/Web et les adaptateurs DATA.
4. Valider les flux sur Android 15 / Infinix X6725, notamment mémoire, voix, permissions, stockage et reprise après interruption.
5. Ne marquer chaque capacité `TESTED` ou `VALIDATED_ON_DEVICE` qu'après réussite des scénarios qui lui correspondent.
6. Garder la branche de travail séparée de `main` jusqu'à revue et autorisation explicite de fusion.

Aucune équivalence avec ChatGPT, compilation APK, exécution des tests ou validation matérielle n'est revendiquée dans ce rapport.
