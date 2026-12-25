# ORION V10 — dossier maître de préparation documentaire

**Statut :** AUDIT EN COURS — document de consolidation, non gelé
**Date de référence :** 25 décembre 2026
**Branche de travail :** `audit/orion-v10-paper-readiness-20261225`
**Base technique examinée :** PR #86, branche `feature/orion-server-capability-integration-v10-20261225`, commit `1069eed20b6f46f45566441abf161d73a01239a8`
**Nature du livrable :** préparation « sur papier » ; aucune déclaration de disponibilité opérationnelle globale.

---

## 0. Objet et règle de vérité

Ce dossier rassemble les référentiels ORION V10 et fixe les règles de consolidation avant toute nouvelle phase d'intégration. Il ne remplace pas les sources historiques : il les relie, signale leurs divergences et conserve la provenance.

L'objectif « 100 % prêt sur papier » signifie que chaque capacité retenue dans le périmètre gelé possède une définition, un propriétaire CORE, un contrat d'entrée/sortie, des dépendances, une politique de permission et de mémoire, des scénarios, des critères d'acceptation et un état de preuve. Cela ne signifie ni que 100 % du code existe, ni que 100 % des fonctions sont raccordées ou validées sur appareil.

**Règles impératives :**
1. CORE est l'autorité centrale unique, propriétaire de l'identité ORION, du routage, des permissions, de l'ordonnancement et de la validation finale.
2. Qwen/GGUF est un moteur linguistique subordonné et interchangeable ; il n'est ni ORION ni CORE.
3. Les agents, groupes, moteurs, outils et adaptateurs exécutent des tâches bornées ; aucune délégation ne transfère l'autorité CORE ou celle de l'utilisateur.
4. Les actions sensibles, privées, externes ou irréversibles exigent le niveau de consentement et de confirmation approprié.
5. Les écritures durables, la mémoire personnelle, les téléchargements importants, les capteurs, l'automatisation, la synchronisation et les communications externes sont régis par un consentement explicite.
6. Aucune fonctionnalité n'est dite opérationnelle sur la seule présence de fichiers, d'une route, d'un écran ou d'un contrat.
7. Les validations CI, locales, Termux, Android et PC sont des preuves distinctes et doivent être référencées séparément.
8. Les composants existants sont préservés et réutilisés ; aucune architecture concurrente ni duplication de CORE n'est introduite.

## 1. Périmètre canonique à consolider

Les registres ont des rôles différents et ne doivent pas être additionnés comme s'ils représentaient des fonctions distinctes :

| Référentiel | Volume | Rôle | État documentaire observé |
|---|---:|---|---|
| Familles fonctionnelles | 8 | Catégories de coordination | Définies |
| Domaines principaux | 32 | Périmètre fonctionnel central | Catalogue V1 conçu ; validation utilisateur en attente |
| Capacités historiques | 64 | 50 capacités de phase 1 + 14 de phase 2 | Toutes `audit_pending` dans le registre consulté |
| Domaines spécialisés | 10 | Services spécialisés à activation conditionnelle | Handlers déterministes présents dans le code source ; revalidation globale requise |
| Groupes transversaux | 12 | Services partagés classés A/B/C | Définitions présentes |
| Regroupements fonctionnels | 11 | Coordination de domaines | Contrats présents ; mapping dérivé en attente de revue |
| Rôles internes | 11 | Responsabilités et délégation | Référentiel présent |
| Espaces mémoire | 6 | Cloisonnement des données et accès | Politiques et façade présentes ; harmonisation partielle |
| Connexions architecturales | 12 | Relations entre composants | États CONNECTED / DEGRADED / PARTIAL documentés |
| États de cycle de vie | 14 | État des composants | Registre et transitions présents |

**Important — registre 64 :** il couvre principalement le langage, le contexte, le raisonnement, les réponses CORE, l'adaptation et la gestion de tâches. Il ne constitue pas l'inventaire complet des capacités produit. Les capacités 1–50 sont en phase 1 ; les capacités 51–64 en phase 2. Les 64 lignes ont `audit_pending`, ce qui signifie « non audité », et non « absent » ou « implémenté ».

**Important — domaines 32 :** les noms et missions de la V1 ont été conçus dans la branche du catalogue le 22/12/2026. La source indique explicitement qu'ils ne sont pas une transcription historique retrouvée et que les 32 fiches sont `SPECIFICATION_ONLY`, `DESIGNED_IN_THIS_CHANGE`, `PENDING_USER_REVIEW`.

## 2. Identité, autorité et pipeline de référence

### 2.1 Autorité

- **CORE :** identité ORION, qualification de la demande, politique, consentement, sélection des capacités, gestion des ressources, orchestration, validation des preuves et réponse finale.
- **Qwen :** compréhension, raisonnement linguistique, rédaction et synthèse, uniquement avec le contexte autorisé.
- **Thoth :** calcul scientifique et déterministe ; les résultats numériques doivent exposer unités, hypothèses, domaine de validité et erreurs.
- **Facettes spécialisées :** Athena (analyse/stratégie), Seshat (connaissances/documentation), Harmonia (communication/coordination), Thoth (sciences). Ce sont des facettes d'ORION, pas des autorités indépendantes.
- **Services/outils/adaptateurs :** opérations techniques bornées, sans autorisation implicite ni décision politique autonome.
- **Interface :** présentation fidèle des états et collecte des commandes ; elle ne contourne jamais CORE.

### 2.2 Cycle d'une demande

1. Recevoir la demande et le contexte autorisé.
2. Qualifier l'intention, les objectifs, contraintes et ambiguïtés.
3. Classer le risque, la sensibilité des données, les permissions et le consentement.
4. Construire un plan borné et vérifier les ressources.
5. Admettre la tâche selon la politique de charge.
6. Choisir une capacité, un moteur ou un adaptateur réellement disponible.
7. Exécuter dans son périmètre, avec entrées bornées et délai contrôlé.
8. Vérifier la sortie, la provenance, les erreurs, les incertitudes et les effets.
9. Persister uniquement si la politique et le consentement le permettent.
10. CORE assemble, valide et restitue ; il consigne les événements techniques nécessaires sans contenu privé superflu.

### 2.3 Ordonnancement et concurrence

Le contrat serveur V2 impose une tâche principale active et au plus une en attente ; une troisième demande simultanée est refusée. Cette règle est applicable au serveur candidat et doit être réconciliée avec les autres runtimes. La sérialisation de Qwen doit rester limitée à l'inférence partagée : elle ne doit pas bloquer les calculs déterministes indépendants, les validations ou les opérations de lecture qui ont leurs propres limites. Toute évolution du modèle de concurrence doit préserver l'unicité de l'autorité CORE, la maîtrise des ressources et l'absence de parallélisme lourd non contrôlé.

## 3. Les 8 familles fonctionnelles

| ID | Famille | Propriétaires cités dans le registre | État indiqué dans le registre | Réserve |
|---:|---|---|---|---|
| 1 | Intelligence | OrionCore / OrionMasterAgent / OrionScienceEngine | CONSTRUIT_ET_TESTE | Thoth déterministe ; Qwen dépend d'un runtime externe |
| 2 | Communication et perception | ChatView / VoiceView / useOrionVoice | PARTIELLEMENT_OPERATIONNEL | Voix Web Speech ; capteurs OFF par défaut |
| 3 | Organisation et assistance | OrionTaskManager / TasksView / MasterAgentView | CONSTRUIT_ET_TESTE | Tests end-to-end, autorisations et reprise à compléter |
| 4 | Recherche et connaissances | OrionUnifiedSearchEngine / OrionRagIndex / OrionDocumentParser | PARTIELLEMENT_OPERATIONNEL | Import local et Wikipédia FR ; Kiwix absent du runtime serveur actif |
| 5 | Technologie et infrastructure | Termux Widget / equipment_hardware / software_dev | INTEGRE_ET_CONNECTE | Validation physique appareil en attente |
| 6 | Création et interaction avancée | WorkbenchView / MeetingView / software_dev | PARTIELLEMENT_OPERATIONNEL | Simulation 3D/robotique non disponible dans l'état observé |
| 7 | Vie personnelle et environnement | sport_performance / agriculture_food / energy | PARTIELLEMENT_OPERATIONNEL | Domotique physique absente ; périmètre santé non diagnostique |
| 8 | Économie, données et continuité | business_entrepreneurship / economic_decision / risk_continuity / OrionDataBackup | CONSTRUIT_ET_TESTE | Rejouer les tests dans la cible de livraison |

Ces états proviennent du registre fonctionnel ; ils ne remplacent pas les états runtime par composant et ne valent pas validation de chaque sous-fonction.

## 4. Inventaire canonique des 32 domaines principaux

Les familles sont regroupées par blocs de quatre domaines dans le catalogue V1. Pour les 32 domaines, le contrat runtime déclare un propriétaire de famille, un mode d'exécution, une classe de risque, des entrées/sorties, des permissions, une politique mémoire et des critères génériques d'acceptation. Le catalogue indique néanmoins `SPECIFICATION_ONLY` ; le contrat runtime expose `ROUTE_PREPARED` et `PENDING_USER_REVIEW`. Ces états signifient que le routage et la spécification sont préparés, pas que 32 exécuteurs métier ont été prouvés.

