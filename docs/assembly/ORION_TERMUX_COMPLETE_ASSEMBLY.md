# ORION — Assemblage complet Termux / Widget / Serveur

Date : 2026-12-26  
Branche de construction : `build/orion-complete-termux-20261226`  
Base : `88acf75b346dad5693f32837c7529c9b11a2b362`

> Document d'assemblage de cette branche. Le registre exhaustif des 111 capacités et leurs identifiants reste celui de `docs/roadmap/ORION_V1_V10_MASTER_PLAN.md`. Ce document ne crée ni second catalogue de capacités ni seconde feuille de route.


### Présentation des synthèses et verrou de conclusion
La console de recherche sépare la collecte des sources de la synthèse. L'action « Synthèse + audit CORE » appelle `POST /api/research/answer` avec le sujet; le serveur passe par le service `research.answer` et retourne le texte, l'état de vérification, l'agrégat des affirmations terminales, l'audit de traçabilité et le classement `risk_review`. L'interface affiche explicitement `blocked`, `manual_review_required`, `not_verified` ou `clear_within_review_scope`, ainsi que les niveaux et les signaux classés. Un résultat non vérifié reste affiché comme tel; l'absence de signal ne certifie pas la vérité. Cet endpoint ne déclenche aucun archivage et ne crée aucune proposition implicite de sauvegarde. L'archivage demeure dans le parcours séparé de préparation puis de confirmation explicite. Les réponses de secours sans audit structuré sont toujours présentées avec le verrou `not_verified`.

### Vérification navigable, affirmation par affirmation
La réponse structurée de `research.answer` expose désormais les affirmations validées par CORE, leurs verdicts globaux, les évaluations d'inférence et de dépendance, ainsi que le verdict et la raison propres à chaque source citée. La console affiche jusqu'à six affirmations et permet d'ouvrir l'extrait correspondant à chaque contrôle de source. Les références sont résolues à partir du marqueur exact de la source fourni dans la même réponse; une source absente est signalée comme indisponible. Les liens Web restent limités aux URL HTTP(S) validées. Le contenu est rendu en texte, sans HTML interprétable. Cette vue explicite les désaccords et les insuffisances sans transformer les verdicts assistés par modèle en preuve de vérité. Elle ne déclenche aucun archivage.

### Consultation directe des sources liées aux risques
Chaque élément de `risk_review.items` conserve son marqueur de source. La réponse structurée de `research.answer` joint maintenant une table de métadonnées pour les sources Web, l'index local et les livres hors ligne : titre, type, extrait et provenance; les sources Web incluent leur URL canonique et les livres ZIM leur empreinte lorsqu'elle est disponible. Dans la console, « Consulter la source » développe le contexte associé à l'alerte, affiche l'extrait et les identifiants des affirmations concernées. Seules les URL HTTP(S) sont proposées comme liens externes; les autres provenances sont affichées en texte. Le contenu est inséré comme texte et non interprété comme HTML. Cette navigation ne modifie ni la réponse, ni la bibliothèque, ni le niveau de risque.

### Dossiers de recherche avec consentement
La console Web peut préparer une proposition de dossier à partir des résultats Web filtrés par CORE. La prévisualisation expose le sujet, la synthèse et les références retenues sans persister de données. L'archivage exige ensuite une confirmation explicite distincte; le serveur réutilise uniquement la proposition conservée en mémoire côté runtime, jamais des sources ou contenus arbitraires fournis par le navigateur. La confirmation archive les extraits Web et la synthèse dans KNOWLEDGE via le pipeline documentaire existant. Les résultats d'index local et les livres hors ligne ne sont pas ajoutés par ce flux; PRIVATE reste exclu. Une proposition est annulable et une nouvelle préparation remplace toute proposition précédente.


### Recherche des dossiers archivés
Après confirmation, le dossier est conservé dans les fichiers KNOWLEDGE et inscrit également dans le dépôt de mémoire documentaire sous le domaine KNOWLEDGE, avec une provenance `orion://knowledge/research-dossier/<empreinte>`. Cette entrée réutilise le moteur `search_context` existant : aucune base ni index parallèle n'est créé. Les recherches locales peuvent donc retrouver la synthèse et ses sources; la provenance est exposée dans les résultats et transmise au CORE lors de la synthèse. Les extraits Web individuels continuent d'être indexés par le mécanisme `remember_web_research`. Les livres ZIM et PRIVATE ne sont pas modifiés par cette intégration.


### Déduplication et versions des dossiers
Chaque extrait Web est contrôlé par son empreinte SHA-256 au moment de l'archivage, en plus du filtrage avant proposition. Un dossier est identifié par le sujet normalisé et la liste ordonnée des empreintes de ses sources; son empreinte est conservée dans le Markdown KNOWLEDGE. Une soumission identique est ignorée. Si le jeu de sources change, ORION conserve un nouveau dossier versionné logiquement avec le même identifiant de sujet; les versions précédentes sont préservées et ne sont pas écrasées. La détection existante dans la bibliothèque reste bornée à 2 000 fichiers Markdown de recherche par parcours.




### Détection prudente des désaccords entre sources
CORE compare les extraits Web, les enregistrements de l'index local et les passages ZIM au moyen de signaux heuristiques bornés : recouvrement lexical du sujet, valeurs numériques associées à une unité commune et marqueurs lexicaux de polarité opposée. Les paires signalées sont des candidates à réexaminer, jamais des contradictions établies ni un classement automatique de vérité. CORE transmet ces signaux au moteur linguistique avec les références d'origine et lui demande de vérifier le contexte, les unités, les périodes et les définitions avant de conclure. L'absence de signal ne prouve pas l'absence de désaccord. Aucune donnée n'est modifiée ou archivée par cette analyse; PRIVATE reste exclu.

