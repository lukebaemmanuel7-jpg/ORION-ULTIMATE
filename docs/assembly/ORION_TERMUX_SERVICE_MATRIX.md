# ORION — Matrice des services du runtime Termux

Branche : `build/orion-complete-termux-20261226`  
État documentaire : inventaire statique du code présent, sans exécution ni validation.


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

## Légende

- **Enregistré CORE** : fournisseur et opérations présents dans `OrionServiceRegistry`, opérations reliées à des routes CORE.
- **Présent, non enregistré** : adaptateur/composant instancié ou interface présente, mais aucune famille correspondante dans le registre de services.
- **Partiel / conditionnel** : dépend d'une configuration, d'une permission, d'un fournisseur ou d'un matériel.
- **Hors hôte Termux** : code ou contrat appartenant à une autre surface; ne pas le déclarer opérationnel sur Termux sans adaptateur.

## 1. Services enregistrés dans le CORE Termux

| Famille | Fournisseur principal | Opérations déclarées | État |
|---|---|---|---|
| language | modèle partagé du CORE | reasoning_budget, build_prompt | Enregistré CORE; disponibilité du modèle conditionnelle |
| conversation | orchestrateur de dialogue | prepare, complete, context, respond | Enregistré CORE |
| calculation | calcul déterministe | evaluate | Enregistré CORE; périmètre de calcul limité à l'implémentation existante |
| memory | OrionMemoryService | search, integrity, recover, history, remember_calculation, search_private, save_private_fact, save_profile, save_knowledge_note, save_conversation | Enregistré CORE; mémoire personnelle et coffre soumis aux options/consentements |
| knowledge | bibliothèque locale + bibliothèque hors ligne + Kiwix | status, archive_bytes, export_bundle, import_bundle, kiwix_catalogue, kiwix_download, kiwix_open, kiwix_search, kiwix_article, kiwix_auto_acquire, archive_research_result, archive_research_dossier | Enregistré CORE; état agrégé, export/import portable et opérations Kiwix passent par le registre; stockage et réseau conditionnels |
| research | recherche coordonnée Web + index mémoire local + livres ZIM | search, search_sources, answer | Enregistré CORE; Web, index local et libzim restent conditionnels |
| documents | DocumentProcessor + TermuxDocumentAdapters | import_file, import_bytes, save_chunks, archive_private, read_private, export_private, reindex, archive_file, adapter_status | Enregistré CORE; disponibilité PDF/OCR publiée dans le statut partagé; OCR soumis à autorisation explicite |
| translation | TranslationService | translate | Enregistré CORE; fournisseur linguistique local requis |
| voice | TermuxVoiceAdapter | enable_microphone, listen_once, speak, speak_as_agent | Enregistré CORE; écoute toujours désactivée par défaut, Termux:API requis |
| skills | OrionTermuxSkillsRuntime | request, confirm, continue_arguments | Enregistré CORE; chaque compétence conserve son contrôle d'autorisation |
| automation | moteur d'automatisation des skills | run_due | Enregistré CORE; exécution explicite, pas de tâche de fond implicite |
| reminders | TermuxReminderStore | deliver_due | Enregistré CORE |
| system | runtime Termux | status, identity | Enregistré CORE; statut observationnel |
| federation | runtime + services de provisionnement | read_authority_manifest, configure_revocation, configure_local_revocation, configure_signed_revocation, configure_persistent_revocation | Enregistré CORE; inactif sans provisionnement explicite et racines de confiance |

La famille `knowledge` constitue le point d'entrée unique de la bibliothèque locale, de la couverture des livres hors ligne et de Kiwix. Son opération `status` agrège ces trois états; `export_bundle` et `import_bundle` manipulent uniquement la bibliothèque KNOWLEDGE, jamais le coffre PRIVATE. Les opérations Web Kiwix utilisent `invoke_service()` plutôt que d'appeler directement les adaptateurs. La famille `documents` reste responsable du traitement/extraction des fichiers et de la sélection explicite des fragments à conserver.

## 2. Composants Termux présents mais non enregistrés comme services CORE