| Domaine | Famille | Mission |
|---:|---|---|
| 01 — Compréhension linguistique | 1 — Intelligence | Comprendre demandes, formulations, langues et intentions |
| 02 — Raisonnement et résolution de problèmes | 1 — Intelligence | Décomposer et résoudre des problèmes de manière cohérente et vérifiable |
| 03 — Analyse décisionnelle et optimisation | 1 — Intelligence | Comparer des options selon des critères explicites |
| 04 — Intelligence contextuelle et adaptation | 1 — Intelligence | Adapter le traitement à l'objectif, au contexte autorisé et aux ressources |
| 05 — Communication conversationnelle | 2 — Communication et perception | Gérer les échanges textuels et présenter les réponses |
| 06 — Interaction vocale | 2 — Communication et perception | Fonctions vocales activées explicitement |
| 07 — Perception visuelle | 2 — Communication et perception | Analyser image ou flux visuel après demande explicite |
| 08 — Interprétation multimodale | 2 — Communication et perception | Combiner les modalités autorisées sans élargir les permissions |
| 09 — Gestion des tâches personnelles | 3 — Organisation et assistance | Organiser tâches, priorités et échéances |
| 10 — Planification et calendrier | 3 — Organisation et assistance | Construire et ajuster des plans temporels confirmés |
| 11 — Gestion de projets et flux de travail | 3 — Organisation et assistance | Décomposer projets, dépendances et livrables |
| 12 — Assistance personnelle et suivi | 3 — Organisation et assistance | Coordonner demandes pratiques sans initiative externe non autorisée |
| 13 — Recherche documentaire et web | 4 — Recherche et connaissances | Rechercher et présenter sources, dates et limites |
| 14 — Recherche scientifique et technique | 4 — Recherche et connaissances | Analyser des connaissances scientifiques avec unités et références |
| 15 — Documents et traitement de l'information | 4 — Recherche et connaissances | Lire, extraire, structurer et produire les formats pris en charge |
| 16 — Bibliothèque de connaissances et veille | 4 — Recherche et connaissances | Organiser les connaissances sans apprentissage durable automatique |
| 17 — Ingénierie logicielle | 5 — Technologie et infrastructure | Concevoir, analyser, maintenir et documenter des logiciels |
| 18 — Administration des systèmes et appareils | 5 — Technologie et infrastructure | Superviser les systèmes selon permissions et garde-fous |
| 19 — Réseaux et connectivité | 5 — Technologie et infrastructure | Analyser connexions et communication réseau bornée |
| 20 — Matériel, capteurs et objets connectés | 5 — Technologie et infrastructure | Intégrer les équipements autorisés |
| 21 — Création rédactionnelle et éditoriale | 6 — Création et interaction avancée | Concevoir et améliorer des contenus textuels |
| 22 — Conception visuelle et médias | 6 — Création et interaction avancée | Préparer des créations visuelles et médias selon un brief |
| 23 — Simulation et modélisation | 6 — Création et interaction avancée | Construire des modèles clairement distingués des observations |
| 24 — Robotique et automatisation | 6 — Création et interaction avancée | Concevoir des automatisations et valider avant action physique |
| 25 — Santé et bien-être | 7 — Vie personnelle et environnement | Organiser des informations générales sans diagnostic ni traitement |
| 26 — Géolocalisation, mobilité et déplacements | 7 — Vie personnelle et environnement | Préparer des déplacements à partir d'une localisation volontairement partagée |
| 27 — Maison intelligente et environnements connectés | 7 — Vie personnelle et environnement | Superviser équipements connectés autorisés |
| 28 — Environnement, agriculture et alimentation | 7 — Vie personnelle et environnement | Analyser informations environnementales et agricoles |
| 29 — Intelligence financière et économique | 8 — Économie, données et continuité | Expliquer et analyser des données sans transaction |
| 30 — Commerce et entrepreneuriat | 8 — Économie, données et continuité | Concevoir et évaluer des activités entrepreneuriales |
| 31 — Gouvernance des données et intelligence analytique | 8 — Économie, données et continuité | Organiser les données et produire des analyses traçables |
| 32 — Continuité, sauvegarde et résilience | 8 — Économie, données et continuité | Préserver disponibilité et récupérabilité |

### 4.1 Adaptateurs observés pour certains domaines

La matrice de raccordement documente les portées suivantes, sans les généraliser à tout le domaine :
- **07 Vision :** MediaPipe Tasks Vision / EfficientDet Lite0 local, détection de catégories et boîtes englobantes sur image fournie ; pas de compréhension générale de scène. Assets locaux requis.
- **14 Recherche scientifique :** fournisseur de recherche approuvé par CORE et Qwen ; recherche distante conditionnée par l'option et provenance obligatoire.
- **15 Documents :** PDF.js, Tesseract.js, formats Office et texte ; import passant par le gestionnaire CORE. Limites de taille/pages et assets OCR à respecter.
- **18 Système :** profil navigateur et état passerelle Termux en lecture seule ; maintenance = plan, pas exécution de commandes.
- **19 Réseau :** API Network Information et sondes HTTPS sur liste blanche ; pas de scan réseau ni d'énumération de sockets.
- **20 Matériel :** métadonnées et découverte Home Assistant en lecture seule si configuré ; aucune commande d'appareil.
- **22 Médias :** SVG, signal WAV synthétique et carton vidéo WebM local borné ; ne pas présenter cela comme génération musicale ou production audiovisuelle complète.
- **26 Mobilité :** Photon / OSRM / Valhalla pour itinéraires estimatifs voiture, marche, vélo ; transports collectifs non activés faute de flux actuel/licence/couverture prouvés.
- **27 Domotique :** Home Assistant REST en lecture d'états uniquement ; connexion réelle dépend d'une instance, URL, jeton et CORS.
- **32 Résilience :** estimation de stockage et contrats sauvegarde/restauration ; parcours chiffré explicite, aucune sauvegarde automatique.

Pour les domaines non cités, le statut d'adaptateur est à établir à partir du code et de tests ciblés. La simple présence d'un gestionnaire ou d'un emplacement d'exécution ne suffit pas.

## 5. Registre complet des 64 capacités historiques

Les 64 entrées ci-dessous sont reprises du registre canonique consulté. Toutes y sont `audit_pending`, avec dépendances, permissions, tests et preuves vides. Aucune requalification positive ne doit être effectuée sans inspection du code et preuve de raccordement CORE.

### Phase 1 — 50 capacités

| ID | Module | Capacité |
|---:|---|---|
| 01 | ORION_INTELLIGENCE | Compréhension du langage naturel |
| 02 | ORION_INTELLIGENCE | Compréhension des phrases complexes |
| 03 | ORION_INTELLIGENCE | Synonymes et formulations équivalentes |
| 04 | ORION_INTELLIGENCE | Langage familier |
| 05 | ORION_INTELLIGENCE | Tolérance aux fautes de frappe et de langue |
| 06 | ORION_INTELLIGENCE | Compréhension d'instructions complexes |
| 07 | ORION_INTELLIGENCE | Reconnaissance des intentions |
| 08 | ORION_INTELLIGENCE | Compréhension des demandes implicites |
| 09 | ORION_INTELLIGENCE | Interprétation contextuelle du sens |
| 10 | ORION_INTELLIGENCE | Compréhension multilingue |
| 11 | ORION_INTELLIGENCE | Traduction entre langues |
| 12 | ORION_CONTEXT | Conservation du contexte conversationnel |
| 13 | ORION_CONTEXT | Prise en compte des messages précédents |
| 14 | ORION_CONTEXT | Résolution des références implicites |
| 15 | ORION_CONTEXT | Suivi du sujet |
| 16 | ORION_CONTEXT | Gestion des changements de sujet |
| 17 | ORION_CONTEXT | Conversations longues |
| 18 | ORION_CONTEXT | Adaptation au contexte |
| 19 | ORION_CONTEXT | Préférences mémorisées |
| 20 | ORION_CONTEXT | Demandes de précisions |
| 21 | ORION_INTELLIGENCE | Raisonnement logique |
| 22 | ORION_INTELLIGENCE | Raisonnement en plusieurs étapes |
| 23 | ORION_INTELLIGENCE | Résolution de problèmes |
| 24 | ORION_INTELLIGENCE | Décomposition des problèmes |
| 25 | ORION_INTELLIGENCE | Analyse de situations |
| 26 | ORION_INTELLIGENCE | Comparaison de possibilités |
| 27 | ORION_INTELLIGENCE | Identification des relations |
| 28 | ORION_INTELLIGENCE | Formulation et examen d'hypothèses |
| 29 | ORION_INTELLIGENCE | Raisonnement causal |
| 30 | ORION_INTELLIGENCE | Vérification de cohérence |
| 31 | ORION_INTELLIGENCE | Détection de contradictions |
| 32 | ORION_INTELLIGENCE | Révision après nouvelles informations |
| 33 | ORION_CORE | Réponses structurées |
| 34 | ORION_CORE | Explication de concepts complexes |
| 35 | ORION_CORE | Adaptation du niveau de détail |
| 36 | ORION_CORE | Présentation de plusieurs solutions |
| 37 | ORION_CORE | Avantages/inconvénients |
| 38 | ORION_CORE | Recommandations |
| 39 | ORION_CORE | Justification des recommandations |
| 40 | ORION_CORE | Reconnaissance des limites |
| 41 | ORION_CORE | Reconnaissance de l'incertitude |
| 42 | ORION_CORE | Correction des erreurs détectées |
| 43 | ORION_INTELLIGENCE | Profondeur adaptative |
| 44 | ORION_INTELLIGENCE | Réponses rapides |
| 45 | ORION_INTELLIGENCE | Analyse approfondie |
| 46 | ORION_INTELLIGENCE | Gestion de plusieurs consignes |
| 47 | ORION_INTELLIGENCE | Gestion de demandes multi-objectifs |
| 48 | ORION_INTELLIGENCE | Adaptation du style |
| 49 | ORION_INTELLIGENCE | Adaptation au niveau de connaissance |
| 50 | ORION_INTELLIGENCE | Amélioration à partir des corrections reçues |

