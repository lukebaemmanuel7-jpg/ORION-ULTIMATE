# ORION — Plan directeur de préparation V1 à V10

Date de consolidation : 2026-12-25  
Branche de travail : `orion-ultimate-remix1`  
Base source alignée : `6bb2f41363919028c776d856934de81ce08c8295` (avance rapide depuis remix2, sans divergence)  
Statut : plan de préparation — aucune version future n'est déclarée validée par ce document.

## 1. Objectif

Préparer progressivement les dix jalons ORION en réutilisant les composants actifs et les sources historiques conservées. Le dépôt doit rester téléchargeable et testable depuis Termux. Une version n'est livrable que lorsque son code est raccordé au CORE canonique, ses tests sont exécutés, ses limites sont documentées et son scénario de retour arrière est vérifié.

Le plan ne crée pas dix applications indépendantes : il définit dix incréments successifs du même produit et du même dépôt.

## 2. Principes non négociables

1. Le CORE reste l'unique autorité d'identité, d'admission, d'autorisation, de routage, d'ordonnancement et de validation.
2. Qwen est un moteur linguistique subordonné, jamais l'identité d'ORION.
3. L'APK conserve ses fonctions essentielles sans serveur ; ORION SERVER est une extension facultative.
4. Les moteurs et agents spécialisés n'exécutent que les tâches autorisées par CORE.
5. Une seule tâche principale active et au plus une tâche en attente, sauf évolution explicitement testée du contrat.
6. Mémoire personnelle, apprentissage durable, synchronisation et actions externes respectent le consentement et les permissions.
7. Ne pas remplacer un composant existant avant d'avoir comparé son contrat, ses tests et ses dépendances.
8. Ne pas supprimer ni réécrire les archives historiques ; les sources archivées sont lues et réintégrées sélectivement.
9. Ne jamais marquer une capacité opérationnelle sur la seule présence d'un fichier, d'une classe, d'une route ou d'un test non exécuté.
10. Aucun workflow GitHub Actions ne doit être lancé, relancé ou consommé avant la compilation APK finale explicitement prévue.
11. Les changements fonctionnels de ce chantier sont préparés sur `orion-ultimate-remix1`. Les branches d'archives et de sauvegarde restent intactes.
12. Les ports et installations ORION déjà en service ne sont ni arrêtés ni remplacés implicitement.

## 3. Jalons de version

### V1 — Fondation, CORE et gouvernance
Capacités principales : 10–16, socle de 102–111.
- CORE canonique, registre et contrats de capacités.
- Admission, priorités, file d'attente et exécution séquentielle.
- Routage des moteurs, contrôle des permissions et validation.
- Authentification, journalisation, erreurs, reprise et politique de révocation.
- Contrats API et configuration indépendante de la plateforme.
- Tests de non-régression du runtime existant.

Critères de sortie : CORE unique démontré par tests ; aucun chemin secondaire ne contourne l'autorisation ; installation isolée et retour arrière documentés.

### V2 — Intelligence et raisonnement
Capacités principales : 1–9.
- Compréhension linguistique, contexte, intention et demandes complexes.
- Raisonnement, planification, résolution de problèmes et aide à la décision.
- Profil multilingue et traduction.
- Routage Qwen/local/distant selon disponibilité, avec repli local.
- Vérification et présentation des preuves/limites.

Sources candidates : `src/core/OrionCore.ts`, `android-app/.../OrionCore.kt`, `OrionModelGatewayRouter.kt`, `orion-core/.../AdaptiveModelBroker.kt`, `termux-runtime/orion_adaptive_qwen.py`, `orion_qwen_supervisor.py`.

Critères de sortie : scénarios de compréhension et de raisonnement reproductibles ; aucune identité ou autorité transférée au modèle ; délais, mémoire et repli testés.

### V3 — Mémoire et connaissances
Capacités principales : 17–24.
- Mémoire conversationnelle, contextuelle et personnelle opt-in.
- Référentiels de connaissances et bibliothèques documentaires.
- Recherche locale, indexation et récupération.
- Espaces PUBLIC/PRIVATE, chiffrement, gestion de clés et effacement contrôlé.
- Historique durable et sauvegarde/restauration vérifiée.

Sources candidates : `src/core/OrionIntelligentMemory.ts`, `src/core/OrionMemorySpaces.ts`, `termux-runtime/orion_memory.py`, `orion_memory_crypto.py`, `orion_memory_service.py`, `AndroidEncryptedOrionMemoryRepository.kt`, `UniversalMemoryRepository.kt`, `PortableFileUniversalMemoryRepository.kt`.

Critères de sortie : écritures seulement après consentement ; séparation PRIVATE démontrée ; tests d'intégrité, migration, restauration et révocation exécutés.

### V4 — Recherche et information
Capacités principales : 25–31.
- Recherche Web, académique, documentaire et locale.
- Agrégation multi-fournisseurs avec tolérance aux pannes.
- Provenance, citations, comparaison et vérification.
- Recherche hors ligne via bibliothèque de connaissances et Kiwix.
- Consentement, quotas, limites et intégrité des téléchargements.

Sources candidates : `src/core/OrionUnifiedSearchEngine.ts`, fournisseurs Wikipédia/DuckDuckGo/Bing, `termux-runtime/orion_web_research.py`, `orion_web_evidence.py`, `orion_knowledge_library.py`, `orion_kiwix_catalog.py`, `orion_kiwix_native.py`.

Critères de sortie : résultats traçables ; limites de chaque fournisseur affichées ; tests réseau, hors ligne, consentement et intégrité réussis.

### V5 — Sciences, calcul et données
Capacités principales : 32–40.
- Mathématiques, algèbre symbolique, calcul numérique et matriciel.
- Statistiques, probabilités, physique et simulation.
- Électronique, télécommunications, finance et économétrie.
- Optimisation, recherche opérationnelle et traitement de données.
- Adaptateurs déterministes et bibliothèques spécialisées facultatives.

Sources candidates : `termux-runtime/orion_calculator.py`, `src/core/OrionScienceEngine.ts`, `OrionThothScientificEngine.kt`, `OrionStatisticsEngine.kt`, `OrionStatisticsCapability.kt`.

Critères de sortie : jeux de référence numériques, unités et précision définis ; calculs reproductibles ; bibliothèques facultatives détectées proprement.

### V6 — Programmation et ingénierie
Capacités principales : 41–49.
- Analyse de dépôts et de projets, génération et révision de code.
- Débogage, tests, diagnostic et validation de changements.
- Intégration Git contrôlée et export de rapports.
- Compilation et déploiement uniquement dans des environnements autorisés.
- Analyse défensive de sécurité et automatisations bornées.

Sources candidates : outils GitHub contrôlés, `OrionGitHubToolGateway`, adaptateurs MCP gouvernés, scripts de validation et registre de capacités.

Critères de sortie : aucun changement distant sans autorisation explicite ; tests isolés ; secrets absents des journaux ; actions destructrices refusées par défaut.

### V7 — Documents et productivité
Capacités principales : 50–57.
- Création, lecture et analyse Word, PDF, Excel et PowerPoint.
- OCR et extraction avec dépendances optionnelles.
- Conversion, export, classement et archivage.
- Protection contre fichiers malformés, macros et injections de formules.
- Sauvegardes et récupération documentées.

Sources candidates : `termux-runtime/orion_documents.py`, `orion_termux_document_adapters.py`, `OrionDocumentParser.ts`, `OrionDocumentPipeline.kt`, `OrionOfficeDocumentParser.kt`, `AndroidDocumentOcr.kt`.

Critères de sortie : tests de formats réels et corrompus ; limites de taille ; intégrité d'export ; aucun accès global au stockage sans permission.

### V8 — Création, voix et multimodalité
Capacités principales : 58–64 et 80–86.
- Rédaction, édition et assistance à la communication.
- Analyse/génération d'images et traitement audio/vidéo selon moteurs disponibles.
- Reconnaissance vocale, synthèse vocale et commandes vocales.
- Dialogue multimodal et gestion explicite des périphériques.
- Activation micro/caméra uniquement sur demande explicite.

Sources candidates : `termux-runtime/orion_voice.py`, `orion_voice_adapter.py`, `useOrionVoice.ts`, composants Android de voix et moteurs visuels/audio présents.

Critères de sortie : tests de permission, activation/arrêt, latence, erreurs de périphérique et confirmation des commandes sensibles ; ne pas revendiquer de studio média complet sans pipeline complet.

