# ORION — plan d'intégration progressive et registre de fusion

Dernière mise à jour : 2026-11-28
Branche de travail : `orion/integration-preserve-features-20261127`
Pull request : #9 vers `main` (brouillon, non fusionnée)

## 1. Règles non négociables

- `main` reste intacte tant que la compilation et les tests sur l'Infinix X6725 ne sont pas validés.
- Les projets sources MOBILE_READY et LINUX_SERVER restent intacts.
- Un seul CORE, une seule identité ORION et une mémoire commune.
- Les données et modèles restent hors de l'APK, dans l'espace de données ORION ; leur export doit rester possible.
- Une fonction n'est déclarée opérationnelle qu'après vérification de son implémentation et de son test.
- Ne pas importer un fragment tronqué ou une archive non inspectée comme s'il s'agissait d'un module complet.

## 2. État de la fusion Android déjà présente sur cette branche

Le module Android hôte est `:android-app:app`, namespace `com.orion.assistant`, interface Android Views.

| Fichier / module | État observé | Suite |
|---|---|---|
| `MainActivity.kt` | Utilise déjà `OrionBrainOrchestrator.process()` pour le chat et la voix | Vérifier cycle de vie, permissions et tests |
| `OrionBrainOrchestrator.kt` | Point d'entrée commun, routage d'intentions, mémoire et connaissances locales | Étendre uniquement après comparaison des CORE sources |
| `OrionCommandEngine.kt` | Parseur d'intentions limité, sans shell arbitraire | Tests synonymes, accents et extraction de paramètres |
| `OrionMemoryEngine.kt` | Historique et faits locaux | Comparer avec Memory Core MOBILE_READY et garantir migration |
| `OrionKnowledgeEngine.kt` | Base locale de connaissances | Comparer avec Knowledge Engine MOBILE_READY |
| `OrionDocumentEngine.kt` | Importe les originaux et indexe certains formats texte simples | PDF/DOCX/OCR et index documentaire à compléter |
| `OrionModelManager.kt` | Inventaire et import GGUF | N'est pas un runtime d'inférence |
| `OrionSecurityGate.kt` | Protection locale configurable | Audit Keystore, authentification et stockage des secrets |
| `OrionBackupEngine.kt` | Export ZIP et restauration contrôlée | Tests d'intégrité, compatibilité et limites de taille |
| `OrionStorageLayout.kt` | Répertoires privés sous `filesDir/ORION_DATA` | Prévoir export SAF vers dossier choisi |
| `termux/widget/` | Raccourcis provisoires start/chat/status/stop | Adapter aux vrais scripts et contrats API du téléphone |

## 3. Sources Linux transmises dans la conversation

Les éléments suivants ont été reçus sous forme d'extraits, et non de fichiers sources complets :

- `modules/documents/extracteurs.py`
- `modules/documents/importateur.py`
- `modules/documents/gestionnaire.py`
- `modules/documents/registre_documents.py`
- `modules/documents/reponse_documentaire.py`
- `modules/task_engine/engine.py`
- Bridge HTTP (extraits)
- `memory.py`

Décision de portage :
- Réutiliser le comportement et les contrats utiles, pas copier du Python dans l'application Kotlin.
- Comparer chaque fonctionnalité avec les moteurs Android déjà présents avant de créer un second moteur.
- Le registre documentaire SQLite Linux ne doit pas être dupliqué automatiquement dans Android : choisir une source de vérité et définir une migration/synchronisation.
- Le Task Engine doit rester un planificateur ; l'approbation ne signifie jamais que l'action a été exécutée.
- Le Bridge reste une couche de transport, pas un second CORE.

## 4. Fonctionnalités non validées / encore manquantes

