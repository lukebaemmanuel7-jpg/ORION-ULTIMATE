# ORION — audit strict de l'export Google du 27 novembre 2026

## Source inspectée
Export MHTML de la recherche Google « as-tu le code du vrai Jarvis de tony Stark dans Ironman ».
La page contient 66 blocs `<pre>`. Ils ne correspondent pas à 66 fichiers complets : certains sont des fragments de raccordement, des commandes shell, des configurations ou des descriptions. Plusieurs blocs sont tronqués autour de 10 000 caractères.

## Inventaire et classification des blocs

| Bloc(s) | Contenu identifié | Classement |
|---|---|---|
| 00 | `OrionMemoryAndPersona`, `OrionSecurityGate`, `OrionSocialBridge`, `OrionAccessibilityService`, `OrionVisionAndBackup`, `OrionBackupWorker`, `OrionBrainOrchestrator` | Fragment multi-classes tronqué ; ne pas intégrer tel quel |
| 02 | Ancienne `MainActivity` / HUD Compose et commandes | Version alternative, tronquée |
| 04 | `OrionPersonalityAndUiEngine`, rôles et humeurs | Fragment de moteur, tronqué |
| 06 | `MainActivity`, double architecture / messagerie | Version alternative, tronquée |
| 08 | `OrionActionReactor` | Module identifiable, à raccorder et compiler |
| 11 | `OrionCommandCenterDialog` | Interface Compose identifiable, dépendances à vérifier |
| 15 | `OrionMasterControlPanel` | Interface Compose identifiable, dépendances à vérifier |
| 17, 20, 36 | `OrionAutonomousKnowledgeEngine`, macros, recherche, apprentissage | Versions concurrentes ; blocs incomplets |
| 35 | `OrionConsciousnessEngine` / personnalité | Fragment tronqué ; « conscience » simulée, pas une propriété réelle |
| 38 | Matériel adaptatif, état persistant, bouclier, profils GGUF | Fragment multi-classes tronqué |
| 40 | `MainActivity` / `OrionUltimateApp` | Version alternative tronquée |
| 52 | `OrionStorageVault` | Implémentation complète en apparence, mais stockage externe ancien à remplacer |
| 53, 57, 59 | `OrionSecurityEngine` | Variantes concurrentes ; secret initial prévisible `stark`, vérification initiale trop permissive |
| 54 | `OrionWebSearchEngine`, `OrionTermuxBridge`, `OrionSocialBridge` | Plusieurs classes dans un bloc ; URL Wikipédia mal construite |
| 60 | `OrionVoiceEngine` | Module vocal identifiable ; raccordement et cycle de vie à vérifier |
| 61 | `OrionMemoryAndKnowledge`, macros | Fragment avec appels `parts.trim()` invalides si `parts` est une liste |
| 62 | `OrionIntelligenceEngine`, profils et personnalité | Fragment tronqué |
| 30, 41, 47, 64, 65 | Commandes Termux, téléchargement de modèle, scripts d'extraction, Git | Procédures, pas des sources Android compilables |
| 31, 46, 49 | Workflows GitHub Actions | Variantes de workflow |
| 32, 42–45, 50 | Gradle et propriétés | Configurations concurrentes |
| 33, 34, 51 | Manifestes et XML d'accessibilité | Variantes à réconcilier |
| 55–57, 59, 62 | Documentation et assemblage de fichiers | Descriptions/instructions ; ne prouvent pas que les fichiers annoncés sont complets |
| Autres blocs | Petits raccordements Compose, imports, permissions, dépendances, instructions « Suite » | Fragments ; ne pas compiler seuls |

## Défauts techniques confirmés dans l'export

1. Le bloc 54 construit une URL Wikipédia sous la forme `https://wikipedia.org{URLEncoder.encode(...)}` : il manque le chemin et le séparateur de requête ; ce code ne doit pas être repris tel quel.
2. Le bloc 61 appelle `trim()` sur `parts` à plusieurs endroits alors que la logique de découpage fournit une liste : erreur Kotlin.
3. Les blocs 53, 57 et 59 utilisent le secret par défaut `stark` et initialisent l'état maître comme vérifié dans certaines variantes : sécurité insuffisante.
4. Le bloc 52 et les blocs 57/59 demandent l'accès global aux fichiers (`MANAGE_EXTERNAL_STORAGE`) et utilisent l'ancienne API `getExternalStoragePublicDirectory` : approche inadaptée comme choix par défaut sur Android 15.
5. Les blocs 02, 06 et 40 proposent plusieurs `MainActivity` concurrentes. Les intégrer simultanément créerait des conflits et des dépendances Compose supplémentaires.
6. Plusieurs extraits s'arrêtent au milieu d'une classe ou d'une fonction. Les morceaux de continuation (« Suite », « Dernière partie ») ne sont pas du code source.