### V9 — Android, communications et autonomie
Capacités principales : 65–79 et 87–93.
- Adaptateurs Android et actions d'interface autorisées.
- Notifications, tâches, rappels, événements et missions récurrentes.
- Compétences et automatisations sous contrôle CORE.
- Connecteurs de messagerie et réseaux sociaux uniquement par API officielle ou mécanisme permis par la plateforme.
- Confirmation pour les envois, publications et autres actions sensibles.

Sources candidates : `OrionAutomationEngine.kt`, `orion_automation.py`, `orion_agents.py`, `OrionSkillFactory.kt`, `TermuxRuntimeCoordinator.kt`, `OrionReminderScheduler.kt`.

Critères de sortie : permissions explicites, journal d'action, révocation, tests de concurrence et d'échec ; aucune intégration sociale n'est déclarée disponible sans accès autorisé vérifié.

### V10 — Écosystème hybride et multiplateforme
Capacités principales : 94–101 et consolidation des 111 capacités.
- APK autonome et serveur optionnel.
- API/protocole commun et identité CORE unique.
- Allocation local/distant et repli local.
- Synchronisation sécurisée, consentie, rejouable et révocable.
- Gestion des ressources, portabilité Linux/PC et installation reproductible.
- Audit final des 111 capacités, sauvegarde, restauration et documentation de livraison.

Sources candidates : `OrionMultiDeviceEngine.kt`, protocoles `orion_sync_*`, `orion_federation.py`, `OrionRuntimeProfile.kt`, adaptateurs Termux/Android et ORION SERVER.

Critères de sortie : serveur indisponible sans perte des fonctions essentielles APK ; tests de synchronisation, révocation, reprise, portabilité et restauration réussis.

## 4. Dépendances transversales

- Le CORE, les permissions, l'observabilité et les tests sont renforcés à chaque version.
- La sécurité, la confidentialité, les confirmations et la révocation ne sont pas reportées à V10.
- Les interfaces Web/Android/Termux appellent les mêmes contrats fonctionnels lorsque cela est possible.
- Les adaptateurs de plateforme restent séparés du cœur métier.
- Les dépendances lourdes, modèles, OCR et lecteurs natifs sont optionnels et détectés avant utilisation.
- Les fonctions non disponibles doivent retourner un état explicite (non configuré, non connecté, bloqué ou indisponible), jamais un faux succès.

## 5. Cycle obligatoire de chaque version

1. Inspecter les composants existants et leur provenance.
2. Établir la liste des fichiers à réutiliser, modifier et ajouter.
3. Intégrer un seul incrément cohérent au CORE canonique.
4. Ajouter/adapter les tests unitaires, contrats, intégration, sécurité et régression.
5. Vérifier statiquement le diff, les dépendances, les permissions et les chemins d'exécution.
6. Publier le commit sur la branche fonctionnelle autorisée.
7. Télécharger dans un dossier Termux isolé ; ne jamais écraser une version active.
8. Exécuter les tests Termux et les contrôles Android/PC pertinents.
9. Corriger, retester, stabiliser et documenter les limites.
10. Après contrôles statiques, contractuels et tests automatisés disponibles, conserver un commit candidat identifiable. Le développement anticipé du jalon suivant est autorisé sans attendre la validation Termux du précédent, à condition de respecter ses contrats et dépendances. Les validations Termux/Android restent obligatoires avant tout statut STABLE ou FROZEN ; le travail reste séquentiel, sans tâches de développement concurrentes.

## 6. États de livraison

- `PLANNED` : périmètre défini.
- `SOURCE_FOUND` : code historique identifié.
- `INTEGRATED` : raccordé au CORE, non encore validé.
- `STATIC_CHECKED` : contrôles statiques réussis.
- `TERMUX_TESTED` : tests réels Termux réussis.
- `DEVICE_TESTED` : tests Android réels réussis.
- `STABLE` : tests et non-régression réussis, limites documentées.
- `FROZEN` : version gelée et sauvegardée.

Un statut ne peut être sauté sans preuve explicite. Les tests simplement présents dans Git ne valent pas exécution.

## 7. État initial honnête

- Le dépôt unifié contient déjà de nombreux modules et tests historiques.
- Le miroir `ORION_SERVER/source` préserve 103 fichiers de production/configuration/documentation et 59 tests issus de remix2 ; le registre source précise que ces tests n'ont pas tous été exécutés dans le workspace serveur.
- La branche remix2 apporte neuf commits en avance sur remix1, sans divergence ; elle a été intégrée par avance rapide.
- La version produit ORION V2 est considérée comme stable sur Termux selon la confirmation explicite de l'utilisateur ; le SHA exact du snapshot Termux doit encore être rapproché du dépôt avant toute étiquette immuable.
- ORION SERVER V2 est un jalon technique distinct du produit Android/Web ; son état ne remplace ni ne redéfinit le statut produit V2.
- V3 est le prochain jalon produit à développer. Les incréments V4 à V10 peuvent être codés à l'avance sur la branche fonctionnelle, mais restent non validés tant que leurs tests et validations propres ne sont pas réalisés.
- Développement anticipé déjà commencé sur V3 : l’accès à la mémoire personnelle exige désormais un opt-in explicite ; l’historique conversationnel et les écritures personnelles Python exigent le chiffrement authentifié ; le coffre privé TypeScript reste volontairement indisponible tant qu’un backend durable chiffré n’est pas raccordé. Commits de travail : `264adb20`, `3d6a0ee6`, `19f1da9d`, `6584ed80`.
- Développement anticipé déjà commencé sur V4 : normalisation accentuée du classement français, canonicalisation des sources, suppression des paramètres de suivi, rejet des URL avec identifiants intégrés et exclusion des résultats sans correspondance. Commit : `ee5ceec1`.
- Tests Vitest/Python correspondants ajoutés ou adaptés (`b24075bc`, `eee2ed0c`, `5596fdbd`, `5c8454e8`) ; leur exécution reste à faire. Ces commits ne constituent pas une validation de version.
- Développement anticipé commencé sur V5 : le moteur descriptif Kotlin actuellement présent utilise `BigDecimal` avec `MathContext.DECIMAL128`, des bornes de précision/échelle et le calcul de médiane/quartiles ; les tests de statistiques et de bornes existent. Le code audité n'emploie pas l'algorithme de Welford : ne pas le revendiquer. Les tests restent à exécuter. Commits historiques cités : `ee1c844c`, `c3e30b38`.
- Développement anticipé commencé sur V8 : la confirmation vocale d'une action exige maintenant que le microphone soit explicitement actif ; sa désactivation annule immédiatement toute confirmation en attente. Tests de consentement, révocation et expiration adaptés/ajoutés ; non exécutés. Commits : `0911c849`, `8eab349b`, `f5e89a95`, `5158ecee`.
- Développement anticipé commencé sur V9 : les horodatages d'automatisation et les limites d'exécution refusent désormais les conversions implicites, booléens, chaînes et valeurs non entières ; tests négatifs ajoutés, non exécutés. Commits : `e0c00f28`, `6c2dcabf`.
- Développement anticipé commencé sur V10 : tests supplémentaires des consentements de synchronisation, des types stricts, des domaines autorisés et du refus des suppressions sans autorisation distincte. Commit : `430d65eb` ; tests non exécutés.
- V6 (programmation/ingénierie) : composants dédiés non encore identifiés avec suffisamment de certitude dans cette passe ; audit ciblé requis avant ajout d'un moteur ou d'un exécuteur parallèle. Aucun changement fonctionnel V6 n'est revendiqué ici.
- Développement anticipé commencé sur V7 : le parcours DOM des documents Office utilise désormais une pile itérative plutôt que la récursion, afin d'éviter l'épuisement de pile sur XML profondément imbriqué ; test DOCX de profondeur hostile ajouté, non exécuté. Commits : `15c6f7f9`, `3cdcd641`.

## 8. Source de vérité unique

Ce document est l'unique plan directeur V1–V10 et l'unique registre de suivi des capacités ORION. Les anciens documents séparés de registre et d'audit sont incorporés ci-dessous comme annexes historiques et techniques ; ils ne constituent plus des plans autonomes ni des sources de vérité concurrentes.

Toute mise à jour future du périmètre, des capacités, des statuts ou de l'architecture doit être effectuée dans ce fichier. Les rapports d'exécution peuvent être conservés comme preuves datées, mais ne doivent pas redéfinir la feuille de route.


---

# ANNEXE A — Registre exhaustif et traçabilité des 111 capacités

Date : 2026-12-24  
Branche : `orion-ultimate-remix1`  
Référence de plan : `ORION_V1_V10_MASTER_PLAN.md`

## Légende des preuves

