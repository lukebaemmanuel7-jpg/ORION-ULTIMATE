# ORION V4 étendue — registre de portage

## Objectif et base
Cette arborescence est une copie de travail autonome de la V4 présente sur `main`. Les fichiers V4 d'origine sont conservés. Les extensions expérimentales sont portées ici sans remplacer silencieusement les composants centraux.

## Éléments récupérés et ajoutés
- Brouillon maître architectural : `docs/ORION_BROUILLON_MAITRE/ORION_BROUILLON_MAITRE.md`.
- Référentiel historique compréhension/raisonnement : `docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md` (50 capacités + 14 sous-capacités ; exigences cibles, pas preuve d'implémentation).
- Modules autonomes : passerelle Qwen adaptative, superviseur Qwen, surveillance des ressources, recherche Web/preuves, catalogue Kiwix/OPDS, acquisition ZIM, lecteur python-libzim facultatif, bibliothèque de connaissances, adaptateur embeddings et panneau Kiwix.
- Tests unitaires d'extensions et manifestes d'exemple importés.
- Passerelle expérimentale complète conservée dans `termux-widget/server/extensions/orion_termux_bridge_v041_reference.py` comme référence de portage, pas comme serveur actif.

## État réel du raccordement

| Élément | État dans cette copie |
|---|---|
| V4 d'origine | Copie conservée ; aucune suppression volontaire |
| Brouillon maître | Récupéré |
| Référentiel historique 50/14 | Récupéré, provenance conservée |
| 32 domaines principaux | Référentiel maître récupéré ; portage runtime suivi indépendamment, sans exigence de fichiers séparés |
| Qwen adaptatif | Cycle de vie optionnel raccordé à `orion-start` / `orion-stop` / `orion-status` ; activation explicite `ORION_QWEN_ADAPTIVE=1` |
| Configuration Qwen | Exemple seulement ; aucun `~/.orion/qwen-models.json` actif fourni |
| GGUF / llama-server | Absents du dépôt et non installés par cette opération |
| Embeddings | Adaptateur créé dans l'application et injecté au CORE ; proxy loopback `/v1/embeddings` ; modèle sur 8083 toujours absent |
| RAG hybride | Raccordé au CORE et à l'application via adaptateur embeddings optionnel ; repli lexical conservé si service absent |
| Kiwix Python | Routes actives authentifiées raccordées ; lecteur local conditionné à python-libzim et essais en attente |
| UI Kiwix | La V4 possède déjà son interface Kiwix ; le nouveau panneau est importé séparément, pas substitué à la vue existante |
| Recherche Web | Route active et fournisseur CORE raccordés ; soumis au consentement externe et essais en attente |
| Télémétrie Android / OCR | Routes actives `/v1/device` et `/v1/ocr` raccordées ; disponibilité des capteurs et Tesseract à valider sur Android |
| Termux:Widget | Cycle Qwen adaptatif raccordé dans les scripts V4 ; essais réels Termux et second client encore attendus |
| Tests ajoutés | Importés, mais pas exécutés dans un environnement local de cette branche |
| Essais Infinix X6725 | Non effectués |
| Application Android native | En attente |

## Correctif de sécurité ajouté pendant la reprise
- `OrionApiAdapter` désactive désormais le suivi automatique des redirections HTTP (`redirect: 'error'`) afin d'empêcher qu'une requête authentifiée relaie son jeton Bearer vers une autre origine.
- Test Vitest dédié ajouté : `src/test/OrionApiAdapter.security.test.ts`.
- État de validation : correctif et test déposés sur la branche ; exécution Vitest/TypeScript non effectuée dans cet environnement GitHub. Le test doit encore être exécuté dans le clone local avant de considérer le correctif validé.

## Point d'intégration Qwen — raccordement opt-in
- `termux-widget/bin/orion-start` conserve le démarrage direct V4 par défaut ; le mode adaptatif est opt-in via `ORION_QWEN_ADAPTIVE=1`.
- En mode adaptatif, le script démarre la passerelle sur loopback, vérifie son endpoint `/health` authentifié, transmet le fichier de jeton privé au pont V4 et conserve un PID distinct.
- Le pont V4 transmet le jeton Bearer Qwen uniquement depuis un fichier régulier privé (permissions 0600), refuse les liens symboliques, et authentifie aussi ses sondes de disponibilité.
- `orion-stop` arrête la passerelle adaptative ; le délai d'arrêt commun laisse davantage de temps au superviseur pour terminer son processus `llama-server` enfant.
- Aucun modèle, binaire, empreinte ou jeton n'est généré automatiquement. La configuration et les ressources doivent être fournies avant activation.
- Le code raccordé n'a pas été exécuté ici. Les essais Google AI Studio et Termux sont réservés aux environnements de test indiqués par l'utilisateur.

## Dépendances et sécurité
- La passerelle Qwen exige un fichier actif `~/.orion/qwen-models.json`, des chemins GGUF existants et les SHA-256 réels correspondants. `qwen-models.example.json` est un modèle de configuration, jamais une configuration opérationnelle.
- Le service embeddings attendu sur loopback port 8083 n'est pas installé. Le proxy répondra indisponible tant qu'il ne sera pas présent ; aucun vecteur fictif n'est généré.
- Les archives ZIM et dépendances natives ne sont pas fournies. Les téléchargements restent soumis à consentement explicite.
- La recherche Web importée produit des résultats/extraits ; elle ne prouve pas la lecture intégrale des pages sources.
- Les valeurs matérielles non accessibles doivent rester indisponibles, jamais simulées.
- Les composants expérimentaux qui remplaceraient des fichiers V4 plus récents ne sont pas copiés par-dessus.

## Référentiel des domaines principaux
Les 32 domaines principaux appartiennent à l'architecture ORION décrite dans le brouillon maître récupéré. Leur définition normative ne suppose pas 32 fichiers distincts. Le registre technique runtime est un mécanisme de portage et de validation, non une seconde source d'identité ni un inventaire de fichiers manquants.

## Validation et périmètre
- Tests GitHub Actions et compilation APK : exclus du périmètre demandé.
- Vérifications statiques et tests locaux Python/TypeScript : à exécuter dans un environnement cloné avec dépendances installées.
- Scripts Termux:Widget : tests Android à effectuer.
- Aucun essai physique n'a été réalisé sur l'Infinix X6725 / Android 15 / Termux F-Droid.
- Cette copie n'est pas une livraison prête à installer.

## Règles de livraison
- Ne pas fusionner dans `main` sans autorisation.
- Ne pas installer sur l'appareil avant raccordement et tests locaux.
- Ne pas remplacer la configuration active par un manifeste exemple.
- Ne jamais inventer d'empreinte SHA-256, de modèle, d'archive ou de résultat de test.


## Gouvernance des connaissances — correctif CORE
- Les résultats de recherche Web restent désormais du contexte temporaire pendant la réponse.
- Le CORE ne déclenche plus `saveKnowledge` automatiquement à la suite d'une recherche en ligne.
- Le test `OrionCoreAndRouter.test.ts` vérifie que le callback de persistance n'est pas appelé pendant la récupération Web.
- Le mécanisme d'enregistrement durable sur approbation explicite reste à raccorder à l'interface de consentement ; ce correctif empêche l'enregistrement implicite mais ne prétend pas achever ce flux.
- Validation : modifications déposées sur la branche ; Vitest et TypeScript non exécutés ici.


## Portée des preuves de validation héritées
- Les rapports, journaux Vitest, manifestes et archives sous `delivery/` proviennent du paquet V4 antérieur et sont conservés comme preuves historiques de cette base.
- Ils ne constituent pas une validation de la branche `integration/orion-v4-extended`, car les extensions importées et les correctifs ajoutés depuis n'ont pas été rejoués dans le même environnement.
- Les changements récents du CORE (persistance Web non automatique), de son test, de la sécurité des redirections et des routes Kiwix/recherche ne sont donc pas couverts par les anciennes sorties de tests.
- Toute livraison de cette version devra produire un nouveau rapport horodaté, un nouveau manifeste et de nouvelles empreintes calculées sur les artefacts réellement construits.


## Raccordement CORE — RAG hybride (code déposé, validation à exécuter)
- `OrionCore` accepte désormais un fournisseur d'embeddings optionnel.
- La recherche locale peut récupérer jusqu'à 10 candidats, puis appliquer un reclassement sémantique sur les passages avec un plafond de 5 résultats.
- Si le fournisseur est absent, indisponible, renvoie des vecteurs incohérents ou échoue, le CORE conserve le classement lexical et poursuit sa réponse.
- `App.tsx` instancie `OrionEmbeddingAdapter` avec le jeton de la passerelle Termux et l'injecte dans le CORE.
- Le flux reste local : l'adaptateur appelle la route authentifiée de la passerelle loopback. Aucun service d'embeddings n'est installé par ce changement.
- Test CORE ajouté pour vérifier le reclassement des connaissances locales. Vitest, TypeScript et build non exécutés sur cette branche ; le raccordement doit être validé avant toute installation.

## Cycle de vie Qwen adaptatif — code raccordé, essais appareils en attente
- Activation : définir `ORION_QWEN_ADAPTIVE=1` dans l’environnement du lanceur/widget. Sans cette variable, le démarrage V4 direct reste inchangé.
- En mode adaptatif, `orion-start` démarre la passerelle sur loopback, vérifie son endpoint `/health` authentifié, transmet le fichier de jeton privé au pont V4 et conserve un PID distinct.
- `orion-stop` arrête d’abord la passerelle adaptative ; le délai d’arrêt commun a été étendu pour laisser au superviseur le temps d’arrêter son processus `llama-server` enfant. `orion-status` affiche l’état authentifié de la passerelle.
- Le pont V4 transmet le jeton Bearer Qwen uniquement depuis un fichier régulier privé (permissions 0600), refuse les liens symboliques, et authentifie aussi ses sondes de disponibilité.
- Configuration requise : `~/.orion/qwen-models.json` construit à partir de `termux-widget/manifests/qwen-models.example.json`, avec chemins réels, empreintes SHA-256 calculées localement, et binaire `llama-server` présent. Le manifeste exemple n’est pas utilisable tel quel.
- Jeton requis : `~/.orion/state/qwen-gateway.token`, 43 caractères base64url, fichier privé 0600. Aucun modèle, binaire, empreinte ou jeton n’est généré automatiquement.
- Ports par défaut : passerelle 8081, moteur enfant 8082 ; tous deux loopback.
- Vérifications réservées aux appareils : démarrage/arrêt répétés, mauvais jeton, configuration absente/invalide, empreinte GGUF incorrecte, RAM insuffisante, indisponibilité du modèle principal, bascule fallback et absence de processus enfant orphelin.
- Aucun essai appareil n’est déclaré réussi. Les essais sur Termux et le second client précéderont toute activation par défaut ou livraison installable.


## Préparation de la validation croisée — mise à jour
- Dossier de passation ajouté : `TEST_HANDOFF_AI_STUDIO_AND_TERMUX.md`. Il décrit l'import de cette copie dans Google AI Studio, les commandes de validation Web, la campagne Termux en deux phases et les éléments à retourner.
- Scripts Termux : si le script du pont V4 est absent après le démarrage d'un moteur Qwen, le lanceur arrête maintenant le moteur ou la passerelle adaptative au lieu de laisser un processus isolé.
- `orion-status` : correction du retour à la ligne de l'état de la passerelle Qwen adaptative.
- Pont V4 : les sondes authentifiées et les appels de génération Qwen refusent désormais les redirections HTTP, afin de ne pas relayer le jeton privé vers une destination redirigée.
- Documentation Termux : clarification des ports réels (pont ORION 8080 ; Qwen direct 8081 ; passerelle adaptative 8081 et moteur enfant 8082) et des prérequis du mode adaptatif.
- Ces changements sont des corrections de code et de documentation seulement. Aucun test n'a été exécuté après ces modifications ; ils doivent être examinés et validés dans Google AI Studio et Termux comme prévu.


## Raccordements Kiwix / recherche Web — ajout de code
- Nouveau service `termux-widget/server/orion_termux_extensions.py` : façade bornée pour catalogue OPDS Kiwix, téléchargement ZIM après action explicite, recherche/lecture locale via libzim optionnel et recherche Web transitoire Bing RSS + DuckDuckGo.
- Le pont Termux actif expose maintenant les routes authentifiées :
  - `GET /v1/kiwix/status`
  - `POST /v1/kiwix/catalogue`
  - `POST /v1/kiwix/download` (consentement explicite côté interface ; confirmation de taille si nécessaire)
  - `POST /v1/kiwix/search`
  - `POST /v1/kiwix/article`
  - `POST /v1/research`
- Les routes valident l'origine, le jeton Bearer, les tailles de corps et les contrats. Les téléchargements restent soumis aux contrôles HTTPS, hôtes autorisés, SHA-256, plafond cumulatif de 2 Gio et consentement déjà présents dans le catalogue.
- L'adaptateur TypeScript expose les méthodes et types Kiwix correspondants. Le panneau de bibliothèque Termux connectée est désormais accessible depuis le module Kiwix existant.
- La recherche CORE combine maintenant Wikipédia FR et la recherche Web Termux lorsque le pont est appairé ; le contrôle de confidentialité externe existant reste appliqué et les résultats ne sont pas enregistrés automatiquement.
- Aucun serveur embeddings n'est ajouté par ces changements ; le repli lexical reste nécessaire.
- Ces raccordements n'ont pas encore été exécutés. Les contrats, imports, compatibilité Android/libzim et erreurs réseau doivent être validés dans AI Studio et Termux. Ils ne constituent pas une preuve de fonctionnement.

- Tests ajoutés mais non exécutés : `termux-widget/tests/test_orion_termux_extensions.py` couvre la façade Kiwix/recherche avec dépendances simulées. Il reste à compléter les tests HTTP de bout en bout dans les deux environnements.

- CORE interroge désormais aussi les archives ZIM locales vérifiées via `TermuxKiwixSearchProvider`. Cette recherche locale reste disponible indépendamment du consentement de recherche externe ; Wikipédia et la recherche Web Termux restent derrière le réglage de confidentialité externe.

## Télémétrie Android et OCR — raccordement du pont
- Le pont actif expose maintenant `GET /v1/device` avec les propriétés Android disponibles via `getprop`, la batterie via Termux:API, les zones thermiques sysfs en lecture seule, la RAM, le stockage et le nombre de cœurs. Chaque champ peut rester indisponible si Android/Termux ne l'expose pas.
- Le pont expose `POST /v1/ocr` : authentification Bearer, approbation explicite obligatoire, PNG/JPEG seulement, image plafonnée à 5 Mio, Tesseract facultatif, langue fra/eng, fichier temporaire privé et suppression avant réponse de succès.
- Les adaptateurs TypeScript proposent `fetchDeviceInfo()` et `recognizeImage()`. Aucun traitement caméra/microphone continu n'est ajouté ; l'OCR ne s'active qu'à la demande et aucune image n'est conservée volontairement.
- Ces routes restent à tester sur l'appareil réel, notamment permissions sysfs, Termux:API, disponibilité Tesseract et suppression du fichier temporaire.


## Intégrations complémentaires déposées — 22 décembre 2026
- Manifeste Qwen mis à jour avec les URL sources et empreintes SHA-256 publiées pour les fichiers GGUF Q4_K_M 1.5B et 0.5B. Les fichiers modèles ne sont pas téléchargés dans le dépôt ; le contrôle local du superviseur reste obligatoire.
- Manifeste d'exemple Qwen3 Embedding 0.6B Q4_K_M ajouté avec taille et SHA-256 publiées par la source ; service désactivé par défaut.
- Script explicite `termux-widget/bin/orion-embeddings start|stop|status` ajouté. Il vérifie taille et SHA-256 avant démarrage et lie llama-server à 127.0.0.1:8083. Le démarrage n'est pas automatique et le script n'a pas encore été exécuté sur Termux.
- Dépendance optionnelle libzim conservée séparée ; le lecteur ZIM demeure conditionné à l'installation réelle.
- Registre technique des domaines principaux ajouté ; il est découplé du référentiel architectural et n'impose aucun fichier individuel par domaine.
- Module Android natif isolé ajouté sous android-native : hôte WebView loopback et navigation par balayement tactile. Ce n'est pas une réécriture native complète ni une reconnaissance de gestes par caméra. Aucun droit caméra/micro n'est demandé.
- Validation Gradle, compatibilité SDK, comportement loopback, intégration du service embeddings et essais Termux restent à effectuer dans les environnements prévus.

## Consolidation de la traçabilité et des contrats CORE — code déposé, tests non exécutés
- Le brouillon maître et la source normative des 50 capacités / 14 sous-capacités sont reconnus comme récupérés ; le registre de traçabilité conserve les 64 exigences et les états historiques de la matrice sans les transformer en validations techniques.
- Le registre technique accepte une définition de domaine complète avec un identifiant stable, un ordinal dans la plage architecturale, les champs requis, une référence Git, une empreinte SHA-256 vérifiée et une identité examinée. Il ne crée aucun emplacement fictif et ne remplace pas le brouillon maître.
- L'enregistrement technique d'une définition ne rend pas automatiquement le domaine exécutable.
- Les 12 connexions distinguent désormais la disponibilité observée de leur validation technique ; le statut de validation reste PENDING.
- Le cycle de vie Qwen utilise une recherche de chemin parmi les transitions autorisées, afin de ne pas tenter directement des transitions impossibles depuis INDISPONIBLE ou EN_ATTENTE.
- Le manifeste Kiwix indique le lecteur natif ORION / python-libzim facultatif ; aucun processus kiwix-serve n'est requis par cette passerelle.
- Des tests ciblent ces contrats, la couverture des 32 domaines, la matrice exacte et les transitions Qwen. Ils ont été ajoutés sans être exécutés.

- Registre machine-readable ajouté pour les 10 scénarios et les 12 cas exceptionnels : 19 cas de test nommés et reliés au fichier de tests, tous en statut PENDING. Le panneau Intelligence expose cette couverture sans afficher de PASS anticipé.