### Classement des preuves avant synthèse
CORE reclasse les résultats Web selon leur pertinence fournie par le moteur, un bonus indicatif de provenance institutionnelle/référentielle et la date de publication lorsqu'elle est interprétable; il favorise ensuite la diversité des hôtes et limite à deux résultats par fournisseur lorsque le corpus le permet. Les résultats locaux sont ordonnés par recouvrement lexical avec la requête et ancienneté de mise à jour de l'enregistrement. Les résultats ZIM sont ordonnés par recouvrement lexical; leur fraîcheur éditoriale reste explicitement inconnue si aucune date fiable n'est fournie. Les scores CORE et la méthode de classement sont exposés dans les résultats et transmis au moteur linguistique comme signaux, jamais comme preuve de véracité. PRIVATE demeure exclu. Aucun résultat n'est archivé par ce classement.

## 1. Décision d'architecture

La fondation retenue est **l'architecture unifiée de `orion-ultimate-remix1`, avec le runtime Termux intégré comme hôte d'exécution local et serveur facultatif**. Elle est plus adaptée à la construction immédiate que l'import global de la lignée ORION_SERVER divergente : elle conserve déjà les surfaces Web, Android, Kotlin partagé et Termux, ainsi que leurs intégrations et archives.

Le point d'assemblage Termux est :

- `orion_service_registry.py` : catalogue unique des fournisseurs de services, détenu par CORE ; chaque opération déclarée renvoie vers une route CORE existante. Le remplacement d'un adaptateur se fait dans le câblage du runtime, sans changer l'identité ORION.

- `termux-runtime/orion_core.py` : autorité d'admission, de routage et d'exécution séquentielle.
- `termux-runtime/orion_termux_runtime.py` : composition root des services et adaptateurs Termux.
- `termux-runtime/start_orion_termux.py` : démarrage contrôlé, configuration, modèle local, chiffrement et choix console/serveur.
- `termux-runtime/orion_termux_web.py` : console Web locale et surface serveur.
- `termux-runtime/bin/orion` : lanceur utilisateur.
- `termux-runtime/install_orion_widget.sh` : installation transactionnelle du raccourci et des tâches Termux:Widget.
- `termux-runtime/deploy_orion_runtime.sh` : déploiement transactionnel du runtime.

Le serveur n'est pas un deuxième ORION : il héberge le même runtime Termux. Le widget est une télécommande légère vers ce runtime, pas un moteur d'exécution indépendant. Le futur client APK reste autonome lorsque le serveur est absent ; lorsqu'il est connecté, il utilise le contrat de liaison Android–Termux déjà présent et les contrôles d'appairage/autorisation.

## 2. Règles d'unification

1. Une seule identité ORION et une seule autorité décisionnelle par session d'exécution : CORE.
2. Qwen/llama.cpp est un fournisseur linguistique interchangeable, jamais une identité, un orchestrateur ou une autorité.
3. Les moteurs scientifiques, documentaires, vocaux, agents et connecteurs sont des services spécialisés appelés par CORE.
4. Les interfaces Web, Widget et Android ne dupliquent pas la logique métier.
5. L'admission reste limitée à une tâche active et une en attente ; l'ordre de service est léger, continuation, lourd selon le coordinateur existant.
6. Les services conservent leurs contrôles métier : consentement, permissions, confirmation, chiffrement, provenance, limites et révocation.
7. Une capacité sans adaptateur, configuration, permission ou fournisseur disponible reste visible comme indisponible/non configurée ; elle ne renvoie jamais un faux succès.
8. Les modules historiques plus faibles ne sont pas réimportés lorsqu'un équivalent actif plus avancé existe.
9. Les archives restent des sources de récupération, pas des composants chargés automatiquement.
10. Aucune suppression de données, installation Termux, compilation APK, GitHub Action ou activation matérielle n'est effectuée par cette étape d'assemblage.

## 3. Empilement des briques

### Couche A — Identité, CORE et gouvernance
Sources maîtresses : `orion_core.py`, `orion_service_registry.py`, `orion_termux_runtime.py`, `orion_skills.py`, `orion_skills_runtime.py`, `orion_skill_config.py`.

Le registre de services est détenu par l'instance CORE. Il décrit les fournisseurs, leurs opérations et leurs capacités, vérifie que chaque opération cible une route déjà enregistrée, et délègue l'exécution à CORE. Le runtime expose `invoke_service()` et `service_catalogue()` ; la console serveur récupère le catalogue via le statut commun. Il n'introduit ni deuxième routeur ni deuxième catalogue de capacités.

Rôle : identité, admission, priorité, routage, catalogue des compétences, autorisation, confirmation, audit, refus, erreurs et récupération. Les autres couches ne créent pas de route d'exécution parallèle.

### Couche B — Intelligence et modèles
Sources : `orion_conversation.py`, `orion_language_profile.py`, `orion_adaptive_qwen.py`, `orion_qwen_supervisor.py`, `orion_termux_runtime.py`.

Rôle : compréhension, analyse d'intention, contexte, raisonnement linguistique, rédaction, synthèse et adaptation du modèle selon les ressources. Le modèle est optionnel et remplaçable ; le CORE garde l'autorité.

### Couche C — Mémoire, données et connaissances
Sources : `orion_memory_service.py`, `orion_memory_crypto.py`, `orion_memory.py`, `orion_memory_migration.py`, `orion_knowledge_library.py`, `orion_offline_book_library.py`, `orion_kiwix_catalog.py`, `orion_kiwix_native.py`.

Rôle : mémoire conversationnelle/contextuelle/personnelle opt-in, coffre privé, chiffrement, migration, sauvegarde/restauration, index local, documents et livres hors ligne. Les espaces personnels et privés restent verrouillés sans consentement et configuration cryptographique.

