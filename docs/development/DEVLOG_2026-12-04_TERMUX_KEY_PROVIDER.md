# Fournisseur de clé d'intégrité Termux — 2026-12-04

## Ajout
- `orion_termux_key_provider.py` fournit une clé HMAC d'intégrité de 256 bits au registre.
- Le secret est créé une seule fois, par création exclusive, dans un dossier privé Termux.
- Le fichier est limité à 32 octets et au mode POSIX 0600; le dossier parent doit être privé.
- Les liens symboliques, fichiers non réguliers, propriétaires inattendus, permissions trop ouvertes et longueurs incorrectes sont refusés.
- Une clé existante invalide n'est jamais remplacée automatiquement: arrêt en échec fermé pour éviter de rendre un registre existant illisible ou de masquer une altération.

## Limites de sécurité
Ce fournisseur protège le secret par l'isolation de l'application Termux et les permissions du système de fichiers. Il n'est PAS matériellement protégé, n'est PAS équivalent à Android Keystore et ne fournit PAS de clé de signature d'appareil. Le fournisseur doit être injecté au registre via `integrity_key_provider=TermuxIntegrityKeyProvider(path)`. La clé privée Android Keystore reste non exportable et séparée.

## Tests ajoutés
Cinq tests couvrent création/persistance, mode de fichier, longueur, lien symbolique et permissions du dossier. Leur exécution doit être confirmée par le workflow CI associé au commit.
