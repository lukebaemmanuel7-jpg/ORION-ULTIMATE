# ORION — historique conversationnel persistant dans le DATA commun

Date : 2026-12-01

## Objectif fonctionnel de référence

Reproduire le comportement attendu d'un assistant conversationnel moderne : conserver le fil de discussion, restaurer son contexte après redémarrage et faire partager le même historique aux échanges écrits et vocaux, sans créer une mémoire concurrente.

## État du code inspecté

Le raccordement suivant était présent dans la branche de travail lors de l'audit :

- `OrionFileDataStore` conserve l'historique dans `filesDir/data/conversations/history.tsv`.
- Les entrées sont encodées en Base64URL, une par ligne, afin de préserver Unicode et retours à la ligne.
- Le remplacement du fichier utilise un fichier temporaire puis un déplacement atomique, avec solution de repli.
- `MainActivity` charge d'abord l'historique DATA, puis migre les anciennes préférences ordonnées ou l'ancien StringSet si DATA est vide.
- Les messages utilisateur sont persistés avant le traitement CORE ; les réponses le sont après génération.
- L'effacement depuis l'écran Mémoire efface également le dépôt DATA.
- La rétention d'interface est bornée à 200 entrées.

## Correctif réellement effectué pendant cet audit

Fichier : `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`

Problème : les anciennes préférences étaient supprimées immédiatement après la tentative de migration, même si l'écriture dans DATA échouait. Cela pouvait perdre l'historique historique en cas de problème de stockage.

Correction : les anciennes préférences ne sont maintenant supprimées qu'après confirmation du succès de `saveConversationHistory`. Si un ancien historique existe mais que sa migration échoue, les préférences sont conservées afin de permettre une nouvelle tentative.

Commit du correctif :
`6ed85d0910183648d579c0199c91ad983eefcdcf`

Blob MainActivity relu après commit :
`59998bb79ce58d51e1fa99b9d7ba279e6c375a5d`

Blob DATA inspecté :
`c1b5af3302615398d168e8e1e2f00d2068ebdd31`

## Vérifications

- PASS — chargement de l'historique DATA avant migration.
- PASS — migration des deux anciens formats de préférences.
- PASS — conservation des anciennes préférences si une migration contenant des données échoue.
- PASS — suppression des préférences uniquement après migration persistée.
- PASS — sauvegarde du message utilisateur avant appel au CORE.
- PASS — sauvegarde de la réponse ORION dans le même historique.
- PASS — effacement du dépôt conversationnel raccordé à l'écran Mémoire.
- PASS — chemin dédié `data/conversations/history.tsv`.
- PASS — encodage Base64URL et stratégie de remplacement atomique présents.
- PASS — limite de rétention appliquée.
- PASS — relecture GitHub du fichier modifié et vérification de son blob SHA.

## Limites

- NOT TESTED — compilation Kotlin/Android et APK : quota de compilation indisponible.
- NOT TESTED — test d'exécution sur Infinix X6725.
- NOT TESTED — test de résistance aux arrêts brutaux et aux erreurs réelles de stockage.
- Le DATA reste actuellement dans l'espace privé de l'application ; il n'est pas encore partagé avec Termux ni exportable automatiquement.
- Le dépôt n'est pas encore chiffré par Android Keystore.
- Le contexte envoyé au modèle reste borné par les limites configurées dans le CORE ; la conservation de l'historique complet ne signifie pas que tout l'historique est injecté dans chaque requête.

## Décision d'architecture

L'historique conversationnel reste une composante du DATA commun d'ORION et alimente le CORE unique. Aucune seconde mémoire ni aucun second moteur conversationnel n'est créé.
