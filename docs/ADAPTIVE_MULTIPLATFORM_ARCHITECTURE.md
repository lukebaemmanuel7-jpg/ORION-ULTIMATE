# ORION ULTIMATE — Architecture adaptative multiplateforme

**Statut :** règle architecturale obligatoire pour les développements de cette branche.  
**Base technique :** `orion-0.8.2-dev-build-20261121-084-dev`.

## 1. Principe directeur

ORION doit s'adapter à l'environnement compatible dans lequel il est installé, et non imposer un matériel uniforme. Cibles architecturales : Android (téléphones/tablettes), Windows et Linux (PC portables, PC fixes et serveurs). Une plateforme ou une fonction ne peut être annoncée comme prise en charge qu'après réussite de ses tests.

## 2. Architecture en couches

1. **ORION CORE** : identité, dialogue, contexte, politiques de sécurité et contrats communs, sans dépendance directe aux API d'un appareil.
2. **Capability Profiler** : détection de l'OS/version, architecture CPU, cœurs, RAM totale et libre, GPU/VRAM et API compatibles, NPU, stockage libre/type, batterie, température et réseau. Toute valeur inconnue reste explicitement inconnue.
3. **Resource & Model Broker** : choix du moteur et du modèle selon la tâche, la mémoire réellement disponible, le stockage, la latence, l'énergie, la température et les politiques de sécurité.
4. **Runtime Adapters** : adaptateurs Android, Windows et Linux pour voix, stockage, notifications, tâches en arrière-plan, accélération et intégration système.
5. **Model Providers** : interface commune aux moteurs et modèles locaux/distants. Distinguer strictement modèles, agents, frameworks, outils et connecteurs.
6. **ORION DATA** : mémoire, conversations, connaissances, documents, index, modèles et sauvegardes dans un espace organisé, exportable et migrable.
7. **Node Federation** : coopération facultative entre appareils autorisés; chaque nœud annonce capacités et disponibilité. Le mobile reste autonome sans les autres nœuds.

## 3. Adaptation dynamique

Évaluer les capacités à l'installation, au démarrage, après changement important et périodiquement à faible coût. Décider selon les ressources disponibles à l'instant T, pas seulement selon la RAM totale ou le nom commercial.

Modes proposés :
- **ECO** : minimiser consommation, modèles et tâches d'arrière-plan.
- **ÉQUILIBRÉ** : compromis normal entre qualité, latence et consommation.
- **PERFORMANCE** : tâches et modèles plus exigeants si les ressources le permettent.
- **MAXIMUM** : exploitation des ressources compatibles sans dépasser les limites de mémoire, température, énergie, sécurité et stabilité.

Le mode automatique est le comportement par défaut. Les protections système priment toujours sur le mode choisi.

## 4. Politique de sélection des modèles

Chaque modèle doit posséder une fiche vérifiée : format, taille disque, mémoire minimale et recommandée mesurée, architecture/ABI, runtime, accélérateurs pris en charge, contexte validé, licence et provenance. Distinguer estimations et mesures.

Avant chargement, le Broker vérifie compatibilité et espace disque, conserve une réserve configurable, estime puis contrôle la mémoire disponible, limite contexte/batch/concurrence, évite plusieurs modèles lourds simultanés sans budget explicite, surveille latence/mémoire/température/énergie et décharge proprement ou revient à un modèle de secours si les seuils sont atteints. Le plus grand modèle n'est pas automatiquement le meilleur.

## 5. Dégradation fonctionnelle propre

L'absence de GPU, NPU, Internet ou d'un nœud distant ne doit pas empêcher le démarrage du CORE. Les fonctions dépendantes doivent être désactivées proprement et exposer un état explicite : `UNSUPPORTED`, `UNAVAILABLE` ou `DEGRADED`. Une capacité non prise en charge ne doit jamais provoquer le crash du CORE.

Les catégories mobile, PC standard et station puissante sont indicatives, non des seuils rigides. Les décisions reposent sur les mesures réelles.

## 6. Données portables

Garder les données hors du binaire applicatif autant que possible. Utiliser des schémas versionnés et des migrations réversibles. Chiffrer les données sensibles au repos et les communications. Prévoir provenance, détection de conflits, journalisation, sauvegarde préalable, export/import et vérification d'intégrité. Ne jamais remplacer silencieusement une mémoire plus récente par une copie ancienne.

## 7. Fédération sécurisée

La coopération est facultative. Exiger authentification des nœuds, chiffrement, permissions minimales et révocation. Ne pas considérer un Wi-Fi local comme fiable par défaut. À distance, privilégier un VPN privé plutôt qu'une exposition directe des ports à Internet. Chaque tâche déléguée précise les données nécessaires, le nœud, le délai et le budget de ressources. Les fichiers privés ne sont jamais partagés par défaut. Si un nœud disparaît, échouer proprement ou revenir au local.

