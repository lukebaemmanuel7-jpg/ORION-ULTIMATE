# ORION ULTIMATE — Référence d'architecture finale
Date: 2026-11-21
Statut: référence approuvée; les éléments non marqués comme implémentés restent à développer et tester.

## Décision centrale
Le dossier utilisateur unique est ORION_DATA, choisi via Android Storage Access Framework (SAF) et conservé par permission URI persistante. Il est portable entre téléphones. Ne pas dépendre d'un chemin absolu ni supposer qu'un URI SAF est un fichier classique.

## Arborescence cible
```
ORION_DATA/
  SYSTEM/       manifest.json, schema-version.json, checksums.json, migrations/
  AI_ENGINE/    engine-manifest.json, runtime-config/, engine-versions/
  MODELS/
    GGUF/       fichiers .gguf, model-catalog.json, licences, hashes
    WHISPER/    modèles STT
    EMBEDDINGS/ modèles d'embeddings
    TRANSLATION/ packs hors-ligne
    VISION/     modèles vision/OCR compatibles
  MEMORY/       personal/, long-term/, facts/, associations/, indexes/
  CONVERSATIONS/ history/, sessions/, summaries/
  KNOWLEDGE/    general/, computing/, electronics/, telecom/, sciences/, mathematics/
  VOICE/        profiles/, language-resources/
  DOCUMENTS/    imported/, extracted/, generated/
  DICTIONARY/   entries/, thesaurus/
  TRANSLATIONS/ dictionaries/, offline-packs/
  REMINDERS/    schedules/, history/
  TASKS/        plans/, history/
  SKILLS/       catalog/, permissions/
  PLUGINS/      manifests/, settings/
  SETTINGS/     app/, user/
  INDEXES/      lexical/, semantic/
  CACHE/        temporary-only/
  BACKUPS/      manifests/, archives/
  LOGS/         diagnostics/
```

## Règles de séparation
- APK: code Android, interface, composants natifs obligatoires et bootstrap minimal.
- ORION_DATA: données durables, modèles téléchargés, ressources linguistiques, préférences portables, conversations, mémoire, documents, tâches et sauvegardes.
- Le moteur llama.cpp et les bibliothèques natives exécutables ne sont pas automatiquement déplaçables: Android peut exiger qu'elles soient intégrées à l'APK ou chargées depuis un emplacement privé. AI_ENGINE conserve les configurations, manifestes, versions et composants téléchargeables uniquement si l'ABI, les règles Android et la sécurité le permettent.
- Les modèles GGUF ne sont pas embarqués dans l'APK; ils résident dans MODELS/GGUF et sont référencés par URI SAF ou copiés vers un cache privé contrôlé si le runtime l'exige.
- CACHE et INDEXES sont reconstruisibles; ils ne sont jamais la seule copie d'une donnée.
- Aucun secret, jeton, mot de passe ou clé Keystore ne doit être exporté en clair.

## Manifestes et vérification
SYSTEM/manifest.json décrit le schéma, l'identifiant du coffre, la date de création, les capacités et les chemins logiques. Chaque modèle et ressource doit avoir un manifeste avec nom, version, licence, origine, taille, SHA-256, ABI/format, langue et compatibilité. Le gestionnaire vérifie l'existence, taille, hash, doublons, compatibilité et accès SAF. Les opérations d'écriture utilisent un fichier temporaire puis remplacement atomique quand le fournisseur le permet.

## Migration et portabilité
1. Demander à l'utilisateur de choisir ou reconnecter ORION_DATA avec SAF.
2. Inventorier les données privées existantes.
3. Copier, ne jamais déplacer/supprimer pendant la migration.
4. Vérifier nombres, tailles et SHA-256.
5. Écrire un journal de migration et pouvoir reprendre après interruption.
6. Conserver l'origine jusqu'à validation explicite.
7. Sauvegarde ZIP versionnée, chiffrée AES-GCM avec clé dérivée d'une phrase secrète; phrase secrète jamais enregistrée.
8. Restauration par fusion sans écrasement par défaut; valider manifeste et hash avant extraction; bloquer traversal, liens, zip bombs et fichiers surdimensionnés.
9. Les modèles volumineux peuvent être transférés séparément; le manifeste doit les référencer et permettre leur vérification.

## Gestion du moteur et des modèles
- Un seul modèle conversationnel chargé en RAM par défaut sur appareils modestes.
- Catalogue: taille, quantification, format, licence, langue, capacités, source, SHA-256, minimum RAM, ABI.
- Téléchargements HTTPS reprenables; vérifier licence et hash avant activation.
- Déchargement propre et restauration après redémarrage; ne jamais marquer chargé sans confirmation runtime.
- Le moteur doit fonctionner hors ligne après installation des ressources requises.
- Refuser un modèle incompatible ou dont la taille dépasse le budget mémoire sûr.

## Sécurité et fiabilité
Permissions minimales; actions sensibles confirmées; journaux expurgés; aucune exécution arbitraire depuis ORION_DATA. Les modèles et documents sont des données non fiables. Les archives doivent résister aux chemins malveillants, collisions, corruption, taille excessive et interruptions.

## Critères d'acceptation
- Dossier sélectionnable et réassociable après redémarrage.
- Toutes les données durables listées ont une destination ORION_DATA.
- Réinstallation/mise à jour APK ne supprime pas le coffre.
- Import GGUF: copie, hash, manifeste, activation et restauration vérifiés.
- Mémoire/conversations/documents/tâches migrés sans supprimer la source.
- Export chiffré et restauration sur installation/appareil distinct validés.
- Index reconstructibles; mode hors ligne testé.
- Tests sur Infinix X6725 Android 15 et sur au moins un stockage SAF alternatif.
- Toute fonction non testée sur appareil est explicitement marquée « non validée ».

## Statut connu au 2026-11-21
La branche comporte déjà une fondation SAF, connaissances, dictionnaire, sauvegarde chiffrée, migration non destructive et copie GGUF décrites dans docs/ORION_DATA_ARCHITECTURE.md. Cela ne prouve pas que toutes les ressources ou bibliothèques natives sont déjà déplacées ni que les parcours sont validés sur téléphone. Les ressources ML Kit/voix et certains paramètres Android restaient signalés comme non exportés. Le microphone est encore signalé non fonctionnel par l'utilisateur.
