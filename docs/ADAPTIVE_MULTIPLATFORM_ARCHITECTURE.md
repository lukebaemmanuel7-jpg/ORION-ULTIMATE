# ORION ULTIMATE — Architecture adaptative multiplateforme

**Statut :** règle architecturale obligatoire pour les développements à partir de cette branche.  
**Branche de référence :** `architecture/adaptive-multiplatform-core`  
**Base :** `orion-0.8.2-dev-build-20261120-191025`

## 1. Principe directeur

ORION doit s'adapter à l'environnement dans lequel il est installé, et non exiger un matériel uniforme. La même identité ORION, le même contrat fonctionnel du CORE et les mêmes formats de données doivent pouvoir être utilisés sur les appareils compatibles suivants :

- Android (téléphones et tablettes) ;
- Windows (PC portables et fixes) ;
- Linux (PC portables, fixes et serveurs) ;
- nœuds personnels ou distants explicitement autorisés.

La compatibilité est déclarée par plateforme et par capacité. Ne jamais annoncer une plateforme ou une fonction comme prise en charge tant qu'elle n'a pas passé les tests correspondants.

## 2. Architecture en couches

1. **ORION CORE** — identité, dialogue, politique de sécurité, gestion du contexte et contrats communs. Il ne doit pas dépendre directement d'une API propre à un appareil.
2. **Capability Profiler** — inventorie les capacités disponibles et leurs limites : OS/version, architecture CPU, cœurs, RAM totale/libre, GPU/VRAM et API disponibles, NPU si détecté, stockage libre/type, batterie, température et connectivité. Les valeurs indisponibles sont marquées « inconnues », jamais inventées.
3. **Resource & Model Broker** — choisit le moteur et le modèle en fonction de la tâche, de la qualité attendue, de la mémoire réellement disponible, du stockage, de la température, de l'énergie et des politiques définies. Il peut refuser un chargement risqué et proposer une solution de repli.
4. **Runtime Adapters** — adaptateurs isolés par plateforme (Android, Windows, Linux) pour voix, stockage, notifications, tâches en arrière-plan, accélération matérielle et intégration système. Le CORE ne doit pas importer directement ces API.
5. **Model Providers** — moteurs et modèles locaux ou distants derrière une interface commune. Un modèle n'est pas un agent, un framework ou un outil : le catalogue doit conserver ces catégories distinctes.
6. **ORION DATA** — mémoire, conversations, connaissances, documents, index, modèles et sauvegardes dans un espace organisé, exportable et migrable. Le code de l'application ne doit pas être le seul conteneur des données personnelles.
7. **Node Federation** — coopération facultative entre appareils autorisés. Chaque nœud annonce ses capacités et sa disponibilité; le téléphone conserve un mode autonome si les autres nœuds sont hors ligne.

## 3. Adaptation dynamique

Le profil matériel doit être évalué à l'installation, au démarrage, après un changement important de configuration et périodiquement à faible coût. Les décisions doivent se baser sur les ressources disponibles à l'instant T, pas seulement sur la RAM totale ou le nom commercial du matériel.

Les modes proposés sont des plafonds de comportement, pas des promesses de performance :

- **ECO** : réduire les modèles, la fréquence des tâches et l'activité en arrière-plan ;
- **ÉQUILIBRÉ** : arbitrage normal entre latence, qualité et consommation ;
- **PERFORMANCE** : autoriser des modèles et tâches plus exigeants si les ressources le permettent ;
- **MAXIMUM** : utiliser les ressources compatibles sans dépasser les limites de sécurité, température, mémoire, énergie ou stabilité.

Le mode automatique est le comportement par défaut. Les limites système et les protections thermiques priment toujours sur le mode choisi.

## 4. Sélection des modèles et des tâches

Chaque modèle doit avoir une fiche de capacités vérifiée : format, taille disque, mémoire minimale et recommandée mesurée, architecture/ABI, runtime, accélérateurs pris en charge, contexte maximal validé, licence et provenance. Les estimations doivent être distinguées des mesures.

Avant tout chargement, le Broker doit :
- vérifier l'espace disque et conserver une réserve configurable ;
- estimer la mémoire de travail, puis vérifier la mémoire réellement disponible ;
- vérifier ABI, runtime et compatibilité des opérateurs ;
- éviter de charger simultanément plusieurs modèles lourds sans budget mémoire explicite ;
- limiter concurrence, contexte et batch selon le profil ;
- surveiller erreurs, latence, mémoire, température et énergie ;
- décharger proprement ou revenir à un modèle de secours si les seuils sont dépassés.

Le plus grand modèle n'est pas automatiquement le meilleur choix. Le Broker choisit le modèle le plus adapté à la tâche et au budget de ressources.

