# ORION — Repositories et mémoire universelle (Point 6)

## Objectif

Le point 6 établit un contrat commun de mémoire pour les environnements ORION. Les plateformes partagent les mêmes identifiants, domaines, règles de consentement, validation et sémantique de suppression. Les adaptateurs fournissent la persistance.

## Domaines canoniques

| Domaine logique | Zone portable | Sous-dossier |
|---|---|---|
| PERSONAL | `data/memory/` | `personal/` |
| KNOWLEDGE | `data/knowledge/` | `knowledge/` |
| CONVERSATION | `data/conversations/` | `conversation/` |
| DOCUMENT | `data/documents/` | `document/` |
| TASK | `data/tasks/` | `task/` |
| SYSTEM | `data/security/` | `system/` |

Chaque mémoire persistante utilise un fichier `<id>.ormem`. Les identifiants sont déterministes et incluent le domaine dans leur dérivation : un même fait dans PERSONAL et KNOWLEDGE ne peut donc pas se remplacer par collision d'identifiant.

## Contrat partagé

- `MemoryRecord` : identifiant stable, domaine, catégorie, sujet, contenu, source, tags, dates, importance et empreinte SHA-256.
- `UniversalMemoryRepository` : upsert, lecture par identifiant, recherche par empreinte, recherche, comptage et suppression exacte par identifiant.
- `UniversalMemoryCoordinator` : validation de taille/métadonnées, empreinte normalisée, déduplication par domaine, consentement personnel explicite, refus d'horodatage rétrograde et classement déterministe.
- `InMemoryUniversalMemoryRepository` : adaptateur éphémère réservé aux tests et sessions temporaires.
- `PortableFileUniversalMemoryRepository` : adaptateur persistant JVM/Termux-compatible sur système de fichiers, sous la racine portable fournie par l'hôte.
- `AndroidEncryptedUniversalMemoryRepository` : adaptateur SQLite Android, payloads complets chiffrés AES-256-GCM via `AndroidPortableDataKeyManager`; seuls l'identifiant opaque, la version de clé et le ciphertext sont stockés en colonnes.
- `termux-runtime/orion_memory.py` : lecteur/écrivain Python Termux du format binaire `.ormem` v1, avec mêmes domaines, empreintes, identifiants déterministes, checksum, verrou POSIX partagé et publication atomique.
- `OrionCore` expose les deux points d'entrée paresseux `universalMemoryRepository` et `universalMemoryCoordinator`, plus `rememberUniversal()` et `searchUniversalMemory()`. L'initialisation paresseuse évite qu'une panne du Keystore ou SQLite bloque le démarrage des fonctions de base.

## Format portable `.ormem` v1

Le fichier est binaire et indépendant de Room/SQLite :
1. octets ASCII `ORION-MEMORY`;
2. version entière 32 bits big-endian (= 1);
3. champs dans l'ordre : id, domaine, catégorie, sujet, contenu, source (chaque chaîne = longueur 32 bits big-endian puis octets UTF-8);
4. nombre de tags (int32), puis tags triés selon le même encodage chaîne;
5. création (int64), mise à jour (int64), importance (int32), empreinte SHA-256 hexadécimale;
6. SHA-256 brut de tous les octets précédents (32 octets).

Les longueurs et tailles sont bornées avant allocation/lecture; UTF-8 malformé, version inconnue, octets surnuméraires, empreinte incorrecte, métadonnées invalides et collisions de tags font échouer la lecture. Les fichiers sont écrits dans un temporaire, synchronisés avec `force(true)`, puis publiés par déplacement atomique obligatoire. Un verrou commun de la racine sérialise les opérations entre instances coopérantes.

## Règles de sûreté

- Une mémoire personnelle n'est acceptée que si la demande est explicite ET si le réglage de mémoire personnelle est activé.
- Une recherche limitée à KNOWLEDGE ne retourne pas PERSONAL.
- La suppression est ciblée sur un identifiant valide; elle ne déclenche jamais une purge de domaine.
- Les liens symboliques et fichiers non réguliers sont refusés.
- L'intégrité du fichier est vérifiée par SHA-256; ce checksum détecte la corruption accidentelle, mais n'est pas une signature et ne protège pas contre un attaquant capable de réécrire fichier et checksum.
- L'adaptateur fichier ne chiffre PAS les données au repos. Il doit être utilisé dans un espace privé contrôlé par l'hôte ou enveloppé par un adaptateur cryptographique. Ne pas y stocker des mémoires personnelles sensibles en clair dans un dossier partagé.
- Le verrou OS est consultatif et les garanties dépendent du système de fichiers; une application non coopérative peut encore créer des courses/TOCTOU.
- Les opérations sur un stockage partagé doivent être limitées à un seul propriétaire autorisé; le format portable ne remplace pas l'authentification des appareils.

## État d'intégration