### Couche D — Recherche et preuves
Sources : `orion_web_research.py`, `orion_web_evidence.py`, fournisseurs de recherche, bibliothèque locale et Kiwix.

Rôle : recherche Web bornée, recherche documentaire locale, filtrage, canonicalisation, provenance, fraîcheur, comparaison et synthèse finale par le moteur linguistique. Les pages et résultats externes restent des données non fiables.

Le runtime expose également `research.search_sources` via CORE : la recherche Web existante, l'index local KNOWLEDGE/DOCUMENT/TASK et les livres ZIM vérifiés sont interrogés séquentiellement et retournés avec leur provenance. La synthèse existante consomme les éléments Web et hors ligne disponibles. La recherche est en lecture seule, exclut PRIVATE et ne déclenche aucun archivage automatique ; Web et libzim restent conditionnels à leur disponibilité.

### Couche E — Sciences, calcul et données
Sources : `orion_calculator.py`, moteurs scientifiques/statistiques Android et Web, sources Thoth conservées dans le dépôt.

Rôle : calcul déterministe disponible dans Termux et services spécialisés de mathématiques, statistiques, physique, électronique, télécommunications, finance, simulation, optimisation et traitement de données lorsqu'un backend concret est disponible. Les moteurs spécialisés sont des fournisseurs du CORE, pas des CORE secondaires.

### Couche F — Documents et productivité
Sources : `orion_documents.py`, `orion_termux_document_adapters.py`, services de mémoire/connaissances et adaptateurs Office/OCR.

Rôle : import, extraction, segmentation, traduction, indexation, archivage, export et traitement de formats. OCR, PDF et bibliothèques bureautiques sont des adaptateurs optionnels ; aucun document n'est exécuté.

### Couche G — Compétences, agents et automatisation
Sources : `orion_skills.py`, `orion_skills_runtime.py`, `orion_termux_skill_handlers.py`, `orion_automation.py`, `orion_agents.py`, rappels Termux.

Rôle : catalogue unique de compétences, handlers typés, collecte d'arguments, autorisation, confirmation, révocation, rappels, routines et missions bornées. Les extensions d'agents historiques restent dormantes tant qu'elles ne sont pas reprises sous le CORE existant.

### Couche H — Voix et multimodalité
Sources : `orion_voice.py`, `orion_voice_adapter.py`, adaptateurs Android/Web et moteurs multimédias présents.

Rôle : reconnaissance vocale, commandes, synthèse et traitement multimodal selon les périphériques et moteurs installés. Microphone et caméra désactivés par défaut ; activation explicite et confirmation des actions sensibles obligatoires. La génération vidéo complète n'est pas présumée disponible.

### Couche I — Appareil et intégrations externes
Sources : services Android Kotlin, `orion_termux_skill_handlers.py`, passerelles officielles, contrats d'intégration.

Rôle : état appareil, notifications, fichiers autorisés, ouverture d'applications et automatisations permises. WhatsApp, Messenger, Instagram, Telegram et autres services restent des connecteurs conditionnels soumis à leurs API, comptes, permissions et règles ; aucun accès privé ou contournement n'est supposé.

### Couche J — Transport, serveur et clients
Sources : `orion_termux_web.py`, `orion_bridge_auth.py`, modules de synchronisation/fédération, `start_orion_termux.py`, `bin/orion`, installateur Widget, Android Kotlin.

Rôle : serveur local Termux, console Web, bridge authentifié, appairage manuel, transport sécurisé, synchronisation consentie et interfaces Widget/APK. Le serveur est facultatif pour l'APK et ne devient pas une autorité distante indépendante.

## 4. Regroupement des 111 capacités

Le registre source conserve les identifiants 1–111. L'assemblage les regroupe sans en supprimer aucune :

- 1–16 : identité, intelligence, CORE, routage, agents et coordination.
- 17–24 : mémoire, historique, connaissances, bibliothèques et index.
- 25–31 : recherche Web, académique, locale, documentaire, preuves et veille.
- 32–40 : mathématiques, algèbre, numérique, statistiques, physique, électronique, finance, optimisation et données.
- 41–49 : programmation, analyse logicielle, débogage, tests, Git, déploiement, sécurité défensive et workflows.
- 50–57 : Word, PDF, Excel, PowerPoint, fichiers, OCR, conversion, export, archivage et sauvegarde.
- 58–64 et 80–86 : communication, image, audio, vidéo, reconnaissance et synthèse vocales, dialogue multimodal.
- 65–79 : interaction Android, applications, notifications, services, automatisation et connecteurs de messagerie/réseaux sociaux.
- 87–93 : planification, missions, routines, surveillance, notifications et contrôle des actions.
- 94–101 : APK autonome, serveur facultatif, transport, répartition, repli local, synchronisation, ressources et portabilité.
- 102–111 : authentification, confidentialité, chiffrement, coffre, clés, audit, confirmations, anti-injection, sauvegarde, contrôle humain et révocation.

Le périmètre est complet au niveau de l'inventaire et de l'architecture d'assemblage. Cela ne transforme pas les capacités conditionnelles, non raccordées ou dépendantes d'un fournisseur en fonctions opérationnelles.

## 5. Doublons et composants concurrents

Décisions de consolidation :

- `orion_termux_runtime.py` est la composition root Termux retenue. L'ancien `orion_runtime.py` (runtime SQLite/HTTP historique) n'est pas chargé en parallèle et ne doit pas redevenir un deuxième CORE.
- `orion_core.py` reste l'autorité de routage Termux ; les registres de compétences et services spécialisés lui sont subordonnés.
- Le catalogue de 111 capacités du plan directeur reste le registre transversal. Les compétences exécutables restent dans le registre existant de skills ; ne pas créer un troisième catalogue.
- Les CORE Kotlin et TypeScript restent les implémentations de leurs clients natifs ; leur interopérabilité passe par des contrats versionnés, pas par une fusion de code ni un CORE serveur qui les remplace.
- La lignée `ORION_SERVER` divergente est une source d'idées et de composants à comparer sélectivement ; son arborescence complète n'est pas copiée comme un second serveur.
- `web-client/` reste un prototype isolé tant que son raccordement au client Web principal n'est pas établi ; il ne devient pas une interface supplémentaire par défaut.
- Les anciens moteurs et archives sont conservés, mais ne sont pas automatiquement importés si une implémentation active est plus récente.