| Composant | Constat statique | Travail d'assemblage restant |
|---|---|---|
| Console Web / Widget | Interfaces clientes du runtime; le statut commun transporte le catalogue CORE | Présentation visuelle du catalogue à confirmer; aucune logique métier parallèle ne doit être ajoutée dans l'interface |
| Adaptateurs documentaires | TermuxDocumentAdapters injecte les extracteurs PDF/OCR optionnels dans DocumentProcessor; le statut distingue configured et unavailable | Présence/configuration publiée; cela ne constitue pas un essai réel d'extraction. OCR reste opt-in |
| Supervision Qwen adaptative | Modules de supervision/adaptation présents dans l'arborescence documentaire du runtime | Vérifier leur rôle exact dans le démarrage courant avant de les déclarer comme service distinct; le modèle reste un seul fournisseur linguistique |
| Bridge Android–Termux | Authentification et contrats de liaison présents dans les composants de transport | Maintenir le bridge comme transport/client du runtime, pas comme second CORE ou service métier autonome |

## 3. Capacités qui ne doivent pas être déclarées opérationnelles sur Termux sans preuve d'adaptateur

- Les moteurs scientifiques avancés (électronique, physique, statistiques, simulation, optimisation) au-delà du calcul déterministe effectivement routé.
- Les connecteurs WhatsApp, Messenger, Instagram, Telegram et autres plateformes, tant qu'une intégration officielle concrète, ses permissions et son compte ne sont pas configurés.
- Les fonctions Android natives, les capteurs et les actions inter-applications : elles appartiennent à l'adaptateur Android, pas au seul runtime Termux.
- Les adaptateurs PC et les services distants/fédérés non provisionnés.
- Les fonctions multimédias qui dépendent d'un moteur ou d'un périphérique absent.

## 4. Règles pour les prochains raccordements

1. Une seule instance CORE et un seul registre de services par runtime.
2. N'enregistrer un service que si son fournisseur existe et si chaque opération pointe vers une route CORE déjà enregistrée.
3. Ne pas enregistrer un simple nom de capacité comme fournisseur fictif.
4. Toute opération vocale d'écoute doit conserver le consentement explicite; le statut ne doit jamais activer le microphone.
5. Les compétences restent derrière SkillExecutionGate, permissions et confirmations; leur présence dans le registre ne vaut pas autorisation.
6. Les opérations de mémoire privée, d'archivage et de fédération conservent leurs contrôles existants.
7. Le serveur, la console Web et le Widget utilisent le même runtime; ils ne créent pas de copie des services.
8. La disponibilité doit distinguer au minimum : absent, enregistré, configuré, disponible et opérationnel. L'état « enregistré » ne prouve pas une exécution réussie.

## 5. Limites de cet inventaire

Cet inventaire est fondé sur la lecture des fichiers de la branche, pas sur une exécution. Aucun test, lint, build, APK, GitHub Actions, installation ou essai sur appareil n'a été lancé pour cette étape. Les mentions « enregistré » décrivent le câblage statique, pas une validation fonctionnelle.


### Force indicative des éléments de recherche

La recherche coordonnée renvoie un objet `confidence` et la synthèse finale reçoit le même état. Il s'agit d'une appréciation heuristique non calibrée, jamais d'une probabilité. CORE prend en compte les familles Web/index local/ZIM présentes, la diversité des hôtes et fournisseurs Web, les scores disponibles, les dates Web interprétables et les désaccords potentiels. Une date absente ou illisible n'est pas assimilée à une date récente. Un désaccord potentiel limite le niveau et impose une revue contextuelle. Le niveau `strong` exige les trois familles, au moins deux hôtes et fournisseurs Web, un score moyen disponible suffisant et une date Web interprétable; il ne garantit pas la vérité. Les limites et l'absence de calibration sont renvoyées explicitement. Aucun archivage n'est effectué et PRIVATE reste exclu.


### Traçabilité des affirmations