## 5. Profils d'appareils

Les catégories « mobile », « PC standard » et « station puissante » sont des profils indicatifs, pas des seuils rigides. Les décisions doivent reposer sur les mesures réelles. Une machine modeste doit garder les fonctions essentielles, même si certaines fonctions IA avancées sont désactivées ou déléguées.

L'absence de GPU dédié, de NPU ou d'Internet ne doit pas empêcher le démarrage du CORE. Les fonctions qui en dépendent doivent être désactivées proprement et signalées comme indisponibles.

## 6. Données portables et synchronisation

- Garder les données hors du binaire applicatif autant que possible.
- Définir des schémas versionnés et des migrations réversibles.
- Chiffrer les données sensibles au repos et les communications entre nœuds.
- Ne jamais synchroniser secrets, clés ou données sensibles sans politique explicite.
- Utiliser une synchronisation contrôlée, avec provenance, détection de conflits, journalisation et sauvegarde préalable.
- Ne jamais remplacer silencieusement une mémoire ou une base plus récente par une copie ancienne.
- Prévoir export, import, sauvegarde, restauration et vérification d'intégrité.

## 7. Fédération sécurisée des appareils

La coopération interappareils est facultative. Les communications doivent utiliser une authentification mutuelle ou des identités de nœuds approuvées, un chiffrement moderne, des permissions minimales et une révocation possible. Sur un réseau local, ne pas supposer que tous les appareils du Wi-Fi sont fiables. À distance, privilégier un réseau privé VPN plutôt qu'une exposition directe des ports ORION à Internet.

Chaque tâche déléguée doit préciser les données nécessaires, le nœud destinataire, le délai et les limites de ressources. Les fichiers privés ne sont pas partagés par défaut. Si un nœud disparaît, la tâche doit échouer proprement ou revenir au traitement local lorsque cela est possible.

## 8. Sécurité et respect de l'appareil hôte

- Pas d'accès global au système par défaut.
- Pas d'élévation administrateur permanente.
- Pas de lecture des fichiers d'autres utilisateurs ou de dossiers professionnels sans autorisation explicite.
- Pas de démarrage automatique, service persistant ou tâche planifiée sans consentement.
- Limites CPU, RAM, stockage, réseau et durée configurables.
- Possibilité de pause, arrêt propre, désinstallation et révocation des nœuds.
- Ne jamais désactiver les protections thermiques, de sécurité ou d'économie d'énergie de l'hôte.

## 9. Contrats communs et modularité

Les modules partagent des interfaces versionnées : détection de capacités, exécution de modèle, mémoire, recherche, tâches, voix, stockage et transport inter-nœuds. Les modules spécifiques à un OS sont chargés derrière les adaptateurs correspondants. Une capacité non prise en charge doit retourner un état explicite (`UNSUPPORTED`, `UNAVAILABLE`, `DEGRADED`), jamais provoquer le crash du CORE.

## 10. Portes de validation obligatoires

Aucune intégration n'est considérée terminée sur la seule base d'une compilation ou d'un document. Chaque version doit rapporter PASS / FAIL / BLOCKED / NOT TESTED pour :

1. détection correcte du matériel et des ressources inconnues ;
2. démarrage du CORE sans GPU, sans réseau et avec mémoire limitée ;
3. sélection du modèle selon le budget de ressources ;
4. refus propre d'un modèle trop lourd ou incompatible ;
5. bascule ECO/ÉQUILIBRÉ/PERFORMANCE/MAXIMUM avec protections prioritaires ;
6. arrêt/reprise et récupération après perte d'un nœud distant ;
7. authentification, chiffrement, permissions et révocation inter-nœuds ;
8. export/import et intégrité des données portables ;
9. absence d'accès aux fichiers hôte non autorisés ;
10. tests de non-régression sur chaque plateforme réellement prise en charge.

## 11. Règle de développement

Tout nouveau module, modèle, framework ou outil proposé doit être évalué selon :
- compatibilité Android / Windows / Linux ;
- dépendances et empreinte mémoire/disque ;
- licence et provenance ;
- surface d'accès système et risques ;
- possibilité d'isolation derrière un adaptateur ;
- valeur ajoutée par rapport à l'existant ;
- tests reproductibles sur les appareils cibles.

Conserver l'implémentation existante lorsqu'elle est équivalente et stable; sinon fusionner les éléments les plus complets sans dupliquer le CORE, la mémoire ou l'identité ORION. Protéger les sources et données originales. Toute migration commence par une sauvegarde et une simulation.

**Règle finale : ORION s'adapte à l'appareil; l'appareil n'a pas à se conformer à ORION.**