## 6. Assemblage de livraison Termux

Le profil cible de la branche est :

- **Entrée utilisateur** : `~/.orion/bin/orion`.
- **Démarrage interactif** : `start_orion_termux.py`.
- **Mode serveur/console Web** : option `--web`, port local configurable, runtime conservé dans le processus hôte.
- **Moteur linguistique** : Qwen/llama.cpp local via superviseur adaptatif ou client local.
- **Données** : `ORION_DATA_ROOT`, par défaut `$HOME/ORION_DATA`, distinct du code et des modèles.
- **Widget** : raccourci `ORION.sh`, tâches de statut et d'arrêt installées transactionnellement sous Termux:Widget.
- **APK future** : client Android autonome, connexion optionnelle au bridge Termux après appairage explicite.
- **PC futur** : mêmes contrats et services métier, avec adaptateurs système remplaçant les dépendances spécifiques Android/Termux.

Le flux de déploiement reste transactionnel et isolé. Les données, modèles et installations existants ne sont pas écrasés implicitement.

## 7. État d'assemblage

État de départ observé dans le code de la branche :

- La composition root Termux instancie CORE, modèle local, mémoire, connaissances, Kiwix, recherche, documents, traduction, voix, rappels et skills ; le registre CORE catalogue désormais 14 familles. Le service vocal est enregistré sur ses routes CORE, et les commandes vocales de la console Web passent par `invoke_service()`.
- La console Web locale, le lanceur utilisateur, l'installateur Widget et le déploiement transactionnel existent déjà.
- Le service `documents` expose désormais `adapter_status` dans le registre CORE ; le statut partagé indique si les extracteurs PDF et OCR sont configurés, leurs limites de traitement et le caractère explicitement optionnel de l'OCR. La console Web affiche ce même état sans créer de logique documentaire séparée.
- Le service `knowledge` regroupe désormais l'état de la bibliothèque locale, la couverture des livres hors ligne et Kiwix, ainsi que l'import/export portable de KNOWLEDGE. Les commandes Web Kiwix passent par `invoke_service()` ; le coffre PRIVATE reste exclu des exports publics.
- Le service `research` expose `search_sources` : le CORE coordonne les résultats Web, l'index mémoire documentaire et les livres ZIM, puis fournit leurs références au moteur linguistique pour une synthèse commune, sans archivage implicite. La console Web propose désormais une recherche multi-sources dédiée et appelle cette opération via `invoke_service()` ; elle affiche séparément Web, index local et livres hors ligne, avec liens Web limités aux URL HTTP(S), sans interpréter les extraits comme HTML.
- Les briques Android, Kotlin partagé et Web existent dans leurs propres surfaces.
- Plusieurs familles de capacités sont présentes sous forme de moteurs, adaptateurs, interfaces, contrats ou sources historiques, mais leur raccordement transversal au runtime Termux n'est pas uniforme.
- Le serveur de révocation fédérée et l'appairage sont à activation explicite ; leur présence n'autorise pas un démarrage automatique ni une confiance implicite.
- Les connecteurs de plateformes externes, les fonctions multimédias lourdes et certains moteurs scientifiques dépendent de fournisseurs ou d'adaptateurs non universels.

**Statut de cette branche : ASSEMBLAGE EN COURS.** Le catalogue de services et ses raccordements aux routes existantes sont maintenant présents dans le runtime Termux ; cela ne signifie pas que chaque capacité du plan directeur est déjà opérationnelle sur cet hôte.  
Aucun test, lint, build, APK, déploiement Termux ni essai sur appareil n'est revendiqué dans cette étape. Les composants ne sont pas déclarés validés par leur simple présence.

## 8. Suite de construction

1. Compléter la cartographie fichier par fichier des modules existants et de leurs doublons actifs.
2. Étendre le catalogue CORE aux services Android/Web/PC qui possèdent déjà un adaptateur concret sur leur plateforme.
3. Ajouter les adaptateurs manquants uniquement lorsqu'une implémentation concrète existe et respecte les contrats.
4. Faire utiliser le même catalogue et le même runtime aux surfaces serveur et Widget.
5. Préparer le contrat de liaison APK/serveur et les adaptateurs PC sans rendre le serveur obligatoire.
6. Les validations viendront dans une phase distincte, demandée ultérieurement.


## 9. Évaluation indicative de la force des preuves

Le CORE produit un objet `confidence` dans la recherche multi-sources et transmet la même évaluation à la synthèse finale. Il décrit une **force indicative des éléments**, pas une probabilité statistique ni une garantie de vérité. Les signaux comprennent les familles de sources présentes (Web, index local, livres hors ligne), la diversité des hôtes et fournisseurs Web, les scores de pertinence disponibles, les dates de publication interprétables et les désaccords potentiels. Les dates inconnues ne sont jamais considérées comme récentes.

Les niveaux sont prudents : `insufficient` sans élément exploitable, `limited` lorsqu'une seule famille est présente ou qu'un désaccord potentiel subsiste, `moderate` pour une couverture multi-familles ne satisfaisant pas les critères renforcés, et `strong` uniquement si les trois familles sont représentées, avec diversité Web, score moyen suffisant et au moins une date Web interprétable. Même `strong` reste non calibré : plusieurs résultats peuvent dépendre d'une même origine et une provenance réputée ne prouve pas le contenu. Les conflits et limites restent visibles. Aucun archivage n'est déclenché et PRIVATE reste exclu.


