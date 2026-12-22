# ORION — Contrat d’intégration de l’architecture maître

Statut : référence d’implémentation évolutive  
Base : brouillon maître ORION et code existant de la branche main  
Principe : préserver l’existant, intégrer progressivement, tester chaque raccordement.

## 1. Autorité et identité

CORE est l’autorité centrale unique d’ORION. Il conserve l’identité, l’orchestration, la supervision, la gouvernance, l’allocation des ressources, la sécurité, la confidentialité, la continuité, la résilience et la validation finale. La délégation d’une tâche ne transfère jamais l’autorité de CORE ni celle de l’utilisateur.

Qwen est un moteur linguistique local interchangeable, jamais l’identité ni l’autorité d’ORION. Les moteurs, agents, outils, adaptateurs et interfaces exécutent des rôles bornés.

## 2. Architecture fonctionnelle

- 8 familles fonctionnelles : catégories de coordination de haut niveau.
- 32 domaines principaux : socle fonctionnel principal, désormais décrit dans `src/core/OrionMainDomainCatalog.ts` par 32 spécifications de conception réparties sur les 8 familles. Les intitulés et missions de cette V1 ont été conçus à la demande de l'utilisateur le 22/12/2026 ; ils ne sont pas présentés comme une transcription historique retrouvée.
- 10 domaines spécialisés : compétences à activation conditionnelle.
- 12 groupes transversaux : fonctions partagées entre les domaines.
- 11 regroupements et 11 rôles internes : structures de coordination et de délégation.
- 50 capacités et la matrice comparative des 14 sous-capacités : références historiques restaurées dans cette branche. Les 14 états de cycle de vie et les 12 connexions sont exposés par le registre existant ; les 10 règles, 10 scénarios, 12 cas exceptionnels et 6 piliers sont raccordés au manifeste CORE.

Ces catégories ne sont pas interchangeables. En particulier, les agents spécialisés ne sont pas assimilés aux 32 domaines principaux.

## 3. Pipeline CORE

1. Recevoir et qualifier la demande.
2. Évaluer risques, autorisations, confidentialité et ressources.
3. Construire un plan de tâche borné.
4. Sélectionner les domaines, groupes, agents et outils nécessaires.
5. Exécuter séquentiellement, avec au plus une tâche active et une tâche en attente.
6. Contrôler les résultats, les sources, les erreurs et les limites.
7. Valider et présenter le résultat.
8. Ramener les composants temporaires à leur état de repos et journaliser les événements nécessaires sans contenu privé superflu.

## 4. Cycle de vie et ressources

Les composants spécialisés restent inactifs ou déchargés hors besoin. Toute activation doit être traçable, limitée à la tâche et suivie d’un retour à l’état de repos, sauf état persistant explicitement prévu. Le Resource Guard peut refuser, différer ou réduire une tâche lorsque les ressources sont insuffisantes. Aucun parallélisme non maîtrisé.

## 5. Sécurité et confidentialité non négociables

- Caméra et microphone désactivés par défaut ; activation uniquement sur demande explicite, avec état visible et arrêt immédiat.
- La reconnaissance biométrique n’est jamais une condition d’accès aux fonctions ordinaires.
- Les opérations privées ou sensibles exigent l’autorisation adaptée.
- Le coffre privé est isolé des moteurs linguistiques et des recherches externes.
- Aucun apprentissage durable, enregistrement mémoire, modification de configuration ou mise à jour de connaissances sans autorisation explicite.
- Les communications externes et opérations sensibles ou irréversibles exigent confirmation.
- Distinguer faits vérifiés, hypothèses et incertitudes ; conserver la provenance.
- Les erreurs d’un composant ne doivent pas faire tomber CORE ; prévoir dégradation contrôlée et récupération.

## 6. Contrat d’intégration des 32 domaines

Chaque domaine principal est représenté dans le catalogue de conception avec :
- identifiant stable ;
- nom et mission ;
- provenance explicite (`DESIGNED_IN_THIS_CHANGE`) et validation utilisateur en attente ;
- capacités disponibles ;
- interfaces d’entrée et de sortie ;
- dépendances et groupes transversaux associés ;
- permissions et niveau de risque ;
- politique d’activation et de retour au repos ;
- état d’implémentation et tests associés.

