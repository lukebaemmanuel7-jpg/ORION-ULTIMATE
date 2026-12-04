# ORION — Master Agent : audit initial et plan de coordination

Date : 2026-12-04  
Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`  
Branche de travail : `integration/master-agent-orion-20261204`  
Branche protégée par procédure : `main` (aucune écriture effectuée sur main)  
Base de la branche : `479a266ffb9b9db2268d3fb345938f6ca615bddd`

## 1. Périmètre et preuve de départ

- Dépôt privé accessible ; branche par défaut : `main`.
- HEAD observé de `main` : `479a266ffb9b9db2268d3fb345938f6ca615bddd` (merge du jalon « ORION completion foundations (155 commits) », daté du 2026-12-02).
- Branche d'intégration dédiée créée depuis ce SHA : `integration/master-agent-orion-20261204`.
- La branche `main` n'a pas été modifiée.
- Le dépôt contient déjà plusieurs branches d'intégration et de fondation. Elles doivent être comparées par contenu et tests avant toute réutilisation ; leurs noms ou commits ne prouvent pas à eux seuls que leurs fonctions sont intégrées à `main`.

## 2. Archive FOUNDATION 0.5.0 retrouvée et contrôlée

Deux fichiers présents dans la bibliothèque ont été examinés :

| Archive | Taille | SHA-256 | Contrôle ZIP |
|---|---:|---|---|
| `ORION_FOUNDATION_CLEAN_0.5.0.zip` | 74 597 octets | `8b29a82a0c6ceca9059dfc19f04510cb7cd86100e91e4dc30ced1a869dcf98d6` | `testzip()` sans erreur |
| `ORION_FOUNDATION_CLEAN_0.5.0_REPAIRED.zip` | 69 617 octets | `becc19e5f7d758bd6a82e7851aeeda68017a0deace2aff4d6215e0a7cce68f40` | `testzip()` sans erreur |

Les deux archives contiennent exactement les mêmes 49 fichiers non-répertoires, avec des SHA-256 identiques fichier par fichier. L'archive originale contient des entrées de répertoires parasites dont certains chemins littéraux incluent des accolades/virgules ; la variante REPAIRED nettoie ces entrées sans changer les 49 fichiers. La variante REPAIRED est donc retenue comme source de lecture de référence, sans écraser l'original.

Fichiers de référence également retrouvés :
- `ORION_COMPTE_RENDU_0.5.0.md`
- `ORION_ULTIMATE_0.5.0_INTEGRATION.patch` (SHA-256 annoncé dans le compte rendu : `e126793b78789aa8e59c564b031da4cee91d3d23053bf521a02a8fc8266ea9b5`).

### Contenu confirmé de la fondation

- Un ORION CORE unique, avec pipeline central et interfaces/adaptateurs.
- Modules : contrats, orchestration, mémoire, conversation, apprentissage, connaissances, raisonnement, réponse, contexte, langage et adaptation.
- Dépôts durables mémoire/connaissances/conversations basés sur un DATA root commun.
- Companion Termux : bridge local `127.0.0.1:8002`, modèle compatible OpenAI attendu sur `127.0.0.1:8080`; le README précise qu'il ne doit pas embarquer un second CORE ni une mémoire parallèle.
- Tests présents dans l'archive : cinq fichiers Kotlin de tests ciblant catégories 2.2, 2.3 et 2.4.
- Carte d'intégration : analyse conversationnelle injectée dans le contexte du modèle via le CORE ; contexte borné à 24 messages, 1 600 caractères/message et 8 000 caractères au total.
- Le rapport FOUNDATION déclare des tests JVM réussis pour les modules concernés, mais indique explicitement que la compilation APK, l'installation Infinix X6725 et la connexion réelle Qwen/llama-server n'ont pas été testées. Ces résultats restent des déclarations du rapport d'origine, pas une nouvelle exécution effectuée pendant cet audit.

### Réconciliation du catalogue des capacités

Les fichiers JSON de l'archive exposent :
- 50 entrées pour la catégorie 2.1 ;
- 17 entrées dans le catalogue 2.2 ;
- 8 entrées pour la catégorie 2.3 ;
- 10 entrées pour la catégorie 2.4.

Soit 85 identifiants dans ces fichiers. Le catalogue 2.2 embarque également une copie des 10 définitions 2.4 dans sa clé `categories`, ce qui explique une partie des recoupements de présentation, mais pas le total de 64 attendu dans la feuille de route utilisateur. **La liste canonique des 64 capacités reste à réconcilier** avec les documents de référence et les registres du dépôt avant d'attribuer des statuts. Aucune réduction ou fusion arbitraire des identifiants ne sera faite.

## 3. Constat initial sur le dépôt

L'arbre de `main` contient déjà des composants substantiels, notamment :
- `OrionCore.kt`, `OrionCapabilityRegistry.kt`, routeur de modèles, profil runtime ;
- dépôts DATA structurés, chiffrement de sauvegarde, gestionnaire de sauvegarde ;
- vérificateur de permissions Android et sonde runtime ;
- fournisseurs de recherche Web ;
- gateway Termux/Qwen ;
- tests unitaires Kotlin couvrant registre, bornes de conversation, persistance de connaissances, chiffrement/sauvegarde, dépôts DATA, routeur et politique de sélection des modèles.

Ces présences ne prouvent pas encore le raccordement complet ni la disponibilité sur appareil. Le dépôt présente aussi un risque structurel à auditer : l'arbre contient un chemin imbriqué anormal `android-app/app/src/main/android-app/app/src/main/cpp/...` en plus des sources Android normales. Il faut déterminer s'il s'agit d'un artefact mort, d'un doublon ou d'une source requise avant tout nettoyage.

Le dernier push du dépôt est daté du 2026-12-02 ; l'audit de cette branche est donc fondé sur l'état actuel de `main`, pas sur les seuls rapports antérieurs.

## 4. Équipe spécialisée — répartition des responsabilités

Les rôles ci-dessous constituent les pistes de travail spécialisées coordonnées par le Master Agent. Ils ne sont pas présentés comme des agents autonomes externes déjà exécutés.

1. **Architecte CORE** — identité unique, pipeline, orchestration, cycle de vie, interfaces et compatibilité des adaptateurs.
2. **Agent Intelligence** — langage, contexte, raisonnement, planification, apprentissage contrôlé et réponse.
3. **Agent DATA & Mémoire** — historique, mémoire, connaissances, migrations, sauvegardes, chiffrement au repos et intégrité.
4. **Agent Modèles & Runtime** — Model Broker, modèles open source multiples, Termux, llama.cpp, routage local/distant et contraintes RAM.
5. **Agent Web & Documents** — recherche, récupération et vérification des sources, PDF/DOCX/XLSX/PPTX/OCR, provenance et ingestion.
6. **Agent Android & UX** — démarrage, icône/shortcut Termux, UI JARVIS, permissions runtime, voix explicite et compatibilité Android.
7. **Agent Sécurité & Permissions** — consentement, confirmation des actions sensibles, validation des entrées, secrets, contrôle des fournisseurs et audit de menaces.
8. **Agent QA / Release** — tests unitaires/intégration, CI Gradle/NDK, tests de non-régression, mesures de performance et validation appareil.

Chaque piste livre des constats, changements ciblés, tests reproductibles et limites. Aucun agent spécialisé ne possède sa propre mémoire décisionnelle ni n'écrit directement dans les données durables : le CORE reste l'autorité unique.

## 5. Plan d'exécution et critères de sortie

### Phase A — Inventaire exhaustif et matrice de preuves
- Lire l'intégralité de la fondation et les sources pertinentes de `main`.
- Établir l'inventaire des modules, points d'entrée, fournisseurs, permissions, schémas DATA, tests et workflows.
- Comparer les branches d'intégration candidates à `main` par diff, historique et tests.
- Réconcilier la liste canonique des 64 capacités avec les fichiers de référence.
- Statut par capacité : `implemented_and_verified`, `implemented_unverified`, `partial`, `blocked`, `missing`, `unsupported`. Aucun statut positif sans preuve du raccordement et d'un test pertinent.

### Phase B — Protection et intégration architecturale
- Garder `main` intacte ; tous les changements dans `integration/master-agent-orion-20261204` ou des branches de travail rattachées.
- Préserver les fonctionnalités déjà utilisées ; toute suppression/remplacement exige un test de non-régression équivalent.
- Fusionner les fonctions de la fondation dans les contrats et services CORE existants, sans dupliquer l'orchestrateur, la mémoire ou le Model Broker.
- Refuser les écritures durables directes depuis les agents/adaptateurs.

### Phase C — Sécurité et données
- Cartographier données en clair/chiffrées, clés Android Keystore, export/import, migrations et restauration.
- Tester permissions, refus, révocation, confirmation utilisateur et comportement en échec.
- Vérifier provenance et traitement des contenus Web/documents comme données non fiables.

### Phase D — Capacités et fournisseurs réels
- Vérifier chaque capacité par son adaptateur réel et son état runtime.
- Raccorder et tester les fournisseurs Web, documents, modèles, Termux et automatisations.
- Définir les dégradations explicites si un fournisseur, une permission ou une dépendance manque.

### Phase E — Validation et livraison
- Exécuter tests JVM/Kotlin, tests Android, tests Python/Termux, lint, compilation Gradle/NDK et workflows CI.
- Mesurer les régressions et vérifier l'appareil cible Infinix X6725 lorsque l'environnement matériel est disponible.
- Publier un rapport par commit : fichiers modifiés, motif, commandes exactes, résultats, limites et preuves.
- Ouvrir une PR vers `main` seulement après validation ; aucune fusion automatique.

## 6. Règles de preuve

- « Fichier présent » ≠ « capacité intégrée ».
- « Classe instanciée » ≠ « flux réellement utilisé ».
- « Test unitaire vert » ≠ « fournisseur réel validé ».
- « Build Android réussi » ≠ « installation/appareil validé ».
- Toute preuve doit préciser le commit, la commande ou le workflow, le résultat brut pertinent et la portée du test.
- Les essais non exécutés sont marqués **NON TESTÉS** ; les résultats hérités d'anciens rapports sont marqués **RAPPORT HISTORIQUE**.

## 7. État au démarrage de la coordination

- Branche d'intégration créée : OUI.
- Main modifiée : NON.
- Archives ZIP contrôlées : OUI (deux variantes, 49 fichiers identiques).
- Inventaire complet du dépôt : EN COURS.
- Liste canonique des 64 capacités : À RÉCONCILIER.
- Équipe spécialisée : responsabilités définies ; exécutions indépendantes non revendiquées.
- Modifications fonctionnelles du CORE : AUCUNE dans ce premier commit d'audit.
- Tests de dépôt exécutés dans cette session : AUCUN à ce stade.


## 8. Spécification maîtresse consolidée — 2026-12-04

La spécification maîtresse détaillée fournie le 2026-12-04 devient la référence fonctionnelle de coordination. Elle confirme l'identité unique, le CORE logique central, la mémoire commune, les agents spécialisés subordonnés au CORE, le routage multi-modèles, les modes local/distant/hybride, les plateformes Android–Termux–PC, les modules Web/Documents/Vision/Voix/Automatisation/DATA, la sécurité et les exigences de validation.

Le registre machine-readable `docs/coordination/ORION_CAPABILITY_REGISTER_64.json` reprend les 50 capacités listées dans la spécification et les 14 capacités complémentaires. Les 64 entrées commencent volontairement avec le statut `audit_pending` : ce statut signifie que la vérification individuelle n'est pas encore achevée, et non que la capacité est absente ou présente. Chaque statut devra être élevé avec des preuves de tests et de raccordement au CORE. Les sous-capacités et dépendances seront ajoutées pendant l'audit des modules et de la FOUNDATION.

La liste fournie pour les 50 premières capacités est suivie comme catalogue opérationnel de la spécification. Elle devra encore être comparée, identifiant par identifiant, aux définitions JSON de l'archive FOUNDATION 0.5.0 avant toute modification des contrats historiques.

## 9. Mise à jour du démarrage Android–Termux

- Le flux Android conserve `MainActivity` comme unique activité de lancement et l'icône ORION ouvre l'interface JARVIS.
- Le coordinateur vérifie séparément le bridge local (8002) et le serveur de modèles (8080).
- Le démarrage Termux reste facultatif et soumis à une activation/commande explicite.
- Les scripts de démarrage gèrent les composants manquants séparément et évitent de relancer un composant déjà actif.
- Les chemins de lancement réels et d'arrêt doivent être configurés dans Termux ; aucune commande propre à l'installation n'est inventée.
- Le statut HTTP local ne constitue pas une authentification cryptographique du moteur. Ce point reste un risque ouvert avant exposition à des données sensibles.
- Le guide de configuration a été corrigé pour séparer correctement les étapes 6 et 7.

### Preuve CI disponible

Le workflow GitHub Actions `47274765057` sur le commit `da534069290d8b61abd12539a7bb7aa2f0d5993a` est terminé avec la conclusion `success`. Le job `unit-tests-and-build` a réussi les étapes : configuration Java 17, Android SDK, Gradle 8.9, syntaxe Bash des deux scripts Termux, tests JVM `:android-app:app:testDebugUnitTest`, compilation `:android-app:app:assembleDebug`, vérification de présence de l'APK et dépôt des artefacts. Cette preuve valide le code au SHA indiqué uniquement ; elle ne valide pas encore les modifications documentaires postérieures, l'installation sur téléphone, l'exécution réelle de Termux ni la synchronisation Android–Termux–PC.

## 10. Ordre de réalisation actualisé

1. Achever l'inventaire du dépôt et la comparaison des définitions FOUNDATION avec le registre des 64 capacités.
2. Sécuriser le protocole local Android–Termux : identité du service, authentification, protection contre rejeu et validation des réponses, sans considérer une simple réponse HTTP comme une preuve d'identité.
3. Finaliser le cycle de vie Android–Termux et ses tests d'intégration, puis effectuer les essais sur appareil.
4. Auditer le moteur de synchronisation cryptographique bidirectionnelle et ses mécanismes de conflit/reprise.
5. Raccorder et tester les fournisseurs réels Web, automatisation, modèles et documents.
6. Déployer l'audit individuel des 64 capacités, puis les audits sécurité/permissions et les validations multiplateformes.

Les changements réalisés après le workflow `47274765057` doivent être couverts par une nouvelle exécution CI avant d'être considérés comme validés.

## Lot de durcissement Android–Termux — 2026-12-04

- Le contrôle de disponibilité ne considère plus une simple réponse HTTP JSON comme un bridge opérationnel : le payload doit déclarer `ready=true`, fournir un état `memory_health` non vide et exposer un booléen `history_enabled`.
- Cette vérification valide uniquement un contrat de santé auto-déclaré. Elle n'authentifie pas cryptographiquement l'identité du service et ne doit jamais autoriser l'accès aux données sensibles ni remplacer le futur handshake authentifié.
- Les états UI distinguent désormais bridge joignable et bridge opérationnel ; l'état reste explicitement non authentifié.
- L'exécuteur de vérification/démarrage Termux est arrêté avec le cycle de vie de l'Activity, en plus de l'exécuteur conversationnel.
- Tests ajoutés pour le contrat de disponibilité : état complet accepté ; bridge non prêt, santé manquante ou champ d'état absent rejetés.
- Validation appareil et exécution CI sur le nouveau HEAD restent à effectuer.

## Journal de développement — durcissement des permissions de capacités — 2026-12-04

- Branche : `integration/master-agent-orion-20261204` (branche principale `main` non modifiée).
- Modifications :
  - `android-app/app/src/main/java/com/orion/assistant/core/OrionCapabilityRegistry.kt` : les vérificateurs de permissions qui lèvent une exception échouent désormais en refus (fail closed) ; les permissions du descripteur sont copiées à l'enregistrement pour éviter une mutation externe ultérieure.
  - `android-app/app/src/test/java/com/orion/assistant/core/OrionCapabilityRegistryTest.kt` : test de non-exécution du handler si le fournisseur de permissions est indisponible.
- Commits :
  - `33671478e8c22ef5003f5a9d0112c7b4629bf2c4` — durcissement du registre.
  - `b8675d53d10b216d74efc630e08a78e848e7af6f` — test de régression.
- Tests : test ajouté, mais non exécuté dans cet environnement. Aucune nouvelle exécution CI n'a encore été trouvée pour ce HEAD.
- Limites : le registre reste sans handlers fonctionnels enregistrés dans l'application ; ce lot ne valide donc aucune des 64 capacités de bout en bout. La vérification Android réelle reste à effectuer.
- Prochaine action : obtenir une exécution CI sur le HEAD de la branche, puis inventorier les adaptateurs réels et raccorder uniquement les capacités disposant d'un handler et de permissions effectives.

- Complément au lot : le message de refus ne divulgue plus une liste de permissions vide lorsque le vérificateur échoue ; il indique désormais que l'autorisation est absente ou impossible à vérifier.
- Commit complémentaire : `e59e885da3c757734aa9b6a264efb331016bf2b1`.
- CI déclenchée pour ce commit : run `47280628044`, état observé `pending` au moment du journal ; résultat non encore connu.

## Progression technique — 2026-12-04, lot de reprise

### Intégration au CORE
- Les diagnostics de profil runtime et du routeur de modèles restent enregistrés dans le registre partagé.
- `knowledge.search` et `knowledge.save` sont enregistrés dans le même registre et utilisent le dépôt persistant réel. La recherche est en lecture seule ; l'écriture exige `WRITE_MEMORY` et une confirmation explicite.
- Le pipeline `OrionCore.respond` utilise le Master Agent pour séquencer la récupération du contexte et la génération de réponse. Il borne l'historique, récupère mémoire et connaissances locales, complète par la recherche Web, déduplique, persiste les références retenues et transmet les éléments au routeur de modèles.

### Master Agent
- Moteur d'exécution de plans : validation des tâches, dépendances, cycles, reprises bornées, échec/skipping, poursuite des tâches indépendantes.
- Trois agents connectés aux vrais fournisseurs existants : mémoire structurée, moteur de recherche multi-fournisseurs, routeur de modèles.
- Planificateur d'intentions déterministe et conservateur pour les demandes explicites de mémoire et de recherche Web.
- Les références structurées sont désormais conservées comme artefacts entre agents au lieu d'être aplaties en texte.
- Limite : le planificateur n'est pas un planificateur LLM général et aucun écran de pilotage des plans n'est encore présent.

### Synchronisation — fondations Python
- Modules auparavant manquants ajoutés : identité/trust, enveloppes signées, staging SQLite chiffré par codec injecté.
- Registre de confiance persistant SQLite et anti-rejeu séquencé persistant ajoutés.
- La séquence n'est validée qu'après staging durable ; répétition strictement identique en attente traitée idempotemment.
- La CI exécute maintenant les tests Python du protocole.
- Limites non résolues : aucun fournisseur de signature asymétrique de production, aucun codec AEAD de production, aucun serveur HTTPS réel, aucun client Android/PC, aucune résolution/application de conflits. La synchronisation multiplateforme n'est donc pas validée.

### Historique CI et corrections
- Run `47281088885` : succès sur les tests JVM, la syntaxe shell et l'assemblage APK Debug pour le lot diagnostics.
- Les premiers runs des tests Python ont mis au jour une clé publique de fixture trop courte, un cas de test d'entrée invalide incorrect et une erreur de syntaxe dans le garde anti-rejeu. Ces défauts ont été corrigés.
- Les tests Python de synchronisation ont ensuite passé dans le run `47282715875`; les tests JVM de ce run ont détecté la perte des sources structurées entre agents.
- Le run `47282825717` a reproduit ce défaut avant la correction des artefacts structurés.
- Le code actuel transporte maintenant `OrionKnowledgeItem` dans les résultats des tâches. Une nouvelle CI doit confirmer cette correction et compiler l'APK.

### État de validation
Aucun des résultats ci-dessus ne valide les 64 capacités, la synchronisation réseau réelle, la sécurité cryptographique de production ou l'exécution sur appareil. Les statuts restent distincts : implémenté, raccordé, testé, vérifié, validé sur appareil.

### Données Android — chiffrement local
- Le dépôt de connaissances et l'historique de conversation de l'application utilisent désormais AES-256-GCM avec clé Android Keystore, nonce aléatoire et AAD distinct.
- Les anciens journaux TSV/Base64 sont migrés après écriture chiffrée durable ; les parseurs échouent explicitement sur des lignes malformées.
- Les faits mémoire structurés restent chiffrés dans le dépôt Keystore ; les anciens fichiers mémoire simples sont migrés.
- La page mémoire et les capacités CORE utilisent les dépôts chiffrés.
- `memory.search` est en lecture ; `memory.remember` exige permission d'écriture et confirmation. Les conflits sont exposés au CORE.

Limite : l'export actuel n'est pas encore portable entre appareils, car les fichiers chiffrés par Keystore restent liés à la clé locale. Le reconditionnement portable dans l'archive chiffrée et la récupération de clé ne sont pas encore implémentés.

### Orchestration multi-agents — extension
- Le moteur exécute désormais les tâches indépendantes en parallèle avec une limite configurable.
- Les résultats transportent des références structurées et leurs sources jusqu'à l'agent de synthèse.
- Le planificateur déterministe peut déclencher mémoire et recherche Web sur intentions explicites.
- Limite : aucune planification LLM générale, aucun orchestrateur d'actions Android ni interface dédiée de gestion des plans.

### Nouvelle validation CI
- Le run `47283793280` a réussi : 17 tests Python de synchronisation, tests JVM, APK Debug, vérification et téléversement d'artefacts.
- Le lot suivant ajoute les capacités mémoire au CORE et le parallélisme borné ; la CI correspondante doit encore être vérifiée sur le dernier SHA.

### Interface Master Agent
- Un écran Android est maintenant accessible depuis Modules : saisie d'une demande, exécution hors thread UI, ordre des tâches, états, tentatives, erreurs et références.
- Le bouton appelle `OrionCore.orchestrateRequest`, donc le planificateur et les spécialistes injectés.
- Limite : le planificateur reste déterministe et fondé sur les intentions mémoire/recherche ; il n'est pas encore un planificateur général LLM.

### Mémoire chiffrée via capacités CORE
- `memory.search` et `memory.remember` sont enregistrés dans le registre partagé.
- La recherche utilise le dépôt Keystore réel.
- L'écriture persistante exige `WRITE_MEMORY` et une confirmation explicite ; les contradictions sont renvoyées avec les identifiants des faits concernés.
- Les migrations créent une copie de récupération chiffrée avant de supprimer le journal legacy en clair.

### Validation Android instrumentée
- Tests instrumentés ajoutés pour migration, chiffrement, récupération et détection d'altération des journaux DATA.
- Le workflow construit l'APK AndroidTest et exécute les tests sur un émulateur API 35.
- Cette validation émulateur ne remplace pas la validation sur le téléphone Infinix réel.
- CI pour le workflow étendu : `47285137556`, en attente au moment de cette mise à jour.
