# ORION V10 — contrat de consolidation mémoire V3 / serveur V2

Date : 2026-12-25

## Statut

Document de conception et de critères d'acceptation uniquement. Il ne raccorde pas la mémoire au serveur, ne modifie aucune source applicative, n'active aucun domaine mémoire et ne réalise aucune migration DATA.

Références :
- Mémoire V3 : `fix/v3-memory-contract-20261225`, commit `5f055317198241104c6a015e96c00ebde1c7d1a9`.
- Miroir serveur : `feature/orion-server-capability-integration-v10-20261225`, commit `c681efb3f171ff919fb7a93c2eeb964657ddacbb`.
- Rapport d'audit initial : `ORION_SERVER/audits/ORION_V10_MEMORY_CONSOLIDATION_AUDIT_2026-12-25.md`.

## 1. Écart de sécurité confirmé

Les fichiers suivants sont identiques entre les deux branches examinées :
- `orion_memory_crypto.py`, blob `6f53acf110a4ff41c1e80794e3eeca988ef728aa`.
- `orion_termux_keyring.py`, blob `14680bdc366875ab632ff6dbeb925b32209fb26f`.

En revanche, le service mémoire du miroir serveur est ancien :
- V3 : `termux-runtime/orion_memory_service.py`, blob `7c820da19c30d36e11311ca0fa003c6bebaebea9`.
- Miroir : `ORION_SERVER/source/termux-runtime/orion_memory_service.py`, blob `3f593edaa95cd31933a85ed201a58ae64227eb06`.

Le miroir serveur ne vérifie pas systématiquement la présence du chiffrement avant l'écriture ou la lecture de données personnelles :
- les méthodes de mémorisation personnelle, de segments documentaires, de notes issues de conversation et de calculs ne requièrent pas toutes `memory_cipher` ;
- `save_conversation_turn` et `recent_conversations` ne requièrent ni opt-in mémoire ni chiffrement ;
- `search_context` peut accepter `PERSONAL` ou `CONVERSATION` à travers `allowed_domains` même lorsque le stockage personnel n'est pas disponible.

La version V3 ajoute ces barrières. La différence n'est donc pas seulement fonctionnelle : reprendre le service miroir tel quel exposerait un chemin de persistance en clair et un contournement des règles de confidentialité. **Le service V3 et ses tests doivent être repris ensemble avant toute intégration.**

Le miroir serveur ne contient pas `ORION_SERVER/workspace/tests/test_orion_memory_service.py`. Les tests dédiés V3 se trouvent dans `termux-runtime/tests/test_orion_memory_service.py`.

## 2. Contrat de stockage DATA — décision obligatoire avant code

Le dépôt portable conserve le contrat historique suivant :
- `PortableMemoryRepository(root)` définit `self.data = root / "data"` ;
- les domaines sont stockés sous `data/memory/personal`, `data/knowledge/knowledge`, `data/conversations/conversation`, `data/documents/document`, `data/tasks/task` et `data/security/system` ;
- le verrou de dépôt est sous `root/.orion-staging/.root.lock`.

Le serveur utilise `DataLayout(config.data_dir)`, qui crée directement sous `ORION_DATA_DIR` les zones `memory`, `conversations`, `knowledge`, `documents`, `backups`, `vault`, `indexes` et `metadata`. Son schéma est actuellement 1.

Ne pas passer `config.data_dir` directement au constructeur actuel : cela créerait un niveau supplémentaire `ORION_DATA_DIR/data/`. Ne pas utiliser arbitrairement `config.data_dir.parent` : `ORION_DATA_DIR` est configurable et son nom n'est pas contractuellement `data`.

Avant raccordement, choisir et documenter une seule stratégie :
1. **Racine de données explicite** : faire accepter au repository une racine DATA explicitement fournie, en conservant par défaut le comportement historique `root/data`. Définir une table de correspondance canonique pour tous les domaines et traiter explicitement les zones manquantes `tasks` et `security`. Toute évolution du manifeste DATA doit avoir une migration additive versionnée et testée.
2. **Sous-répertoire isolé du coffre** : réserver un chemin stable sous `ORION_DATA_DIR/vault/` au repository portable complet, avec ses propres sous-dossiers et son propre verrou. Cette solution évite de prétendre que les dossiers DATA existants sont déjà compatibles, mais doit être acceptée comme contrat de stockage distinct et documentée pour les clients Kotlin/Python.

Dans les deux cas :
- aucun déplacement, renommage, import ou écrasement automatique des données existantes ;
- inventaire préalable, sauvegarde vérifiée et migration explicitement déclenchée ;
- chemins réels, liens symboliques, permissions et concurrence testés sur Termux et Linux ;
- compatibilité binaire `.ormem` Kotlin/Python conservée et prouvée.

## 3. Contrat de dépendance

Le serveur doit rester installable sans activer la mémoire. Déclarer une extra optionnelle dédiée à la mémoire dans `ORION_SERVER/workspace/pyproject.toml`, avec une version minimale de `cryptography` justifiée par les API utilisées et couverte par le verrou de dépendances.

L'installateur ne doit pas installer silencieusement cette extra pour tous les utilisateurs. Il doit :
- rendre explicite l'option d'installation mémoire ;
- vérifier l'import et la version lorsque l'option est demandée ;
- échouer proprement si l'utilisateur demande la mémoire sans dépendance disponible ;
- laisser les capacités mémoire désactivées dans tous les autres cas.

## 4. Contrat du gestionnaire de clés

Le trousseau existant est logiciel : Scrypt dérive des clés à partir d'une phrase secrète fournie à l'exécution ; il ne s'agit pas d'Android Keystore, de StrongBox ni d'un stockage matériel.