### Phase 2 — 14 capacités

| ID | Module | Capacité |
|---:|---|---|
| 51 | ORION_INTELLIGENCE | Compréhension du langage naturel renforcée |
| 52 | ORION_CONTEXT | Compréhension contextuelle approfondie |
| 53 | ORION_INTELLIGENCE | Reconnaissance avancée des intentions et formulations |
| 54 | ORION_CONTEXT | Gestion avancée des conversations longues |
| 55 | ORION_INTELLIGENCE | Raisonnement et résolution de problèmes renforcés |
| 56 | ORION_INTELLIGENCE | Analyse des situations complexes |
| 57 | ORION_INTELLIGENCE | Comparaison approfondie de plusieurs solutions |
| 58 | ORION_INTELLIGENCE | Argumentation et explication |
| 59 | ORION_INTELLIGENCE | Détection avancée des contradictions |
| 60 | ORION_INTELLIGENCE | Autocorrection |
| 61 | ORION_LEARNING | Réflexion adaptative |
| 62 | ORION_CONTEXT | Questions de clarification intelligentes |
| 63 | ORION_TASK | Initiatives et suggestions pertinentes |
| 64 | ORION_TASK | Gestion avancée de demandes multiples |

**Traçabilité à compléter :** le registre historique ne rattache pas encore explicitement chacune des 64 lignes à un ou plusieurs des 32 domaines. Le mapping doit être produit comme une table séparée, avec justification et revue, et non déduit automatiquement du seul nom du module. Les capacités qui se recouvrent doivent être regroupées sans supprimer leurs identifiants historiques.

## 6. Dix domaines spécialisés

Les dix identifiants de domaines spécialisés présents dans le code :
1. Intelligence juridique (`legal_intelligence`) — analyse structurelle indicative, jamais un avis juridique.
2. Agriculture et alimentation (`agriculture_food`).
3. Commerce et entrepreneuriat (`business_entrepreneurship`).
4. Sport et performance (`sport_performance`).
5. Risques et continuité (`risk_continuity`).
6. Connaissances collectives (`collective_knowledge`).
7. Ingénierie logicielle (`software_dev`).
8. Décision économique (`economic_decision`).
9. Équipements et matériel (`equipment_hardware`).
10. Énergie (`energy`).

Le runtime décrit des handlers déterministes présents, activation à la demande et retour d'état logique à `IDLE`. Il précise également que le code reste dans le bundle et que le déchargement physique n'est pas vérifié ; la revalidation des handlers n'a pas été réalisée dans la consolidation citée. Les domaines spécialisés ne sont pas les 32 domaines principaux.

## 7. Douze groupes transversaux et politique A/B/C

La classification de référence doit être conservée exactement :

| ID | Groupe | Classe | Politique |
|---:|---|---|---|
| 1 | Intelligence, mémoire et connaissances | A | Toujours disponible |
| 2 | Communication et interaction | A | Toujours disponible |
| 3 | Organisation et autonomie | A | Toujours disponible |
| 4 | Sécurité et gouvernance | A | Toujours disponible |
| 5 | Systèmes et maintenance | B | À la demande |
| 6 | Données et ressources | B | À la demande |
| 7 | Appareils et infrastructures | C | Chargé/suspendu |
| 8 | Recherche et documentation | C | Chargé/suspendu |
| 9 | Connaissances spécialisées et sciences | B | À la demande |
| 10 | Collaboration et relations | B | À la demande |
| 11 | Simulation et production avancée | C | Chargé/suspendu |
| 12 | Analyse et optimisation | B | À la demande |

Les protections CORE du groupe 4 restent toujours actives. Les groupes C restent suspendus par défaut ; les groupes liés aux capteurs ne peuvent être activés sans consentement explicite. Caméra et microphone sont OFF par défaut. La classification A/B/C ne doit pas être confondue avec les états du cycle de vie.

## 8. Onze regroupements fonctionnels

1. Connaissances et pédagogie.
2. Recherche documentaire et scientifique.
3. Sécurité, cybersécurité et risques.
4. Maintenance, infrastructure et équipements.
5. Ressources, économie, intelligence décisionnelle et énergie.
6. Communication, relations et collaboration.
7. Organisation et assistance quotidienne.
8. Santé, sport et alimentation.
9. Création, robotique et simulation.
10. Environnement, domotique et mobilité.
11. Autonomie et anticipation.

Les contrats et le mapping domaine → regroupement existent dans la branche d'architecture. Le document de consolidation qualifie les associations de dérivées des missions V1 et `PENDING_USER_REVIEW`. Elles doivent être validées, corrigées si nécessaire, puis figées. Un regroupement coordonne ; CORE reste seul arbitre.

## 9. Onze rôles internes

| Rôle | Autorité / portée |
|---|---|
| CORE | Autorité centrale unique, identité ORION et orchestration |
| Responsable de famille | Coordination des familles, sous CORE |
| Responsable de domaine | Propriété des contrats et missions du domaine |
| Groupe transversal | Service partagé, sans autorité CORE |
| Agent spécialisé | Exécution bornée d'une tâche déléguée |
| Moteur | Génération linguistique ou calcul déterministe |
| Outil | Opération technique précise |
| Adaptateur | Connexion bornée à une ressource externe ou locale |
| Gestionnaire | Mémoire, ressources, tâches, sécurité et continuité |
| Interface | Présentation fidèle et collecte des commandes |
| Superviseur | Contrôle et diagnostic sans accès indu au texte personnel |

La délégation ne transfère jamais l'autorité CORE, les permissions utilisateur ni la validation finale.

## 10. Gouvernance, risques et données

### 10.1 Niveaux de risque d'action

Le registre distingue huit niveaux : consultation, analyse, production, modification interne, accès aux données privées, opération appareil, communication externe, action sensible/irréversible.

- Consultation : pas de confirmation supplémentaire prévue.
- Analyse et production : audit de l'opération.
- Modification interne : journalisation et contrôle des effets.
- Accès aux données privées : consentement explicite.
- Opération sur appareil : consentement explicite et confirmation.
- Communication externe : consentement explicite et confirmation.
- Action sensible ou irréversible : consentement explicite, confirmation et audit.

Ces règles doivent être appliquées au CORE et à nouveau à la frontière de chaque capacité.

### 10.2 Sensibilité des données

Les six niveaux définis sont : publique, interne, personnelle, confidentielle, sensible, privée protégée. Le contrat doit préciser pour chacun chiffrement au repos, injection LLM, accès recherche externe, conservation, export, journalisation et effacement. Les données personnelles, confidentielles et privées ne doivent jamais être envoyées à la recherche externe par défaut.

### 10.3 Les six espaces mémoire

| Espace | Usage | Règle essentielle | État observé |
|---|---|---|---|
| Personnelle | Préférences et informations explicitement déclarées | Opt-in, provenance, chiffrement avant lecture/écriture sensible | Backend présent ; harmonisation partielle |
| Opérationnelle | Contexte de mission et décisions en cours | Isolée par mission, purgeable indépendamment | Backend présent |
| Expérientielle | Retours d'expérience validés | Pas d'injection LLM automatique ; provenance | Gestionnaire dédié présent |
| Connaissances | Documents et extraits sourcés | Provenance et sélection ; distincte de la mémoire personnelle | RAG / stockage local présents |
| Système | État technique et audit sans texte privé | Écriture CORE seulement, tampon borné | Buffer volatil |
| Coffre privé | Éléments hautement sensibles | Verrouillé par défaut, jamais injecté au LLM ni recherche externe | Verrou logique présent ; chiffrement persistant du backend non prouvé |

**Blocage mémoire V3/serveur :** l'audit du 25/12 indique que le service mémoire V3 n'est pas intégré au CORE serveur. Le miroir serveur contient un service plus ancien et les routes mémoire restent désactivées. Le contrat de consolidation signale des différences de garde-fous, un désaccord de structure de chemins DATA/repository, des dépendances cryptographiques optionnelles, le cycle de vie des clés et la compatibilité Kotlin/Python. Ne pas activer la mémoire serveur avant intégration du service V3 et de ses tests, résolution du mapping DATA, vérification du chiffrement complet et tests de consentement, migration, verrouillage, rotation, sauvegarde et restauration.

Un point supplémentaire à traiter dans la revue V3 : la lecture de données personnelles doit rester bloquée tant que le rapport de chiffrement ne prouve pas que les enregistrements et sources historiques concernés sont entièrement chiffrés. La compatibilité de migration avec d'anciens enregistrements en clair ne doit pas devenir une autorisation de les exposer.