## 10. Traçabilité des affirmations de recherche

La synthèse de recherche demande désormais un marqueur de source explicite pour chaque paragraphe contenant une affirmation factuelle importante : `[SOURCE n]`, `[INDEX LOCAL n]` ou `[LIVRE HORS LIGNE n]`. Après génération, CORE contrôle les marqueurs présents, les compare à l'inventaire réel des références et signale les paragraphes sans référence valide ou contenant un identifiant inconnu. Le même contrôle est appliqué aux synthèses fondées uniquement sur les références locales.

Cet audit établit une **traçabilité déclarée**, pas une preuve que la source citée implique réellement l'affirmation ni une vérification automatique de son exactitude. Les paragraphes sans référence valide restent explicitement signalés; les numéros de source ne sont jamais corrigés ou inventés par l'audit. Le rapport conserve les limites et ne déclenche aucun archivage.


## 11. Correspondance lexicale entre affirmations et extraits cités

L'audit de traçabilité compare maintenant chaque paragraphe et les extraits réellement fournis au moteur linguistique pour les références qu'il cite. Il rapporte, source par source, les termes communs et un score lexical indicatif, puis classe le paragraphe en `possible_support`, `weak_support`, `no_lexical_support`, `invalid_reference` ou `unlinked`. Les valeurs numériques assorties d'unités sont également comparées lorsqu'une même unité apparaît dans l'affirmation et l'extrait; les écarts sont signalés comme candidats à réexamen.

Ce contrôle reste une heuristique lexicale bornée : il ne comprend pas les paraphrases, la négation, le contexte, les définitions ou les relations causales de manière fiable. Il ne prouve ni implication sémantique, ni exactitude factuelle, ni contradiction. Les extraits utilisés sont ceux déjà chargés dans le pipeline, limités en taille; aucun accès supplémentaire, archivage ou accès à PRIVATE n'est déclenché.


## 12. Signaux contextuels complémentaires

La couche de correspondance ajoute des heuristiques bornées pour quelques familles de synonymes français/anglais, les polarités explicites, les années à quatre chiffres et les valeurs numériques convertibles dans une même dimension (fréquence, tension, puissance, masse, longueur, durée, ratio, température, résistance ou décibels). Les résultats sont détaillés par référence et paragraphe : valeurs comparables, années non retrouvées dans l'extrait et polarité potentiellement opposée.

Il s'agit de signaux de revue, pas d'une analyse sémantique. La détection de négation au niveau du paragraphe peut confondre plusieurs propositions; les synonymes ne couvrent qu'un vocabulaire limité; les conversions ne modélisent pas toutes les conventions (notamment les températures); une année absente d'un extrait ne rend pas l'affirmation fausse. Les signaux ne sont jamais présentés comme des contradictions établies. Aucun nouveau fournisseur, stockage, accès à PRIVATE ou appel de modèle supplémentaire n'est introduit.


## 13. Décomposition et vérification sémantique des affirmations

Après l'audit lexical/contextuel, CORE soumet au même moteur linguistique déjà sérialisé un second passage borné : au plus quatre paragraphes candidats, trois références par paragraphe, huit extraits distincts de 700 caractères au maximum et six affirmations atomiques au total, avec au plus deux affirmations par paragraphe. Le modèle doit recopier exactement chaque affirmation depuis le paragraphe et évaluer séparément chaque source citée. Il distingue l'appui direct d'une inférence prudente, d'un saut logique non étayé ou d'une inférence indécidable. Une sortie invalide ou une erreur donne `not_verified`. Le passage ne lance aucune recherche, ne modifie pas la réponse, n'archive rien et n'accède pas à PRIVATE.

CORE valide strictement le JSON, les numéros de paragraphe, les segments exacts, le nombre maximal d'affirmations, l'exhaustivité des références réellement citées et l'absence de références inventées. Les statuts par source restent `supported`, `contradicted`, `insufficient_evidence` ou `ambiguous`. L'évaluation logique distingue `direct`, `valid_bounded_inference`, `unsupported_leap`, `unclear` et `not_applicable`. Un saut logique non étayé ne peut jamais être classé comme affirmation soutenue; une inférence prudente est rapportée séparément (`inference_supported`). CORE n'assimile pas corrélation et causalité, succession temporelle et causalité, ni sources complémentaires et corroboration indépendante. Le modèle attribue aussi des identifiants ordonnés (`C1` à `C6`) et déclare les dépendances entre affirmations. CORE n'accepte que des dépendances vers des affirmations antérieures déjà validées, ce qui exclut les références inconnues, les auto-dépendances et les cycles. Une chaîne ne peut être considérée comme soutenue si l'une de ses prémisses est insuffisamment étayée; une prémisse manquante force `insufficient_evidence`, et un lien incertain force `ambiguous`. Les dépendances restent une analyse assistée par modèle, pas une preuve formelle. CORE calcule ensuite les affirmations terminales (celles qui ne servent pas de prémisses à une autre affirmation) et agrège leurs statuts après propagation de l'état de leurs ancêtres. Une contradiction dans une conclusion terminale donne `contradicted`; une prémisse insuffisante ou manquante donne `insufficient_evidence`; un lien incertain donne `ambiguous`. `supported` n'est attribué que si toutes les conclusions terminales examinées sont soutenues; les inférences prudentes restent identifiées par `inference_supported`. Le résultat expose les identifiants terminaux, le nombre de dépendances et le caractère acyclique du graphe validé. Cette agrégation est volontairement conservatrice et limitée aux affirmations extraites dans le budget du passage; elle ne garantit pas que le modèle a identifié toutes les affirmations de la réponse. Un second passage borné examine jusqu'à huit extraits disponibles, y compris des sources non citées dans la synthèse, pour repérer réserves, éléments contraires, limites de périmètre, limites temporelles ou contextes matériels absents de la réponse. Chaque omission signalée doit citer une sous-chaîne exacte de l'extrait concerné; CORE rejette les références inconnues et les citations non vérifiables. Le résultat reste une liste de points potentiels à revoir, pas une preuve d'omission : les extraits sont partiels et ne représentent pas nécessairement les documents complets. Si le passage échoue, le statut est `not_verified`. CORE classe ensuite les signaux avec des règles déterministes : contradiction d'une affirmation terminale ou élément contraire omis sur une conclusion terminale = risque critique; contradiction d'une prémisse ou élément contraire hors conclusion terminale = élevé; affirmation terminale insuffisante, réserve/contexte omis = élevé; ambiguïté terminale ou limite de périmètre/date = modéré; autres signaux de portée limitée = faible. Les conflits inter-sources et statuts des affirmations sont également pris en compte. Le verrou de conclusion devient `blocked` pour un risque critique, `manual_review_required` pour un risque élevé ou modéré, `not_verified` si l'audit d'omission a échoué sans risque supérieur, sinon `clear_within_review_scope`. Ce classement est non calibré, ne modifie pas les verdicts factuels et ne représente pas une probabilité.

