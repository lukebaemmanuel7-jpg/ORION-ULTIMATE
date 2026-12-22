# ORION — Consolidation de l'architecture runtime
Date : 22 décembre 2026

## Portée
Cette consolidation actualise les 32 domaines, les 10 domaines spécialisés, les 11 regroupements, le cycle de vie, les six mémoires, les douze connexions, Qwen/llama.cpp et l'interface officielle. Elle distingue les contrats ajoutés des exécuteurs réellement présents.

## 1. 32 domaines principaux
- Le catalogue V1 conserve les huit familles et les 32 fiches, quatre par famille.
- Les fiches contiennent identité, mission, responsabilités, capacités, entrées, sorties, dépendances, permissions, actions interdites, activation et politique mémoire.
- `OrionArchitectureRuntime.ts` ajoute un contrat runtime par domaine : propriétaire de famille, mode d'exécution, niveau de risque, état initial, état de fin, politique d'échec et critères d'acceptation.
- Les 32 contrats portent explicitement `SPECIFICATION_ONLY` et `executorId: null`. Le catalogue est disponible dans CORE, mais les 32 exécuteurs ne sont pas déclarés raccordés.
- Les intitulés/missions V1 restent des conceptions créées le 22/12/2026, pas une transcription des sources historiques originales.

## 2. Dix domaines spécialisés
- Les dix identifiants et handlers déterministes existants sont conservés.
- Politique : activation à la demande, invocation contrôlée par CORE, retour à `IDLE` dans le bloc `finally`.
- Le groupe transversal 9 est activé temporairement par le chemin actuel de CORE puis remis au repos.
- Les contrats runtime indiquent que les handlers existent, mais qu'ils n'ont pas été revalidés dans cette modification.
- Le code reste présent dans le bundle ; le retour à `IDLE` n'est pas un déchargement physique. Ce dernier n'est pas démontré.
- Legal Intelligence reste inactive hors demande et son résultat est indicatif, non un avis juridique.

## 3. Onze regroupements
- Les onze contrats fonctionnels existants sont conservés.
- Un mapping de domaines vers regroupements est maintenant exposé dans `ORION_GROUPING_DOMAIN_MAP`.
- Les associations sont dérivées des missions du catalogue V1 et portent `PENDING_USER_REVIEW`; elles ne sont pas présentées comme décisions historiques confirmées.
- Chaque regroupement coordonne des contributions, mais CORE conserve le routage, les permissions, l'arbitrage et la validation finale.

## 4. Cycle de vie global
- Les quatorze états officiels et le gestionnaire de transitions existants sont conservés.
- CORE enregistre maintenant les familles, 32 domaines catalogués, dix spécialisations, douze groupes transversaux, onze regroupements, six espaces mémoire, douze connexions et l'interface; il synchronise aussi les états observés des connexions.
- La synchronisation globale actualise les états des groupes, domaines spécialisés, mémoires, familles, domaines catalogués, regroupements et interface.
- Les domaines principaux restent `DISPONIBLE`, pas `PRET` ou `ACTIF`, tant qu'un exécuteur n'est pas raccordé.
- Les connexions ont leur propre statut et ne sont pas assimilées à des composants exécutables.
- Le raccordement de toutes les transitions aux processus physiques et à chaque adaptateur reste à terminer; la connexion resource-guard-to-components demeure donc dégradée.

## 5. Six espaces mémoire
La façade `OrionMemorySpacesManager` dispose maintenant d'adaptateurs pour les six espaces :
- personnelle → `OrionIntelligentMemory`, portée personal;
- opérationnelle → `OrionIntelligentMemory`, portée mission;
- expérientielle → gestionnaire mémoire et hydratation/persistance applicative;
- connaissances → `OrionRagIndex` et stockage documentaire local;
- système → journal CORE borné, sans texte utilisateur;
- coffre privé → gestionnaire dédié, verrouillé par défaut.

Les contrôles interdisent l'injection automatique des espaces non autorisés et refusent l'accès externe aux espaces mémoire. CORE route ses recherches personnelle/opérationnelle par la façade. Certains chemins de recherche de l'agent Master restent encore reliés directement à leur adaptateur historique : l'unification complète de tous les chemins d'accès n'est donc pas revendiquée.