- **SOURCE_REPÉRÉE** : un fichier ou un composant correspondant existe dans le dépôt ou une source historique préservée.
- **RACCORDEMENT_À_VÉRIFIER** : l'intégration au CORE canonique et le chemin d'exécution doivent être inspectés.
- **TEST_À_EXÉCUTER** : des tests sont présents ou à écrire, mais leur présence ne prouve pas leur réussite.
- **NON_IDENTIFIÉ** : aucun composant suffisamment probant n'a encore été retrouvé.
- **EXTERNE/CONDITIONNEL** : dépend d'une API, d'un fournisseur, d'une permission ou d'un moteur externe.

Aucune capacité de ce registre n'est déclarée opérationnelle sur la seule base du nom d'un fichier. Les statuts doivent être mis à jour avec commit, chemin, test exécuté, environnement et résultat.

## 1. Intelligence et raisonnement — V2

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 1 | Compréhension du langage naturel | `src/core/OrionCore.ts`, `OrionCore.kt`, `orion_core.py` | SOURCE_REPÉRÉE |
| 2 | Raisonnement logique | CORE, spécialistes intégrés | RACCORDEMENT_À_VÉRIFIER |
| 3 | Résolution de problèmes complexes | CORE, `OrionMasterAgent.kt`, spécialistes | RACCORDEMENT_À_VÉRIFIER |
| 4 | Planification stratégique | `OrionAgentOrchestrator.kt`, moteurs de planification | SOURCE_REPÉRÉE |
| 5 | Aide à la décision | CORE et spécialistes | RACCORDEMENT_À_VÉRIFIER |
| 6 | Apprentissage contrôlé | dépôts Android chiffrés d'apprentissage, mémoire | SOURCE_REPÉRÉE |
| 7 | Vérification des réponses | CORE, politiques QA et preuves de recherche | RACCORDEMENT_À_VÉRIFIER |
| 8 | Multilinguisme et traduction | `orion_language_profile.py`, composants vocaux bilingues | SOURCE_REPÉRÉE |
| 9 | Gestion du contexte et anticipation | CORE, mémoire, profil de raisonnement adaptatif | RACCORDEMENT_À_VÉRIFIER |

## 2. CORE et orchestration — V1

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 10 | CORE central et autorité unique | `OrionCore.kt`, `src/core/OrionCore.ts`, `orion_core.py` | SOURCE_REPÉRÉE |
| 11 | Routage des tâches | `OrionModelGatewayRouter.kt`, `ModelTaskRouter.kt`, CORE Python | SOURCE_REPÉRÉE |
| 12 | Moteurs et spécialistes | `OrionBuiltInSpecialists.kt`, registre de capacités | SOURCE_REPÉRÉE |
| 13 | Priorités et gestion des tâches | `OrionHeavyTaskCoordinator.kt`, `OrionTaskManager.kt` | SOURCE_REPÉRÉE |
| 14 | Exécution séquentielle et validation | coordinateurs Android/Termux, orchestrateurs | SOURCE_REPÉRÉE |
| 15 | Gestion des erreurs et récupération | reprise contrôlée, journaux et gestionnaires de tâches | SOURCE_REPÉRÉE |
| 16 | Agents contrôlés par CORE | `OrionAgentOrchestrator.kt`, `orion_agents.py`, skills | SOURCE_REPÉRÉE |

## 3. Mémoire et connaissances — V3

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 17 | Mémoire personnelle persistante | `orion_memory.py`, dépôts Android chiffrés | SOURCE_REPÉRÉE |
| 18 | Historique des conversations | `orion_conversation.py`, mémoire TypeScript | SOURCE_REPÉRÉE |
| 19 | Mémoire contextuelle | `OrionIntelligentMemory.ts`, espaces mémoire | SOURCE_REPÉRÉE |
| 20 | Mémoire historique | journaux de missions, conversations et transitions | SOURCE_REPÉRÉE |
| 21 | Base de connaissances interne | `orion_knowledge_library.py`, service Seshat | SOURCE_REPÉRÉE |
| 22 | Bibliothèques documentaires | `orion_documents.py`, pipeline documentaire | SOURCE_REPÉRÉE |
| 23 | Indexation et recherche locale | `OrionRagIndex.ts`, index de connaissances | SOURCE_REPÉRÉE |
| 24 | Connaissances scientifiques | ressources françaises, moteur Thoth et moteur science | SOURCE_REPÉRÉE |

## 4. Recherche et information — V4

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 25 | Recherche Web | `orion_web_research.py`, moteur de recherche unifié | SOURCE_REPÉRÉE |
| 26 | Recherche académique | fournisseurs et connecteurs à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 27 | Recherche documentaire | parseurs, index RAG, bibliothèque locale | SOURCE_REPÉRÉE |
| 28 | Recherche locale et géographique | adaptateurs géographiques/fournisseurs à auditer | RACCORDEMENT_À_VÉRIFIER |
| 29 | Comparaison de sources | `orion_web_evidence.py`, moteur unifié | RACCORDEMENT_À_VÉRIFIER |
| 30 | Vérification des faits et références | politiques de preuves et registre de confiance | SOURCE_REPÉRÉE |
| 31 | Surveillance des sujets et actualités | Watchtower et fournisseurs RSS | SOURCE_REPÉRÉE |

## 5. Sciences, calcul et données — V5

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 32 | Mathématiques avancées | moteur Thoth, moteur scientifique, calculatrice | SOURCE_REPÉRÉE |
| 33 | Algèbre symbolique | backend symbolique à inspecter | RACCORDEMENT_À_VÉRIFIER |
| 34 | Calcul numérique et matriciel | moteurs scientifiques ; bibliothèques numériques à intégrer | RACCORDEMENT_À_VÉRIFIER |
| 35 | Statistiques et probabilités | `OrionStatisticsEngine.kt`, capacité statistique | SOURCE_REPÉRÉE |
| 36 | Physique et simulation | moteur Thoth et moteur science | RACCORDEMENT_À_VÉRIFIER |
| 37 | Électronique et télécommunications | ressources de connaissances françaises, moteur Thoth | SOURCE_REPÉRÉE |
| 38 | Finance et économétrie | adaptateurs spécialisés à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 39 | Optimisation et recherche opérationnelle | backend d'optimisation à intégrer | NON_IDENTIFIÉ |
| 40 | Traitement de données | moteur statistique et outils de données à vérifier | RACCORDEMENT_À_VÉRIFIER |

## 6. Programmation et ingénierie — V6

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 41 | Génération de code | moteur linguistique et outils de développement | RACCORDEMENT_À_VÉRIFIER |
| 42 | Analyse de projets logiciels | adaptateurs Git et analyse de dépôt | RACCORDEMENT_À_VÉRIFIER |
| 43 | Débogage | flux de diagnostic et outils de développement | RACCORDEMENT_À_VÉRIFIER |
| 44 | Tests automatisés | suites Web/Kotlin/Python et outils Git | SOURCE_REPÉRÉE |
| 45 | Développement logiciel | CORE et passerelles de programmation à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 46 | Gestion Git | passerelle GitHub contrôlée et registre d'audit | SOURCE_REPÉRÉE |
| 47 | Compilation et déploiement | scripts Termux et contrats de déploiement | SOURCE_REPÉRÉE |
| 48 | Analyse défensive de sécurité | moteurs qualité défensive et tests sécurité | SOURCE_REPÉRÉE |
| 49 | Automatisation des workflows | moteur d'automatisation et skills | SOURCE_REPÉRÉE |

## 7. Documents et productivité — V7

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 50 | Création de documents Word | adaptateurs documentaires ; génération à valider | RACCORDEMENT_À_VÉRIFIER |
| 51 | Création et analyse PDF | parseurs, OCR et pipeline documentaire | SOURCE_REPÉRÉE |
| 52 | Création et analyse Excel | adaptateurs tableurs à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 53 | Création de présentations PowerPoint | adaptateurs bureautiques à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 54 | Gestion des fichiers | runtime Termux et dépôts Android | SOURCE_REPÉRÉE |
| 55 | Analyse documentaire | `OrionDocumentPipeline.kt`, parseurs et OCR | SOURCE_REPÉRÉE |
| 56 | Conversion et exportation | adaptateurs documentaires et export de données | RACCORDEMENT_À_VÉRIFIER |
| 57 | Archivage et sauvegarde | gestionnaires de sauvegarde et données portables | SOURCE_REPÉRÉE |