Les 32 spécifications V1 sont maintenant présentes et exposées par CORE. Elles sont des contrats de conception, pas des preuves d’exécution : chaque domaine reste `SPECIFICATION_ONLY` et `PENDING_USER_REVIEW` jusqu’à validation de sa définition puis implémentation réelle.

## 7. Critères d’acceptation

Une composante n’est déclarée opérationnelle que si :
1. son contrat et son propriétaire logiciel sont identifiés ;
2. son interface est réellement raccordée à CORE ;
3. ses permissions et ses limites sont appliquées ;
4. ses états de cycle de vie sont cohérents ;
5. les erreurs et indisponibilités sont gérées ;
6. des tests unitaires et d’intégration couvrent ses comportements ;
7. le build, le typage et la suite de tests passent.

## 8. État d’intégration de la première phase

Le manifeste exécutable est défini dans `src/core/OrionMasterArchitecture.ts` et exposé par `OrionCore.getArchitectureOverview()`.

Il regroupe :
- les 8 familles, les 32 spécifications de domaines principaux, 10 domaines spécialisés et 12 groupes transversaux ;
- les 11 regroupements et 11 rôles internes ;
- les 50 intitulés exacts du référentiel restauré et les deux référentiels distincts de 14 sous-capacités ;
- les 10 règles d’interaction, 10 scénarios, 12 cas exceptionnels et 6 piliers ;
- les ressources externes, les connexions vérifiables et les états de cycle de vie.

Les 32 domaines portent des identifiants stables, un nom, une mission, des responsabilités, des capacités, des entrées/sorties, des dépendances, des permissions et des règles d’activation. Leur statut reste `SPECIFICATION_ONLY` : aucun exécuteur opérationnel n’est revendiqué.

La conservation durable des résultats de recherche en ligne est désactivée par défaut dans CORE. Elle exige maintenant le callback d’autorisation explicite `allowRetrievedKnowledgePersistence`.

Tests ajoutés ou actualisés :
- `src/test/OrionMasterArchitecture.test.ts` ;
- `src/test/OrionArchitectureRegistry.test.ts` ;
- `src/test/OrionCoreAndRouter.test.ts`.

État de validation : tests écrits, exécution automatisée en attente. Les exécutions GitHub Actions observées pour cette branche échouent avant l’attribution d’un runner (aucune étape de job n’a démarré) ; aucun résultat PASS n’est revendiqué.

## 9. Raccordement fonctionnel — deuxième phase

Les interfaces et mécanismes suivants sont maintenant reliés à CORE :

