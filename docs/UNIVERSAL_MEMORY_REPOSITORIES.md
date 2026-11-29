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
- intégration fonctionnelle de la nouvelle mémoire dans le flux conversationnel et les commandes vocales (l'ancien stockage chiffré reste la source active pour le moment);
- adaptateur Termux SQLite/migration de la base historique et intégration à `brain.py` restent à faire; le nouvel adaptateur Python portable est livré séparément et n'altère pas la base historique;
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