## 11. Douze connexions architecturales

| Connexion | État du contrat | Périmètre vérifié | Travail restant |
|---|---|---|---|
| CORE → 8 familles | CONNECTED | Registre et vue d'ensemble | Raccorder missions aux domaines/services |
| CORE → 32 domaines + 10 spécialisés | DEGRADED | Handlers spécialisés et catalogue 32 | Routeur métier et exécuteurs vérifiables pour les 32 |
| CORE → 12 groupes | CONNECTED | Gestionnaire A/B/C | Dépendances explicites groupe/domaines |
| Domaines → groupes | PARTIAL | Invocation spécialisée active le groupe 9 | Groupes requis par domaine, pas un groupe fixe |
| Domaines → domaines | PARTIAL | Pipeline DAG spécialisé | Contrats DAG pour domaines principaux |
| Domaines → outils/recherche | PARTIAL | Outils déterministes, RAG et recherche conditionnelle | Contrats et preuves de disponibilité par domaine |
| Domaines → moteurs | PARTIAL | Thoth et Qwen facultatif | Politique moteur, fallback et preuve par invocation |
| Moteurs → adaptateurs | PARTIAL | Bridge loopback vers llama.cpp | Supervision, sélection réelle et statut détaillé modèle |
| Six mémoires → CORE | PARTIAL | Façade et routage personnel/opérationnel partiels | Unifier chemins historiques, chiffrement du coffre |
| Interface → CORE | CONNECTED | Shell et tableau d'architecture | Finition, interactions et commandes autorisées |
| Sécurité → opérations | PARTIAL | Contrats données, permissions, sauvegarde et capteurs | Application universelle sur chaque point d'entrée |
| Resource Guard → composants | PARTIAL | Évaluation ressources et suspension de groupes | Cycle de vie de tous les domaines, mémoires et adaptateurs |

## 12. Moteurs linguistiques et scientifiques

### 12.1 Qwen / llama.cpp

Le contrat observé indique :
- Web → bridge Termux : `127.0.0.1:8080`.
- Bridge → llama-server : `127.0.0.1:8081` par défaut.
- API OpenAI-compatible ; Bearer token pour le bridge ; endpoints de santé/statut/génération documentés.
- Le bridge sérialise les inférences et utilise un délai amont borné.
- Le bundle Web ne démarre pas llama-server et ne contient pas les modèles GGUF.
- Le modèle et le processus sont gérés par le runtime externe.
- Le CORE doit distinguer bridge joignable, serveur joignable, modèle chargé et génération réussie.
- Repli vers CORE et services déterministes si le moteur est indisponible.

Pour Android autonome, le moteur natif local et la bibliothèque de modèles existent dans le code candidat, mais aucun modèle n'est inclus par défaut dans l'APK ; import, sélection adaptative, mémoire, température et stabilité appareil restent à valider.

### 12.2 Calcul et sciences

Le dossier cible doit distinguer :
- calcul exact/déterministe et calcul symbolique ;
- statistiques et analyse de données ;
- physique, chimie, électronique et télécommunications ;
- optimisation, simulation et modélisation ;
- moteurs spécialisés locaux et backends numériques optionnels ;
- unités, dimensions, incertitudes, hypothèses et limites ;
- tests de référence, tolérances numériques, cas limites et reproductibilité.

Thoth ne doit pas être utilisé comme substitut à un calculateur déterministe lorsqu'un calcul exact ou vérifiable est disponible. Aucun résultat simulé ne doit être présenté comme une mesure réelle.

## 13. Recherche, connaissances, Kiwix et documents

### 13.1 Recherche

Le serveur expose une recherche Web bornée via fournisseur à origine fixe, normalisation et métadonnées de preuve/fraîcheur. Il ne récupère pas encore le contenu intégral des pages trouvées. La récupération de page, l'extraction, la vérification des sources et la synthèse CORE sont à spécifier puis intégrer.

### 13.2 Bibliothèque et Kiwix/ZIM

La cible couvre découverte OPDS/catalogue, vérification de licence et d'accès, estimation de taille, confirmation explicite des gros téléchargements, quotas, reprise, SHA-256, contrôle d'intégrité, extraction/indexation et lecture hors ligne. Les téléchargements doivent être limités aux sources autorisées, sans contournement d'accès. Le serveur candidat déclare Kiwix non connecté ; le code source catalogue/lecteur est préservé, mais il faut encore connecter l'acquisition et la recherche ZIM au CORE. L'APK actif ne possède pas de lecteur/index Kiwix raccordé.

### 13.3 Documents

Le serveur candidat intègre un endpoint authentifié de parsing en mémoire pour TXT, Markdown, CSV, JSON, HTML, DOCX et ODT ; PDF dépend de pypdf optionnel ; OCR désactivé ; limite d'entrée 12 MiB ; pas de persistance. La tête PR #86 `1069eed20b6f46f45566441abf161d73a01239a8` dispose d'un workflow serveur `pull_request` terminé avec succès (run `51858210242`) ; cela ne valide pas l'installation réelle Termux ou PC. L'APK possède des parseurs locaux PDF/Office/images/texte et OCR dans le code candidat. Export PDF/DOCX/XLSX, indexation durable, pièces jointes APK → serveur et parité des formats ne sont pas encore achevés.

## 14. Android, Termux et PC — cible de portabilité

### 14.1 Android APK autonome

L'APK doit pouvoir fonctionner sans Termux : CORE et fonctions locales nécessaires, stockage privé, moteur natif et modèle importable, tâches, mémoire chiffrée, documents, recherche disponible, permissions Android et repli local. Le serveur Termux/PC est un complément ou accélérateur, pas une dépendance obligatoire de l'application autonome.

Le candidat PR #85 ajoute un client loopback et un service Accessibility borné : lecture d'écran, clic sur libellé unique, saisie dans un champ éditable unique déjà focalisé, défilement, retour et lancement d'application. Les actions de saisie ne soumettent pas le formulaire. Les champs sensibles sont filtrés. Il ne s'agit pas d'une intégration complète des comptes WhatsApp, Messenger, Instagram ou Telegram. Les connexions de messagerie doivent privilégier les API officielles et les flux autorisés ; les permissions de chaque plateforme doivent être étudiées séparément. Validation physique sur l'appareil cible en attente. Au contrôle documentaire du 25/12, la tête PR #85 est `93e900a27f1def8af19e86681a8dc66317242f2b` ; aucun workflow `pull_request` n'a été retourné pour ce SHA. Le succès antérieur sur `337b998a7c141c332234514ba5e8d8bc82f2b0ff` ne valide donc pas la tête actuelle.

### 14.2 Termux

Termux fournit le runtime serveur, le bridge modèle, les scripts de cycle de vie, les widgets et les tests sur appareil. Le serveur candidat prévoit un hook Termux:Boot opt-in, arrêt protégé, marqueurs de propriété et wake lock optionnel. Cela ne prouve pas la stabilité Android en arrière-plan : tests de redémarrage, arrêt forcé, écran éteint, pression mémoire, batterie et récupération restent nécessaires.

### 14.3 PC

Cible initiale : Linux x86_64. Le CORE et la logique métier restent indépendants de la plateforme ; les chemins, processus, métriques, verrous, modèles, OCR et notifications passent par des adaptateurs. Les répertoires sont configurables. Linux ARM64 nécessite validation de dépendances/roues natives. Windows n'est pas inclus dans le premier profil de support sans adaptation des primitives POSIX et tests dédiés.

### 14.4 Dépendances et chaîne d'approvisionnement

Le registre existant n'est pas un lockfile ni un SBOM. Il signale notamment `cryptography` pour mémoire/synchronisation, `libzim` optionnel, des usages POSIX `fcntl`, et les stacks React/Vite, Kotlin/JVM et Android. Restent à produire : fermeture complète des imports dynamiques, dépendances verrouillées avec hashes, matrices de roues Termux ARM64/Linux x86_64/Linux ARM64, installation propre, tests des dépendances optionnelles, SBOM et licences.

## 15. Capacités encore non connectées ou incomplètes — état serveur candidat

La matrice de la PR #86 indique explicitement :
- recherche Web bornée : intégrée ; récupération des pages complètes : non connectée ;
- parsing documentaire borné : intégré comme candidat serveur ; export : non connecté ;
- mémoire privée chiffrée : non connectée ;
- conversations durables : non connectées ;
- recherche/lecture Kiwix et acquisition ZIM : non connectées au serveur ;
- moteurs scientifiques/numériques avancés : non connectés ;
- agents et skills : non connectés au serveur CORE ;
- automatisation Termux : non connectée ; aucune API shell arbitraire ne doit être ajoutée ;
- voix : non connectée au serveur ; micro OFF jusqu'à activation explicite ;
- fédération/synchronisation : non connectées au serveur ;
- vision/OCR : non connectées au serveur ;
- automatisation UI Android : APK-local candidate, pas une capacité serveur ;
- intégrations sociales dédiées : non connectées.
Ces statuts concernent le serveur candidat et ne signifient pas automatiquement que le code source n'existe nulle part dans le dépôt.

## 16. Contrat standard obligatoire pour chaque capacité

Chaque ligne du registre maître final doit contenir au minimum :