Cette revue est une estimation assistée par modèle sur des extraits incomplets; elle ne prouve ni la vérité, ni l'exactitude de la source complète, ni une implication formelle. Les contradictions, ambiguïtés et inférences discutables exigent une lecture humaine des sources complètes. Le même passage s'applique aux synthèses fondées uniquement sur les sources locales.


### Comparaison contextuelle des désaccords potentiels

Le détecteur conserve les signaux initiaux (valeurs numériques différentes pour une unité commune et polarité lexicale opposée), puis extrait séparément des marqueurs explicites et bornés dans chaque extrait : période/année, population, zone géographique, périmètre et unité. Il n'invente aucune valeur manquante et n'effectue aucune conversion d'unité.

Chaque paire reçoit un état contextuel :
- different_context uniquement lorsqu'au moins une dimension explicite parmi période, population, zone ou périmètre présente des valeurs disjointes;
- same_context uniquement lorsque plusieurs dimensions explicites concordent, sans mismatch détecté; cela reste un alignement partiel, pas une preuve d'équivalence;
- unclear lorsque les extraits ne permettent pas de comparer suffisamment le contexte.

Des unités différentes restent different_units_not_normalized : elles ne sont ni converties ni considérées automatiquement comme une différence de population ou de périmètre. Les signaux bruts sont conservés, review_required reste vrai dans tous les cas et le classement de risque existant n'est pas abaissé par cette comparaison. L'interface présente les valeurs extraites par source afin de faciliter la revue. Ces expressions régulières sont des indices lexicaux, pas une extraction sémantique fiable; une mention explicite peut être mal détectée ou manquer dans un extrait tronqué.


Précaution anti-faux-positifs : deux populations nommées différemment ne sont pas supposées disjointes (par exemple, « adultes » et « femmes » peuvent se recouper). Les zones et périmètres différents sont également présentés comme différence possible tant que leur exclusivité n'est pas démontrée. Pour les périodes, les intervalles annuels sont comparés avec chevauchement; seules des périodes explicitement non chevauchantes sont traitées comme différence ferme. Les méthodes expérimentale et observationnelle sont distinguées comme périmètres méthodologiques explicites. Les autres écarts restent possibles ou incertains.


### Traçabilité CORE des preuves directes et héritées

Après validation stricte des claims, CORE construit une lignée de preuves à partir des seuls source_checks validés et du graphe acyclique des dépendances. Chaque claim expose evidence_lineage :
- direct_sources : extraits explicitement évalués pour ce claim;
- inherited_sources : sources attachées à une prémisse précédente, avec claim d'origine et chemin de dépendance;
- unresolved_premises : prémisses contradictoires, insuffisantes, ambiguës, absentes ou dont le lien reste incertain;
- status : complete_within_supplied_claims ou gap_detected.

Cette lignée est calculée par CORE, jamais déclarée par le modèle. Une source héritée ne devient pas une preuve directe de la conclusion : elle indique seulement d'où provient une prémisse dans la chaîne. Les liens sont bornés à douze par claim pour maîtriser la taille des réponses. overall_assessment expose aussi le nombre de claims ayant des preuves héritées et les identifiants comportant des lacunes. La mention « complète » signifie uniquement complète dans les claims et extraits fournis, pas exhaustive ni vraie.


### Verrou de conclusion relié à la couverture et à la lignée

Le verrou de conclusion est recalculé par CORE après l'agrégation des affirmations terminales et la construction de la lignée des preuves. Il ne peut prendre l'état `clear_within_review_scope` que si tous les paragraphes candidats ont reçu au moins un verdict exploitable, si l'audit des omissions est terminé, si chaque affirmation examinée et chaque chaîne de prémisses est classée `supported`, si aucune lacune de lignée n'est présente et si aucun signal de risque ne reste à examiner. Les inférences prudentes, ambiguïtés, preuves insuffisantes, contradictions, omissions matérielles et signaux de risque non résolus imposent une revue humaine; un signal critique bloque la conclusion. Un audit incomplet ou un paragraphe sans verdict produit `not_verified`. Le résultat expose `gate_reasons`, les identifiants d'affirmations et les paragraphes concernés afin que l'interface explique le verrou. Les graphes cycliques, références invalides ou sorties mal formées restent rejetés par la validation stricte et ne peuvent produire un état clair. Cette règle exprime uniquement l'état de revue dans les paragraphes, affirmations et extraits fournis; elle ne prouve ni l'exhaustivité documentaire ni la vérité.

