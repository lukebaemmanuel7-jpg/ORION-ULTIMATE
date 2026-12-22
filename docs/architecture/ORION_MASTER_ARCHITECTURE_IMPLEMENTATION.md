# ORION — Contrat d’intégration de l’architecture maître

Statut : référence d’implémentation évolutive  
Base : brouillon maître ORION et code existant de la branche main  
Principe : préserver l’existant, intégrer progressivement, tester chaque raccordement.

## 1. Autorité et identité

CORE est l’autorité centrale unique d’ORION. Il conserve l’identité, l’orchestration, la supervision, la gouvernance, l’allocation des ressources, la sécurité, la confidentialité, la continuité, la résilience et la validation finale. La délégation d’une tâche ne transfère jamais l’autorité de CORE ni celle de l’utilisateur.

Qwen est un moteur linguistique local interchangeable, jamais l’identité ni l’autorité d’ORION. Les moteurs, agents, outils, adaptateurs et interfaces exécutent des rôles bornés.

## 2. Architecture fonctionnelle

- 8 familles fonctionnelles : catégories de coordination de haut niveau.
- 32 domaines principaux : socle fonctionnel principal. Leurs définitions historiques détaillées ne sont pas toutes disponibles ; aucune mission ou identité officielle ne doit être inventée.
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

Chaque domaine principal doit être représenté dans le registre avec :
- identifiant stable ;
- nom et mission uniquement lorsqu’ils sont historiquement confirmés ;
- provenance et niveau de confiance ;
- capacités disponibles ;
- interfaces d’entrée et de sortie ;
- dépendances et groupes transversaux associés ;
- permissions et niveau de risque ;
- politique d’activation et de retour au repos ;
- état d’implémentation et tests associés.

Tant que la définition officielle d’un domaine manque, il reste enregistré comme « définition historique à confirmer » et ne reçoit aucune mission fictive. Le système peut exposer son emplacement architectural sans prétendre disposer de son expertise.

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
- les 8 familles, 32 emplacements de domaines principaux, 10 domaines spécialisés et 12 groupes transversaux ;
- les 11 regroupements et 11 rôles internes ;
- les 50 intitulés exacts du référentiel restauré et les deux référentiels distincts de 14 sous-capacités ;
- les 10 règles d’interaction, 10 scénarios, 12 cas exceptionnels et 6 piliers ;
- les ressources externes, les connexions vérifiables et les états de cycle de vie.

Les 32 emplacements portent des identifiants techniques stables, mais conservent `officialName`, `familyId` et `mission` à `null` avec le statut `RESSOURCE_ABSENTE`. Ils ne sont pas exécutables et ne représentent pas des fiches officielles reconstituées.

La conservation durable des résultats de recherche en ligne est désactivée par défaut dans CORE. Elle exige maintenant le callback d’autorisation explicite `allowRetrievedKnowledgePersistence`.

Tests ajoutés ou actualisés :
- `src/test/OrionMasterArchitecture.test.ts` ;
- `src/test/OrionArchitectureRegistry.test.ts` ;
- `src/test/OrionCoreAndRouter.test.ts`.

État de validation : tests écrits, exécution automatisée en attente. Les exécutions GitHub Actions observées pour cette branche échouent avant l’attribution d’un runner (aucune étape de job n’a démarré) ; aucun résultat PASS n’est revendiqué.

## 9. Stratégie de livraison

Intégration par lots petits et réversibles : inventaire et cartographie, registre central, routage CORE, contrats des domaines, raccordement des spécialisations et groupes, gouvernance et sécurité, observabilité, puis validation complète. Ne pas remplacer une implémentation existante avant d’avoir compris ses usages et ses tests. Ne pas fusionner dans main sans revue et validation.