| Champ | Exigence |
|---|---|
| ID stable | Identifiant immuable et provenance de l'identifiant historique |
| Domaine/famille | Liens explicites vers les 32 domaines et 8 familles |
| Description | Objectif, périmètre inclus et exclusions |
| Propriétaire | CORE, responsable de domaine et service responsable |
| Source | Fichiers, modules, branches et commits exacts |
| État réel | Spécifié / présent non testé / construit testé / connecté / validé / validé appareil |
| Plateforme | APK autonome, Termux, Linux PC, Web client, service distant |
| Entrées/sorties | Schémas, types, taille, formats, unités et erreurs |
| Dépendances | Modules, bibliothèques, modèle, réseau, capteurs et services externes |
| Permissions | Niveau de risque, consentement, confirmation et autorisation système |
| Données | Sensibilité, mémoire, chiffrement, conservation, provenance, export/effacement |
| Routage | Point d'entrée CORE, politique d'admission et fallback |
| Ressources | CPU/RAM/stockage/batterie, quotas, timeout, taille, profondeur |
| Scénarios | Cas nominal, limites, erreur, refus, annulation, reprise et indisponibilité |
| Tests | Unitaires, contrats, intégration, sécurité, récupération et plateforme |
| Preuves | Résultats exacts, commit testé, workflow ou appareil, date et limites |
| Risques ouverts | Défauts connus, hypothèses, dépendances externes et décision attendue |

### États de maturité canoniques à utiliser

- `SPECIFIED` : exigences et contrats définis.
- `SOURCE_PRESENT_UNVERIFIED` : code présent, non audité/testé dans le contexte cible.
- `IMPLEMENTED_TESTED` : implémentation et tests exécutés avec preuves.
- `CORE_CONNECTED` : chemin réel appelé par CORE et permissions vérifiées.
- `PLATFORM_VALIDATED` : tests sur la plateforme cible, commit exact identifié.
- `BLOCKED` : dépendance, sécurité, décision ou preuve manquante.
- `NOT_IN_SCOPE` : explicitement exclu avec justification.

Ne pas confondre ces états avec les états de cycle de vie `DISPONIBLE`, `PRET`, `ACTIF`, etc.

## 17. Scénarios d'acceptation transversaux

Chaque capacité doit passer, selon sa nature, les scénarios applicables suivants :
1. Entrée nominale et résultat conforme.
2. Entrée malformée, trop grande ou de type inattendu.
3. Permission absente et consentement révoqué.
4. Donnée personnelle/confidentielle non autorisée.
5. Moteur, service, réseau ou dépendance indisponible.
6. Timeout, surcharge, annulation et troisième demande concurrente.
7. Résultat incomplet, contradiction, source périmée ou absence de preuve.
8. Échec partiel, redémarrage et reprise sans duplication.
9. Tentative de contournement par document, prompt, plugin ou sortie d'agent non fiable.
10. Journalisation minimale sans fuite de contenu privé ou secret.
11. Cohérence des états affichés dans l'interface.
12. Comparaison du comportement APK autonome / Termux / PC lorsqu'une parité est exigée.

Les tests doivent vérifier les refus autant que les succès. Un refus correct est un résultat attendu, pas un échec du système.

## 18. Ordre de clôture des phases documentaires

| Lot | Livrable | Condition de clôture |
|---|---|---|
| 1 — Référentiel canonique | Inventaire des sources, versions et contradictions | Toutes les sources maîtresses identifiées et les divergences consignées |
| 2 — Traçabilité exhaustive | Matrice et contrats JSON 64→32 créés ; revue métier et liens code/preuves à compléter | Chaque ligne est revue, justifiée, reliée aux modules et possède un statut d'audit fondé sur des preuves |
| 3 — Contrats techniques | 32 contrats de domaine extraits et 64 contrats spécifiques (entrées, sorties, garde-fous, vérification) rédigés ; revue et schémas d'API/erreurs/budgets à finaliser | Tous les contrats sont relus, arbitrés et cohérents avec les interfaces et politiques réelles |
| 4 — Parité plateforme | Matrice 32 domaines × 4 environnements ; couverture provisoire héritée dans les 64 contrats | Chaque capacité indique où elle doit fonctionner, son repli, ses permissions et les preuves par environnement, après validation du mapping |
| 5 — Validation papier | 96 scénarios proposés ; 32 suites isolées identifiées et 77 déclarations de tests statiques ; aucun test E2E CORE ni test direct des 64 IDs historiques identifié | Aucun domaine/capacité sans scénario, contrôle négatif, test automatisé associé ou lacune explicitement suivie |
| 6 — Gel documentaire | Dossier maître, registre JSON, décisions ouvertes | Contradictions résolues ou explicitement arbitrées ; couverture 100 % du périmètre gelé |

## 19. Décisions et questions ouvertes à arbitrer avant le gel

1. Confirmer que les 32 domaines V1 conçus le 22/12 constituent bien le catalogue officiel V10 ou corriger leurs intitulés/missions.
2. Valider le mapping des 11 regroupements aux domaines ; il est dérivé et non confirmé.
3. Revoir et valider le mapping provisoire des 64 capacités historiques vers les 32 domaines. Le registre source ne fournit aucun mapping ; la proposition actuelle relie les 64 capacités à 11 domaines. Les 21 autres domaines relèvent du périmètre produit V10 et ne sont pas représentés dans ce registre historique.
4. Décider le contrat DATA unique entre `DataLayout` serveur et `PortableMemoryRepository` sans déplacement ou écrasement implicite.
5. Valider le cycle de vie des clés pour Termux, Android Keystore et PC ; distinguer matériel sécurisé, trousseau logiciel et phrase secrète.
6. Définir le niveau de parité exigé entre APK autonome, Termux et PC pour chaque capacité.
7. Sélectionner les fournisseurs/API autorisés pour transports collectifs, recherche Web complète et intégrations externes.
8. Définir les opérations Android autorisées, leurs confirmations, et les limites imposées par les API officielles des applications tierces.
9. Confirmer le périmètre initial de support PC : Linux x86_64 en premier ; autres plateformes après preuve.
10. Définir les limites de ressources par profil et les règles de dégradation contrôlée.
11. Arbitrer la portée de `ORION_LEARNING` : adaptation limitée à la session par défaut, ou apprentissage durable explicitement activé et révocable ; aucun module dédié n'a été identifié dans le périmètre inspecté.
12. Valider le verrou de confidentialité mémoire : aucune lecture personnelle/conversationnelle tant que l'état de migration/chiffrement n'est pas confirmé complet ; décider si le gate porte sur tous les domaines mémoire ou sur les espaces personnels et conversationnels.

Aucune question ouverte ne doit être masquée par un statut positif.

## 20. Critère final « 100 % prêt sur papier »

Le dossier ne pourra être déclaré complet que si :
- les 8 familles, 32 domaines, 64 capacités historiques, 10 spécialisations, 12 groupes, 11 regroupements, 11 rôles, 6 mémoires, 12 connexions et 14 états sont inventoriés ;
- chaque capacité est reliée à un domaine ou explicitement marquée « mapping à arbitrer » ;
- chaque domaine et capacité possède un propriétaire CORE, des interfaces, dépendances, permissions, politique de données, risques, scénarios et critères d'acceptation ;
- les différences APK/Termux/PC/Web sont explicites ;
- les états implémentés, connectés, testés et validés sont soutenus par des preuves exactes ;
- les contradictions sont résolues ou conservées comme décisions bloquantes ;
- aucun service non implémenté n'est présenté comme existant ;
- le périmètre est gelé avec une liste explicite des exclusions.

**Conclusion actuelle :** le résultat 100 % sur papier n'est pas encore atteint. Le premier lot de contrats détaillés, la couverture par plateforme, les scénarios et la matrice de preuves sont désormais créés. Restent la revue métier/utilisateur des rattachements 64→32 et des missions, la preuve de correspondance directe entre capacités historiques et handlers, les contrats mémoire/DATA, les décisions de parité et les tests d'intégration à spécifier. Huit livrables sont regroupés dans cette branche : dossier maître, matrice 64→32, contrats JSON détaillés des 64 capacités, contrats JSON des 32 domaines, couverture 32 domaines × 4 environnements, scénarios d'acceptation 32+64, matrice des sources/tests et registre de 17 décisions de périmètre/architecture. Le présent document constitue une base d'audit évolutive, pas une déclaration de clôture.

---

## 21. Vérifications documentaires effectuées dans cette branche

