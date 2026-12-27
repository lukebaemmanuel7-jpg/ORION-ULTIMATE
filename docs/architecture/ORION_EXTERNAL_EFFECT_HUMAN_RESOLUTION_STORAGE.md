## 14. Spécification et intégration du codec v2

Le contrat détaillé du payload binaire v2, de l'enveloppe AES-GCM, du
décodage strict, du migrateur pur et de la première écriture atomique est défini
dans `ORION_EXTERNAL_EFFECT_SNAPSHOT_V2_CODEC_MIGRATION.md`.

Le magasin Android contient désormais au niveau source un lecteur multi-format
v1/v2 et un migrateur connecté à la première mutation réelle. Le magic v1, son
AAD et l'alias Keystore historique sont conservés ; les nouvelles écritures
utilisent le magic v2 comme AAD. La lecture seule ne migre pas durablement.
Une mutation réelle migre en mémoire, applique l'opération, incrémente la
génération, chiffre et vérifie le round-trip v2, puis publie un seul remplacement
AtomicFile. Aucun fallback v2→v1 n'est autorisé.

**État :** intégration source présente, mais non compilée, non testée et non
validée sur appareil. Le runtime reste non confirmé.


## 15. Codec CORE v2 et stockage Android — intégration source

Le fichier `OrionExternalEffectSnapshotV2.kt` apporte le modèle logique v2,
le codec binaire déterministe borné et la fonction pure `migrateV1`. Le
fichier `AndroidKeystoreExternalEffectJournalStore.kt` contient désormais le
lecteur multi-format et le migrateur connecté au stockage. Les collections et
les tailles restent bornées ; les champs texte sont décodés en UTF-8 strict ;
les événements et consommations sont validés avec leurs liaisons et digests.

La lecture v1 ne modifie pas le fichier. La première mutation effective
applique la modification au snapshot migré en mémoire, incrémente la génération,
encode puis chiffre le snapshot v2, vérifie son aller-retour avant publication
et utilise un seul remplacement AtomicFile. Le magic v1, son AAD et l'alias
Keystore historique sont conservés. Un format inconnu ou invalide échoue fermé.

**Limite :** cette intégration est présente au niveau source, mais n'a pas été
compilée, testée ni validée sur appareil. Le runtime n'est donc pas confirmé.


## 16. Contrat transactionnel de résolution humaine

Le document `ORION_EXTERNAL_EFFECT_HUMAN_RESOLUTION_TRANSACTION.md` définit
désormais le contrat préparatoire de la transaction atomique audit + consommation
du nonce + transition facultative. Il précise les validations de confiance, le
chaînage append-only, les règles de rejeu et de concurrence, les limites et les
résultats attendus.

**État :** spécification uniquement. Aucune primitive transactionnelle,
vérification d'approbation host ou vérification de preuve n'est implémentée.
Le vérificateur Android reste deny-by-default. Aucun flux humain n'est activé.