## 8. Communication et création — V8

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 58 | Rédaction et édition | moteurs linguistiques et CORE | SOURCE_REPÉRÉE |
| 59 | Génération d'images | moteur de génération externe/local à connecter | EXTERNE/CONDITIONNEL |
| 60 | Analyse d'images | moteurs de vision et OCR | SOURCE_REPÉRÉE |
| 61 | Traitement audio | adaptateurs audio à auditer | RACCORDEMENT_À_VÉRIFIER |
| 62 | Création et traitement vidéo | pipeline média complet à identifier | NON_IDENTIFIÉ |
| 63 | Synthèse vocale | TTS Android et adaptateurs vocaux | SOURCE_REPÉRÉE |
| 64 | Assistance à la communication | moteur linguistique et connecteurs autorisés | RACCORDEMENT_À_VÉRIFIER |

## 9. Android et contrôle de l'appareil — V9

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 65 | Interaction avec les interfaces Android | services natifs et adaptateurs d'accessibilité à auditer | RACCORDEMENT_À_VÉRIFIER |
| 66 | Ouverture et contrôle des applications | intents Android et adaptateurs autorisés | RACCORDEMENT_À_VÉRIFIER |
| 67 | Notifications autorisées | rappels, receivers et notifications Android | SOURCE_REPÉRÉE |
| 68 | Paramètres et services autorisés | adaptateurs Android et vérificateur de permissions | RACCORDEMENT_À_VÉRIFIER |
| 69 | Automatisation inter-applications | moteur d'automatisation et permissions Android | RACCORDEMENT_À_VÉRIFIER |
| 70 | Fichiers et ressources de l'appareil | SAF, runtime Termux et profil matériel | SOURCE_REPÉRÉE |
| 71 | Vérification des actions | confirmations, journal et capacités CORE | SOURCE_REPÉRÉE |

## 10. Réseaux sociaux et messagerie — V9

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 72 | Intégration WhatsApp | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 73 | Intégration Messenger | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 74 | Intégration Instagram | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 75 | Intégration Telegram | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 76 | Accès autorisé aux messages/conversations | contrats de plateformes et permissions | EXTERNE/CONDITIONNEL |
| 77 | Préparation et envoi de messages | moteur de communication + confirmation explicite | RACCORDEMENT_À_VÉRIFIER |
| 78 | Publications et interactions permises | API et règles propres à chaque plateforme | EXTERNE/CONDITIONNEL |
| 79 | Connecteurs extensibles | registre de capacités et adaptateurs gouvernés | SOURCE_REPÉRÉE |

## 11. Voix et multimodalité — V8

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 80 | Commandes vocales | `orion_voice.py`, adaptateurs Android | SOURCE_REPÉRÉE |
| 81 | Activation vocale configurable | politique d'activation et préférences | SOURCE_REPÉRÉE |
| 82 | Dialogue vocal bidirectionnel | reconnaissance vocale + TTS | SOURCE_REPÉRÉE |
| 83 | Reconnaissance vocale | SpeechRecognizer et adaptateurs Termux | SOURCE_REPÉRÉE |
| 84 | Exécution de commandes complexes par la voix | CORE + porte de confirmation des actions | RACCORDEMENT_À_VÉRIFIER |
| 85 | Sortie vocale | TTS Android et adaptateurs vocaux | SOURCE_REPÉRÉE |
| 86 | Compréhension texte/voix/image/fichiers | orchestration multimodale à consolider | RACCORDEMENT_À_VÉRIFIER |

## 12. Autonomie et automatisation — V9

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 87 | Planification des tâches | coordinateurs et ordonnanceurs | SOURCE_REPÉRÉE |
| 88 | Missions automatiques autorisées | orchestrateur d'agents et permissions CORE | RACCORDEMENT_À_VÉRIFIER |
| 89 | Tâches récurrentes | rappels et moteur d'automatisation | SOURCE_REPÉRÉE |
| 90 | Surveillance d'événements/conditions | Watchtower, runtime et déclencheurs | RACCORDEMENT_À_VÉRIFIER |
| 91 | Notifications et rapports | notifications Android et rapports d'audit | SOURCE_REPÉRÉE |
| 92 | Automatisation multi-applications | adaptateurs Android et moteur d'automatisation | RACCORDEMENT_À_VÉRIFIER |
| 93 | Contrôle et validation des actions | confirmations, politiques et journaux | SOURCE_REPÉRÉE |

## 13. Architecture distribuée — V10

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 94 | APK autonome | application Android et runtime local | SOURCE_REPÉRÉE |
| 95 | Serveur ORION facultatif | dossier `ORION_SERVER` et contrat serveur | SOURCE_REPÉRÉE |
| 96 | Connexion sécurisée APK–serveur | protocoles sync, authentification et transport HTTPS | SOURCE_REPÉRÉE |
| 97 | Répartition intelligente des tâches | routeurs de modèles et coordinateurs | RACCORDEMENT_À_VÉRIFIER |
| 98 | Repli vers les capacités locales | broker adaptatif et modèles locaux | SOURCE_REPÉRÉE |
| 99 | Synchronisation contrôlée | protocoles `orion_sync_*`, fédération et journaux | SOURCE_REPÉRÉE |
| 100 | Gestion des ressources et performances | sonde Android, moniteur Termux et broker | SOURCE_REPÉRÉE |
| 101 | Portabilité Android/Linux/PC | adaptateurs plateforme et contrat de portabilité | RACCORDEMENT_À_VÉRIFIER |

## 14. Sécurité et gouvernance — V1 à V10

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 102 | Authentification et permissions | bridge auth, vérificateurs de permissions | SOURCE_REPÉRÉE |
| 103 | Protection des données personnelles | dépôts chiffrés, espaces mémoire et politiques | SOURCE_REPÉRÉE |
| 104 | Chiffrement | crypto mémoire, sauvegardes, synchronisation AEAD | SOURCE_REPÉRÉE |
| 105 | Coffre privé | vault et dépôts isolés | SOURCE_REPÉRÉE |
| 106 | Gestion des clés et jetons | keyring Termux, Android Keystore, gestionnaires de clés | SOURCE_REPÉRÉE |
| 107 | Journaux d'audit | journaux de missions, opérations Git et capacités | SOURCE_REPÉRÉE |
| 108 | Confirmation des actions sensibles | autorités de confirmation et portes vocales | SOURCE_REPÉRÉE |
| 109 | Protection contre l'injection d'instructions | sanitisation, validation de réponses et politiques de confiance | RACCORDEMENT_À_VÉRIFIER |
| 110 | Sauvegarde et restauration | gestionnaires de sauvegarde, vérificateurs et planificateurs de reprise | SOURCE_REPÉRÉE |
| 111 | Contrôle humain et révocation | consentement, permissions, révocation fédérée et suspension | SOURCE_REPÉRÉE |

## 15. Priorités de récupération

1. Récupérer les corrections et tests Termux récents de remix2 (CORE, Kiwix et installateur) — avance rapide déjà effectuée sur la branche de travail.
2. Auditer le CORE canonique et supprimer les chemins d'exécution concurrents uniquement après preuve qu'ils ne sont plus utilisés.
3. Raccorder le DATA FABRIC serveur aux dépôts mémoire/documentaires avec consentement et chiffrement.
4. Réutiliser les modules de recherche, connaissances et Kiwix après audit des dépendances.
5. Raccorder les moteurs scientifiques/statistiques avec jeux de référence.
6. Raccorder les documents et exports avec tests de formats.
7. Consolider voix, Android, agents et automatisations avec permissions.
8. Construire les connecteurs externes uniquement lorsque les API officielles et autorisations sont disponibles.
9. Finaliser le contrat hybride APK/serveur, repli local, synchronisation et portabilité.

## 16. Champs obligatoires lors de chaque mise à jour

Pour toute capacité promue au-delà de SOURCE_REPÉRÉE, renseigner :
- commit source et commit d'intégration ;
- chemin du composant actif ;
- dépendances et plateformes ;
- contrat d'appel CORE ;
- permissions et consentement ;
- tests exacts exécutés ;
- environnement et version d'outil ;
- résultat/code de sortie ;
- limites restantes ;
- statut de livraison.

Ce registre est un inventaire initial de récupération. Il doit être corrigé à mesure que les sources sont inspectées ; les statuts ne constituent pas une certification.


---

# ANNEXE B — Audit technique des CORE et décisions d'interopérabilité

Date de l’audit : 24 décembre 2026  
Branche auditée : `orion-ultimate-remix1`

## Portée et niveau de preuve

Audit statique des sources TypeScript, Kotlin et Python, ainsi que des tests présents dans le dépôt. Aucun test, build Android, build web ou test Termux n’a été exécuté dans le cadre de cet audit. Aucune GitHub Action n’a été déclenchée.