- Dossier maître : 32 lignes de domaines retrouvées et vérifiées dans le tableau d'inventaire.
- Matrice de traçabilité : 64 lignes historiques présentes (50 P1 + 14 P2), toutes conservées au statut source `audit_pending`.
- Registre historique d'origine : les 64 entrées ont initialement des tableaux `evidence` et `tests` vides. Le JSON de contrats leur ajoute des chemins candidats de modules et de tests, mais les marque explicitement comme références de recherche et non comme preuves directes ; aucun des 64 IDs n'a encore de test historique dédié identifié.
- Contrats JSON 64 : 64 entrées uniques, 50 P1 + 14 P2, 64/64 rattachées provisoirement à au moins un domaine, avec entrées, sorties, garde-fous, vérification, politiques héritées et couverture plateforme provisoire ; la proposition ne couvre que 11 des 32 domaines (les 21 autres ne sont pas représentés dans le registre historique 64) ; références candidates séparées des preuves directes ; 0 test individuel historique identifié ; les 64 contrats restent en revue.
- Contrats JSON 32 : 32 entrées uniques ; les 11 champs du catalogue sont présents dans chaque fiche ; couverture plateforme présente dans 32/32 ; 32/32 ont une factory et une suite de tests isolés associées ; 77 déclarations de tests au total ; 8 domaines nécessitent des adaptateurs hôte ; 0 domaine E2E CORE testé identifié.
- Couverture plateforme : 32 lignes, une par domaine, sur Android APK, Termux/serveur, Linux PC et Web/PWA ; les 64 contrats héritent de la couverture des domaines proposés, explicitement marquée provisoire.
- Provenance code/tests : 45 chemins uniques de sources et de tests candidats vérifiés présents sur les révisions épinglées ; aucun chemin candidat absent. Les fichiers candidats ne sont pas des preuves que chaque capacité historique est directement testée.
- Décisions : 17 arbitrages structurés dans `ORION_V10_DECISION_REGISTER_2026-12-25.md`, avec propositions recommandées, responsables et état d'approbation ; aucun arbitrage utilisateur n'est présumé.
- Contrat d'exécution : enveloppe CORE existante documentée et champs manquants explicités (request ID, portée mémoire, grant, deadline, budget, idempotence, sortie versionnée).
- Ressources : seuils Qwen Termux, profils hôte serveur et politique de sélection Android recensés ; sonde Android réelle non raccordée et stabilité physique non prouvée.
- Mémoire V3 : risque de lecture des enregistrements legacy en clair avant migration complète documenté ; activation mémoire serveur interdite tant que le verrou fail-closed n'est pas traité.
- Scénarios d'acceptation : 32 scénarios de domaines et 64 scénarios de capacités, avec contrôles négatifs proposés ; aucun test n'est déclaré exécuté par ces documents.
- Catalogue source : les 32 identifiants `main-domain-01` à `main-domain-32` sont uniques ; répartition vérifiée de quatre domaines par famille ; les 11 champs de contrat (nom, mission, responsabilités, capacités, entrées, sorties, dépendances, permissions, actions interdites, activation, politique mémoire) sont présents pour chaque domaine. Les contrats runtime demeurent `ROUTE_PREPARED` et `PENDING_USER_REVIEW`.
- Référentiels transversaux : 12 groupes A/B/C, 10 identifiants spécialisés, 11 rôles, 6 espaces mémoire et 12 connexions sont présents dans les sources inspectées. La définition des registres n'établit pas à elle seule leur raccordement opérationnel.
- Domaine runtime : `OrionCore.ts` importe et assemble les factories de handlers pour les 32 domaines ; 17 fichiers de handlers et 17 suites de tests associées ont été retrouvés, avec 77 déclarations `it(...)`. Ces suites testent les handlers isolément. Aucun test inspecté n'appelle `executeMainDomainCapability()` ni `getMainDomainExecutorCoverage()` ; la chaîne CORE → autorisation → exécuteur → handler → audit reste à couvrir en E2E.
- Adaptateurs hôte : l'état de préparation est explicitement dépendant d'adaptateurs injectés pour les domaines 07, 15, 18, 19, 20, 26, 27 et 32. Les domaines concernés ne doivent pas être annoncés prêts sans leur adaptateur.
- Distinction des registres : `OrionMainDomainRegistry.getSnapshot()` retourne `executableDomains: 0` et `NOT_VALIDATED` pour son registre de fiches historiques. Le helper générique `getOrionMainDomainExecutorCoverage()` retourne des compteurs statiques nuls ; l'instance `OrionCore` calcule séparément les compteurs dynamiques de handlers. Ne pas confondre ces indicateurs.
- État PR #86 : workflow serveur de la tête actuelle terminé avec succès ; l'installation physique reste à valider.
- État PR #85 : aucun workflow n'a été retrouvé pour la tête actuelle au moment de la consultation ; un ancien succès sur un commit antérieur ne valide pas cette tête.

Ces vérifications sont des contrôles de structure documentaire et des lectures de métadonnées GitHub. Elles ne remplacent pas les tests d'exécution, la revue de code exhaustive ou les validations appareil/PC.

## 22. Registre des huit risques d'intégration à fermer

Les risques ci-dessous proviennent de l'inspection statique du candidat serveur. Ils décrivent des risques d'intégration, pas des défauts intrinsèques prouvés des sources d'origine.

| ID | Risque | Disposition documentaire / technique requise |
|---|---|---|
| R1 | Plusieurs autorités CORE/router Python, Kotlin et TypeScript | Définir un CORE canonique par runtime et des contrats d'adaptateur explicites ; les variantes clientes ne deviennent pas autorités concurrentes. |
| R2 | Ancien CORE Python avec deux coordinateurs séparés (modèle/opérations) | Unifier l'admission top-level à un seul active + un waiting dans le runtime canonique ; conserver la source miroir inchangée et ajouter des tests de concurrence. |
| R3 | Passerelle modèle injectée, non fournie automatiquement par CORE | Définir adapter, santé/readiness, annulation, sélection selon ressources et repli ; distinguer CORE construit de modèle prêt. |
| R4 | Orchestration spécialisée Kotlin exige exécuteur, autorisation et stockage durable injectés | Fournir ces trois services, définir atomicité des claims, enqueue, annulation et reprise après crash. |
| R5 | Dépendances de plateforme mélangées au domaine portable (fcntl, Android SDK, ML Kit, WorkManager) | Isoler les opérations hôte ; ne pas importer les dépendances Android dans le serveur ; valider les profils Linux/Termux. |
| R6 | Console Web Termux historique différente d'une API versionnée | Maintenir l'API serveur versionnée comme contrat client ; ne pas exposer les surfaces de contrôle historiques comme API universelle. |
| R7 | Routage scientifique sans service déterministe | Connecter Thoth et les services numériques par contrats explicites ; refuser ou signaler l'indisponibilité plutôt que substituer une réponse de modèle à un calcul. |
| R8 | Portabilité des dépendances et primitives non prouvée | Fermer l'audit imports dynamiques, locks, wheels, SBOM, licences et gestion de clés ; Termux ARM64 et Linux x86_64 d'abord. |

Chaque risque doit être associé à un propriétaire, une étape d'intégration, un test de non-régression et une preuve de clôture. Les sources préservées ne doivent pas être modifiées silencieusement ; les corrections passent par un adaptateur ou un espace de travail serveur avec provenance.

## 23. Verrou de confidentialité supplémentaire — mémoire V3

Inspection de `fix/v3-memory-contract-20261225` (service V3, chiffrement et tests) :

- `OrionMemoryEncryption.decrypt_record()` déchiffre les enregistrements portant l'enveloppe ORION, mais retourne volontairement les octets d'un ancien enregistrement en clair. Ce comportement permet une migration redémarrable où des fichiers chiffrés et non chiffrés coexistent.
- `OrionMemoryService.search_context()` autorise les domaines personnels si `personal_memory_enabled` et `memory_cipher is not None`. Il ne vérifie pas le résultat `encryption_report(...)["fully_encrypted"]`.
- `recent_conversations()` applique également opt-in + présence du cipher, mais ne vérifie pas l'état de migration.
- Le rapport `encryption_report()` sait pourtant détecter les enregistrements en clair, invalides et les anciennes sources `data/memory.json`, `data/history.json` et `data/knowledge/orion_knowledge.db`.

**Risque à fermer avant toute activation :** avec un cipher déverrouillé et un opt-in actif, un dépôt encore mixte peut potentiellement exposer des enregistrements personnels historiques par les chemins de lecture, car le déchiffreur accepte le format historique en clair. Ce constat est une faiblesse de barrière dans le candidat source, pas la preuve d'une exposition sur un appareil déployé.

**Contrat requis :**
1. Introduire une propriété de disponibilité privée calculée après inspection d'intégrité/migration ; elle doit rester fausse tant que les domaines personnels/conversationnels ou les sources legacy personnelles ne sont pas complètement migrés.
2. Faire dépendre `search_context()` et `recent_conversations()` de cette propriété, avec refus fail-closed.
3. Conserver la compatibilité de migration dans le déchiffreur, mais ne jamais la confondre avec l'autorisation de lecture utilisateur.
4. Définir si la condition porte sur tout le dépôt ou seulement sur les domaines personnels/conversationnels et leurs sources legacy ; la décision doit être explicite et testée.
5. Ajouter des tests avec dépôt mixte (personnel en clair + chiffré), conversations historiques en clair, source legacy présente, archive invalide et migration terminée. Avant migration : aucune donnée personnelle retournée. Après migration complète et rapport valide : lecture autorisée selon opt-in.
6. Vérifier aussi les écritures : une migration incomplète ne doit pas permettre à un autre adaptateur ou chemin d'accès de contourner la barrière de lecture.

Ne pas activer le service mémoire dans le serveur tant que ce verrou, le contrat DATA, la gestion de clés et l'interopérabilité Kotlin/Python ne sont pas validés.

## 24. Contrat commun d'exécution CORE — interface à figer

