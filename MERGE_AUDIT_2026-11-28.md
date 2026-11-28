# Audit de fusion ORION — 28 novembre 2026

## Périmètre réellement examiné

- Branche de base : `orion/consolidated-ultimate-20261127`.
- Archive fournie dans la conversation : `ORION_TERMUX_SOURCE.zip` (270 782 octets).
- Archive vérifiée : intégrité ZIP valide, 170 entrées.
- Extraction d'audit : 101 fichiers de code et documentation.
- Les répertoires `data/`, `backups/`, `bridge_reports/` et `__pycache__/` ont été exclus de l'audit de code. Aucune base de données, mémoire personnelle, clé ou donnée privée de l'archive n'est intégrée à cette branche.
- `ORION_SIMULATION` est un dossier privé sur le téléphone Termux et n'était pas présent dans l'archive fournie. Il n'a donc pas encore été comparé fichier par fichier.

## Architecture retenue

La branche récente reste l'architecture principale : une API locale unique, un proxy Web, un seul endpoint de conversation, un moteur llama.cpp compatible OpenAI sur `127.0.0.1:8080`, et des magasins de données séparés.

Les magasins modernes de mémoire personnelle et de connaissances chiffrent les champs au repos avec AES-GCM et utilisent des empreintes HMAC. Le registre documentaire chiffre les passages. Ils sont conservés plutôt que remplacés par l'ancien `modules/memory_core`, car le README de l'archive reconnaît que sa base SQLite de mémoire historique restait en clair dans cette version.

## Fonctions héritées et portées

- Reconnaissance française d'intentions exactes et de préfixes : salutations, date, heure, identité, aide, mémoire, historique, documents, recherche Web, connaissances, apprentissage et demandes de mémorisation.
- Commandes locales authentifiées pour consulter la mémoire, l'historique, le dernier sujet et les connaissances, sans solliciter Qwen pour ces opérations simples.
- État du moteur local ajouté au diagnostic API `/health` : la vérification cible uniquement l'hôte loopback configuré et n'effectue aucun appel Internet.
- Instructions Qwen renforcées pour éviter la confusion entre ORION et l'utilisateur, améliorer les définitions/comparaisons et traiter les suivis courts. Température abaissée à 0,4 pour favoriser des réponses plus stables.
- Extraction des paramètres pour les formulations d'apprentissage.
- Résolution des suivis courts (« continue », « avantages », « donne des exemples », « pourquoi ») en conservant le sujet précédent.
- Commandes locales pour consulter mémoire, historique, connaissances et statistiques de la base ; elles ne nécessitent pas de génération Qwen.
- État du moteur local exposé par le diagnostic API, sans requête Internet.
- Les salutations courtes ne capturent pas une question réelle qui commence par « Bonjour ORION, ... ».
- Le CORE conserve le message original dans l'historique ; seule la formulation envoyée à Qwen est contextualisée.

## Fonctions comparées mais non copiées

- Recherche hybride ancienne : ses adaptateurs séparent connaissances, documents et Internet, puis classent les résultats par couverture lexicale. Les magasins récents effectuent déjà une recherche lexicale pondérée avec couverture des termes. Le code ancien n'a donc pas été dupliqué sans bénéfice mesurable.
- Mémoire associative ancienne : elle repose sur un schéma et une base différents. Une copie directe risquerait de créer deux mémoires concurrentes et de contourner le chiffrement récent. Une migration dédiée et testée serait nécessaire pour importer des souvenirs, jamais une fusion de bases à l'aveugle.
- Dialogue de clarification ancien : sa logique dépend de l'ancien analyseur et des opérations d'apprentissage de l'ancien CORE. Les intentions sont portées d'abord ; les actions d'apprentissage/suppression restent à raccorder aux routes actuelles avec confirmation et tests.
- Les fichiers de sauvegarde historiques n'ont pas été repris.

## Points techniques observés

- L'ancien README confirme que Qwen GGUF et llama.cpp ne sont pas fournis par l'archive ; le serveur devait déjà écouter sur `127.0.0.1:8080`.
- L'API récente utilise également `ORION_QWEN_CHAT_URL`, par défaut `http://127.0.0.1:8080/v1/chat/completions`.
- La recherche Web est un service réseau facultatif. Elle ne doit pas être appelée pour une conversation ordinaire hors ligne.
- Une réponse locale « bonjour / date / heure / aide » ne prouve pas que Qwen fonctionne. Le test d'inférence Qwen doit rester distinct.
- Le test en mode avion effectué depuis le navigateur n'a pas isolé à lui seul le moteur : le chargement initial de l'interface, le service Worker, le réseau et l'API doivent être vérifiés séparément.

## Validation disponible à cette étape

- Archive ZIP : intégrité vérifiée.
- Tests de référence de l'archive : 5 tests de sécurité réussis dans l'environnement d'audit.
- Les tests de reconnaissance et de suivi sont présents dans `termux/server/tests/test_legacy_intentions.py` (11 cas). Une copie de travail du module a passé 9 tests ciblés; les 5 tests de sécurité de l'archive ont aussi réussi. Les tests du dépôt doivent encore être exécutés directement dans l'environnement Termux du projet fusionné avant déploiement.
- `requirements.txt`, l'installateur et le docteur acceptent désormais `cryptography>=42,<49`, cohérent avec la version 48.0.1 effectivement installée et testée dans Termux.
- Aucun test sur le téléphone n'est revendiqué pour cette branche.
- Aucune compilation APK n'est incluse dans cette fusion Termux.

## Prochain apport nécessaire pour terminer la comparaison à trois sources

Exporter uniquement les sources de `~/ORION_SIMULATION` avec le script `termux/tools/export_simulation_review.py`. L'archive d'audit exclut automatiquement les bases de données, mémoires, secrets, modèles, journaux, sauvegardes et environnements virtuels. Après inspection, seuls les modules réellement supérieurs et compatibles seront portés vers cette branche.