| Fonction | État vérifié |
|---|---|
| APK autonome complet | Non validé par compilation et tests |
| Runtime GGUF / llama.cpp | Non branché ; les sources JNI/CMake sont mal rangées et le dossier llama.cpp manque à l'emplacement attendu |
| Lecture du contenu PDF | Non implémentée ; le fichier peut être archivé |
| Extraction DOCX/PDF/HTML/CSV complète sur Android | Non validée |
| Recherche web qui lit les pages et mémorise les résultats pertinents | Non implémentée |
| Bridge APK ↔ serveur Termux | Non intégré/testé ; widget Termux seul présent |
| Contrat API réel du serveur Termux | À confirmer sur l'installation actuelle (ports historiques 8001 et 8002) |
| Traduction anglais-français | À intégrer |
| Task Engine Android connecté au CORE | À intégrer après portage contrôlé |
| Actions Android avancées et tâches périodiques | À intégrer avec permissions et confirmations |
| Tests unitaires, instrumentation et appareil | À exécuter |

## 5. Ordre d'intégration réel

1. Geler les sources originales et inventorier les fichiers complets.
2. Comparer les CORE, Memory Core, Knowledge Engine et Security Gateway ; retenir une seule implémentation par responsabilité.
3. Raccorder et tester le stockage commun et les migrations.
4. Compléter le Document Engine à partir des extracteurs/importateur/registre Linux, sans double index concurrent.
5. Porter le Task Engine comme planificateur avec approbations et état d'exécution vérifiable.
6. Intégrer le Bridge avec authentification, validation, anti-rejeu, reprise et contrat API réel.
7. Brancher llama.cpp pour arm64-v8a avec chargement à la demande et limites mémoire.
8. Finaliser recherche web, traduction et voix.
9. Compiler, corriger et tester sur l'Infinix X6725.
10. Valider l'APK autonome, puis le mode Termux, puis le mode hybride.

## 6. Critères de clôture de la phase 6

La fusion de code ne sera déclarée terminée que lorsque :
- les fichiers sources complets auront été comparés, et non seulement des extraits ;
- les doublons auront été supprimés sans perte de capacité ;
- les migrations et contrats entre modules seront documentés ;
- le CORE, la mémoire et les connaissances seront réellement uniques ;
- le Bridge et les moteurs auront des tests ;
- le diff final aura été inspecté ;
- les projets sources et la branche `main` seront restés intacts.

## 7. Validation et limites actuelles

La PR #9 reste un brouillon. Aucune compilation complète ni APK réussie n'est revendiquée. Le runtime GGUF n'est pas actif. Les extraits Python fournis dans la conversation ne suffisent pas à reconstruire les fichiers complets ni à prouver la compatibilité Android.

La prochaine action technique est de récupérer/inspecter les sources complètes MOBILE_READY et LINUX_SERVER, puis d'intégrer un lot cohérent à la fois sur cette branche, avec vérification du diff après chaque lot.


## 8. Travaux réalisés pendant la phase 6 (2026-11-28)

- Portage du backend documentaire Python de la référence `orion-0.8.2-dev-build-20261120-191025` vers `termux/server/modules/documents/`.
- Portage du `security_gateway` Python et de son stockage JSON chiffré vers `termux/server/modules/security_gateway/`.
- Portage du planificateur vers `termux/server/modules/task_engine/`.
- Dépendances du backend déclarées dans `termux/server/requirements.txt` : cryptography, pypdf, python-docx et beautifulsoup4.
- Documentation d'installation et des limites ajoutée dans `termux/server/README.md`.
- Recherche documentaire corrigée pour compter des mots entiers et valider la limite de résultats.
- Import documentaire renforcé : copie de l'original dans `termux/server/data/documents/originaux`, nom de stockage dérivé du SHA-256, et suppression de l'enregistrement si l'indexation échoue.
- Workflow `.github/workflows/termux-backend.yml` ajouté pour vérifier la syntaxe Python et les imports/health checks.

### Limites qui restent bloquantes

