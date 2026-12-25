# ORION V10 — audit de consolidation de la mémoire Termux / serveur

Date : 2026-12-25

## Périmètre et références examinées

- Source mémoire V3 : branche `fix/v3-memory-contract-20261225`, commit `5f055317198241104c6a015e96c00ebde1c7d1a9`.
- Candidat serveur V2 : branche `feature/orion-server-capability-integration-v10-20261225`, commit `c681efb3f171ff919fb7a93c2eeb964657ddacbb`.
- Fichiers examinés : service mémoire, repository portable, chiffrement AES-GCM, trousseau Scrypt, registre de capacités, composition serveur, CORE, API HTTP, DATA layout, tests et manifeste de dépendances.
- Méthode : lecture statique des sources GitHub. Aucun test n'a été exécuté dans cette campagne d'audit. Aucune donnée Termux n'a été consultée ou modifiée.

## Conclusion

La mémoire V3 n'est pas intégrée au CORE du serveur V2. Le miroir serveur conserve une ancienne version du service mémoire. Les primitives cryptographiques et le trousseau sont présents, mais leur cycle de vie n'est pas exposé au serveur. Les capacités mémoire restent donc correctement déclarées indisponibles.

**Ne pas activer les capacités mémoire et ne pas ouvrir le dépôt mémoire au démarrage du serveur avant d'avoir terminé les contrats décrits ci-dessous.**

## Écarts de code confirmés

Les blobs de `orion_memory_crypto.py` et `orion_termux_keyring.py` sont identiques entre les deux commits examinés. Le blob de `orion_memory_service.py` diffère.

La version V3 ajoute notamment les protections suivantes :

- Écriture de données personnelles refusée sans demande explicite, réglage mémoire activé et chiffrement actif.
- Enregistrement de segments documentaires refusé sans sélection explicite, opt-in mémoire et chiffrement.
- Notes de connaissance issues d'une conversation refusées sans approbation explicite, opt-in et chiffrement.
- Enregistrements de calcul refusés sans sélection explicite, opt-in et chiffrement.
- Historique conversationnel refusé à l'écriture et à la lecture sans opt-in et chiffrement.
- Recherche de contexte incapable de contourner le refus mémoire en passant directement les domaines `PERSONAL` ou `CONVERSATION` dans `allowed_domains`.
- Les données de recherche Web restent des connaissances publiques soumises à sélection explicite ou à un réglage d'auto-enregistrement explicitement activé ; elles ne sont pas assimilées automatiquement à des données personnelles.

Le miroir serveur ne possède pas ces contrôles dans le service actuellement copié. Les tests dédiés du service V3 ne sont pas présents dans la suite de tests du miroir serveur.

## Écarts d'intégration confirmés

### CORE et registre de capacités

- `CapabilityRegistry` n'instancie pas `OrionMemoryService`.
- `OrionServerCore` ne possède pas de routes mémoire.
- `memory.private_vault` et `memory.conversations` sont déclarées `disabled`.
- L'API HTTP expose actuellement handshake, statut, ressources, capacités, tâches et analyse documentaire ; aucun endpoint mémoire n'existe.
- Le serveur n'a pas de cycle d'initialisation, de déverrouillage, de verrouillage à l'arrêt ou de rotation de clé pour la mémoire.

Ces statuts doivent rester inchangés jusqu'à validation du raccordement complet.

### Dépendances

- `orion_memory_crypto.py` et `orion_termux_keyring.py` dépendent de `cryptography`.
- La dépendance apparaît dans `source/termux-runtime/requirements-sync.txt`.
- Le manifeste `workspace/pyproject.toml` déclare actuellement `dependencies = []`.
- L'installateur serveur copie les sources et le workspace, mais n'installe pas de dépendance mémoire.
- Il faut déclarer une option de dépendance mémoire explicite et documenter son installation sur Termux ARM64 et Linux PC ; ne pas rendre cette dépendance obligatoire pour les installations qui n'activent pas la mémoire.

### Contrat de stockage DATA

Le `DataLayout` serveur crée directement sous `ORION_DATA_DIR` les dossiers `memory/`, `conversations/`, `knowledge/`, `documents/`, `backups/`, `vault/` et `indexes/`.

Le `PortableMemoryRepository` conserve un contrat distinct : son argument racine contient un sous-dossier `data/`, puis les sous-répertoires propres aux domaines. Le serveur ne doit pas passer arbitrairement `ORION_DATA_DIR` au repository sans définir et tester une correspondance de chemins. Le mapping et la politique de migration doivent être spécifiés avant le raccordement.

### Trousseau et gestion des clés

Le trousseau Termux est un trousseau logiciel protégé par phrase secrète et Scrypt. Il ne constitue ni Android Keystore, ni StrongBox, ni stockage matériel. La phrase secrète n'est pas persistée par le trousseau.

Avant tout raccordement, définir :
1. L'interface locale d'initialisation et de déverrouillage ; la phrase secrète ne doit jamais être journalisée, passée en argument de processus ou conservée dans une variable d'environnement persistante.
2. Le comportement verrouillé après redémarrage, erreur et arrêt du serveur.
3. Les délais d'inactivité et le verrouillage explicite.
4. La rotation et la ré-encryption avec sauvegarde de récupération vérifiée.
5. La migration des enregistrements en clair, avec inventaire, sauvegarde et consentement ; aucune migration automatique au démarrage.
6. Le comportement si `cryptography` est absent, si le trousseau est invalide ou si le dépôt contient des enregistrements mixtes.

## Séquence d'intégration requise

1. Reprendre le service mémoire V3 et ses tests dédiés dans le miroir serveur, sans le raccorder au CORE.
2. Ajouter une dépendance optionnelle documentée et un test d'import/dégradation propre lorsque la dépendance est absente.
3. Spécifier puis tester le mapping entre DATA FABRIC et le layout du repository portable.
4. Construire un adaptateur mémoire qui expose seulement des opérations bornées et autorisées ; ne jamais exposer directement le repository au modèle linguistique.
5. Ajouter un gestionnaire de cycle de vie du trousseau, contrôlé localement, sans transmettre la phrase secrète au moteur linguistique ni à un endpoint réseau générique.
6. Ajouter les tests de consentement, opt-out, isolation des domaines, stockage chiffré, arrêt/verrouillage, migration, sauvegarde/restauration, concurrence et récupération.
7. Connecter ensuite les opérations au CORE avec une politique explicite par type de donnée et des quotas de contexte.
8. Ne déclarer `memory.private_vault` ou `memory.conversations` prêtes qu'après preuve sur Termux réel et Linux PC.

## Portée et restrictions

- Cette branche ne modifie aucune source applicative ni donnée utilisateur ; elle ajoute uniquement ce rapport d'audit.
- Aucun merge, aucun déploiement Termux, aucun APK et aucune exécution GitHub Actions ne sont inclus.
- Les validations V2 déjà réalisées restent des preuves de la fondation serveur uniquement ; elles ne couvrent pas la mémoire V3 ni son intégration au CORE.