Livré dans cette itération :
- contrat et coordinateur communs;
- adaptateur éphémère de référence;
- adaptateur persistant portable JVM/Termux en fichiers `.ormem`;
- identifiants distincts par domaine, suppression exacte, contrôle de corruption et verrou de racine;
- tests ciblés de la coordination et de la persistance;
- format de fichier documenté pour permettre un lecteur Python/Termux indépendant.

Pas encore livré :
- raccordement complet de la mémoire universelle au flux vocal historique et remplacement progressif de toutes les commandes legacy (les échanges Android sont déjà enregistrés dans CONVERSATION et les souvenirs explicites dans PERSONAL);
- l'intégration du service Python portable au `brain.py` historique et l'application réelle du plan de migration restent à faire au point 13; les sources historiques restent intactes;
- pont d'interopérabilité Python lisant/écrivant le format `.ormem`;
- chiffrement au repos de l'adaptateur fichier;
- index plein texte/hybride et index inversé persistant;
- graphe de relations entre souvenirs, documents et sources;
- politique de rétention/oubli, export sélectif et migration sans perte depuis les magasins historiques;
- intégration dans `OrionCore.respond()`, VoiceService et les écrans de mémoire.

Aucune mémoire existante, base SQLite ou conversation historique n'a été migrée, remplacée ou supprimée. Aucun changement n'a été appliqué au téléphone ou à Termux.

## Validation

- Tests de contrat/coordinator : 8 présents.
- Tests adaptateur persistant : 7 présents.
- Migration planner : 5 tests présents.
- Total Kotlin/JVM point 6 : 20 tests ciblés présents; **ADDED / NOT RUN**.
- Android Keystore/SQLite instrumentation : 2 tests présents; **ADDED / NOT RUN**.
- Revue statique des fichiers modifiés : effectuée, mais pas équivalente à une compilation.
- Kotlin/Gradle/JUnit : **NOT RUN** (runner GitHub indisponible dans les tentatives observées).
- Android SQLite/Keystore instrumentation, Termux réel, migration et validation Infinix : **NOT TESTED**.
- Aucun APK construit ni distribué.


## Compléments de finalisation (itération 2)

### Intégration conversationnelle Android
- `OrionCore.respond()` écrit maintenant les tours utilisateur/assistant dans le domaine `CONVERSATION` du dépôt universel chiffré, en complément de l'historique historique.
- Avant génération locale, ORION recherche jusqu'à cinq souvenirs pertinents dans KNOWLEDGE, DOCUMENT et TASK; PERSONAL n'est ajouté que si le réglage de mémoire personnelle est activé.
- Les formulations explicites « souviens-toi que », « retiens que », « mémorise que » et « n'oublie pas que » créent aussi un enregistrement PERSONAL avec consentement explicite et réglage activé.
- Les erreurs du dépôt universel sont isolées et ne doivent pas empêcher une réponse conversationnelle.
- Les questions de rappel (« que sais-tu de… ») ne déclenchent pas de nouvelle écriture personnelle.
- Cette intégration source n'a pas été compilée ni testée sur Android; les effets runtime restent NOT TESTED.

### Index inversé portable
- `PortableMemorySearchIndexStore` construit un index inversé déterministe sur sujet, contenu et tags.
- Format binaire versionné, SHA-256, bornes de taille/compte, UTF-8 strict, ordre canonique, publication temporaire + fsync + déplacement atomique.
- L'index expose un digest de la source pour détecter un index périmé; il est toujours reconstructible depuis les enregistrements.
- L'index n'est jamais la source de vérité. Un index absent/corrompu donne « aucun candidat » et impose une reconstruction depuis le dépôt; cela ne signifie jamais que la mémoire est vide.
- Le branchement automatique de cet index dans les requêtes du dépôt Android/JVM reste à faire après mesure des performances et validation des stratégies de cohérence.

### Graphe, rétention et transferts sélectifs
- `UniversalMemoryGraphPolicy` valide les relations typées par IDs stables, interdit les boucles directes, les extrémités absentes, doublons et dépassements de quota. La suppression d'un nœud ne supprime jamais implicitement les autres.
- `UniversalMemoryRetentionPlanner` préserve les domaines protégés (PERSONAL par défaut), les IDs épinglés et les derniers éléments par domaine. Il ne supprime rien : il ne produit que des IDs candidats qui doivent être présentés, approuvés, relus et replanifiés avant suppression.
- `UniversalMemorySelectiveTransferPlanner` produit des sélections d'export bornées et classe les imports en ADD / ALREADY_IDENTICAL / CONFLICT. Il n'écrase jamais un conflit.
- Le stockage durable des arêtes du graphe et l'exécution transactionnelle de rétention/transferts doivent être intégrés aux points 2 et 4; ces fichiers fournissent les politiques pures et garde-fous, pas un service de suppression autonome.