L'inspection de `src/core/OrionMainDomainExecutors.ts` donne déjà un contrat de base :
- contexte actuel : `taskId`, `requestedBy: 'core'`, `signal?`, `metadata?` ;
- entrée handler : objet de données en lecture seule ;
- autorisation : fonction CORE recevant domaine, capacité, entrée et contexte ;
- résultat : `domainId`, `domainName`, `capability`, `ok`, `status`, `output?`, `summary`, `warnings`, `startedAtMillis`, `completedAtMillis` ;
- statuts d'échec : `CAPABILITY_UNAVAILABLE`, `PERMISSION_DENIED`, `INVALID_INPUT`, `EXECUTION_FAILED`, `ABORTED`.

Le contrat actuel constitue une bonne base mais reste volontairement générique : `input` et `output` sont typés `unknown`/objet générique ; le contexte ne déclare pas explicitement d'identifiant de requête, de portée mémoire, de grant de permission, de deadline ou de budget de ressources.

### Enveloppe cible à standardiser

**Requête**
- `request_id` et `task_id` uniques ;
- `domain_id` et `capability_id` issus du registre ;
- `input_schema_version` et objet d'entrée validé ;
- `context_scope` explicite (courant, session, personnel, connaissance, privé) ;
- `permission_grant` produit par CORE, avec provenance et durée ;
- `deadline_at`, `timeout_policy`, `resource_budget` et signal d'annulation ;
- `idempotency_key` pour toute opération qui peut écrire ou produire un effet.

**Réponse**
- identifiants de requête/tâche/domaine/capacité ;
- statut d'exécution et statut de validation CORE séparés ;
- sortie structurée et versionnée, résumé, avertissements et erreurs typées ;
- preuves/provenance, horodatages et mesure de ressources ;
- effets effectués, refusés ou annulés ;
- indicateur de persistance et politique de rétention appliquée.

### Règles d'implémentation

1. Les schémas d'entrée/sortie sont propres à chaque capacité et validés avant exécution.
2. Le handler ne peut pas élargir `context_scope`, créer un grant ou modifier la politique.
3. Les permissions sont contrôlées par CORE puis revalidées à la frontière du service sensible.
4. Les délais et budgets sont appliqués par le runtime hôte ; l'expiration entraîne annulation et état non validé.
5. Les opérations d'écriture sont idempotentes ou disposent d'une stratégie de reprise/compensation.
6. Le résultat `EXECUTED` ne signifie pas `CORE_VALIDATED` ; seule la validation finale CORE peut autoriser la restitution comme résultat final.
7. Le journal d'audit conserve les métadonnées nécessaires, sans copier le contenu personnel ou les secrets.

**État :** contrat cible proposé à partir des interfaces existantes ; les champs absents et les schémas spécifiques doivent être arbitrés avant gel documentaire.

## 25. Contrat ressources et sélection des modèles

### Termux / Qwen adaptatif

Le gestionnaire source `orion_adaptive_qwen.py` définit deux profils :
- primaire 1.5B : contexte 1 024, 2 threads ;
- secours 0.5B : contexte 2 048, 3 threads ;
- sélection initiale du primaire à partir de 1 536 Mio de RAM disponible ;
- rétrogradation si le modèle primaire est actif et la RAM disponible passe sous 900 Mio ;
- remontée vers le primaire à partir de 1 792 Mio ;
- un seul modèle chargé à la fois ; repli après échec de démarrage ou d'inférence, avec récupération bornée.

Les seuils 900/1 536/1 792 Mio forment une hystérésis. Ils sont des paramètres de ce gestionnaire Termux, pas des seuils universels à imposer à tous les appareils.

### Serveur portable Linux / Termux

`HostResourceMonitor` effectue une mesure hôte en lecture seule et classe le profil :
- `minimal` : moins de 768 Mio disponibles ou moins de 2 cœurs CPU ;
- `constrained` : moins de 1 536 Mio disponibles ou moins de 4 cœurs ;
- `balanced` : moins de 4 096 Mio disponibles ou moins de 6 cœurs ;
- `high_capacity` : au-dessus de ces seuils ;
- `unknown` si la mémoire ne peut pas être mesurée.

La sonde donne une capacité grossière ; chaque adaptateur doit encore imposer ses propres limites avant allocation. Elle ne modifie pas les paramètres système.

### Android APK autonome

Le contrat `OrionRuntimeProfile` sait représenter RAM disponible/totale, stockage libre, cœurs CPU, ABI, batterie, état thermique et réseau. `OrionModelSelectionPolicy` filtre les modèles incompatibles et favorise les candidats locaux/préférés ; si le profil est inconnu, elle conserve l'ordre configuré au lieu d'inventer des mesures.

Limites constatées :
- la politique de sélection existe, mais la sonde Android réelle n'est pas raccordée dans l'audit de référence ;
- `NativeLlamaEngine` expose le chargement d'un modèle par chemin, contexte et nombre de threads ; le code natif seul ne garantit pas un choix sûr du modèle ;
- aucun GGUF n'est fourni automatiquement dans l'APK candidat ; un modèle compatible doit être importé ;
- les contraintes de chauffe, batterie, durée d'inférence, stockage libre, mémoire native et arrêt propre doivent être testées sur l'appareil cible.

### Décisions encore nécessaires

1. Définir des profils de capacité cibles (Android bas/moyen/haut, Termux contraint, Linux PC) sans confondre mesures observées et garanties.
2. Associer à chaque moteur un coût mémoire/CPU, un budget d'entrée/sortie, une durée maximale et un comportement de dégradation.
3. Définir les seuils d'arrêt sûr pour batterie/thermique et l'état inconnu.
4. Maintenir un seul modèle local lourd actif ; les calculs déterministes et lectures bornées restent soumis à leurs propres limites.
5. Ajouter des tests de pression mémoire, stockage faible, modèle absent/corrompu, changement de profil, interruption et reprise.

Les valeurs et politiques ci-dessus sont des références existantes, pas une preuve de stabilité physique ni une validation de performances.

## 26. Contrat de transport du serveur V2 / PR #86

Référence : `ORION_SERVER/workspace/api/http.py`, `server/config.py`, `server/app.py`, `core/orchestrator.py`.

### Transport et authentification
- écoute loopback uniquement : `127.0.0.1`, port par défaut `8004` ;
- protocol handshake : `orion.server.v1` ;
- clients déclarés : `android-apk`, `web`, `termux-local` ;
- authentification Bearer par jeton local, comparaison constante ; le pont Android peut aussi utiliser le challenge/jeton HMAC existant ;
- jeton API conservé sous `ORION_HOME/secrets/api.token`, permissions privées sur POSIX ;
- délai de lecture de requête : 15 secondes ; maximum 4 workers HTTP ;
- `/health`, challenge et assets statiques ont des traitements distincts ; les routes API métier requièrent authentification.

### Routes présentes dans le candidat

| Méthode | Route | Auth | Contrat / limite |
|---|---|---|---|
| GET | `/health` | Non | État de santé minimal |
| GET | `/v1/auth/challenge?nonce=...` | Challenge | Un nonce unique, query bornée |
| GET | `/v1/handshake` | Oui | Version protocole, clients, routes |
| GET | `/v1/status` | Oui | État CORE et ordonnanceur |
| GET | `/v1/resources` | Oui | Profil hôte en lecture seule |
| GET | `/v1/capabilities` | Oui | Manifeste avec état des capacités |
| POST | `/v1/tasks` | Oui | `input` requis, `context` optionnel ; corps max 16 Kio |
| POST | `/v1/documents/parse` | Oui | `file_name`, `data_base64`, `mime_type` optionnel ; fichier décodé max 12 Mio ; parsing en mémoire |

### Contrôles et erreurs
- maximum 4 workers HTTP ; CORE admet une tâche active et une attente ;
- troisième demande : `429 CORE_QUEUE_FULL` ; attente expirée : `503 CORE_QUEUE_TIMEOUT` ;
- corps trop grand : `413` ; JSON/entrée invalide : `400` ; contenu non JSON : `415` ;
- méthodes PUT/PATCH/DELETE/OPTIONS refusées ; pas de route shell, de chemin de fichier arbitraire, de contrôle UI distant ou de proxy générique ;
- le parsing documentaire ne persiste pas le contenu et OCR est désactivé dans le candidat serveur ;
- les capacités non raccordées sont refusées explicitement par CORE, sans être remplacées silencieusement par une génération linguistique.

### Limite fonctionnelle réelle

Le CORE serveur V2 classe actuellement un ensemble borné de routes : calculatrice déterministe, statut de bibliothèque, recherche Web bornée, génération linguistique si modèle disponible et refus explicite de domaines non connectés. Il ne constitue pas encore le runtime complet des 32 domaines ni des 64 capacités historiques. La présence de `/v1/tasks` ne signifie donc pas que toutes les capacités produit sont disponibles.

## Sources de référence examinées

