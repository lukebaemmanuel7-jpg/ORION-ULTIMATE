# ORION — audit des autorisations Android

Date : 2026-12-02  
Cible : Android 15 / API 35

## Autorisations déclarées

| Permission | Type / état | Utilisation | Décision de sécurité |
|---|---|---|---|
| `INTERNET` | Normale, déclarée | Recherche Web, modèles distants consentis, synchronisation HTTPS | Le registre exige aussi une connectivité active avec `NET_CAPABILITY_VALIDATED`. |
| `ACCESS_NETWORK_STATE` | Normale, déclarée | Vérification de la connectivité validée | Aucun accès réseau n'est déduit de la seule déclaration. |
| `RECORD_AUDIO` | Dangereuse, déclarée | Reconnaissance vocale à la demande | Contrôle réel `checkSelfPermission` ; l'application doit demander l'autorisation au moment du parcours vocal. Pas d'écoute permanente ajoutée. |
| `POST_NOTIFICATIONS` | Runtime sur Android 13+, déclarée | Rappels et automatisations | Le parcours de création d'automatisation demande l'autorisation avant d'enregistrer la règle. Le récepteur vérifie aussi si les notifications sont activées. |
| `RECEIVE_BOOT_COMPLETED` | Normale, déclarée | Restaurer les alarmes locales après redémarrage | Récepteurs internes `exported=false`. |

## Autorisations non déclarées / volontairement refusées

- `CAMERA` : non déclarée et aucune capture caméra intégrée. Le vérificateur renvoie refusé.
- `READ_FILES` / `WRITE_FILES` : refusées par le registre générique. Les imports utilisent le sélecteur système SAF ; une autorisation URI persistante doit être contrôlée par ressource avant d'ouvrir ou d'écrire un fichier. Un grant sur un URI ne doit jamais être interprété comme un accès global.
- `DEVICE_ACTION` : refusée tant qu'un adaptateur d'action Android précis et une confirmation utilisateur ne sont pas raccordés.
- `EXTERNAL_ACCOUNT` : refusée tant qu'un connecteur et un consentement explicite propres au compte ne sont pas installés.
- Aucun accès Contacts, SMS, appels, localisation, Bluetooth, calendrier, journaux d'appels ou stockage global n'est déclaré.

## Protections présentes

- `android:allowBackup=false` : les secrets liés à Android Keystore ne sont pas inclus dans la sauvegarde Android automatique.
- `android:usesCleartextTraffic=false` et configuration réseau dédiée : pas de trafic HTTP en clair vers les hôtes publics.
- Les secrets de modèle distant sont chiffrés par Android Keystore et ne sont transmis qu'après consentement explicite.
- Le chiffrement des fichiers DATA est lié au chemin logique ; déplacer un ciphertext vers une autre catégorie échoue à l'authentification.
- Le registre CORE vérifie les permissions à chaque exécution, refuse par défaut si aucun vérificateur n'est fourni et exige une confirmation pour les capacités destructives.
- Les clés de synchronisation privées restent dans Android Keystore ; seules les clés publiques approuvées sont stockées dans le magasin de pairs chiffré.

## Points non validés

- Aucun test instrumenté Android 15 n'a vérifié les dialogues de permission sur l'appareil.
- Les révocations de permissions pendant un parcours actif, les URI SAF persistantes et leur révocation après redémarrage restent à tester.
- Aucun test physique n'a confirmé le comportement des notifications sur l'optimisation batterie spécifique à Infinix/XOS.
- La caméra, les actions appareil et les comptes externes restent désactivés ; il ne faut pas les présenter comme des capacités autorisées.
- Les tests source du registre ne remplacent pas la validation système réelle.

Conclusion : les permissions actuellement déclarées sont limitées aux fonctions réellement raccordées. Les capacités non couvertes restent refusées par défaut. L'audit statique est effectué ; la validation runtime Android 15 reste ouverte.
