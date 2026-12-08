# ORION — liaison Android–Termux et mémoire chiffrée

## 1. Périmètre

Cette intégration ajoute :
- un jeton aléatoire de 256 bits conservé dans le répertoire privé Termux (fichier mode 0600) ;
- une authentification Bearer sur les API du bridge JARVIS ;
- un challenge HMAC-SHA-256 lié à un nonce frais, à l'identifiant persistant du runtime et à l'horodatage ;
- l'épinglage de l'identifiant runtime dans les préférences Android chiffrées après la première preuve valide ;
- le même jeton transmis à llama-server par un fichier privé avec l'option api-key-file (aucun secret en argument de processus) ;
- le chiffrement AES-256-GCM des enregistrements .ormem, avec versions de clés et dérivation Scrypt ;
- une migration redémarrable des .ormem existants, avec copies de récupération elles-mêmes chiffrées ;
- des sauvegardes chiffrées et une restauration qui ne remplace jamais un enregistrement différent.

Le bridge et Qwen restent liés à localhost. Le protocole n'autorise pas l'exposition LAN.

## 2. Appairage Android

Depuis le dossier du runtime Termux, avec le même répertoire de données que celui du lancement ORION :

~~~bash
python start_orion_termux.py --show-bridge-pairing --data "$HOME/ORION_DATA_ADAPTIVE_VALIDATION"
~~~

La commande affiche explicitement le jeton privé. Ne le publie pas et ne le transmets à personne. Dans ORION Android, ouvrir **Paramètres → Liaison Android–Termux → Appairer le runtime Termux**, puis saisir le jeton.

Android vérifie le challenge HMAC et épingle ensuite l'identifiant du runtime dans ses préférences chiffrées. Un jeton absent, invalide ou associé à un autre runtime laisse le bridge non opérationnel.

La dissociation depuis Android efface uniquement le jeton et l'identité épinglée sur cet appareil ; elle ne peut pas invalider à distance le secret conservé dans Termux. Pour révoquer réellement l'ancien secret partagé, arrêter ORION Termux, puis exécuter la rotation ci-dessous. Ensuite, saisir le nouveau jeton dans Android. L'ancien jeton sera alors refusé par le bridge et par Qwen au prochain démarrage :

~~~bash
python start_orion_termux.py --rotate-bridge-pairing --data "$HOME/ORION_DATA_ADAPTIVE_VALIDATION"
~~~

Saisir le nouveau jeton dans Android et redémarrer ORION Termux. Le fichier de clé Qwen est actualisé au prochain démarrage.

## 3. Initialiser le chiffrement mémoire

Au premier démarrage chiffré :

~~~bash
python start_orion_termux.py --adaptive-model --web --data "$HOME/ORION_DATA_ADAPTIVE_VALIDATION" --memory-encryption initialize
~~~

Une phrase secrète d'au moins 12 octets est demandée deux fois sans être affichée. Le trousseau utilise Scrypt et conserve les clés versionnées dans le répertoire privé Termux. Son fichier est refusé si ses permissions sont plus larges que 0600 ou s'il appartient à un autre utilisateur. La clé active chiffre les enregistrements avec AES-256-GCM.

La migration :
1. chiffre les enregistrements .ormem existants ;
2. crée des copies de récupération chiffrées avant le remplacement atomique ;
3. propose séparément l'import des anciens fichiers JSON/SQLite ;
4. ne supprime jamais les sources legacy.

Les fichiers legacy qui restent en clair sont signalés dans memory.encryption.legacy_plaintext_sources. Tant qu'ils existent, fully_encrypted reste false : l'état ne prétend donc pas que toutes les anciennes sources sont protégées.

Si une migration .ormem est interrompue, le démarrage suivant détecte les fichiers restants en clair et propose de reprendre. Pour relancer plus tard l'import des sources JSON/SQLite, utiliser --import-legacy-memory avec le trousseau déverrouillé.

L'import legacy refuse toute troncature silencieuse : si un champ dépasse les limites du format mémoire, le lot concerné est bloqué et la source reste intacte. Les entrées JSON qui ne sont pas des objets sont signalées au lieu d'être ignorées. La prévalidation des conflits vérifie que l'inventaire existant est complet ; au-delà de 10 000 enregistrements, l'import est bloqué plutôt que de faire une comparaison partielle. La migration des enregistrements .ormem est sérialisée avec le verrou du dépôt afin d'éviter une écriture concurrente pendant le chiffrement.

L'historique de conversation conserve les messages complets dans la limite du format (10 000 unités UTF-16) : un message qui dépasse cette limite est refusé au lieu d'être tronqué. Lorsque le message utilisateur et la réponse partagent le même horodatage milliseconde, l'ordre restitué place le message utilisateur avant la réponse. Cela stabilise l'affichage de l'historique après redémarrage.

Aux démarrages suivants, le mode auto demande la phrase secrète si le trousseau existe. Le verrouillage des clés en mémoire intervient à la fermeture du runtime. Si la phrase secrète est perdue, les enregistrements chiffrés ne sont pas récupérables sans une copie de la clé ; les copies de récupération chiffrées utilisent le même trousseau.

## 4. Sauvegarde, restauration et rotation

Dans la session ORION Termux :

- /memory check : intégrité et état de chiffrement, y compris les sources legacy restantes ;
- /memory backup : crée une sauvegarde chiffrée des .ormem et des sources legacy connues dans backups/ ; les bases SQLite sont copiées via l'API de sauvegarde SQLite afin d'inclure les transactions validées encore présentes dans le WAL ;
- /memory restore backups/NOM : refuse les manifestes incomplets, restaure seulement les enregistrements absents ; les conflits sont signalés et jamais écrasés ; chaque contenu chiffré est authentifié avant écriture ;
- /memory rotate : crée d'abord une sauvegarde de récupération chiffrée, active une nouvelle version de clé puis rechiffre atomiquement chaque enregistrement .ormem ; les anciennes versions restent disponibles pour lire les sauvegardes antérieures. Si l'opération est interrompue, les versions précédentes restent utilisables et la rotation peut être relancée.

Conserver une copie du répertoire de données et du trousseau dans un emplacement sûr. Une sauvegarde chiffrée sans la phrase secrète correspondante n'est pas récupérable.

## 5. Contrat et limites de sécurité

- Le challenge prouve la possession du secret partagé et l'identité persistante du runtime ; l'état JSON seul ne suffit plus.
- Les API JARVIS et llama-server exigent le jeton Bearer.
- Les clés ne sont pas placées dans les arguments de processus ; llama-server lit un fichier privé.
- Le jeton Termux est un secret logiciel protégé par les permissions du stockage privé, pas une clé matérielle.
- Le chiffrement mémoire Termux dépend de la phrase secrète et du trousseau logiciel ; il n'est pas équivalent à Android Keystore.
- Les sources legacy JSON/SQLite non migrées restent en clair et sont explicitement déclarées.
- Les tests Python/Kotlin ajoutés doivent encore être exécutés. Aucun test sur le téléphone, aucune compilation Android complète et aucune validation bout-en-bout ne sont déclarés par cette intégration.