- Ces modules Python sont désormais présents dans le dépôt, mais ne sont pas encore démarrés par un service Termux ni reliés au Bridge Android.
- Le Bridge HTTP complet du backend et le contrat exact avec l'installation Termux réelle restent à intégrer et tester.
- Les bases Android et Termux restent distinctes : aucune synchronisation ou migration automatique n'a été ajoutée.
- Les actions Task Engine restent des plans/approbations, sans exécuteur d'action.
- Le runtime GGUF/llama.cpp Android reste non branché ; aucun APK compilé n'est validé.
- Le workflow Android précédent a échoué. Les logs de job n'ont pas été récupérables via l'API disponible ; il faut un nouveau run autorisé ou un build local pour obtenir le diagnostic exact.
- Le workflow backend vient d'être ajouté ; aucun résultat d'exécution n'est encore disponible.

La phase 6 reste donc **en cours**. Les premiers composants Termux sont intégrés dans la branche de travail, mais le système complet n'est pas encore fusionné ni validé sur appareil.


## 9. Corrections et tests ajoutés après la première revue (2026-11-28)

- Ajout de tests de régression Python pour le découpage documentaire, la classification accentuée, l'extraction TXT, le rejet des formats non autorisés, le découpage des tâches et le chiffrement authentifié.
- Le workflow Termux exécute maintenant ces tests avec `unittest`, en plus de la compilation syntaxique et des contrôles d'import.
- Ajout de `termux/server/.gitignore` pour exclure les bases/runtime, les secrets, les environnements virtuels et les caches Python.
- Correction de l'import documentaire Android : copie temporaire atomique, limite stricte de 20 Mo, arrêt pendant le flux dès dépassement, synchronisation du fichier et suppression des copies partielles en cas d'erreur.
- Correction de l'extraction d'arguments du parseur Kotlin : le calcul d'offset tient maintenant compte des accents décomposés et des espaces multiples ; correction du mot-clé normalisé `presente-toi`.

### Validation de ce lot

- Les fichiers ont été écrits sur la branche de travail et relus via l'API GitHub.
- Le workflow Termux précédent (run 2, commit `30c1bca`) s'est terminé en échec. Les journaux associés ne sont plus disponibles (l'endpoint de logs renvoie BlobNotFound), donc la cause exacte n'est pas établie.
- Les nouveaux tests n'ont pas encore été exécutés par GitHub Actions ni localement dans cet environnement.
- Le dernier état de la PR doit être recontrôlé après les commits ci-dessus ; aucun APK ni test sur appareil n'est validé.


## 10. Extension du moteur documentaire Android (2026-11-28)

- Le moteur Android conserve désormais les originaux dans `ORION_DATA/documents/originaux`, séparément de l'index des documents et de l'index des passages.
- L'import applique une limite stricte de 20 Mo, une copie temporaire avant renommage et un nettoyage des copies partielles.
- Les formats texte TXT/MD/CSV/JSON/XML, HTML/HTM et DOCX peuvent alimenter l'index local. Les PDF sont conservés mais ne sont pas indexés : aucune bibliothèque d'extraction PDF Android n'est encore intégrée.
- La recherche documentaire Android compte les correspondances de mots entiers et retourne des passages classés ; elle est accessible depuis l'écran Bibliothèque.
- Les passages documentaires ne sont plus ajoutés comme une entrée monolithique à la base de connaissances : leur cycle de vie reste distinct.
- En cas d'échec d'écriture pendant l'import, le moteur tente de restaurer les deux index et supprime la copie nouvellement créée.

### Limites de validation de ce lot

- Les changements Android ont été écrits et relus via GitHub, mais aucun build Gradle ni test sur Infinix n'a encore été exécuté.
- Le parsing DOCX utilise le parseur XML Android avec protections contre les entités externes ; compatibilité exacte à confirmer par compilation et test réel.
- L'index documentaire est encore stocké en JSON dans le stockage privé Android ; la migration vers Room et l'export/import SAF de l'arborescence restent à faire.
- La synchronisation entre index Android et registre SQLite Termux n'existe pas encore.