Les termes « présent dans le code », « raccordé », « exécutable » et « vérifié » désignent des états différents. Cet audit ne transforme pas la présence d’un gestionnaire en preuve de fonctionnement sur appareil.

## 1. CORE TypeScript — architecture des 32 domaines

Sources principales :

- `src/core/OrionCore.ts`
- `src/core/OrionMainDomainCatalog.ts`
- `src/core/OrionMainDomainExecutors.ts`
- `src/core/OrionMainDomainRegistry.ts`
- `src/core/OrionArchitectureRuntime.ts`

Constats :

1. Le catalogue décrit 32 domaines et 105 capacités déclarées.
2. Le module des exécuteurs crée 32 emplacements d’exécution à partir du catalogue.
3. Le constructeur de `OrionCore` assemble des gestionnaires issus des modules spécialisés, puis accepte des gestionnaires additionnels fournis par l’appelant.
4. `executeMainDomainCapability` transmet l’exécution à l’exécuteur du domaine, au gestionnaire de capacité et à l’autoriseur CORE. L’exécuteur refuse notamment une capacité non déclarée, un gestionnaire absent ou une absence d’autoriseur.
5. Plusieurs adaptateurs restent optionnels : visuel, documents, système, réseau, matériel, mobilité, domicile et résilience. Leur absence doit rester visible et les opérations protégées doivent échouer de manière sûre.
6. Les définitions du catalogue portent encore le statut `SPECIFICATION_ONLY`; les contrats runtime portent `ROUTE_PREPARED`. Cela n’équivaut ni à une validation fonctionnelle ni à une validation sur Android.
7. Le registre `OrionMainDomainRegistry` est distinct du catalogue runtime : il sert à conserver des fiches historiques documentées avec références de source. Il ne doit pas être rempli artificiellement à partir du catalogue de conception.

Corrections effectuées pendant cet audit :

- Le validateur du registre associe désormais un numéro de domaine au slot historique `main-domain-slot-NN`, et contrôle la cohérence entre le numéro et l’identifiant.
- La vue d’architecture expose à nouveau `mainDomainDefinitions`, `mainDomainSlots32`, `mainDomainDefinitionStatus` et `missingMainDomains`, tout en conservant les champs historiques déjà exposés.
- Le test d’architecture a été aligné sur le contrat runtime actuel : `ROUTE_PREPARED` et identifiant d’exécuteur explicite.
- Une nouvelle suite `src/test/OrionMainDomainExecution.test.ts` vérifie la couverture de toutes les capacités déclarées, une exécution via le moteur linguistique, le refus d’autorisation et le rejet d’un domaine inconnu.

**État de validation :** les corrections et tests sont enregistrés dans GitHub, mais ils n’ont pas encore été exécutés. La couverture effective des 105 capacités doit être confirmée par cette suite dans un environnement local de test autorisé.

## 2. CORE Android/Kotlin — moteur natif distinct

Source principale : `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`.

Le CORE Kotlin expose un registre de capacités, un Master Agent, des dépôts mémoire/connaissances, une politique de recherche en ligne et un coordinateur des tâches lourdes. Il enregistre notamment les capacités d’automatisation, de skills, de veille et de pédagogie lorsque leurs dépendances sont présentes.

Dans le fichier audité, il n’existe pas de raccordement direct aux identifiants `main-domain-01` à `main-domain-32`. Il s’agit donc d’une architecture CORE native distincte, et non d’un portage démontré du routeur des 32 domaines TypeScript.

Des tests Kotlin couvrent déjà l’orchestration conversationnelle, la récupération mémoire/connaissances, Thoth et les missions. Ils ne constituent pas une preuve de parité avec les 32 domaines TypeScript.

## 3. CORE Termux/Python — registre de routes opérationnelles

Sources principales :

- `termux-runtime/orion_core.py`
- `termux-runtime/orion_termux_runtime.py`

Le CORE Python maintient une table de routes enregistrées, refuse les routes inconnues et distribue les appels par `dispatch` ou `dispatch_request`. Pendant cet audit, ses deux coordinateurs indépendants ont été remplacés par une instance partagée : génération du modèle, routes légères/lourdes et missions spécialistes passent désormais par la même admission. Les routes légères reçoivent la priorité 0, les demandes de continuation la priorité 1 et les opérations lourdes/modèle la priorité 2. La réentrance du thread propriétaire permet aux opérations internes d’appeler le modèle sans ouvrir une seconde voie parallèle.

Des tests ont été ajoutés pour vérifier que les missions spécialistes réservent la file commune et qu’une route légère attend la fin d’une génération déjà active. Ces tests n’ont pas encore été exécutés ; la conformité effective à la limite d’une tâche active et d’une seule en attente reste donc à confirmer localement.

Le runtime Termux est le noyau de routage opérationnel Python actuel, mais ses identifiants de routes ne constituent pas automatiquement les 32 domaines TypeScript. Une couche d’interopérabilité explicite sera nécessaire avant de prétendre à une architecture unifiée.

Le fichier `termux-runtime/orion_runtime.py` est un autre bootstrap local plus ancien, avec ses propres constantes de ports et son propre stockage SQLite. Il doit rester distingué de la façade intégrée `orion_termux_runtime.py` jusqu’à décision explicite de consolidation.

## 4. Décision d’architecture proposée

- Conserver CORE Kotlin comme autorité native de l’APK et CORE Python comme autorité du runtime Termux, sans remplacer les implémentations existantes.
- Garder le catalogue TypeScript comme contrat de domaines et surface d’orchestration, mais ne pas le déclarer maître d’exécution sur Android avant raccordement vérifié.
- Définir ensuite un contrat d’échange versionné entre les CORE : identifiant de tâche, domaine/capacité, schéma d’entrée/sortie, permissions, consentements, état, provenance, annulation et résultat.
- Faire passer toute action protégée par l’autorité CORE de la plateforme qui l’exécute.
- Conserver les tests et les adaptateurs existants ; ajouter des tests de contrat et de compatibilité avant toute migration.

## 5. Étapes de validation restantes

1. Exécuter les tests TypeScript locaux : `npm test` et `npm run lint`.
2. Corriger toute régression révélée avant de poursuivre.
3. Ajouter des tests de contrat pour les adaptateurs optionnels et les refus de permission.
4. Cartographier les capacités Kotlin réellement enregistrées par rapport aux 32 domaines, sans les assimiler par simple nom.
5. Cartographier les routes Python réellement enregistrées et les relier au contrat versionné.
6. Valider séparément sur Termux et sur Android.
7. Ne lancer aucune GitHub Action avant la compilation finale de l’APK.

## Conclusion

ORION possède déjà trois CORE complémentaires mais non encore harmonisés : un CORE Kotlin natif, un CORE Python de routes Termux et un CORE TypeScript qui expose le catalogue et l’exécution des 32 domaines. La prochaine étape n’est pas de remplacer l’un par l’autre : c’est de stabiliser leurs contrats, mesurer leur couverture par des tests réels et établir une interopérabilité contrôlée.

## 9. Livraison téléchargeable, jalons immuables et procédure V1–V10

Les dix versions sont dix états cumulatifs du même produit sur la branche fonctionnelle `orion-ultimate-remix1`. Elles ne sont ni dix applications indépendantes ni dix copies divergentes.

### 9.1 Référence de code et gel
- Le développement fonctionnel se fait sur `orion-ultimate-remix1`.
- Chaque jalon conserve un commit Git distinct et vérifiable. Après validation de la version, créer une étiquette immuable : `orion-v1.0.0` à `orion-v10.0.0`.
- L'étiquette n'est créée qu'après les étapes de validation exigées pour la version : contrôles statiques, tests automatisés pertinents, téléchargement dans un worktree Termux isolé, tests Termux et essais Android requis, correction des anomalies bloquantes et confirmation de stabilité.
- Une version suivante ne remplace jamais le code d'une version gelée. L'historique Git et les étiquettes permettent de récupérer chaque snapshot source exact.
- Les archives ZIP/TAR source générées par GitHub à partir d'une étiquette servent au téléchargement du code. Elles ne sont pas présentées comme des APK installables.

### 9.2 Contrat de validation et d'approbation
- Avant chaque essai, enregistrer le SHA du commit, l'étiquette candidate, les commandes exactes, les versions d'outils, les résultats et les limites connues.
- Le dépôt GitHub reste la source de développement ; Termux sert à récupérer le SHA exact, tester et démontrer sur l'appareil.
- Après les résultats Termux, corriger sur la branche GitHub, produire un nouveau commit candidat et recommencer les contrôles affectés.
- Ne jamais déclarer `STABLE` ou `FROZEN` sur la seule base d'un audit statique ou de tests simplement présents dans le dépôt.
- Aucun APK final n'est compilé avant la fin du développement, de l'intégration et de la stabilisation globale, conformément à la procédure du projet.
- Aucun workflow GitHub Actions n'est lancé ou relancé dans cette procédure.