## Comparaison avec le dépôt GitHub

Le dépôt utilise actuellement :
- module Gradle `:android-app:app` ;
- namespace et application ID `com.orion.assistant` ;
- interface hôte Android Views dans `MainActivity.kt` ;
- SDK 35, Java 17, Kotlin 2.0.21 et AGP 8.7.3.

L'export utilise principalement `com.orion` et ses sous-packages, et propose des variantes Compose. Il ne faut donc pas remplacer directement le projet GitHub par l'export.

Le manifeste actuel du dépôt GitHub utilise déjà le bon namespace XML :
`http://schemas.android.com/apk/res/android`.
Le problème observé dans certaines variantes de l'export ne doit pas être attribué au manifeste actuel du dépôt.

## Décision d'intégration appliquée

- Préserver `com.orion.assistant`, le module existant et son interface actuelle.
- Ajouter une arborescence privée `filesDir/ORION_DATA` séparant mémoire, connaissances, documents, dictionnaires, modèles, exports, logs et sécurité.
- Séparer la mémoire personnelle de la base de connaissances.
- Corriger l'analyse des commandes : apprentissage avant les intentions générales de mémoire, et extraction correcte des requêtes web.
- Ne pas importer les variantes Compose tronquées, le moteur de sécurité à secret par défaut, ni les implémentations de recherche web défectueuses.
- Ne pas prétendre que le runtime GGUF, l'apprentissage Internet, l'import PDF ou le pont Termux sont terminés.

## Validation
Cet audit est une inspection statique de l'export MHTML et des fichiers du dépôt. Il ne constitue pas une compilation réussie. Le premier run GitHub Actions du PR #9 s'est terminé en échec avant de fournir des étapes de job exploitables ; la cause exacte n'est pas déduite de ce seul état.

## Modifications concrètes ajoutées à la branche d'intégration

- `OrionStorageLayout` : crée les dossiers privés séparés `memory`, `knowledge`, `documents`, `dictionaries`, `models`, `exports`, `logs` et `security`.
- `OrionKnowledgeEngine` : ajoute une base locale de connaissances explicitement alimentée, avec recherche par pertinence et limite de taille.
- `OrionCommandEngine` : corrige l'ordre de détection « apprends que » / « souviens-toi que » et extrait correctement les requêtes de recherche.
- `OrionBrainOrchestrator` : relie mémoire personnelle, base de connaissances, commandes et inventaire des modèles.
- `OrionMemoryEngine` : sépare mémoire personnelle et connaissances, limite les tailles et sécurise le remplacement des fichiers JSON par sauvegarde temporaire.
- `OrionSecurityGate` : remplace le principe de secret prédéfini par une configuration initiale explicite, un sel aléatoire et PBKDF2-HMAC-SHA256 ; aucune valeur par défaut.
- `MainActivity` : utilise l'action parsée non nulle après confirmation et n'énonce plus de réponse après une commande d'arrêt vocal.

## Ce qui n'est volontairement pas déclaré terminé

- Le verrou de sécurité existe dans le cœur mais son écran de configuration et son application à chaque action sensible restent à raccorder.
- Le runtime llama.cpp / GGUF n'est pas encore connecté au moteur conversationnel.
- Le pont Termux n'est pas intégré à cette branche.
- L'import PDF et l'export/import complet de données ne sont pas encore implémentés.
- La recherche Internet reste une ouverture de navigateur après confirmation ; elle n'acquiert ni ne mémorise automatiquement les pages.
- Les fragments Compose tronqués de l'export n'ont pas été injectés dans l'interface Views existante.

## Contrôles réalisés après intégration

- Le parseur de commandes a passé des tests ciblés sur les intentions « apprends que », « souviens-toi que », « cherche sur internet » et « cherche dans mes connaissances » (test Kotlin isolé).
- Aucune compilation Android complète n'a encore été validée.
- Le workflow GitHub Actions s'est relancé sur la branche, mais le run s'est terminé en échec avec zéro étape de job exposée par l'API ; cela ne permet pas d'attribuer une erreur Kotlin/Gradle ni de confirmer une APK.