- Le tableau Intelligence reçoit un snapshot unifié de supervision : état global, connexions, piliers, composants, domaines, groupes, capteurs, file d’attente, ressources, alertes et santé des passerelles.
- Le gestionnaire des tâches personnelles est injecté dans CORE ; l’interface Tâches passe par ses méthodes CORE et la supervision expose les compteurs de tâches sans mélanger ces tâches aux missions Master Agent.
- La mémoire intelligente est injectée dans CORE : écriture explicite, recherche, suppression, restauration, détection des conflits et supervision passent par le port CORE. La désactivation de la mémoire personnelle bloque les nouvelles écritures/imports personnels sans exposer ni effacer silencieusement les faits dormants ; la portée Mission reste distincte et le coffre privé demeure isolé.
- Les 32 spécifications de domaines, les 50 capacités et la matrice comparative des 14 sous-capacités sont exposées par CORE. Les domaines sont décrits fonctionnellement, mais leur exécution reste à implémenter et à vérifier.
- L’interface expose également les 11 regroupements, les 11 rôles, les 14 états officiels, les enregistrements de cycle de vie, les 10 règles d’interaction, les 10 scénarios, les 12 cas exceptionnels et les 6 piliers.
- Les fiches des 12 connexions suivent les 12 relations exactes du chapitre 16 du brouillon maître. Chaque fiche expose propriétaire, interface, protocole, schéma de données, permissions, dépendances, délai, gestion d’erreur, repli, identifiant de test et dernière vérification.
- L’état de disponibilité d’une connexion est séparé de son état de validation : `validationStatus` reste `PENDING` jusqu’à l’exécution réussie du test associé. Aucun PASS n’est anticipé.
- Les relations domaine↔groupe sont appliquées à chaque invocation avec retour du groupe 9 à l’état de repos dans `finally`.
- Les relations domaine↔domaine passent par `executeDomainPipeline` : étapes séquentielles, dépendances antérieures obligatoires, mapping explicite des résultats et arrêt en cas d’échec.
- Les domaines qui demandent une analyse approfondie peuvent solliciter le routeur exclusivement local via `invokeDomainWithLocalModel`. Le clic explicite dans l’interface autorise le traitement des seules données de ce domaine ; aucun coffre privé ni historique mémoire n’est injecté.
- Les connexions moteur↔adaptateur distinguent moteur joignable, passerelle seule joignable et adaptateur présent mais runtime absent.
- Le garde-fou est appliqué avant les travaux lourds. Conversations, missions Master Agent et analyses locales partagent une seule file CORE (1 active + 1 en attente).
- Les groupes B/C actifs peuvent être suspendus par politique de ressources puis restaurés lorsque les ressources redeviennent suffisantes. Les groupes A ne sont jamais suspendus ; la suspension du groupe de perception 7 coupe immédiatement caméra et microphone, et ce groupe n’est jamais réactivé automatiquement. L’activation des capteurs exige d’abord le groupe 7 actif puis un consentement explicite.
- Les contrôles de permissions des domaines spécialisés sont raccordés au contexte d’exécution de l’application.

La relation domaine↔domaine est maintenant opérationnelle au travers de CORE ; elle ne constitue pas une autorisation d’appels directs entre domaines. La relation domaine↔moteur utilise Qwen uniquement sur action explicite et lorsque le routeur est exclusivement local.

## 10. Validation et limites restantes

Tests ajoutés ou étendus pour :
- les 12 contrats de connexion et leurs états ;
- le snapshot de supervision ;
- les transitions du cycle de vie Qwen ;
- la suspension/restauration réversible des groupes ;
- le partage de la file entre conversation et mission ;
- le pipeline de dépendances entre domaines ;
- l’analyse approfondie locale avec consentement explicite.

Les tests n’ont pas encore obtenu de résultat d’exécution. GitHub Actions crée les exécutions mais les exécutions échouent avant toute étape visible et sans journal exploitable ; la cause exacte n’est pas établie et aucun PASS n’est revendiqué. La validation TypeScript, Vitest, build, Termux et appareil reste à obtenir.

Les 32 spécifications de conception V1 sont présentes ; leur validation utilisateur et leur raccordement à des exécuteurs concrets restent à faire. Les connexions préparées, dégradées ou bloquées sont signalées comme telles et ne sont pas présentées comme opérationnelles.

## 11. Stratégie de livraison

Intégration par lots petits et réversibles : inventaire et cartographie, registre central, routage CORE, contrats des domaines, raccordement des spécialisations et groupes, gouvernance et sécurité, observabilité, puis validation complète. Ne pas remplacer une implémentation existante avant d’avoir compris ses usages et ses tests. Ne pas fusionner dans main sans revue et validation.

## 12. Contrats d'architecture — rôles, sous-domaines, données et exceptions

Le fichier `src/core/OrionArchitectureContracts.ts` formalise les exigences de structure et de gouvernance décrites dans le brouillon maître.

