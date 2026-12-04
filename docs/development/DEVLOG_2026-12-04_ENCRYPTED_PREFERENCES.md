# DEVLOG — 2026-12-04 — Chiffrement des préférences Android

## Lot réalisé

- Ajout de `AndroidEncryptedOrionPreferences`, stockage des préférences sous forme d'enveloppes AES-256-GCM authentifiées.
- Clé AES non exportable créée et conservée par Android Keystore ; aucun secret codé en dur.
- Écriture temporaire avec synchronisation du fichier, remplacement atomique lorsque le système de fichiers le permet, et échec fermé en cas de format invalide ou d'échec d'authentification.
- Raccordement du réglage d'interface à `filesDir/data/preferences/settings.enc`.
- Migration du réglage historique `interface` depuis SharedPreferences : l'ancienne valeur n'est supprimée qu'après écriture et relecture vérifiées du nouveau fichier.
- Ajout de tests instrumentation Android pour vérifier la persistance sans texte en clair et le rejet d'une enveloppe altérée.

## Limites connues — ne pas déclarer la sécurité DATA complète

- Les préférences d'apparence sont désormais chiffrées ; cela ne prouve pas que tous les futurs paramètres ou journaux de tous les modules utilisent ce magasin.
- Les fichiers d'historique, de connaissances et de mémoire ont déjà des couches AES-GCM/Keystore et des migrations dans cette branche, mais l'audit exhaustif des autres emplacements persistants reste ouvert.
- Le format portable actuel chiffre une archive de fichiers. Les journaux internes sont eux-mêmes liés à une clé Keystore locale : la restauration brute de ces fichiers sur un autre appareil ne garantit donc pas leur déchiffrement. Une couche d'export/import logique qui déchiffre sur l'appareil source puis rechiffre avec la clé Keystore de destination reste nécessaire pour la vraie portabilité inter-appareils.
- Le registre de confiance et le transport TLS/mTLS ne sont pas encore complets.

## Validation

- Tests ajoutés dans `AndroidEncryptedOrionPreferencesTest`.
- Exécution CI déclenchée par le push ; résultat à confirmer après achèvement du workflow.
- Aucun test physique sur Infinix X6725 n'a été effectué dans ce lot.

## Git

- Branche : `integration/master-agent-orion-20261204`
- Commit du magasin chiffré : `164d62bd4087633b0efa7eb2f55f32398706fa54`
- Commit du raccordement Android : `c4acf6b68448d3ba9c90aac841f3f264ac2f2a3c`
- Commit des tests instrumentation : `8a4d52227115b8b4f62e87db6fdf41dbb3f7a525`
- Branche principale `main` préservée ; aucune fusion effectuée.