### 9.3 Séparation du composant serveur
Le composant ORION SERVER conserve son chantier et sa branche de développement propres, notamment `orion-server-foundation`. Ses jalons techniques ne sont pas des versions Android/Web du produit. Son intégration à une livraison produit est optionnelle et doit respecter les contrats, le repli local et l'autonomie de l'APK.

### 9.4 État de départ de la livraison
- Branche fonctionnelle : `orion-ultimate-remix1`.
- V2 produit est la référence stable confirmée sur Termux par l'utilisateur ; son commit exact reste à réconcilier.
- V3 reste le prochain jalon produit à stabiliser ; le développement anticipé V3–V10 est autorisé.
- Aucune version V3 à V10 n'est déclarée STABLE ou FROZEN avant ses contrôles et validations réels.

### 9.5 Avancement vérifié de la préparation V3–V10 — 2026-12-25
- **V3 :** protections de consentement mémoire et fermeture sûre de l'espace privé renforcées ; backend durable chiffré complet non démontré.
- **V4 :** normalisation des accents, canonicalisation des URL et filtrage des résultats non pertinents renforcés.
- **V5 :** statistiques descriptives bornées en `BigDecimal`/`DECIMAL128` avec médiane et quartiles ; le code actuel ne justifie pas une revendication Welford.
- **V6 :** domaine 17 « Ingénierie logicielle » présent dans le catalogue, assemblé au CORE TypeScript et protégé par son autoriseur. Le gestionnaire produit des propositions linguistiques bornées ; il ne modifie pas le dépôt, n'exécute pas de commandes et ne lance pas de tests. Garde de réponse renforcée et tests ajoutés pour la limite d'entrée et l'annulation avant appel, non exécutés. En parallèle, Android possède un `OrionGitHubToolGateway`, un backend REST, un stockage de jeton chiffré Keystore, une approbation humaine à usage unique et un journal d'idempotence pour les écritures. L'accès observé passe par l'écran humain non exporté `OrionGitHubOperationReviewActivity`; le gateway n'est pas raccordé au CORE Kotlin ni exposé comme outil agent. **État :** briques GitHub présentes et protégées côté UI, intégration CORE/ingénierie automatisée non réalisée. Ne pas contourner l'approbation humaine pour brancher les agents.
- **V7 :** parcours XML imbriqué rendu itératif pour éviter la récursion profonde ; test DOCX ajouté, non exécuté.
- **V8 :** confirmation vocale refusée lorsque le microphone n'est pas explicitement activé ; tests ajoutés, non exécutés.
- **V9 :** validation stricte des horodatages et limites d'exécution des automatisations ; tests ajoutés, non exécutés.
- **V10 :** la revue du code réellement présent sur `orion-ultimate-remix1` confirme une implémentation nettement plus avancée que celle d'un commit de fédération trouvé sur une autre ligne divergente. Le constat précédent (transport simulé, ACK non cryptographique, faux stockage Keystore et jetons par défaut) provenait du commit `1baa96d317f1f8ffbb1b08a281405ad18999cb63`, qui n'est pas la base de cette branche ; ces défauts ne doivent donc pas être attribués au code actif. Sur la branche cible, les sources auditées comprennent un transport HTTPS Android sans redirection, un outbox chiffré par Android Keystore avec transitions persistantes, un vérificateur ACK lié à l'identité épinglée et au registre anti-rejeu, une politique Termux d'autorités épinglées par identifiant et empreinte de clé, des manifestes racine signés P-256, une installation atomique/versionnée et un diagnostic de démarrage fail-closed. **Correction réalisée pendant cette passe :** `persist_root_key_once` vérifie désormais elle-même que la clé PEM est canonique, P-256 et que son empreinte DER correspond à l'empreinte fournie, avant de toucher au slot write-once. Deux tests empêchent une empreinte erronée ou une clé non-P-256 de laisser un ancrage permanent invalide. Tests ajoutés, non exécutés. **Limites restantes :** provisionnement hors bande de la racine et du manifeste; le handler Termux dispose d'une méthode de configuration persistante fail-closed mais son injection automatique au démarrage n'est pas démontrée; le transport HTTPS Android a maintenant un hôte Termux explicitement épinglé et valide la destination avant de récupérer le jeton bridge; des tests unitaires couvrent l'hôte autorisé, les destinations rejetées et l'absence de lecture du jeton en cas de destination non approuvée (tests ajoutés, non exécutés). un adaptateur Android de livraison est exposé par une fabrique passive du conteneur applicatif; l'envoi exige désormais un jeton d'approbation humaine à usage unique, limité à 2 minutes et lié à l'événement, au répondant et à l'endpoint. Le jeton est conservé uniquement en mémoire du processus Android, avec horloge monotone; il n'est plus écrit dans SharedPreferences, le nombre de jetons en attente est plafonné à 16, et ils disparaissent au redémarrage du processus. La livraison refuse le thread UI afin que le transport HTTPS bloquant ne puisse pas geler l'interface. Le dialogue de confirmation et les contrôles de prérequis existent, mais aucun écran Paramètres ne déclenche encore ce parcours; le démarrage normal Termux ne configure pas encore le handler (il reste à None), et la console actuelle est HTTP localhost, non compatible avec le transport HTTPS Android; aucun endpoint TLS dédié ni sa confiance hors bande ne sont provisionnés, et aucun agent/modèle n'y a accès; validation des tests instrumentés/Termux et essai E2E Android↔Termux. L'état est **CODE PRÉSENT — VALIDATION RÉELLE À EXÉCUTER**, pas « prêt au déploiement ».
- **Correction de méthode :** ne pas mélanger des commits d'une branche divergente avec le code de `orion-ultimate-remix1`. Toute revue future doit partir du ref cible et vérifier les chemins réellement présents avant d'en tirer des conclusions.
- **Validation automatisée V3 (preuve antérieure au dernier correctif Kotlin) :** sur le commit `ce6a24df589b81643f1d68a1b8c70e1472b18f84`, `npm run lint` a réussi et Vitest a réussi **43/43 fichiers, 270/270 tests**. Sur le snapshot initial `88acf75b346dad5693f32837c7529c9b11a2b362`, les tests Python mémoire ont réussi **47/47**. Ce résultat est historique : `orion_memory_service.py`, ses tests, `orion_federation.py` et `orion_voice_adapter.py` ont été modifiés depuis; il ne couvre donc pas le candidat actuel. Ces résultats ne couvrent pas les nouveaux tests Kotlin ajoutés ensuite.
- **Validation encore ouverte :** les tests JVM/Android Kotlin de mémoire, les nouveaux tests de protection de lecture personnelle, les tests instrumentés Android et la validation E2E des trois runtimes n'ont pas été exécutés. Aucun build APK n'a été lancé et aucune GitHub Action n'a été déclenchée.
- **Priorité suivante :** exécuter une seule passe de validation cohérente sur le commit candidat après revue globale des versions, puis corriger uniquement les échecs nouveaux. Les tests déjà réussis ne seront pas répétés sans changement pertinent.



#### Correctifs transversaux ajoutés après l'audit — 2026-12-25