Le futur gestionnaire de cycle de vie doit fournir au minimum :
- état `UNINITIALIZED`, `LOCKED`, `UNLOCKED`, `LOCKING` et `ERROR` ;
- initialisation explicite, déverrouillage explicite et verrouillage explicite ;
- verrouillage garanti lors de l'arrêt du serveur, d'une erreur de cycle de vie et après expiration du délai d'inactivité ;
- aucune phrase secrète dans les arguments de processus, variables d'environnement persistantes, journaux, historique shell, prompt Qwen ou endpoint HTTP générique ;
- limites d'essais et délais de reprise sur échec de déverrouillage ;
- rotation avec sauvegarde chiffrée vérifiée, ré-encryption complète et procédure de récupération ;
- refus fail-closed si trousseau absent, invalide, verrouillé, dépendance absente ou enregistrements mixtes non réconciliés.

Le démarrage du serveur ne doit jamais créer ou déverrouiller automatiquement un coffre. La saisie du secret doit rester dans un canal local contrôlé et séparé de l'API de tâches. Le serveur ne transmet jamais le secret au modèle linguistique.

## 5. Adaptateur et frontières CORE

Le registre de capacités ne doit pas exposer directement `PortableMemoryRepository` au modèle linguistique ou à l'API. Un adaptateur étroit doit offrir des opérations typées et bornées, par exemple :
- état du coffre (sans secret ni métadonnée sensible) ;
- recherche de contexte avec domaines autorisés par CORE ;
- écriture personnelle uniquement sur demande explicite ;
- sélection et approbation explicites pour les documents, notes et calculs ;
- historique conversationnel uniquement si l'opt-in est actif et le chiffrement déverrouillé ;
- sauvegarde, restauration, intégrité et récupération via opérations administratives locales, jamais via une tâche ordinaire du modèle.

Le CORE reste l'unique propriétaire du routage et de la politique. La mémoire ne doit pas s'ajouter implicitement à chaque prompt. Chaque requête doit spécifier les domaines autorisés, le budget de résultats et si les données personnelles peuvent être incluses. Par défaut : aucun domaine personnel ou conversationnel.

L'API HTTP actuelle ne doit pas recevoir de phrase secrète. Les routes mémoire éventuelles doivent être ajoutées seulement après validation du gestionnaire local et avec des permissions distinctes ; aucune route de recherche ne doit permettre de modifier les réglages de consentement.

## 6. Tests obligatoires avant raccordement

### Reprise V3
- reprendre le service V3 et `test_orion_memory_service.py` ;
- vérifier les imports, chemins relatifs et dépendances dans le miroir serveur ;
- démontrer que les tests V3 échouent si les barrières de consentement/chiffrement sont retirées.

### Stockage et interopérabilité
- matrice de chemins pour toutes les zones DATA ;
- aucun niveau `data/data` ;
- absence de liens symboliques, traversal et permissions trop ouvertes ;
- test de concurrence entre deux instances serveur et entre client Kotlin et service Python ;
- mêmes identifiants, empreintes, ordre des tags et octets du format `.ormem`.

### Clés et chiffrement
- verrouillage au démarrage et après redémarrage ;
- déverrouillage incorrect, trousseau corrompu, clé inconnue et dépendance absente ;
- arrêt normal, signal, exception et expiration d'inactivité ;
- rotation interrompue à chaque étape, rollback et restauration ;
- sauvegarde/restauration chiffrées ;
- inventaire et refus des données en clair ou mixtes tant qu'une migration explicite n'est pas terminée.

### Consentement et isolation
- opt-in absent, désactivé puis révoqué ;
- demande explicite absente ;
- tentative de forcer `PERSONAL` ou `CONVERSATION` par `allowed_domains` ;
- aucun contenu personnel envoyé à la recherche Web ;
- aucun historique ou extrait documentaire conservé implicitement ;
- aucune fuite dans logs, erreurs, statut, API ou prompts Qwen.

### CORE et API
- capacités désactivées tant que tous les prérequis ne sont pas satisfaits ;
- aucune réponse modèle de repli lorsqu'une opération mémoire est demandée mais indisponible ;
- scheduler borné du CORE respecté ;
- verrouillage et fermeture du gestionnaire appelés par le cycle de vie serveur ;
- test d'intégration API sans secret et tests administratifs locaux séparés.

## 7. Ordre d'exécution retenu

1. Reprendre le service V3 et ses tests dans une copie isolée du miroir serveur.
2. Prévalider les imports, dépendances, tests et compatibilité de format, sans registre ni CORE.
3. Décider et tester le mapping DATA ; aucun changement de données existantes.
4. Implémenter le gestionnaire de clés local et son cycle de vie, sans endpoint HTTP de secret.
5. Construire l'adaptateur mémoire à opérations bornées.
6. Connecter l'adaptateur au registre et au CORE, avec consentement explicite et domaines par défaut non personnels.
7. Ajouter les tests API et de fermeture.
8. Valider sur Termux réel et Linux PC avant de changer les statuts de capacité.

## 8. Critère de sortie

Tant que toutes les étapes et preuves ci-dessus ne sont pas satisfaites :
- `memory.private_vault` reste `disabled` ;
- `memory.conversations` reste `disabled` ;
- aucun démarrage n'ouvre le repository mémoire ;
- aucun test documentaire ou test unitaire isolé ne vaut preuve d'intégration complète ;
- aucune activation, migration ou synchronisation de mémoire n'est déclarée terminée.

Ce document est une spécification de travail, pas une preuve d'implémentation ni de validation sur appareil.
