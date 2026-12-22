# ORION ↔ Termux — Architecture de connexion locale et mémoire commune
Date: 2026-11-21
Statut: spécification d'intégration; le pont n'est pas encore déclaré opérationnel tant que le service Termux, le client Android, l'interface et les tests n'ont pas été livrés.

## Objectif
ORION Android peut déléguer des traitements complémentaires aux services explicitement démarrés dans Termux sur le même téléphone. La mémoire et les connaissances durables restent dans le stockage partagé du téléphone, dans le dossier unique ORION_DATA. L'application Android et les services Termux accèdent au même dossier.

## Emplacement commun
- Dossier maître: stockage partagé Android `/storage/emulated/0/ORION_DATA`.
- Depuis Termux après autorisation de stockage: `$HOME/storage/shared/ORION_DATA` (chemin de liaison vers le stockage partagé).
- Android continue d'utiliser l'URI SAF persistante et DocumentFile/ContentResolver; ne pas coder en dur le chemin absolu dans l'application.
- Termux utilise le chemin partagé après `termux-setup-storage`; il ne doit pas lire les bases privées de l'application.
- Les modèles GGUF, documents, ressources et fichiers de connaissance dans ORION_DATA sont accessibles aux deux environnements selon les permissions du système.

## Architecture de connexion
1. Termux démarre volontairement un service local ORION Bridge.
2. Le service écoute uniquement sur `127.0.0.1` (jamais `0.0.0.0` par défaut).
3. L'application Android se connecte à `http://127.0.0.1:<port>` via un client HTTP dédié.
4. Appairage explicite: code à usage unique ou secret aléatoire généré localement; stockage protégé côté Android; renouvellement/révocation depuis l'interface.
5. Vérification de santé, version du protocole, capacités disponibles et délai d'attente.
6. Si Termux n'est pas démarré, ORION reste fonctionnel en mode local APK et affiche « serveur Termux indisponible ».

## API autorisée — pas de shell arbitraire
Endpoints versionnés et à liste blanche:
- `GET /v1/health`: état, version, uptime, capacités.
- `GET /v1/capabilities`: liste des services autorisés.
- `POST /v1/search`: recherche dans les connaissances et documents accessibles.
- `POST /v1/knowledge/append`: ajouter une fiche validée dans ORION_DATA.
- `POST /v1/tasks/execute`: lancer uniquement un identifiant de tâche autorisé dans un catalogue fixe.
- `GET /v1/tasks/{id}`: état et résultat.
- `POST /v1/models/inspect`: inspecter métadonnées et empreinte d'un modèle sans exécuter de fichier arbitraire.
Les commandes shell libres, scripts fournis par le réseau, accès distant depuis Internet, et exécution de commandes système arbitraires sont interdits.

## Données partagées et cohérence
- ORION_DATA est la source durable commune.
- Définir un format d'échange versionné JSON/JSONL pour souvenirs, connaissances, conversations exportées, tâches et manifestes.
- Chaque enregistrement a un UUID, type, date UTC, source, version de schéma, empreinte et statut de validation.
- Écritures atomiques: écrire dans un fichier temporaire, fsync si possible, puis renommer; ne jamais écraser une fiche existante sans stratégie de fusion.
- Utiliser un verrou de fichier commun pour les écritures concurrentes; opérations idempotentes par UUID.
- Ne pas ouvrir simultanément la même base SQLite par deux runtimes indépendants via le stockage partagé. Les bases internes peuvent rester privées; échanger par API et formats fichiers portables.
- Les index et caches sont reconstructibles; le contenu source reste dans ORION_DATA.
- Le serveur Termux ne conserve pas de copie maîtresse de la mémoire dans son HOME.

## Sécurité
- Liaison loopback uniquement; aucun port exposé au Wi-Fi/LAN.
- Appairage explicite, jeton aléatoire, comparaison en temps constant, limitation de débit et révocation.
- Autorisations Android/Termux minimales; ne jamais demander root.
- Vérifier les chemins canoniques et refuser toute sortie de ORION_DATA (path traversal).
- Limiter taille des requêtes, types MIME, temps d'exécution et nombre de tâches.
- Les fichiers, documents et modèles sont des données non fiables; ne jamais les exécuter.
- Demander confirmation à l'utilisateur avant toute action destructive, réseau externe ou modification importante.
- Journaux sans jetons ni contenu privé superflu.
- Le serveur doit pouvoir être arrêté depuis Termux et l'application doit pouvoir oublier l'appairage.

## Intégration Android requise
- Écran Réglages > Connexion Termux: état, adresse locale/port, appairer, tester, déconnecter, capacités.
- Client HTTP Kotlin avec délais d'attente, erreurs typées, annulation et reprise limitée.
- Le moteur ORION sélectionne Termux uniquement pour les capacités déclarées; sinon traitement local.
- Afficher quelle partie de la demande est déléguée et rapporter le résultat réel.
- Ne jamais bloquer le thread UI ni le fonctionnement local en cas de panne Termux.

## Intégration Termux requise
- Script d'installation et de lancement réversible.
- Service Python ou Node local, dépendances minimales, commande start/stop/status.
- Création du dossier partagé seulement si absent; ne jamais effacer ni remplacer les données.
- Vérifier accès au dossier, espace libre, permissions et protocole.
- Démarrage manuel au départ; lancement automatique uniquement après consentement et avec explication des limites Android/batterie.

## Critères de validation
- Appairage et révocation fonctionnent.
- Service écoute exclusivement sur 127.0.0.1.
- Android ne peut appeler que les routes autorisées.
- Un souvenir créé par ORION Android est lisible via le service Termux et inversement.
- Deux écritures simultanées ne corrompent ni ne perdent de données.
- Les modèles GGUF dans ORION_DATA sont visibles aux deux côtés, sans double copie imposée.
- Arrêt Termux ne bloque pas ORION.
- Aucune donnée n'est effacée à l'installation, désinstallation ou mise à jour.
- Tests réalisés sur Infinix X6725 Android 15.
