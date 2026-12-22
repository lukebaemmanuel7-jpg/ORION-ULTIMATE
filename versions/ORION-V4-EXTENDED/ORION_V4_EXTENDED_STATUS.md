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
| 32 fiches officielles des domaines | 0/32 récupérées |
| Qwen adaptatif | Module importé ; pas encore lancé par `orion-start` |
| Configuration Qwen | Exemple seulement ; aucun `~/.orion/qwen-models.json` actif fourni |
| GGUF / llama-server | Absents du dépôt et non installés par cette opération |
| Embeddings | Adaptateur créé dans l'application et injecté au CORE ; proxy loopback `/v1/embeddings` ; modèle sur 8083 toujours absent |
| RAG hybride | Raccordé au CORE et à l'application via adaptateur embeddings optionnel ; repli lexical conservé si service absent |
| Kiwix Python | Modules importés ; raccordement aux routes actives de la passerelle V4 restant à faire |
| UI Kiwix | La V4 possède déjà son interface Kiwix ; le nouveau panneau est importé séparément, pas substitué à la vue existante |
| Recherche Web | Modules importés ; activation depuis CORE et route active restant à raccorder |
| Télémétrie étendue / OCR | Présents dans la référence de passerelle expérimentale ; non portés dans le serveur V4 actif |
| Termux:Widget | Scripts V4 conservés ; adaptation du cycle de vie des services additionnels non terminée |
| Tests ajoutés | Importés, mais pas exécutés dans un environnement local de cette branche |
| Essais Infinix X6725 | Non effectués |
| Application Android native | En attente |

## Correctif de sécurité ajouté pendant la reprise
- `OrionApiAdapter` désactive désormais le suivi automatique des redirections HTTP (`redirect: 'error'`) afin d'empêcher qu'une requête authentifiée relaie son jeton Bearer vers une autre origine.
- Test Vitest dédié ajouté : `src/test/OrionApiAdapter.security.test.ts`.
- État de validation : correctif et test déposés sur la branche ; exécution Vitest/TypeScript non effectuée dans cet environnement GitHub. Le test doit encore être exécuté dans le clone local avant de considérer le correctif validé.

## Point d'intégration Qwen confirmé par inspection des scripts
- `termux-widget/bin/orion-start` démarre encore directement `llama-server` lorsqu'un GGUF est trouvé ; il ne lance pas `orion_qwen_gateway.py`.
- En conséquence, le contrôle SHA-256 strict du superviseur adaptatif n'est pas appliqué au démarrage actuel par ce script. Le module adaptatif reste isolé tant que son cycle de vie, son port, son jeton et son arrêt propre ne sont pas raccordés.
- Aucun changement du cycle de démarrage n'est appliqué ici : préserver le comportement V4 existant sans essais Termux/Android est prioritaire. Le raccordement devra être accompagné de tests de démarrage, d'échec partiel et d'arrêt sur le clone local.

## Dépendances et sécurité
- La passerelle Qwen exige un fichier actif `~/.orion/qwen-models.json`, des chemins GGUF existants et les SHA-256 réels correspondants. `qwen-models.example.json` est un modèle de configuration, jamais une configuration opérationnelle.
- Le service embeddings attendu sur loopback port 8083 n'est pas installé. Le proxy répondra indisponible tant qu'il ne sera pas présent ; aucun vecteur fictif n'est généré.
- Les archives ZIM et dépendances natives ne sont pas fournies. Les téléchargements restent soumis à consentement explicite.
- La recherche Web importée produit des résultats/extraits ; elle ne prouve pas la lecture intégrale des pages sources.
- Les valeurs matérielles non accessibles doivent rester indisponibles, jamais simulées.
- Les composants expérimentaux qui remplaceraient des fichiers V4 plus récents ne sont pas copiés par-dessus.

## Sources historiques manquantes
Les 32 fiches officielles des domaines principaux n'ont pas été retrouvées dans les sources consultées. Aucune fiche n'est reconstruite de mémoire ou inventée. Le référentiel 50/14 retrouvé ne remplace pas ces fiches.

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
- Les changements récents du CORE (persistance Web non automatique), de son test et de la sécurité des redirections ne sont donc pas couverts par les anciennes sorties de tests.
- Toute livraison de cette version devra produire un nouveau rapport horodaté, un nouveau manifeste et de nouvelles empreintes calculées sur les artefacts réellement construits.


## Raccordement CORE — RAG hybride (code déposé, validation à exécuter)
- `OrionCore` accepte désormais un fournisseur d'embeddings optionnel.
- La recherche locale peut récupérer jusqu'à 10 candidats, puis appliquer un reclassement sémantique sur les passages avec un plafond de 5 résultats.
- Si le fournisseur est absent, indisponible, renvoie des vecteurs incohérents ou échoue, le CORE conserve le classement lexical et poursuit sa réponse.
- `App.tsx` instancie `OrionEmbeddingAdapter` avec le jeton de la passerelle Termux et l'injecte dans le CORE.
- Le flux reste local : l'adaptateur appelle la route authentifiée de la passerelle loopback. Aucun service d'embeddings n'est installé par ce changement.
- Test CORE ajouté pour vérifier le reclassement des connaissances locales. Vitest, TypeScript et build non exécutés sur cette branche ; le raccordement doit être validé avant toute installation.
