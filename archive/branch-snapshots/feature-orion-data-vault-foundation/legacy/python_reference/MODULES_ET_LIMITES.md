# ORION ULTIMATE 2.4.0 — état et limites vérifiés

| Module | État dans cette livraison |
|---|---|
| Cerveau conversationnel existant | Conservé ; parcours de base testés |
| Mémoire personnelle SQLite | Présente ; non chiffrée au repos ; incluse dans les sauvegardes cohérentes |
| Historique/contextualisation | Présents ; backlog conservé |
| Catalogue de connaissances hors ligne | Présent et extensible ; couverture non exhaustive |
| Recherche locale | Recherche par termes et classement simple |
| Modèle génératif local | Connecteur Ollama facultatif ; nécessite installation d'un modèle compatible |
| Recherche Internet | Module existant ; nécessite réseau |
| Documents locaux | Import PDF, DOCX, TXT, HTML et CSV selon dépendances |
| Interface Web | Ressources publiques servies par liste blanche |
| API locale | Routes existantes avec validation Host/Origin, limitation de débit et tailles maximales |
| Maintenance et sauvegardes | Sauvegarde SQLite cohérente via API SQLite, archive ZIP avec manifeste SHA-256, vérification d'intégrité ; restauration manuelle uniquement |
| Sécurité HTTP | Liaison loopback uniquement, en-têtes de sécurité, refus des méthodes inutiles, aucun accès HTTP direct aux sources, bases ou sauvegardes |
| Application Android native | Projet Kotlin/Android Studio fourni ; messagerie locale ; service vocal de premier plan avec notification et commandes activation/veille/arrêt ; APK à compiler sur Android Studio |
| Voix | Reconnaissance vocale sur appareil Android 12+ si disponible ; synthèse vocale Android ; limitations batterie/constructeur à tester |
| Vision | Non intégrée |
| Synchronisation multi-appareils | Non intégrée ; exige authentification, chiffrement et protocole sécurisé |
| Arduino / ESP32 / Raspberry Pi | Connecteurs à développer et tester sur le matériel réel |
| Automatisation système | Désactivée par défaut ; permissions à concevoir explicitement |
| Auto-modification | Non autorisée sans sauvegarde, tests et validation humaine |
| Conscience subjective | Ne peut pas être garantie ou revendiquée |

## Renforcement de sécurité 2.2.2

- Le serveur refuse les en-têtes Host qui ne correspondent pas à `localhost` ou `127.0.0.1` sur le port configuré.
- Les origines navigateur sont vérifiées strictement.
- Les ressources statiques sont servies depuis une liste blanche ; les fichiers Python, bases de données, documents, secrets et sauvegardes ne sont pas publiés par HTTP.
- Les en-têtes `CSP`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy` et `Permissions-Policy` sont ajoutés.
- Les requêtes sont limitées en fréquence, en taille et en durée de lecture.
- Les méthodes OPTIONS et TRACE sont refusées.

Cette défense réduit la surface d'attaque mais ne garantit pas l'absence de vulnérabilités. Le serveur reste local et ne doit pas être exposé sur Internet ou sur le réseau Wi-Fi. Les bases SQLite ne sont pas encore chiffrées au repos ; la synchronisation distante n'est pas activée.

## Requêtes et projets repris

Le fichier `data/projets_en_attente.json` conserve les projets pédagogiques et techniques déjà recensés. Les requêtes réellement interrompues doivent être revérifiées avec leur historique d'origine lorsqu'il est disponible ; leur récupération ne peut pas être déclarée exhaustive sur la seule base de ce registre.

## Critère de maturité

Cette version est une base améliorée et testable, pas un produit universel « 100 % parfait ». Les capacités dépendant d'un modèle externe, d'Internet ou d'un appareil physique ne sont opérationnelles qu'après installation et test sur l'environnement cible.


## Sauvegardes 2.2.3

La commande `python -m modules.maintenance backup` crée une archive ZIP dans
`backups/automatic`. Les bases SQLite sont copiées via l'API de sauvegarde
SQLite, puis contrôlées avec `quick_check` et `integrity_check`. Le manifeste
contient la taille et l'empreinte SHA-256 de chaque fichier. La commande
`python -m modules.maintenance verify CHEMIN.zip` vérifie l'archive et ses
empreintes.

Le périmètre inclut les bases SQLite présentes sous le projet (hors archives,
environnements virtuels et caches) et `data/projets_en_attente.json`.
La restauration n'est pas automatisée afin d'éviter l'écrasement accidentel
des données : extraire l'archive dans un emplacement temporaire, vérifier,
puis restaurer manuellement après arrêt d'ORION. Les archives ne sont pas
chiffrées et doivent rester privées.


## Application Android native 2.4.0

Le projet source se trouve dans `android-app/`. Il contient une interface Android native, une messagerie vers `127.0.0.1:8001`, et un service microphone de premier plan. L'utilisateur démarre explicitement le service et voit une notification persistante. Le mot « ORION » active les réponses ; « ORION veille » suspend les réponses tout en gardant la détection du mot d'activation ; l'action « Arrêter » détruit le service et coupe le microphone. La reconnaissance utilise exclusivement `SpeechRecognizer.createOnDeviceSpeechRecognizer` et refuse de démarrer si le moteur hors ligne n'est pas disponible.

Le projet source n'a pas été compilé dans cet environnement, faute de SDK Android/Gradle. Les tests Python valident la présence et la configuration des fichiers Android, pas l'exécution réelle sur le téléphone. Android peut limiter un service microphone en arrière-plan selon la version, l'économie d'énergie et le constructeur. Une validation sur l'Infinix est indispensable. Le service d'écoute ne peut pas fonctionner s'il a été arrêté ou si le téléphone le tue.


## Ajouts 2.4.0
- ORION CORE fournit un diagnostic système local en lecture seule.
- ORION STUDIO permet de changer le thème, l'accent et les animations de l'interface web.
- ORION CONNECT permet de tenir un registre des appareils déclarés manuellement. Aucun appairage cryptographique ni contrôle distant n'est implémenté : les fiches ne donnent aucun accès aux appareils.
- Les préférences web et Android ne sont pas synchronisées.