- **V3 / mémoire Android, universelle et Termux :** la recherche applique maintenant le réglage de mémoire personnelle en lecture, et non plus seulement en écriture. Le coordinateur universel retire systématiquement le domaine PERSONAL quand le consentement est désactivé. Le dépôt historique non partitionné échoue fermé lorsque les domaines ne peuvent pas être distingués. Le service Termux exclut PERSONAL et CONVERSATION même si un appelant les force dans `allowed_domains`; les extraits de documents et notes issus de l'utilisateur exigent aussi opt-in et chiffrement, et les calculs ne sont conservés qu'après sélection explicite avec stockage chiffré. Les paramètres Android exposent désormais une autorisation explicite activable/désactivable, désactivée par défaut, avec explication des effets et sans suppression implicite des données existantes. Des tests couvrent les recherches privées, les connaissances publiques, le repli historique, le contournement des domaines, l'absence de chiffrement et les sauvegardes de documents/calculs sans consentement. **Exécution Kotlin/JVM, tests UI Android et Python non encore effectuée.**
- **V7 / documents :** le parcours XML DOCX profondément imbriqué est itératif afin d'éviter une récursion incontrôlée. Un test de structure profondément imbriquée est ajouté. **Exécution Kotlin/JVM non encore effectuée.**
- **V8 / voix :** la valeur d'autorisation du microphone doit être un booléen strict; les valeurs coercibles (texte, nombres) ne valent pas consentement. Un test dédié est ajouté. **Exécution Python non encore effectuée.**
- **V9 / fédération :** les horodatages d'invitation sont validés comme nombres entiers réels; les chaînes et booléens ne sont pas convertis implicitement. Une identité initiatrice malformée est désormais rejetée sans exception propagée. Des tests couvrent les valeurs coercibles, le chemin valide et l'identité malformée. **Exécution Python non encore effectuée.**
- **V5 / calculs et statistiques :** la documentation ne revendique plus un algorithme Welford absent du code; les agrégations présentes utilisent `BigDecimal`/`DECIMAL128`.
- **V10 / HTTPS de révocation :** les tests de cycle de vie, de bind loopback, de revalidation de politique et de publication d'endpoint restent écrits mais non exécutés. L'appairage et le transport ne sont pas déclarés opérationnels.
- **Règle de preuve :** les résultats V3 TypeScript/Python précédemment consignés ne couvrent pas les correctifs Kotlin, Python voix/fédération ou les tests DOCX ajoutés dans cette section. Aucun de ces tests ne doit être annoncé comme réussi avant exécution sur le commit correspondant.

#### V10 — transport HTTPS local de révocation (code ajouté, validation en attente)

Un serveur HTTPS dédié est maintenant présent dans termux-runtime/orion_federation_revocation_transport.py. Il est limité à loopback, impose TLS 1.2 minimum, vérifie le jeton bridge avant d'appeler le handler, applique un cadrage HTTP strict et borné, et ne démarre qu'après un appel explicite à start(). Le runtime CORE fournit une fabrique qui exige une politique de révocation déjà activée et un OrionBridgeAuthenticator; elle ne démarre pas le serveur.

Le certificat/clé TLS, la confiance TLS Android, le provisionnement du jeton côté Android, l'activation vérifiée de la politique au démarrage Termux et l'interface humaine restent à réaliser. Le serveur ne doit pas être considéré comme déployable ni activé en production. Les tests de transport TLS ont été ajoutés mais n'ont pas été exécutés; aucune validation Android/Termux E2E n'a eu lieu.


Complément : le runtime CORE possède désormais des opérations distinctes de configuration bridge, création, démarrage explicite et arrêt du listener. La reconfiguration et la fermeture du runtime arrêtent un listener déjà créé. Le handler direct reste refusé; l'entrée interne n'est appelée qu'après authentification bearer par le transport. Le démarrage normal n'active toujours rien automatiquement et les éléments TLS/Android restent à provisionner.


Complément Android : le secret bridge et le pin SHA-256 du certificat serveur sont désormais stockés ensemble dans les préférences chiffrées par Android Keystore. Le client construit son SSLSocketFactory à partir du certificat épinglé, conserve la vérification du nom d'hôte et refuse toute configuration absente ou invalide. La fabrique du coordinateur n'accepte plus de jeton/socket factory arbitraires; elle utilise ce stockage explicite. Les tests JVM de refus des configurations invalides sont écrits, non exécutés. L'écran/protocole d'appairage indépendant reste à construire; aucun pin ou jeton n'est provisionné automatiquement.


Complément V10 — provisioning TLS localhost : `termux-runtime/orion_federation_tls_provisioning.py` fournit désormais une primitive explicite pour créer une identité serveur P-256 auto-signée, limitée aux SAN localhost/127.0.0.1/::1, avec clé privée 0600, certificat public 0644, validité 90 jours et publication sans écrasement. Le chargement impose TLS 1.2 minimum. Cinq tests de provisioning sont ajoutés mais non exécutés. **Ce module n'est pas encore appelé par le launcher/runtime** : aucun certificat n'est généré dans les données Termux, aucun pin n'est échangé, aucun appairage Android n'est disponible et aucun listener n'est activé. L'état reste CODE PRÉSENT — INTÉGRATION ET VALIDATION À FAIRE.


##### V10 — raccordement contrôlé du certificat TLS au CORE (25 décembre 2026)

Le provisionneur TLS local a été durci : chaîne de répertoires privée et appartenant à l'utilisateur, refus des liens symboliques/fichiers non réguliers, clé exactement en mode 0600, aucune correction silencieuse des permissions préexistantes et nettoyage transactionnel si la publication échoue.

Le runtime CORE dispose de la route `federation.revocation.https.server.create_provisioned`. Elle exige d'abord un handler actif associé à une version de manifeste persistant vérifiée et à son empreinte, ainsi que l'instance exacte d'`OrionBridgeAuthenticator` liée à l'activation. Elle relit aussi l'état et le digest du manifeste persistant afin de détecter une modification postérieure à l'activation, puis charge le certificat existant et crée le serveur sans démarrer l'écoute. La fabrique TLS utilisant un contexte externe applique désormais la même barrière de politique vérifiée.

Neuf tests de provisionnement et trois tests runtime correspondants sont présents, mais **non exécutés**. Aucun test, build, synchronisation Termux ou essai Android n'a été effectué dans cette passe. Le provisionnement ne génère pas automatiquement de certificat au démarrage et ne transmet aucune donnée de confiance à Android.

**État :** primitive TLS raccordée à une fabrique CORE fail-closed; activation persistante au démarrage, appairage Android hors bande, interface humaine et validation E2E restent ouverts. Pas de statut déployable, STABLE ou FROZEN.


##### V10 — appairage manuel du pin TLS Android–Termux (25 décembre 2026)

Le provisionnement est désormais accessible par deux opérations explicites du launcher Termux : `--provision-federation-tls` (création locale sans démarrage du serveur, sans écrasement) et `--show-federation-tls-pairing` (affichage explicite du jeton bridge privé et du pin SHA-256 public pour transfert manuel). Le résumé vérifie la paire certificat/clé, le P-256, les SAN loopback, l'EKU serveur et la validité avant d'afficher le pin.

L'écran Paramètres Android > Liaison Android–Termux accepte le jeton et le pin recopiés depuis la session Termux locale, valide leurs formats, demande une confirmation explicite du pin et les conserve ensemble dans les préférences chiffrées Android Keystore. Le pin préexistant est prérempli; la dissociation efface maintenant les deux éléments. Le trust manager valide l'encodage canonique du jeton et compare l'empreinte SHA-256 du certificat présenté; la vérification du nom d'hôte HTTPS reste active.

Dix tests Python de provisionnement/résumé, trois tests runtime et sept tests JVM de confiance Android sont présents mais **non exécutés**. Aucun certificat n'a été créé dans les données réelles, aucun jeton n'a été transféré, aucun serveur démarré et aucune validation Termux/Android E2E n'a été effectuée.

**État :** transfert manuel du pin raccordé à l'interface existante, mais appairage non encore validé en conditions réelles. La rotation du certificat, l'activation persistante de la politique au démarrage, le démarrage contrôlé du listener et la validation E2E restent ouverts. Pas de statut déployable, STABLE ou FROZEN.

##### V10 — cycle de vie et publication contrôlée de l'endpoint HTTPS

Le cycle de vie CORE du listener de révocation est séparé en création, démarrage explicite et arrêt. La création à partir du certificat provisionné ne démarre pas le socket. Le démarrage n'est possible qu'après activation explicite du handler et de la politique persistante vérifiée. La reconfiguration de la politique et la fermeture du runtime arrêtent le listener existant.

La route federation.revocation.https.server.endpoint publie uniquement l'URL effectivement liée, après démarrage réussi. L'URL est construite depuis l'adresse IPv4 loopback et le port réellement bindés, avec le chemin fixe /api/federation/revocations; aucun secret n'est inclus. La publication échoue si le listener n'est pas actif ou si l'adresse ne correspond pas à une IPv4 loopback.

Limites maintenues : aucun démarrage automatique ou CLI n'est ajouté; l'activation opérationnelle du handler et de l'autorité nécessite toujours son provisionnement explicite par l'hôte. L'endpoint n'est pas transféré automatiquement vers Android et aucun envoi de révocation réel n'est effectué. Aucun test/build/essai Termux ou Android n'a été exécuté dans cette passe; les tests supplémentaires du point 4 ont volontairement été exclus.

##### V10 — parcours opérateur CORE et tests du cycle de vie HTTPS

