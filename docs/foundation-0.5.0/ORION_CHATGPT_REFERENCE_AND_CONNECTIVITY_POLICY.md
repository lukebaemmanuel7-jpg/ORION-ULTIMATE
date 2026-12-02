# ORION — référence fonctionnelle ChatGPT et politique de raccordement

Date de formalisation : 2026-12-01

## Décision permanente

ChatGPT sert de référence fonctionnelle pour l'étendue des capacités attendues d'ORION, notamment :
- compréhension, raisonnement, dialogue et continuité conversationnelle ;
- mémoire, connaissances, apprentissage contrôlé et recherche sourcée ;
- fichiers, documents, import/export et analyse ;
- voix, entrée/sortie multimodale et interaction avec l'appareil ;
- planification, tâches, rappels et reprise de travaux ;
- outils, actions autorisées, intégrations et connexions à des services externes ;
- sécurité, permissions, transparence, provenance, gestion des erreurs et contrôle utilisateur.

ORION doit viser une couverture fonctionnelle aussi large que possible, avec ses propres composants, son identité et ses décisions d'architecture. ChatGPT est une référence de comportement et de qualité, pas une dépendance technique, un code source à copier, ni un accès à ses mécanismes internes.

## Règles d'architecture obligatoires

1. Un seul CORE conversationnel et décisionnel.
2. Une seule mémoire logique et un seul dépôt DATA commun ; les adaptateurs ne créent pas de mémoires concurrentes.
3. Toutes les capacités sont reliées au CORE par des contrats explicites.
4. Les services externes sont des adaptateurs interchangeables, avec détection de disponibilité et dégradation propre.
5. Une connexion n'est déclarée opérationnelle qu'après authentification, test de lecture et test d'action autorisée lorsque pertinent.
6. Permissions minimales, secrets protégés par Keystore ou stockage sécurisé équivalent, et aucune clé en clair dans le dépôt.
7. Les actions ayant des effets externes ou destructifs exigent une autorisation adaptée ; chaque action doit fournir un résultat vérifiable.
8. Recherche et données acquises gardent leur provenance ; les résultats pertinents peuvent être capturés dans le dépôt de connaissances commun.
9. Délais, erreurs partielles, annulation, reprise et limites de ressources sont traités explicitement.
10. Les capacités sont qualifiées séparément : conçues, codées, reliées au CORE, compilées, testées, validées sur appareil, dépendantes d'un service ou d'un modèle.
11. Ne pas créer un second planificateur ou un second moteur quand une implémentation existante est disponible dans les sources complètes.
12. Préserver les branches et sources de référence ; poursuivre sur la branche de travail jusqu'à audit et validation.

## Modèle Qwen déjà partagé — référence retrouvée

L'utilisateur avait déjà fourni et exécuté via Termux :
- `qwen2.5-0.5b-instruct-q4_k_m.gguf`
- chemin historique : `/data/data/com.termux/files/home/ORION_LINUX_SERVER/models/qwen2.5-0.5b-instruct-q4_k_m.gguf`
- taille historique : 485 452 288 octets
- endpoint llama.cpp : `http://127.0.0.1:8080`
- endpoint OpenAI-compatible : `/v1/models` et `/v1/chat/completions`.

Un autre échange antérieur mentionnait également `qwen2.5-1.5b-instruct-q4_k_m.gguf`, servi sur le même port 8080. Le nom réel est donc découvert dynamiquement par l'adaptateur ; le fichier n'est pas supposé embarqué dans l'APK.

## État des raccordements ajoutés le 2026-12-01

- CORE Android : raccordé à un adaptateur Termux/llama.cpp local qui découvre le modèle par `/v1/models` et envoie les échanges à `/v1/chat/completions`.
- Réseau : exception HTTP en clair limitée à `localhost` dans Android Network Security Config ; aucun hôte Internet HTTP n'est autorisé par cette exception.
- Exécution : génération et recherche sont exécutées hors du thread UI.
- Recherche : moteur unifié multi-fournisseurs avec délai global, tolérance aux pannes partielles, classement, dédoublonnage et cache TTL borné.
- Fournisseur actuellement raccordé : recherche de pages Wikipédia francophone via HTTPS. Cela ne constitue pas encore une recherche exhaustive sur tout le Web.
- Apprentissage : les résultats distants utilisés sont enregistrés avec leur URL source dans le dépôt de connaissances DATA partagé.
- Conversation : les sources HTTPS récupérées sont affichées à l'utilisateur lorsqu'elles existent.

## Connexions qui restent conditionnées par les sources ou autorisations

- Les intégrations à des services externes (messagerie, calendrier, stockage cloud, etc.) nécessitent leurs API officielles, flux d'authentification, autorisations utilisateur et tests ; aucune connexion n'est inventée ou déclarée active sans ces éléments.
- Le raccordement du stockage DATA exportable Android/Termux doit réutiliser le protocole sécurisé déjà conçu dans le runtime complet ; ne pas exposer une API locale non authentifiée.
- Les rappels et la planification doivent être raccordés au mécanisme existant de la fondation 0.6.x après récupération de la source complète, sans créer de doublon.
- Les modules multimodaux, fichiers, OCR, voix avancée et outils d'appareil doivent être audités puis reliés au CORE, pas seulement catalogués.