- `src/core/OrionMainDomainCatalog.ts` — branche `feat/orion-32-main-domains-v1-20261222`, commit `b6720687435b3bc8471b10eacf4c411b523748f0`.
- `docs/coordination/ORION_CAPABILITY_REGISTER_64.json` — même branche ; source `evidence` et `tests` initialement vides.
- `src/core/OrionArchitectureRegistry.ts`, `OrionArchitectureContracts.ts`, `OrionArchitectureRuntime.ts`, `OrionSpecializedDomains.ts`, `OrionTransversalGroups.ts`, `OrionMemorySpaces.ts`, `OrionCore.ts`, `OrionMasterAgent.ts` et les 17 factories/tests de domaines — branche `feat/orion-architecture-contracts-20261222`, commit `c39aea36f396a5500493dc8eb5836334673f94c5`.
- `docs/architecture/ORION_MASTER_ARCHITECTURE_IMPLEMENTATION.md`, `ORION_DOMAIN_RUNTIME_ADAPTERS.md`, `ORION_RUNTIME_ARCHITECTURE_CONSOLIDATION.md` — branche d'architecture.
- `ORION_SERVER/CAPABILITY_INTEGRATION_MATRIX.md`, `ARCHITECTURE.md`, `CORE_DECISION.md`, `DEPENDENCIES.md`, `INTEGRATION_PLAN.md`, `INTEGRATION_RISKS.md`, `MODULE_MAP.md`, `PORTABILITY.md`, `SECURITY.md`, `VALIDATION.md`, `SOURCE_INDEX.md`, `workspace/api/http.py`, `workspace/api/auth.py`, `workspace/core/orchestrator.py`, `workspace/core/coordinator.py`, `workspace/server/config.py` — candidat serveur PR #86.
- `termux-runtime/orion_memory_service.py`, `orion_memory_crypto.py` et tests — branche `fix/v3-memory-contract-20261225`, commit `db6ec28fed36dbd661c44f57f1667baf1ef69bcf`.
- `ORION_SERVER/audits/ORION_V10_MEMORY_CONSOLIDATION_AUDIT_2026-12-25.md` et `ORION_V10_MEMORY_INTEGRATION_CONTRACT_2026-12-25.md` — branches d'audit mémoire.
- `ORION_SERVER/audits/ORION_V10_CAPABILITY_TRACEABILITY_64_TO_32_2026-12-25.md` — proposition de rattachement des 64 capacités historiques aux 32 domaines.
- `ORION_SERVER/audits/ORION_V10_CAPABILITY_CONTRACTS_64_2026-12-25.json` — contrats structurés proposés pour les 64 capacités (entrées/sorties, dépendances, permissions, références candidates et statut non vérifié).
- `ORION_SERVER/audits/ORION_V10_DOMAIN_CONTRACTS_32_2026-12-25.json` — fiches structurées des 32 domaines, extraites du catalogue source, avec handlers/tests candidats et statut `SPECIFICATION_ONLY`.
- `ORION_SERVER/audits/ORION_V10_PLATFORM_COVERAGE_MATRIX_2026-12-25.md` — couverture documentaire initiale des 32 domaines sur APK, Termux, Linux PC et Web/PWA.
- `ORION_SERVER/audits/ORION_V10_ACCEPTANCE_SCENARIOS_32_64_2026-12-25.md` — scénarios nominaux et contrôles négatifs proposés pour les 32 domaines et 64 capacités.
- `ORION_SERVER/audits/ORION_V10_SOURCE_EVIDENCE_MATRIX_32_64_2026-12-25.md` — correspondance des 32 domaines aux fichiers handlers/tests et état de la preuve pour les 64 capacités.
- `ORION_SERVER/audits/ORION_V10_DECISION_REGISTER_2026-12-25.md` — registre de 29 arbitrages d'architecture, de confidentialité, de plateformes et de périmètre.
- `ORION_SERVER/source/termux-runtime/orion_adaptive_qwen.py` et tests, `ORION_SERVER/workspace/adapters/resource_monitor.py` et tests, `android-app/.../OrionRuntimeProfile.kt`, `OrionModelSelectionPolicyTest.kt`, `NativeLlamaEngine.kt`, `TermuxQwenModelGateway.kt` — ressources et sélection des modèles sur le candidat serveur.

**Limite de preuve :** ce dossier consolide les sources documentaires et les inspections statiques référencées. Il ne prétend pas avoir exécuté les tests de tous ces modules ni validé l'appareil ou le PC.

## 29. Référentiel complémentaire — 50 capacités cognitives

La liste de 50 capacités de référence fournie le 26/12/2026 est conservée comme socle cognitif obligatoire, distinct des 32 domaines produit et des 64 capacités historiques. L'audit détaillé est publié dans :

- `ORION_SERVER/audits/ORION_V10_CHATGPT_50_CAPABILITIES_AUDIT_2026-12-26.md`

Le constat reste prudent : plusieurs handlers linguistiques et de raisonnement sont présents comme candidats partiels, mais aucune des 50 capacités n'est certifiée de bout en bout dans le périmètre de preuves inspecté. Les 50 exigences nécessitent des tests dédiés, des tests transversaux de contexte et un parcours CORE end-to-end. Les capacités de mémoire personnelle/conversationnelle restent bloquées jusqu'à validation du garde-fou de migration et d'intégrité. Aucun statut opérationnel global n'est attribué.

## 30. Audit du contexte, de la mémoire et de l'orchestration

Le contrôle détaillé est consigné dans `ORION_SERVER/audits/ORION_V10_CONTEXT_MEMORY_ORCHESTRATION_AUDIT_2026-12-26.md`. Le pipeline conversationnel CORE récupère réellement les tours précédents, borne le contexte, recherche mémoire et connaissances, puis transmet ces éléments au moteur. Les six espaces mémoire et leurs politiques sont définis. L'orchestration DAG et la limite de ressources 1 tâche lourde active + 1 en attente sont également présentes.

Le statut reste PARTIEL. La branche `repair/orion-v10-memory-consent-hardening-20261226` corrige le routage mémoire CORE, bloque le repli non cloisonné, impose un vérificateur d'intégrité de migration (absent par défaut), et désactive l'export/restauration du coffre tant que le chiffrement authentifié n'est pas raccordé. `memoryAccessRoutedByCore` est désormais vrai dans ce candidat, mais la connexion `memory-to-core` reste `DEGRADE` tant que chiffrement au repos, migration et récupération chiffrée ne sont pas prouvés. Le contrat de contexte des agents spécialisés reste incomplet. Les tests ajoutés ne sont pas exécutés ; aucune certification E2E, validation Android physique ou PC n'est revendiquée.

## 31. Audit du contrat Android APK ↔ serveur CORE

Le contrôle des PR #85 et #86 est documenté dans `ORION_SERVER/audits/ORION_V10_ANDROID_SERVER_CONTRACT_AUDIT_2026-12-26.md`. Les deux PR sont encore ouvertes et en brouillon aux révisions vérifiées. PR #85 fournit un gateway Android loopback authentifié et un transport de contexte/document borné ; PR #86 fournit un CORE serveur initial, une file 1+1, une recherche Web bornée, calcul simple et parsing documentaire en mémoire. Le serveur n'implémente pas le socle complet des 50 capacités.

Gaps à traiter : classification encore fondée sur règles/préfixes, contexte transmis seulement à la route linguistique, budgets de contexte Android plus restrictifs que le pipeline local, statut `CAPABILITY_UNAVAILABLE` converti en résultat textuel côté gateway (contrat de fallback à vérifier), limites documents à harmoniser et autorité CORE APK/serveur à clarifier. Aucun merge, build APK ou test physique n'a été réalisé.

## 32. Audit de cohérence transversale

Le rapport `ORION_SERVER/audits/ORION_V10_ARCHITECTURE_COHERENCE_AUDIT_2026-12-26.md` confirme la cohérence structurelle des volumes : 8 familles, 32 domaines (4 par famille), 11 regroupements couvrant les 32 domaines via 47 affectations, 11 rôles, 12 groupes (A4/B5/C3), 6 espaces mémoire, 14 états lifecycle, 35 entités, 12 règles de gouvernance, 10 scénarios et 12 politiques exceptionnelles. Le validateur TypeScript encode ces invariants, mais il n'a pas été exécuté dans ce contrôle. Les contrats structurels ne prouvent pas l'exécution : les 32 domaines restent SPECIFICATION_ONLY et les tests E2E CORE→autorisation→handler→adaptateur→validation manquent.

## 33. Remédiation du premier lot — mémoire et autorité CORE

Le premier lot de corrections est isolé sur `repair/orion-v10-memory-consent-hardening-20261226`, jusqu'au commit `5a5140f0a4fb4af99d1483eb5dc80139e53db694` au moment de cette mise à jour. Il couvre le consentement explicite, le refus par défaut sans preuve d'intégrité de migration, le routage du spécialiste mémoire par CORE, la suppression du repli non gouverné, l'immutabilité des objets exposés et la désactivation du faux export chiffré du coffre.

Le coffre privé est désormais décrit comme volatil et non chiffré au repos dans ce candidat. Les sauvegardes/restaurations restent bloquées jusqu'à l'intégration d'un adaptateur de chiffrement authentifié et de clés propres à chaque plateforme. Le registre de connexion ne peut afficher `OK` que si la façade, le routage, le chiffrement, l'intégrité de migration et la récupération sont tous vérifiés.

Des tests ciblés ont été ajoutés, mais ils n'ont pas été exécutés : l'environnement de travail ne dispose pas d'accès réseau à GitHub et aucun lancement d'Actions n'est autorisé. Ce lot reste donc **CODE MODIFIÉ — TESTS EN ATTENTE — NON CERTIFIÉ**.