Le verrouillage du coffre est appliqué. Le chiffrement persistant du backend coffre n'est pas prouvé par le gestionnaire mémoire seul et doit être audité séparément.

## 6. Douze connexions
Le registre distingue maintenant les faits vérifiés et le travail manquant :
- CORE → familles : connecté au registre;
- CORE → domaines : dégradé, dix handlers spécialisés présents, 32 fiches cataloguées, exécuteurs principaux non raccordés;
- CORE → groupes : gestionnaire des douze groupes;
- domaines → groupes : partiel, car le groupe 9 est actuellement fixe pour les invocations spécialisées;
- domaines → domaines : pipeline DAG existant pour les domaines spécialisés;
- domaines → outils : outils déterministes, RAG et recherche distante sous préférence;
- domaines → moteurs : Thoth disponible et Qwen facultatif;
- moteurs → adaptateurs : passerelle Termux présente, runtime llama.cpp externe;
- mémoires → CORE : six backends reliés à la façade, mais certains chemins historiques contournent encore cette façade;
- interface → CORE : application raccordée, tableau architectural vivant ajouté mais encore à approfondir;
- sécurité → opérations : contrats présents, application universelle non démontrée;
- garde-fou → composants : garde-fou présent, cycle de vie global encore partiellement raccordé.

Les statuts ne sont plus tous déclarés `OK` lorsque le code ne le prouve pas.

## 7. Qwen et llama.cpp
Topologie confirmée par le code :
- interface Web → bridge Termux : `http://127.0.0.1:8080`;
- bridge → serveur llama.cpp : `http://127.0.0.1:8081` par défaut;
- bridge : `/health`, `/v1/status`, `/v1/chat/completions`;
- llama.cpp : sondes `/health` et `/v1/models`, génération `/v1/chat/completions`;
- jeton Bearer envoyé au bridge;
- verrou d'inférence dans le bridge et délai amont par défaut de 60 secondes;
- adaptateur Web de génération avec délai de 65 secondes, aligné sur le délai amont de 60 secondes du bridge.

Le bundle Web ne démarre pas le processus llama-server et ne contient pas les modèles GGUF. Le runtime Termux externe doit gérer le processus, les fichiers, la sélection du modèle et les seuils de ressources. Le CORE doit distinguer bridge joignable, serveur joignable, modèle prêt et génération réussie.

## 8. Interface officielle
La page Modules expose maintenant un tableau d'architecture partiel relié au snapshot CORE, avec observations de connexion, états de cycle de vie et statut bridge/modèle/RAM/stockage/CPU; les alertes et commandes d'administration restent à approfondir :
- huit familles et les 32 fiches;
- dix domaines spécialisés et leur état;
- onze regroupements et leurs domaines associés;
- douze groupes transversaux;
- les quatorze états;
- six espaces mémoire et état des backends;
- douze connexions avec vérifié / manquant;
- topologie bridge Termux / llama.cpp.

La direction officielle Jarvis sombre/bleue est conservée. Les indicateurs sont présentés comme spécification, raccordement ou état observé; ils ne doivent jamais simuler une exécution.

## 9. Limites et validation
- Aucun test, build ou GitHub Actions n'a été lancé pour cette consolidation.
- Les changements ont été effectués sur `feat/orion-architecture-contracts-20261222`.
- Le mapping des domaines vers les regroupements est dérivé et attend une revue utilisateur.
- Les 32 domaines sont spécifiés, pas exécutables.
- Le déchargement physique des spécialisations n'est pas prouvé.
- La façade mémoire existe, mais tous les chemins ne l'utilisent pas encore.
- Le cycle de vie global couvre maintenant les composants au niveau du registre, mais les transitions physiques de chaque ressource ne sont pas toutes intégrées.
- Le runtime llama.cpp est externe à cette branche Web.
- La validation finale nécessite une revue statique puis les validations Termux, à exécuter séparément par l'utilisateur.