### Inventaire de couverture des paragraphes

Avant l'examen sémantique, CORE inventorie les paragraphes non vides autres que les titres Markdown. Cet inventaire est indépendant du budget du modèle (quatre paragraphes et huit extraits au maximum). Les paragraphes non sélectionnés par cette limite, sans marqueur de source ou sans verdict exploitable restent explicitement non couverts. Ils sont exposés dans `coverage_audit` et `overall_assessment.unreviewed_paragraphs`; ils empêchent l'état `clear_within_review_scope` et produisent `not_verified`. L'interface affiche le nombre de paragraphes examinés, les paragraphes non couverts et ceux sans référence. Cette règle est volontairement conservatrice : elle peut inclure des paragraphes de transition ou de présentation, mais évite de les ignorer silencieusement. Elle ne prouve toujours pas que le modèle a identifié toutes les affirmations possibles à l'intérieur d'un paragraphe.

### Détection prudente des propositions composées et implicites

Le passage sémantique demande explicitement de séparer les propositions coordonnées, opposées et les prémisses/conclusions reliées par des marqueurs de cause ou de conséquence, sans confondre connecteur et preuve. CORE calcule en parallèle un inventaire heuristique de signaux (séparateurs de clauses, contraste, justification, conséquence et coordination). Si un paragraphe signalé ne contient pas au moins deux claims validés, le verrou impose `manual_review_required` avec les numéros de paragraphes concernés. L'interface expose les paragraphes à revoir et le nombre de signaux. Cette règle ne prétend pas parser la langue : elle peut produire des faux positifs (notamment « et ») et manquer des relations implicites sans marqueur. Les limites de six claims au total et deux par paragraphe restent actives; le budget du moteur local n'est pas augmenté. Aucune conclusion implicite n'est considérée comme démontrée par le seul connecteur.

### Contrôle CORE des sauts causaux, généralisations et certitude

Pour chaque affirmation validée, CORE examine lexicalement le texte exact de l'affirmation et les extraits effectivement évalués. Il signale notamment : une formulation causale associée à un extrait décrivant seulement une corrélation ou une méthode observationnelle; un quantificateur universel face à un échantillon/population d'étude limité; une conclusion mondiale face à un contexte géographique limité; une année affirmée différente des années repérées dans l'extrait; une certitude absolue face à des formulations prudentes; et une recommandation/obligation absente d'un extrait descriptif. Chaque signal conserve l'identifiant d'affirmation et le marqueur de source. Une affirmation terminale concernée ajoute un risque élevé; une prémisse intermédiaire ajoute un risque modéré. Le verrou impose alors une revue humaine, sans transformer le signal en contradiction ni en preuve que l'affirmation est fausse.

Ce filtre est volontairement lexical, borné aux extraits déjà chargés et non exhaustif. Il peut manquer une reformulation, mal interpréter un terme polysémique ou déclencher un faux positif; les années mentionnées dans un extrait peuvent aussi concerner un autre élément du texte. L'absence de signal ne démontre ni la causalité, ni la représentativité, ni la validité temporelle ou géographique, ni l'exhaustivité, ni la vérité. Les recommandations et généralisations implicites restent à examiner humainement; aucune probabilité calibrée ni preuve formelle n'est produite.

### Détection des prémisses implicites et hypothèses nécessaires

Le vérificateur propose, pour chaque affirmation, jusqu'à deux prémisses implicites nécessaires à son interprétation ou à son enchaînement logique : lien causal, représentativité, continuité temporelle, mécanisme, équivalence de définition, condition de référence, explication alternative ou hypothèse normative. Chaque proposition est formulée comme une hypothèse, accompagnée de sa raison et, si possible, des marqueurs de sources pertinents. CORE valide strictement la structure, les catégories et les marqueurs; il conserve explicitement le fait que l'évaluation du soutien est générée par le modèle et non vérifiée par CORE. Une prémisse candidate attachée à une conclusion terminale déclenche un signal de risque modéré et une revue humaine; une prémisse d'une proposition intermédiaire déclenche un signal faible. Le verrou de conclusion reste prudent.

Ces éléments sont des pistes d'analyse, pas des faits établis ni des prémisses que le système peut inventer ou compléter. La présence d'un marqueur de source ne prouve pas que cette source établit l'hypothèse. L'absence de candidate ne prouve pas qu'aucune hypothèse cachée n'existe. Les résultats dépendent du modèle, des paragraphes et des extraits fournis; ils doivent être examinés humainement et ne constituent ni une preuve formelle ni une vérification exhaustive.

### Cloisonnement épistémique des prémisses candidates

Les prémisses implicites proposées par le modèle restent dans un espace distinct : `unverified_hypothesis_candidate`. Leur état initial est `unreviewed`; CORE indique explicitement `not_assessed` et interdit leur emploi comme soutien d'une affirmation ou comme élément de lignée de preuve. Elles ne deviennent ni affirmations, ni sources, ni dépendances validées, et ne modifient pas directement le statut probatoire d'une affirmation. Leurs marqueurs éventuels sont conservés séparément dans `source_refs` pour faciliter l'examen humain; ils ne sont jamais promus en source directe ou héritée. Les signaux de revue gardent `source=null` et exposent les marqueurs uniquement dans `source_refs`, afin de ne pas les confondre avec une preuve.

L'agrégat `premise_review` indique le nombre de candidates non examinées et rappelle explicitement qu'elles ne sont ni des affirmations ni des preuves. La présence d'une candidate peut toujours imposer une revue humaine, mais ne signifie pas que l'hypothèse est vraie, fausse ou démontrée. Une validation future nécessiterait une étape humaine explicite, distincte, documentée et fondée sur les extraits; aucune promotion automatique n'est prévue.


### Inspection directe des sources associées aux prémisses candidates

