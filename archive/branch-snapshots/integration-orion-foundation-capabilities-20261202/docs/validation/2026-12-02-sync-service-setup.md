# ORION — mise en service du transport de synchronisation

Ce document décrit les composants réellement ajoutés. Il ne remplace pas une validation sur appareil.

## Prérequis

- Python 3.10+ sur Termux ou PC.
- Dépendance cryptographique déclarée dans `termux-runtime/requirements-sync.txt`.
- Certificat TLS valide et approuvé par Android, avec un SAN correspondant exactement à l'hôte utilisé.
- Phrase secrète robuste d'au moins 12 caractères, saisie à l'invite. Ne pas l'inscrire dans une commande, un script ou un fichier texte.
- Un dossier portable DATA distinct pour le miroir ORION chiffré.

Depuis le dossier `termux-runtime`, installer les dépendances :

```sh
python -m pip install -r requirements-sync.txt
```

## Jumelage explicite

1. Sur Termux, exporter uniquement les clés publiques :

```sh
python orion_sync_service.py --device-id termux-device --export-pairing
```

2. Dans ORION Android, ouvrir « Synchronisation sécurisée », puis « Exporter mon identité publique ». Transférer le bundle public Android vers Termux.
3. Comparer l'empreinte SHA-256 Android par un canal distinct, puis approuver explicitement ce pair sur Termux :

```sh
python orion_sync_service.py --device-id termux-device --trust-pairing android-pairing.json --fingerprint EMPREINTE_SHA256_VERIFIEE --approve
```

4. Importer dans ORION Android le bundle public Termux et saisir son empreinte SHA-256 vérifiée. Cocher la confirmation explicite avant d'approuver.
5. Les clés privées ne sont pas exportées : Android les garde dans Android Keystore ; Termux conserve son identité dans un coffre Scrypt + AES-GCM protégé par phrase secrète.

Ne jamais approuver une empreinte reçue par le même canal que le bundle sans comparaison indépendante.

## Démarrer le service Termux

Pour une connexion locale sur le même téléphone, le service écoute par défaut sur `127.0.0.1:8769`. Le certificat doit être approuvé par Android et comporter le SAN IP correspondant.

```sh
python orion_sync_service.py \
  --device-id termux-device \
  --host 127.0.0.1 --port 8769 \
  --data-dir "$HOME/.orion/data/sync" \
  --portable-data-dir "$HOME/.orion/portable-data" \
  --certificate /chemin/certificat.pem \
  --private-key /chemin/cle-privee.pem
```

Dans ORION Android, définir l'origine HTTPS correspondante, choisir le pair Termux approuvé et lancer la synchronisation.

Pour une machine PC, utiliser une identité propre (par exemple `pc-device`), un dossier DATA distinct, un certificat avec SAN adapté et une configuration réseau/pare-feu maîtrisée. Le même service Python est réutilisable sur PC.

## Envoyer un snapshot Termux/PC vers Android

Après avoir approuvé le pair Android sur Termux/PC, préparer un snapshot chiffré dans la boîte sortante :

```sh
python orion_sync_service.py \
  --device-id termux-device \
  --data-dir "$HOME/.orion/data/sync" \
  --portable-data-dir "$HOME/.orion/portable-data" \
  --queue-outbox-for IDENTIFIANT_ANDROID
```

Redémarrer ensuite le service HTTPS. Android retire le lot par une requête signée à nonce unique, vérifie sa signature, le déchiffre par ECDH/HKDF/AES-GCM, le fusionne dans DATA et renvoie un accusé signé. Le lot sortant n'est supprimé qu'après validation de cet accusé.

## Format DATA portable

Le dossier portable utilise des fichiers AES-256-GCM avec AAD lié au chemin :
- `memory/facts.tsv` : journal structuré ;
- `memory/memory.tsv` : mémoire portable ;
- `knowledge/knowledge.tsv` : connaissances ;
- `conversations/history.tsv` : historique.

Les fichiers de ce miroir sont chiffrés au repos avec une clé dérivée de la phrase secrète et un sel local. Ne pas confondre ce miroir `OPDATA1` avec les fichiers historiques en clair d'une autre installation : aucune migration automatique d'un ancien dossier non chiffré n'est revendiquée.

## Limites actuelles

- La création d'un snapshot sortant Termux/PC est déclenchée explicitement par `--queue-outbox-for`; la détection automatique de changements et les deltas ne sont pas encore implémentés.
- La fusion conserve les faits contradictoires, déduplique les entrées identiques et fusionne l'historique par contenu distinct ; elle ne dispose pas encore d'un journal de conflits/versions complet.
- Les snapshots sont plafonnés à 700 Ko. Le découpage en lots volumineux n'est pas encore disponible.
- L'interface Android permet le jumelage manuel par bundle/empreinte, pas le scan QR.
- Aucun échange réel Android–Termux–PC, test de certificat, test de reprise après coupure ou test de corruption n'a encore été exécuté dans cet environnement.