## 8. Sécurité de l'hôte

Pas d'accès global ni d'élévation administrateur permanente par défaut. Pas d'accès aux fichiers d'autres utilisateurs ou aux dossiers professionnels sans autorisation explicite. Pas de démarrage automatique, service persistant ou tâche planifiée sans consentement. Limites CPU/RAM/disque/réseau/durée configurables. Pause, arrêt propre, désinstallation et révocation doivent être possibles. Ne jamais désactiver les protections thermiques ou de sécurité de l'hôte.

## 9. Contrats communs et modularité

Les modules utilisent des interfaces versionnées pour détection, exécution de modèles, mémoire, recherche, tâches, voix, stockage et transport inter-nœuds. Les API spécifiques à un OS restent derrière les adaptateurs. Conserver une seule identité, un seul CORE et une mémoire commune, sans dupliquer les moteurs ou bases de données.

## 10. Portes de validation obligatoires

Chaque version doit rapporter PASS / FAIL / BLOCKED / NOT TESTED pour :
1. détection matérielle, valeurs inconnues et ressources dynamiques ;
2. démarrage sans GPU, sans réseau et avec mémoire limitée ;
3. sélection d'un modèle adapté au budget réel ;
4. refus propre d'un modèle trop lourd ou incompatible ;
5. modes ECO/ÉQUILIBRÉ/PERFORMANCE/MAXIMUM avec protections prioritaires ;
6. perte, retour et révocation d'un nœud ;
7. authentification, chiffrement et permissions inter-nœuds ;
8. export/import et intégrité des données portables ;
9. absence d'accès aux fichiers hôte non autorisés ;
10. non-régression sur chaque plateforme annoncée comme prise en charge.

## 11. Règle de développement

Tout module, modèle, framework ou outil doit être audité pour sa compatibilité Android/Windows/Linux, ses dépendances et empreintes, sa licence/provenance, ses permissions et risques, son isolation possible, sa valeur par rapport à l'existant et ses tests reproductibles. Garder l'implémentation équivalente déjà stable; sinon fusionner le meilleur sans perdre de capacités. Protéger les sources originales. Toute migration commence par une sauvegarde et une simulation.

**Règle finale : ORION s'adapte à l'appareil; l'appareil n'a pas à se conformer à ORION.**

## 12. État d'implémentation — première tranche adaptative

La branche contient un noyau Kotlin/JVM partagé `orion-core`, consommé par l'application Android et le module `desktop-runtime-jvm` :
- `RuntimeCapabilityProfile` : contrat commun de capacités ;
- `AdaptiveResourcePolicy` : modes et garde-fous mémoire ;
- `AdaptiveModelBroker` : évaluation des modèles candidats selon plateforme et ressources ;
- `NodeFederationPlanner` : préfère le traitement local et ne propose un nœud distant que s'il est joignable et appairé; toute proposition distante exige une approbation. Le planificateur ne connecte et ne transfère rien ;
- `CapabilityProfileProvider` : contrat d'adaptateur de plateforme.

L'adaptateur Android relève RAM, stockage, batterie, charge, économie d'énergie, état thermique, réseau et renderer GPU via EGL lorsque disponible. Le chargement du GGUF actif passe par le Broker. À ce stade, le Broker évalue le modèle actif unique : le catalogue multi-modèles et le basculement entre plusieurs GGUF restent à construire. llama.cpp est encore CPU-only.

Le module `desktop-runtime-jvm` fournit un profilage en lecture seule Windows/Linux via la JVM : OS, architecture, cœurs logiques, RAM quand l'OS/JVM l'expose, stockage et interfaces réseau. GPU/VRAM, NPU, batterie et température restent inconnus avec cet adaptateur générique.

Le package Python `desktop-runtime/orion_platform` reste une base de compatibilité Windows/Linux/Termux avec profilage et planification locale/distante; il n'effectue aucun transfert réseau. Les règles Kotlin et Python doivent conserver une parité de comportement vérifiée par des tests.

**Limites à ne pas masquer :** ces modules constituent des fondations techniques, pas des applications Windows/Linux complètes. Les API GPU/NPU spécifiques, les installateurs, services de bureau, appairage sécurisé, transport chiffré et synchronisation réelle ne sont pas encore livrés. Les estimations de mémoire doivent être calibrées sur les appareils et runtimes réels.

Les tests JUnit et Python sont présents mais non exécutés dans cette session. La compilation Android/NDK et les essais sur Infinix, Windows et Linux restent NOT TESTED jusqu'à leur exécution effective.
