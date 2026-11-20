# Correctifs de conception — 6 novembre 2026

## Correctifs appliqués dans la source active
- Historique : migration de `StringSet` vers un tableau JSON ordonné, conservation des doublons, sauvegarde immédiate des messages et limite à 200 entrées.
- Import GGUF : récupération du vrai nom SAF, vérification du magic + version GGUF 2/3, copie tamponnée, synchronisation disque et remplacement final.
- Pont Kotlin : bornes de contexte et de génération, validation des entrées et capture plus large des erreurs de chargement de bibliothèque.
- Interface : numéro de version aligné sur Gradle (`0.3.1`).
- Veille vocale : commandes explicites depuis l'écran vocal, démarrage du service au premier plan, arrêt utilisateur et temporisation exponentielle des reprises.

## Limites qui restent explicitement ouvertes
- Aucune compilation Android n'a pu être faite dans cet environnement (SDK/NDK/Gradle non installés localement).
- Le contrat API exact de llama.cpp `b5600`, la liaison JNI, le chargement d'un GGUF réel et la génération doivent être validés par le workflow Android.
- Le template de conversation dépend du modèle GGUF et n'est pas encore détecté automatiquement : qualité conversationnelle non garantie pour tous les modèles.
- La veille vocale dépend de la disponibilité de la reconnaissance vocale embarquée française, des permissions, des règles Android de microphone en premier plan et de l'énergie. Ce n'est pas une écoute matérielle permanente ni une garantie de réveil lorsque le système tue le service.
- Recherche Internet, gestion documentaire native, automatisations, commandes Android autorisées et streaming/annulation ne sont pas encore intégrés.

## Validation effectuée après correctifs
À renseigner uniquement après exécution des tests et de la compilation. Aucun succès de compilation n'est revendiqué ici.
- Historique de conversation : migration vers SQLite chiffré AES-GCM/Android Keystore, séparation des conversations et des souvenirs, effacement indépendant et migration transactionnelle depuis les anciennes préférences.
- Import de modèle : déchargement préalable du modèle mappé en mémoire avant remplacement; sauvegarde/restauration de l'ancien fichier en cas d'échec du remplacement de secours.
- Tests Python historiques : les tests de catalogue et de backlog utilisent désormais des fixtures temporaires, au lieu d'exiger la présence de bases personnelles volontairement absentes.
- Nettoyage : retrait du doublon de dossier imbriqué et des caches Python de la copie de travail. Les bases historiques originales sont conservées dans `legacy/` et ne sont pas utilisées par Android.
- JNI : gestion RAII des chaînes JNI, nettoyage du moteur après échec de chargement, bornes de génération et capture des exceptions natives pour éviter qu'elles traversent la frontière JNI.
- Veille vocale : le service réutilise le moteur GGUF déjà chargé dans le processus lorsqu'il est disponible, sinon revient honnêtement aux commandes locales; il s'arrête proprement si la reconnaissance française hors ligne n'est pas disponible.
- Interface : retrait des cartes cliquables qui ne menaient qu'à des modules Internet/documents/commandes Android non implémentés.
- Stockage : index par catégorie et limite de 500 entrées de conversation chiffrées pour éviter une croissance sans borne.

## Contrôles statiques après modifications
- Tests Python historiques : 33 réussis + 4 sous-tests réussis.
- Syntaxe XML du manifeste et des ressources : valide.
- Délimiteurs des sources Kotlin : équilibrés; analyseur Kotlin sans diagnostic de syntaxe. La compilation Kotlin complète reste impossible sans Android SDK/classpath.
- Compilation C++/NDK et APK : non exécutées dans cet environnement; ne pas considérer le moteur natif comme validé avant CI.