La synthèse doit rattacher chaque paragraphe factuel important à des marqueurs existants (`[SOURCE n]`, `[INDEX LOCAL n]`, `[LIVRE HORS LIGNE n]`). CORE contrôle ensuite chaque marqueur par rapport aux références réellement disponibles, distingue les paragraphes reliés, partiellement reliés et non reliés, et signale les marqueurs inconnus. Le contrôle est également appliqué au parcours hors ligne.

Ce mécanisme vérifie uniquement la présence et la validité des références déclarées. Il ne démontre pas que la source étaye sémantiquement l'affirmation ni que celle-ci est vraie. Aucune référence manquante n'est fabriquée et aucun archivage n'est déclenché.


### Correspondance entre affirmations et contenus sources

Après validation des marqueurs, l'audit compare les mots significatifs de chaque paragraphe aux extraits correspondants réellement chargés (Web, index local KNOWLEDGE/DOCUMENT et passages ZIM). Il expose les termes communs, un score lexical indicatif par référence et les catégories `possible_support`, `weak_support` et `no_lexical_support`; les références inconnues ou absentes restent distinctement signalées. Les valeurs numériques avec unités communes peuvent déclencher un signal d'écart à examiner.

Ce mécanisme n'est pas un moteur d'implication sémantique : le score ne constitue ni une probabilité, ni une preuve de vérité. Les paraphrases, négations, unités équivalentes, périodes et contextes peuvent échapper à cette comparaison. Un écart numérique n'établit pas une contradiction. Les extraits restent bornés et proviennent du même jeu de sources déjà collecté; aucun test ni archivage n'est effectué.


### Signaux contextuels bornés

L'audit enrichit la correspondance lexicale avec un petit lexique de synonymes bilingues, des signaux de polarité (négation/affirmation), les années explicites et des comparaisons numériques converties dans quelques dimensions communes (fréquence, tension, puissance, masse, longueur, durée, ratio, température, résistance, décibels). Chaque signal est attaché à la source réellement citée et reste inspectable.

Précautions : la négation est repérée grossièrement à l'échelle du paragraphe; les synonymes sont incomplets; les conversions ne sont pas exhaustives et les températures sont seulement comparées dans la même échelle; une année non présente dans un extrait peut être expliquée ailleurs dans la source. Aucun signal ne certifie une contradiction, une implication ou la vérité. Aucun test n'est lancé pendant cette phase.


### Vérification sémantique assistée

Le second passage utilise le modèle linguistique existant via le modèle sérialisé du CORE. Il ne collecte aucune source supplémentaire : au plus quatre paragraphes candidats, trois références par paragraphe, huit extraits distincts de 700 caractères et six affirmations atomiques (deux par paragraphe au maximum). Les statuts par source sont supported, contradicted, insufficient_evidence et ambiguous. Chaque affirmation doit être un segment exact du paragraphe; toutes les références citées doivent être évaluées et aucune ne peut être inventée. La décomposition, les verdicts d'inférence et les limites de causalité sont détaillés ci-dessous.

Cette évaluation est une assistance sémantique, pas une preuve de vérité ni une validation indépendante du modèle. Elle ne remplace pas la lecture des sources complètes et impose une revue humaine pour les contradictions ou ambiguïtés. Aucun nouvel accès réseau, aucune persistance et aucun accès à PRIVATE ne sont introduits.


### Décomposition des affirmations et examen des inférences

Le vérificateur décompose jusqu'à quatre paragraphes, deux affirmations atomiques par paragraphe et six affirmations au total. Il évalue chaque source citée séparément (jusqu'à trois sources par paragraphe, huit extraits distincts de 700 caractères au maximum). CORE exige les segments exacts du texte et l'examen exhaustif des références citées; aucune référence ne peut être inventée.

Pour chaque affirmation, le contrôle distingue l'énoncé directement soutenu (`direct`), l'inférence prudente (`valid_bounded_inference`), le saut logique non étayé (`unsupported_leap`), l'incertitude (`unclear`) et l'absence d'inférence (`not_applicable`). Un saut non étayé ne peut jamais recevoir un statut global `supported`; une inférence prudente est indiquée séparément comme `inference_supported`. Corrélation, succession temporelle et causalité restent distinctes.