### Termux et migration historique
- `termux-runtime/orion_memory_service.py` fournit une façade de service pour tours conversationnels, recherche classée et mémorisation personnelle strictement explicite.
- `termux-runtime/orion_memory_migration.py` lit sans écriture les sources historiques `data/memory.json`, `data/history.json` et `data/knowledge/orion_knowledge.db`. La base SQLite est ouverte en lecture seule et vérifiée par `PRAGMA integrity_check`.
- L'import personnel est désactivé par défaut; il faut activer explicitement `include_personal`, puis confirmer séparément `confirm_import`.
- Les collisions sont signalées; les fichiers et bases historiques ne sont jamais supprimés, déplacés ou réécrits.
- Les modules historiques dans `reference/` restent intacts. Le nouveau service Termux est livré comme module opt-in; le `brain.py` de référence n'a pas été modifié et aucune migration réelle n'a été lancée sur le téléphone.

### Tests ajoutés dans cette itération
- Kotlin/JVM : index inversé persistant, politiques de graphe, rétention, export sélectif et classification des conflits d'import.
- Python : façade Termux, consentement personnel, conversation, recherche contextuelle et migration read-only JSON/SQLite.
- Tous ces tests sont **ADDED / NOT RUN** dans GitHub Actions. Aucun succès de compilation, JUnit, pytest, instrumentation ou test sur Infinix n'est revendiqué.


### Revue de cohérence complémentaire — 29/11/2026
- Le digest de fraîcheur de l'index lie maintenant non seulement les IDs/empreintes, mais aussi domaines, catégories, sujets, contenus et tags indexés; un changement de texte ne peut donc pas rester invisible au contrôle de fraîcheur si l'empreinte fournie est inchangée.
- La migration Termux effectue maintenant un préflight de tous les conflits connus avant la première écriture. Une panne I/O pendant l'application peut néanmoins interrompre un lot après quelques enregistrements atomiquement écrits; une relance est idempotente et les sources legacy restent intactes. Il ne s'agit pas d'une transaction atomique multi-fichiers.
- Tests ajoutés au total Point 6 : 24 tests JUnit JVM (20 précédents + 4 politiques/index), 2 tests instrumentés Android et 13 tests Python (7 codec/repository + 3 service + 3 migration), soit 39 cas source présents. Tous ADDED / NOT RUN.
- Run GitHub Actions #284 (46267050851) sur le commit précédent 5f8a1f0f62f7c1f040272391daf515aa0592dfdc : job 141359246256, échec avec steps=null, donc aucun runner/compilation/test démarré. Les commits suivants n'ont pas de run observé.
- Le HEAD a évolué après ce run; aucun résultat CI n'est disponible pour le HEAD courant. Compilation, tests, Android/Keystore, Termux et Infinix restent NOT RUN / NOT TESTED.


### CI sur le HEAD final de l'itération — 29/11/2026
- Run #292 (46267285998) associé au HEAD fb259370a5f62e4e9a7e86f42ced5c7c2b6bf2bb : job 141359985610, échec avec steps=null.
- Le runner n'a exécuté aucune étape. Aucun résultat de compilation Kotlin/JVM ni de tests JUnit n'est disponible.
- Statut : code source et tests ajoutés, revue statique partielle; validation exécutable BLOCKED / NOT RUN. Android, Keystore, pytest, Termux réel et Infinix NOT TESTED.


## Correctifs d'intégration et de suppression globale — 29/11/2026

- Le bouton de suppression globale de l'écran Mémoire appelle désormais le CORE pour purger le dépôt historique et le domaine universel PERSONAL; KNOWLEDGE, DOCUMENT, CONVERSATION, TASK et SYSTEM sont conservés.
- Le contrat du dépôt expose une suppression par domaine distincte de la suppression par ID. Le dépôt Android effectue un scan/déchiffrement complet puis une transaction SQLite; le dépôt portable déplace d'abord tous les fichiers validés vers une quarantaine sous verrou, avec tentative de rollback si le déplacement échoue; l'adaptateur mémoire et les tests possèdent aussi l'opération.
- Tests ajoutés pour l'isolation entre domaines et l'effacement ciblé : ADDED / NOT RUN; Android instrumentation NOT RUN.
- Les conversations Android écrivent déjà les tours dans CONVERSATION et les requêtes utilisent KNOWLEDGE/DOCUMENT/TASK plus PERSONAL seulement si le réglage personnel est activé. Le nouvel index inversé persistant reste rebuildable et n'est pas encore utilisé par le moteur de recherche de production; le graphe de relations et le moteur de rétention ne sont pas encore persistés/intégrés.
- Le service Termux et le planificateur de migration existent en modules opt-in; le raccordement à brain.py et la migration réelle depuis les bases du téléphone restent réservés au point 13 et exigent une sauvegarde/confirmation sur appareil.
