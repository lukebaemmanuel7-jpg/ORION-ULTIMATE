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


## Extension — paramètres booléens et migration Termux (2026-12-04)

- Commits complémentaires :
  - `f3019a773bec9c63330632632e9043af6993fdc7` — API booléenne chiffrée.
  - `f1bca2478cc1f6fc9356920c7db4c6d4b31bc9ac` — raccordement initial.
  - `3be7321b4c802a37d14166871654f96332fdcfd6` — migration contrôlée du réglage Termux historique.
  - `8513e4827917aecc601755c2c357bfbffd0cd0cf` — tests instrumentés booléens.
  - `79180d39d9ac658d795e2fcb287a740e09870192` — persistance du thème exclusivement chiffrée.

- `AndroidEncryptedOrionPreferences` expose maintenant `getBoolean` / `putBoolean`, avec encodage explicite et rejet fermé des valeurs malformées.
- `termux_auto_start` est migré depuis SharedPreferences : copie chiffrée, relecture/comparaison, suppression de l'ancienne clé uniquement après vérification. La lecture et les changements ultérieurs utilisent le magasin chiffré.
- Le choix du thème est également persisté exclusivement dans le magasin chiffré.
- Tests instrumentés étendus aux booléens.

### État de validation de cette extension
- Relecture statique des modifications et raccordements effectuée.
- Aucun workflow CI n'est associé au commit de test lors de la vérification ; compilation et tests de ce lot restent donc non confirmés.
- Aucun test physique sur Infinix X6725 n'a été effectué.

### Limites qui restent explicitement ouvertes
- Inventaire complet des clés SharedPreferences, caches et fichiers temporaires encore à réaliser.
- `OrionFileDataStore` conserve un ancien mécanisme TSV/Base64 en clair. Android l'utilise ici pour les chemins DATA et la migration, mais il faut terminer l'audit des références et neutraliser les chemins de dépôt en clair avant de déclarer l'ensemble DATA sécurisé.
- Registre de confiance persistant/protégé, échange authentifié des clés, TLS/mTLS et synchronisation complète multi-appareils non terminés.
- L'export chiffré assemble l'archive en mémoire ; l'exposition des buffers temporaires et les limites de ressources restent à durcir.
- Le backup actuel chiffre les fichiers DATA, mais les journaux internes liés au Keystore d'origine ne sont pas automatiquement portables vers un autre appareil. Une exportation/importation logique avec rechiffrement sur l'appareil cible reste nécessaire.

### Prochaine action
Lancer et vérifier la CI sur le HEAD courant, puis achever l'inventaire des stockages persistants et raccorder un registre de confiance cryptographiquement protégé.
