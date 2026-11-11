# Informatique, programmation et réseaux — Référence ORION
Édition hors ligne 1.0

## Architecture d'un ordinateur
Le processeur exécute des instructions. La mémoire vive conserve temporairement programmes et données actifs. Le stockage persistant conserve les fichiers après arrêt. La carte mère relie les composants ; le système d'exploitation gère processus, mémoire, fichiers, périphériques et permissions. Un bit vaut 0 ou 1 ; un octet vaut 8 bits. Les unités décimales (kB, MB, GB) et binaires (KiB, MiB, GiB) ne sont pas identiques.

Un processus possède un espace mémoire et des ressources ; un thread est un fil d'exécution au sein d'un processus. La concurrence permet plusieurs tâches en progression ; le parallélisme exécute réellement plusieurs tâches en même temps sur plusieurs cœurs. Un blocage peut venir d'une attente réseau, d'un verrou, d'une mémoire insuffisante ou d'un calcul trop long. Les opérations lourdes ne doivent pas bloquer le thread d'interface d'une application mobile.

## Algorithmique
Un algorithme est une suite finie d'étapes précises. Les trois structures fondamentales sont séquence, condition et boucle. Une variable nommée contient une valeur ; une fonction regroupe une opération réutilisable. Une liste conserve un ordre, un ensemble évite les doublons, une table associative relie des clés à des valeurs. La recherche linéaire parcourt les éléments en O(n) ; la recherche dichotomique dans une liste triée est en O(log n). Le tri fusion a une complexité typique O(n log n). Choisir une structure de données adaptée améliore lisibilité et performance.

## Programmation
Un langage compilé transforme le code source en code exécutable ou intermédiaire ; un langage interprété exécute le programme via un environnement d'exécution. Les types courants sont entier, flottant, booléen, chaîne et collection. Une fonction doit avoir un objectif clair, des entrées documentées et un résultat défini. Les exceptions signalent une situation qui empêche le déroulement normal ; elles doivent être traitées sans masquer les causes réelles. Les tests unitaires vérifient des fonctions isolées ; les tests d'intégration vérifient les interactions ; les tests de régression protègent les comportements déjà corrigés.

Le débogage consiste à reproduire l'erreur, lire la trace, identifier la fonction fautive, isoler une hypothèse, corriger une seule cause puis tester. Un message de pile d'appels indique le chemin d'exécution jusqu'à l'erreur. Ne jamais ignorer une exception sans journal utile. Les journaux ne doivent pas contenir de mot de passe, clé API, jeton ou donnée privée.

## Programmation orientée objet
Une classe décrit un type d'objet ; un objet est une instance. L'encapsulation protège l'état interne. L'héritage spécialise un comportement, tandis que la composition assemble des composants. Une interface définit un contrat. Préférer des responsabilités simples et des dépendances explicites. Les tests et la documentation doivent décrire le comportement observable, pas seulement l'implémentation.

## Développement Android
Une Activity gère un écran et son cycle de vie. Un Service peut exécuter un travail durable sous les restrictions Android. Un BroadcastReceiver réagit à des événements autorisés. Un ContentProvider expose des données via des URI. Les permissions sont demandées au moment utile et expliquées. Les fichiers privés de l'application conviennent aux données locales ; les préférences stockent de petits paramètres. Les opérations réseau et calculs intensifs se font hors du thread principal. Les tâches en arrière-plan doivent respecter Doze, les limites de démarrage et les politiques de batterie.

Un APK est un paquet Android signé. Gradle orchestre compilation et dépendances. Le manifeste déclare composants et permissions. Une application fiable gère absence de réseau, refus de permission, rotation d'écran, interruption, stockage insuffisant et mise à jour. Un test sur émulateur ne remplace pas un test sur le téléphone réel.

## Git et maintenance logicielle
Un dépôt Git conserve l'historique. Un commit représente un changement cohérent et descriptif. Une branche isole un travail. Avant une fusion, examiner le diff et exécuter les tests. Un conflit exige de choisir consciemment la version correcte. Ne jamais committer les secrets. Un fichier .gitignore exclut les sorties de build, caches et fichiers locaux sensibles.

## Réseaux informatiques
Un réseau relie des appareils. Une adresse IP identifie une interface ; le préfixe CIDR décrit le réseau. La passerelle permet de joindre d'autres réseaux. DNS traduit un nom en adresse IP. DHCP distribue automatiquement les paramètres réseau. ARP associe une adresse IPv4 locale à une adresse MAC. Un commutateur relie des équipements d'un réseau local ; un routeur transfère des paquets entre réseaux.

TCP fournit un flux fiable, ordonné, avec contrôle de congestion et retransmission. UDP transmet des datagrammes sans garantie de livraison. HTTP transporte des requêtes et réponses applicatives ; HTTPS ajoute TLS pour authentifier le serveur et chiffrer le transport. Un pare-feu filtre les communications selon des règles. Un VPN crée un tunnel chiffré entre points autorisés, mais ne rend pas automatiquement tout appareil sûr.

Pour diagnostiquer une connexion : vérifier alimentation et liaison Wi-Fi/Ethernet, adresse IP, masque, passerelle, DNS, puis accès au service. Comparer un accès par adresse IP et par nom peut aider à isoler un problème DNS. Distinguer réseau connecté et Internet réellement accessible.

## Bases de données
Une base relationnelle organise des données en tables. Une clé primaire identifie une ligne ; une clé étrangère relie des tables. SQL permet de lire et modifier les données. Une transaction regroupe des opérations qui doivent respecter atomicité, cohérence, isolation et durabilité. Les index accélèrent certaines recherches au prix d'espace et de mises à jour. Les sauvegardes doivent être testées par restauration.

## Sécurité informatique défensive
Appliquer le principe du moindre privilège : n'accorder que les droits nécessaires. Utiliser des mises à jour, mots de passe uniques et gestionnaire de mots de passe, authentification multifacteur et sauvegardes. Chiffrer les données sensibles au repos et en transit. Valider les entrées, limiter les tentatives, journaliser les événements utiles et éviter d'exposer les services inutiles. Un hameçonnage cherche à tromper l'utilisateur ; vérifier le domaine, l'expéditeur et le contexte avant d'ouvrir une pièce jointe ou de saisir un secret.

Une clé API est un secret : la stocker dans un coffre sécurisé, limiter ses droits et la renouveler si elle est exposée. Ne pas intégrer une clé privée dans un APK distribué à d'autres personnes. Les tests de sécurité doivent être réalisés uniquement sur ses propres systèmes ou avec autorisation explicite. En cas d'incident, isoler l'appareil concerné, conserver les journaux utiles, changer les secrets depuis un appareil sûr et demander l'aide d'un responsable compétent.

## IA et modèles de langage
Un modèle de langage transforme un contexte en tokens puis prédit progressivement des tokens de sortie. La qualité dépend du modèle, de ses données d'entraînement, du prompt, du contexte disponible et des paramètres de génération. Un modèle local utilise les ressources du téléphone et peut fonctionner hors ligne, mais sa taille et sa quantification influencent mémoire, vitesse et qualité. Un moteur de recherche documentaire local retrouve des passages pertinents ; il complète le modèle mais ne garantit pas que celui-ci les interprète correctement.

Un prompt contient les instructions, le contexte utile et la question. Trop d'historique peut dépasser la fenêtre de contexte. Le découpage documentaire transforme les fichiers en passages indexés ; un classement lexical comme BM25 repère des termes communs. Il faut citer le document source, distinguer les informations trouvées des déductions et signaler les lacunes. Un résultat généré doit être vérifié lorsqu'il touche à une décision importante.
