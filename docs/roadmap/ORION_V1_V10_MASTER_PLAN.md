# ORION — Plan directeur de préparation V1 à V10

Date : 2026-12-24  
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
10. Geler la version, enregistrer son état sur GitHub, puis seulement commencer le jalon suivant.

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
- ORION SERVER V2 reste un chantier distinct en validation Termux sur son port isolé ; ne pas confondre son statut avec celui de l'APK.
- Aucune des futures versions V2–V10 n'est déclarée préparée, testée ou stable tant que son incrément de code n'a pas été réalisé et validé.

## 8. Registre complémentaire

Le fichier `docs/roadmap/ORION_CAPABILITY_RECOVERY_REGISTER.md` associe les 111 capacités à leur version cible, aux sources candidates et à leur statut de preuve.