Le modèle identifie aussi les dépendances entre affirmations à l'aide d'identifiants ordonnés (`C1` à `C6`). `depends_on` ne peut référencer que des affirmations précédentes déjà validées : CORE rejette les identifiants inconnus, les auto-références et les cycles. Les relations sont classées `independent`, `supported_chain`, `missing_premise`, `unclear` ou `not_applicable`. Une prémisse insuffisamment étayée empêche de valider la chaîne (`insufficient_evidence`); une relation incertaine produit `ambiguous`. Les prémisses absentes doivent être signalées, jamais inventées. Ce graphe est une revue assistée par modèle, non une preuve logique formelle. CORE agrège les affirmations terminales (nœuds qui ne servent pas de prémisses à un autre nœud) après propagation du statut de leurs ancêtres. L'agrégat devient `contradicted` si une conclusion terminale est contredite, `insufficient_evidence` si une prémisse terminale ou héritée est insuffisante, `ambiguous` si une dépendance demeure incertaine, `inference_supported` si les chaînes sont étayées mais incluent une inférence prudente, et `supported` uniquement si toutes les conclusions terminales examinées sont soutenues. Le rapport expose les conclusions terminales, le nombre d'arêtes et la validation acyclique. Cette synthèse reste limitée aux six affirmations au plus extraites par le passage : elle ne prouve pas l'exhaustivité de l'extraction ni la vérité de la réponse. Un passage distinct recherche jusqu'à six omissions matérielles dans un maximum de huit extraits disponibles, y compris les sources non citées dans la réponse : réserves, éléments contraires, limites de périmètre, de date ou contexte. Chaque signal doit contenir une citation exacte et une référence effectivement attachée au paragraphe; CORE valide la sous-chaîne et rejette les références inventées. Un échec donne `not_verified`. Les omissions sont des pistes de revue, car les extraits sont bornés et peuvent ne pas contenir le document complet. CORE attribue ensuite un niveau déterministe (`critical`, `high`, `moderate`, `low`) à partir des statuts d'affirmation validés, de leur caractère terminal et du type d'omission. Le verrou `conclusion_gate` vaut `blocked` pour un signal critique, `manual_review_required` pour un signal élevé/modéré, `not_verified` si l'audit d'omission échoue sans signal supérieur, ou `clear_within_review_scope` si aucun risque supérieur n'est présent. Le classement priorise la revue sans modifier les verdicts et n'est pas une mesure calibrée de probabilité. La relation entre sources est classée comme corroborante, conflictuelle, complémentaire, non comparable ou sans objet; les sources complémentaires ne valent pas corroboration.

Ce résultat demeure une estimation assistée par modèle sur des extraits bornés; il ne constitue pas une preuve de vérité ni une démonstration logique formelle. Les contradictions, ambiguïtés et inférences discutables doivent être examinées humainement.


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

### Inventaire de couverture dans l'audit de recherche

CORE inventorie les paragraphes non vides hors titres Markdown avant la décomposition assistée par modèle. Le budget de quatre paragraphes/huit extraits n'efface plus les paragraphes non sélectionnés : ceux-ci, les énoncés sans référence et les paragraphes sans claim validé sont inscrits dans `coverage_audit`. Toute lacune de couverture interdit `clear_within_review_scope` et maintient `not_verified`. L'inventaire est volontairement conservateur et peut inclure des paragraphes de transition; il ne garantit pas l'exhaustivité de la détection des affirmations. Aucune validation d'exécution n'est revendiquée.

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


| Fonction | Service CORE | Opérations | Périmètre / limites |
|---|---|---|---|
| Lecture du journal des revues humaines | knowledge | list_review_logs, read_review_log | KNOWLEDGE/Research uniquement; fichiers de revue autorisés, liste/lecture bornées, vérification SHA-256 via sidecar; aucune réinjection dans l'analyse; PRIVATE exclu. |

| Fonction | Service CORE | Opération | Périmètre / limites |
|---|---|---|---|
| Export sélectif du journal humain | knowledge | export_review_logs | Confirmation explicite, 1–100 annotations, 8 Mio max, ZIP avec manifeste SHA-256; PRIVATE exclu; non signé. |