Dans la console de recherche, chaque prémisse candidate possède une zone d'examen séparée. Pour chaque marqueur présent dans `source_refs`, l'interface propose l'extrait exact disponible dans la réponse, son type, sa date et sa provenance; une source Web peut être ouverte uniquement via une URL HTTP(S). Si les métadonnées manquent, l'interface le signale sans substituer une autre source. Ces marqueurs servent uniquement à guider la lecture humaine : ils ne sont pas ajoutés aux `source_checks`, ne deviennent pas des preuves directes ou héritées et ne modifient aucun verdict CORE. L'interface conserve explicitement l'avertissement « référence de lecture, pas preuve de la prémisse ».

### Suivi humain des prémisses examinées

La console permet désormais, pour chaque prémisse candidate, de choisir explicitement entre « en attente d'examen », « examinée — non validée » et « preuves supplémentaires nécessaires ». L'utilisateur peut réinitialiser ce choix. Le récapitulatif compte séparément les candidates en attente et les deux états d'examen; aucune action ne transforme une hypothèse en fait, en affirmation, en soutien probatoire ou en source de lignée. Ce suivi est volontairement local à l'analyse affichée dans la page : il n'est ni envoyé à CORE, ni persisté dans la mémoire, et disparaît lors d'une nouvelle analyse ou du rechargement de la page. Le statut initial fourni par CORE reste `unreviewed`; les champs `core_support_status=not_assessed` et `evidence_use=not_admissible_as_claim_support` ne changent pas. Ce contrôle d'interface est une annotation de revue humaine, pas une validation épistémique.

### Traçabilité des décisions humaines de revue

Chaque changement d'état d'une prémisse candidate ajoute, dans la session de la page, une entrée d'historique avec l'état précédent, le nouvel état, l'action, l'horodatage ISO du navigateur et un motif facultatif saisi par l'utilisateur (500 caractères maximum). Le retour à « en attente » est lui aussi enregistré comme événement; il n'efface donc pas l'historique visible. L'interface affiche les événements et le compteur global. L'historique est limité aux 20 derniers changements par candidate, conservé uniquement en mémoire de la page, non signé, non immuable, non exporté, non envoyé à CORE et perdu au rechargement ou à une nouvelle analyse. Il constitue une trace de travail locale, pas un journal d'audit durable ni une preuve d'identité ou de validation scientifique. Les motifs sont du texte utilisateur affiché via `textContent`; ils ne modifient aucun statut probatoire.




### Journal durable des décisions humaines de revue (consentement explicite)

Chaque événement de revue peut être archivé individuellement par l'utilisateur au moyen du bouton « ARCHIVER LA DERNIÈRE DÉCISION », suivi d'une confirmation explicite. Sans cette action et cette confirmation, rien n'est écrit. L'événement est enregistré comme fichier JSON distinct sous `KNOWLEDGE/Research`, via le service d'archivage documentaire existant (écriture atomique, permissions privées du répertoire, empreinte SHA-256 et métadonnées). Le fichier conserve le sujet, l'identifiant et le texte de l'affirmation, la candidate, son type, le statut produit par le modèle, les marqueurs de sources à examiner, la transition d'état humaine, l'horodatage et le motif facultatif. Il marque explicitement `human_annotation_only`, `core_validation_changed=false` et `evidence_status_unchanged=true`. Les références de source sont des repères de lecture, pas des preuves.

Le journal est séparé de `PRIVATE` et peut donc être inclus dans un export KNOWLEDGE. Il ne contient ni secret privé ni identité d'acteur déclarée. L'empreinte permet de détecter une modification du fichier par comparaison à une valeur de référence, mais ne constitue pas une signature cryptographique ni une garantie d'immutabilité : un administrateur du stockage peut modifier ou supprimer les fichiers. Les événements sauvegardés ne sont pas réinjectés dans CORE, ne changent aucun verdict, aucune lignée de preuve ni aucune conclusion. Le statut d'archivage n'est affiché qu'après réponse positive du serveur. Les événements non archivés restent temporaires dans la page.


### Consultation du journal durable des revues humaines

La console propose un lecteur dédié du dossier KNOWLEDGE/Research : liste bornée des fichiers `premise-review-*.json`, consultation d'un fichier par son seul nom de base autorisé, affichage des champs d'annotation et recalcul SHA-256. CORE route les lectures via le service `knowledge`; l'interface n'accède jamais directement au système de fichiers. Le lecteur ne réinjecte pas les décisions dans la recherche, les claims, les sources ou les conclusions. Le statut d'intégrité compare l'empreinte recalculée au sidecar de métadonnées local; il détecte certaines altérations accidentelles, mais un administrateur pouvant modifier fichier et sidecar peut recalculer les deux. Il ne s'agit donc ni d'une signature, ni d'une preuve d'identité, ni d'une garantie d'immutabilité. PRIVATE est exclu. La liste est plafonnée à 100 entrées affichées et 2 000 fichiers examinés; chaque lecture est limitée à 64 Kio. Aucune validation d'exécution n'est revendiquée.


### Export sélectif portable des revues humaines

L'utilisateur coche les décisions dans le lecteur puis confirme explicitement l'export. CORE appelle le service knowledge, qui produit un ZIP limité à 100 événements et 8 Mio de contenu. Le ZIP contient uniquement les annotations sélectionnées, `MANIFEST.json` (chemins, tailles et SHA-256 des fichiers) et `MANIFEST.sha256` (empreinte du manifeste). PRIVATE n'est ni lu ni inclus. Le manifeste indique que l'export ne modifie aucune validation scientifique. L'archive n'est pas signée : les empreintes détectent les altérations uniquement si la référence du manifeste est fiable et ne prouvent ni l'auteur ni l'absence de falsification coordonnée. Aucun réimport automatique n'est prévu.