- **8 contrats de familles et 11 contrats de regroupements** : les familles exposent mission, responsabilités, entrées/sorties, permissions et domaines rattachés ; les regroupements exposent finalité, responsabilités, flux attendus et contraintes. Les contrats de famille sont dérivés des 32 fiches du catalogue V1, quatre par famille.
- **11 rôles internes** : chaque rôle possède désormais un périmètre, des responsabilités, permissions, actions interdites, données lisibles/écrivable, limites de délégation et événements d'audit. CORE demeure le seul détenteur de l'autorité centrale.
- **32 sous-domaines de familles** : l'index rattache les 32 fiches du catalogue actuel aux huit familles, quatre par famille. Il est dérivé de `OrionMainDomainCatalog.ts` et ne prétend pas restaurer une seconde liste historique.
- **35 entités de données** : utilisateur, identité ORION, famille, domaine, groupe, rôle, capacité, fonction, action, outil, moteur, agent, service, adaptateur, connecteur, tâche, mission, processus, événement, permission, consentement, ressource, dépendance, connexion, mémoire, document, connaissance, source, preuve, résultat, erreur, diagnostic, sauvegarde, version et configuration. Chaque contrat définit les champs requis/optionnels, le propriétaire, la sensibilité par défaut, la provenance, la rétention et les règles d'accès LLM/recherche externe.
- **12 contrats de gouvernance** : autorité CORE, file séquentielle, permissions, moindre privilège, coffre privé, capteurs, statuts véridiques, provenance, apprentissage approuvé, actions externes, ressources et récupération.
- **50 contrats de capacités Phase 1** : chaque intitulé exact possède une section, un module propriétaire, des entrées/sorties, dépendances, permissions, critères d'acceptation et une politique moteur. Leur statut d'exécution reste `NOT_VERIFIED` tant que les fonctions concrètes et les preuves de test ne sont pas raccordées.
- **14 contrats comparatifs Phase 2** : ils restent explicitement une matrice comparative liée à Phase 1, et ne sont pas comptés comme 14 capacités indépendantes.
- **10 contrats de scénarios** : les dix scénarios du brouillon maître sont structurés en étapes CORE, familles concernées, résultat attendu et repli sûr.
- **12 politiques de cas exceptionnels** : chaque cas possède une décision CORE, des actions immédiates, des éléments à préserver, un repli, un message utilisateur et une condition de récupération. `resolveOrionExceptionalCase()` permet de retrouver une politique sans déclencher d'action système.

La fonction `evaluateOrionDataAccess()` applique les contrôles déclarés pour le rôle appelant, la sensibilité, l'accès LLM, la recherche externe, le consentement, les extraits approuvés et le coffre privé. Ces contrats sont exposés dans `OrionCore.getArchitectureOverview()` et inclus dans le manifeste architectural.

**Limite explicite :** les contrats et politiques sont maintenant définis dans le code, mais cela ne prouve pas que chaque composant métier applique déjà toutes les décisions à chaque point d'entrée. Le raccordement exhaustif des contrôles, l'intégration des politiques d'exception au superviseur runtime et les tests restent à effectuer. Aucun test n'a été lancé dans le cadre de cette modification.

## 13. Consolidation runtime du 22/12/2026

Le détail de la mise à jour des domaines, spécialisations, regroupements, cycle de vie, six mémoires, connexions, Qwen/llama.cpp et interface officielle est documenté dans `ORION_RUNTIME_ARCHITECTURE_CONSOLIDATION.md`.

Les points techniques importants sont :
- les 32 domaines V1 disposent maintenant de contrats runtime enrichis, mais restent `SPECIFICATION_ONLY` sans exécuteur déclaré ;
- les dix domaines spécialisés conservent l'activation à la demande et le retour à `IDLE`, sans prétendre à un déchargement physique ;
- les onze regroupements disposent d'une association explicite aux domaines, marquée en revue utilisateur ;
- CORE enregistre globalement les composants dans le gestionnaire des quatorze états et synchronise les états observables de plusieurs catégories ;
- les six mémoires disposent d'une façade et de backends reliés; certains chemins historiques restent à migrer vers cette façade ;
- les douze connexions déclarent explicitement les raccordements partiels au lieu de les présenter tous comme opérationnels ;
- la topologie réelle est bridge Termux sur `127.0.0.1:8080`, puis llama.cpp sur `127.0.0.1:8081` par défaut ;
- la page Modules expose un tableau de bord architectural vivant, avec les limites d'exécution affichées.

Aucun test, build ou GitHub Actions n'a été lancé pendant cette consolidation.
