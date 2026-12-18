# ORION — état réel du projet

## 1. Référence
État documentaire préparé à partir de la branche `fix/orion-systematic-stabilization-20261218`, révision de départ `ae86909a349c9dd043c52926844e3f8488941236`. Les documents ajoutés ensuite modifient uniquement la documentation de cette branche.

Ce document n'est pas une certification fonctionnelle. Il décrit les fondations repérées dans le dépôt et les réserves consignées dans le registre des défauts.

## 2. Fondations déjà présentes dans le dépôt

Les éléments suivants sont présents sous forme de composants, contrats ou implémentations dans le dépôt. Leur présence ne signifie pas que toutes les voies sont entièrement raccordées ni validées sur téléphone.

- Application Android native Kotlin et runtime Termux/Python.
- CORE conversationnel avec ports injectés pour modèle, mémoire, connaissances et recherche.
- Routage de modèle et fondations de sélection adaptative du modèle local.
- Intégration locale Qwen/GGUF via l'écosystème llama.cpp dans le runtime Termux.
- Master Agent et planificateur de tâches avec dépendances, limites, tentatives et résultats bornés.
- Spécialistes intégrés identifiés dans le dépôt, notamment conversation, mémoire et recherche.
- Registre de capacités, permissions et exécution de compétences gouvernée.
- Fondations de mémoire chiffrée, séparation de domaines et journalisation de missions.
- Collaboration entre tâches avec filtrage des messages par tâche source autorisée.
- Checkpoints de missions chiffrés, version de politique et protection contre les écritures obsolètes.
- Fondations de recherche Web avec contrôle de provenance des sources.
- Traitement documentaire, OCR et pipelines d'image avec limites d'entrée.
- Planification, rappels et automatisations soumises à des politiques.
- Fondations de synchronisation Android–Termux et de sécurité/fédération.
- Interface Android avec plusieurs écrans et modules ORION.

## 3. Corrections enregistrées sur la branche de travail

Le registre `docs/coordination/ORION_SYSTEMATIC_DEFECT_REGISTER.md` reste la source de suivi détaillée. Les derniers correctifs de stabilisation consignés comprennent notamment :

- séparation du verrou de génération Qwen et des opérations partagées dans Termux ;
- admission séquentielle des missions spécialistes ;
- déconnexion du dispatcher hiérarchique Android qui créait un fan-out non conforme ;
- suppression du préfixe de délégation historique dans l'enqueue CORE ;
- journal de mission versionné et transition atomique décision + nouvelles tâches ;
- refus des transitions fondées sur un checkpoint périmé ;
- exécution d'une seule tâche prête par cycle dans le Master Agent ;
- filtrage des messages de collaboration par tâches sources autorisées.

Ces modifications sont enregistrées dans le code, mais les tests correspondants ne sont pas réputés réussis sans exécution.

## 4. Points incomplets ou bloquants connus

- La boucle Android n'est pas encore raccordée à une décision CORE dynamique après chaque résultat : continuer une tâche existante, autoriser une nouvelle tâche ou terminer.
- La boucle de checkpoint reconstruit encore des données à partir du plan initial ; elle doit être harmonisée avec le graphe et les décisions dynamiques avant d'activer cette orchestration.
- La reprise d'une mission enrichie dynamiquement doit être conçue et testée sans écraser les transitions.
- Le contrat de décision doit distinguer clairement CONTINUE, ADD_TASK et COMPLETE.
- Le chemin de mission explicite, le chemin de requête ponctuelle et le chemin de conversation doivent conserver des garanties cohérentes et explicites de persistance.
- Le raccordement complet Android–Termux, les sessions séparées des facettes et les transferts minimaux de contexte restent à vérifier.
- La santé réelle de llama-server/Qwen, les erreurs et le fallback doivent être éprouvés sur Termux.
- La bibliothèque documentaire unifiée reste à auditer et compléter.
- La capacité Kiwix/ZIM est une exigence architecturale approuvée, pas une capacité déclarée implémentée.
- Les tests Android, tests Python/Termux, builds APK et validation sur Infinix doivent être exécutés sur la révision finale.

## 5. Capacités documentaires et de connaissances souhaitées, pas encore garanties

### Bibliothèque documentaire
ORION doit pouvoir découvrir, importer avec autorisation, vérifier l'intégrité, extraire, classer, indexer, rechercher et consulter le contenu des documents hors ligne. La bibliothèque documentaire doit rester séparée de la mémoire personnelle.

### Kiwix / ZIM
La cible prévoit un catalogue OPDS facultatif, la présentation de la langue, du contenu et de la taille, une confirmation avant gros téléchargement, le téléchargement direct reprenable, le contrôle d'intégrité, le stockage documentaire et la recherche hors ligne via un moteur ZIM compatible. L'application Kiwix ne doit pas être une dépendance obligatoire pour consulter les archives téléchargées.

### Facettes
Athena, Seshat, Harmonia et Thoth sont des facettes spécialisées de la même identité ORION. Leur présence dans une liste ou un catalogue ne prouve pas qu'un adaptateur opérationnel est raccordé. THOTH doit notamment s'appuyer sur des services déterministes pour les calculs scientifiques.

## 6. Tests et validation

À la préparation de ce paquet :
- aucun nouveau test n'a été exécuté ;
- aucune compilation n'a été effectuée ;
- aucune validation Android/Termux sur Infinix n'a été effectuée ;
- le quota GitHub Actions signalé précédemment était épuisé ;
- la branche `main` n'a pas été modifiée.

## 7. Registres à consulter
- `docs/coordination/ORION_SYSTEMATIC_DEFECT_REGISTER.md`
- `docs/coordination/ORION_CAPABILITY_REGISTER_64.json`
- `docs/architecture/ORION_CURRENT_ARCHITECTURE_BASE.md`
- `docs/ORION_CONSOLIDATION_ROADMAP.md`

Le registre des 64 capacités les marque actuellement `audit_pending`. Cela signifie que l'audit de preuve n'est pas terminé, et non que chaque capacité est absente.