Le parcours opérateur s'effectue via les routes CORE existantes et explicites : activation de la politique persistante avec dépendances de confiance injectées, création du serveur depuis l'identité TLS provisionnée, démarrage explicite, lecture de l'endpoint réellement bindé, puis arrêt explicite. Le bind revalide la politique et son empreinte pour détecter toute modification entre création et démarrage. L'adresse de bind est désormais strictement `127.0.0.1`; aucun port alternatif n'est choisi en cas de conflit. Le démarrage normal du runtime reste inchangé et ne lance pas ce serveur.

Les tests ajoutés couvrent l'endpoint uniquement après bind, le port occupé, l'absence de démarrage implicite, la publication CORE, le refus sans handler, l'arrêt explicite et la fermeture du runtime, le refus d'une adresse non canonique et la politique modifiée entre création et bind. Ils sont écrits mais non exécutés. Le point 4 est donc couvert au niveau du code de test, mais sa validation d'exécution reste à faire hors GitHub Actions. Aucun transfert automatique d'endpoint vers Android, écran d'orchestration ou envoi réel de révocation n'est déclaré terminé.


## 10. Audit de cohérence inter-versions — 25 décembre 2026

Cette matrice distingue le code repéré, les tests réellement exécutés et les validations encore manquantes. Aucun jalon V3–V10 n'est promu STABLE ou FROZEN par cet audit.

| Version | Constat vérifié | Défauts / écarts à régulariser | État de preuve |
|---|---|---|---|
| V1 — CORE et gouvernance | Trois CORE complémentaires existent : Kotlin, Python Termux et TypeScript. Les contrats de rôle et d'autorisation sont présents. | Contrats d'interopérabilité et preuve d'une autorité CORE cohérente entre les trois runtimes encore incomplets ; tests de file commune (une tâche active + une attente) signalés comme non exécutés. | PARTIEL — tests transversaux à exécuter. |
| V2 — intelligence produit | V2 produit est considérée stable sur Termux selon la confirmation explicite de l'utilisateur. | SHA exact du snapshot Termux à rapprocher du dépôt avant de créer un jalon immuable. | STABLE SUR TERMUX — confirmation utilisateur ; SHA non réconcilié. |
| V3 — mémoire et connaissances | Vitest 270/270 et lint réussis sur `ce6a24d`; tests Python mémoire 47/47 sur `88acf75`, sources Python inchangées depuis. Android possède un dépôt mémoire chiffré Keystore raccordé au CORE natif. | Le contrat universel Kotlin n'a pas de domaine distinct PRIVATE_VAULT ; le coffre privé TypeScript reste sans backend durable ; cohérence du coffre privé entre Android, Termux et TypeScript non démontrée. Un défaut de lecture lorsque l'opt-out personnel est actif a été corrigé dans la branche candidate et des tests de non-régression ajoutés, mais ces nouveaux tests ne sont pas encore exécutés. | PARTIEL — tests TS/Python exécutés ; Kotlin et E2E en attente. |
| V4 — recherche | Canonicalisation des URL, retrait des paramètres de suivi et filtrage des résultats non pertinents présents dans le code. | Tests dédiés et parcours multi-fournisseurs / hors ligne à exécuter sur le candidat consolidé. | CODE PRÉSENT — VALIDATION EN ATTENTE. |
| V5 — sciences et données | Moteur descriptif Kotlin borné en `BigDecimal`/`DECIMAL128`, médiane et quartiles ; calcul déterministe et bornes d'entrée présents. | Tests de bornes et jeux de référence numériques à exécuter ; unités et précision à confirmer. Ne pas annoncer Welford sans implémentation vérifiable. | CODE PRÉSENT — VALIDATION EN ATTENTE. |
| V6 — programmation | Domaine d'ingénierie logicielle TypeScript présent et autorisé ; outils GitHub Android protégés par approbation humaine. | Gateway GitHub non raccordé au CORE Kotlin ni exposé comme outil agent ; ne pas contourner l'approbation humaine. Tests de garde ajoutés mais non exécutés. | INTÉGRATION INCOMPLÈTE. |
| V7 — documents | Le parseur OOXML Android utilise désormais une pile itérative pour parcourir les nœuds texte ; un test DOCX de profondeur 10 000 a été ajouté dans la branche candidate. | Test profond et tests de formats réels/corrompus non exécutés ; limites d'export à consolider. | CORRECTION AJOUTÉE — VALIDATION EN ATTENTE. |
| V8 — voix et multimodalité | Activation micro conditionnée à un booléen strict ; les valeurs coercibles (`"false"`, `1`, etc.) sont maintenant rejetées et la désactivation reste explicite. | Test de non-coercition ajouté ; tests de consentement, révocation, expiration et périphériques non exécutés ; pipeline multimodal complet non démontré. | CORRECTION AJOUTÉE — VALIDATION EN ATTENTE. |
| V9 — Android et autonomie | Contrôles stricts des horodatages et limites d'exécution des automatisations présents. | Tests négatifs non exécutés ; tests réels de permissions, concurrence, révocation et échecs à compléter. | CODE PRÉSENT — VALIDATION EN ATTENTE. |
| V10 — hybride et multiplateforme | Transport HTTPS local, stockage chiffré, anti-rejeu, épinglage TLS et approbation humaine présents dans plusieurs composants. Les horodatages de création/validation d'invitation rejettent désormais booléens, chaînes et flottants. | Test de types stricts ajouté ; provisionnement et activation persistante au démarrage, appairage réel, publication endpoint, tests de cycle de vie et E2E Android↔Termux non validés. | CORRECTIONS AJOUTÉES — PAS PRÊT AU DÉPLOIEMENT. |
| ORION SERVER V2 (jalon séparé) | Commit `681a4fa0940658a1e5a3a2eb8899c28c1cc45b27` : 30 tests Termux réussis, endpoints vérifiés, authentification 401 sans jeton, tâche calculatrice vérifiée et persistance contrôlée après redémarrage. | Installation PC propre, packaging, sécurité indépendante, charge et intégrations mémoire/documents/recherche/synchronisation restent à valider. Le document `ORION_SERVER/VALIDATION.md` a été réconcilié sur sa branche dédiée. | FONDATION V2 TESTÉE SUR TERMUX — pas de statut de production. |

### Défaut transversal corrigé dans la branche candidate

La recherche mémoire Android pouvait renvoyer des enregistrements PERSONAL lorsque le réglage de mémoire personnelle était désactivé. Le contrôle protégeait l'écriture mais pas tous les chemins de lecture. Le correctif applique l'opt-out dans le `UniversalMemoryCoordinator` lui-même, filtre les domaines dans la capacité CORE et refuse le dépôt historique non segmenté lorsque le réglage est désactivé. Des tests Kotlin couvrent le dépôt universel et le chemin de repli ; leur exécution reste obligatoire avant validation.

### Règle anti-régression pour les versions futures

1. Chaque version possède un commit candidat unique et un manifeste de tests par couche (TypeScript, Python/Termux, Kotlin/JVM, Android instrumenté, E2E).
2. Un test est marqué PASS uniquement avec commande, environnement, SHA du commit, résultat et code de sortie.
3. Un test non exécuté reste NOT_RUN ; un test absent reste MISSING ; un composant sans adaptateur reste NOT_CONNECTED.
4. Tout changement de contrat commun déclenche les tests des consommateurs concernés, pas uniquement le test du fichier modifié.
5. Aucun statut STABLE/FROZEN sans tests pertinents exécutés, validation Termux/Android requise, limites documentées et retour arrière vérifié.
6. Aucune GitHub Action ne doit être déclenchée ; aucun APK ne doit être compilé avant le gel complet du produit.


### Corrections additionnelles issues de l'audit

- **V3 / Android :** la recherche mémoire respecte maintenant le réglage de désactivation personnelle dans le coordinateur universel lui-même. La capacité CORE filtre également les domaines et refuse le dépôt historique non segmenté lorsque l'opt-out est actif. Tests de régression ajoutés ; non exécutés.
- **V7 / OOXML :** suppression de la récursion dans la collecte des nœuds texte et ajout d'un cas DOCX profondément imbriqué (10 000 niveaux). Test non exécuté.
- **V8 / microphone :** le setter d'activation refuse les valeurs non booléennes au lieu de les convertir avec `bool(...)`. Test de non-coercition ajouté ; non exécuté.
- **V10 / appairage :** les horodatages injectés pour créer ou valider une invitation doivent être des entiers stricts, jamais des booléens, flottants ou chaînes. Test de non-coercition ajouté ; non exécuté.

Ces corrections sont dans la branche candidate `fix/v3-memory-contract-20261225`, pas encore intégrées au jalon produit immuable. Elles ne sont pas déclarées validées tant que leurs tests n'ont pas été exécutés.
