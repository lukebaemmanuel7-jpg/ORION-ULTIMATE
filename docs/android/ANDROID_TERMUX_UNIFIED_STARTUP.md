# Démarrage unifié Android–Termux

## Comportement de l'icône ORION

L'activité `MainActivity` reste l'unique activité de lancement Android. L'icône ORION ouvre l'interface JARVIS ; elle ne lance jamais l'activité terminal de Termux.

Au démarrage, l'application initialise le CORE et les dépôts Android locaux, sonde `http://localhost:8002/api/status` et `http://localhost:8080/v1/models`, indique séparément l'état du bridge et du serveur de modèle, puis continue à fonctionner avec le CORE Android si Termux ou le modèle local sont absents.

Le démarrage Termux est déclenché uniquement après une action explicite de l'utilisateur, ou après activation explicite de l'option « Activer le démarrage automatique ». L'application n'ouvre pas de terminal et n'active pas le microphone.

## Configuration Termux requise

1. Créer le dossier de configuration si nécessaire (`mkdir -p $HOME/.termux`) puis autoriser les commandes externes dans `$HOME/.termux/termux.properties` en définissant `allow-external-apps = true`, puis exécuter `termux-reload-settings`.
2. Installer `curl` si nécessaire : `pkg install curl`.
3. Copier les deux scripts du dépôt dans `$HOME/.orion/bin/orion-android-start.sh` et `$HOME/.orion/bin/orion-android-stop.sh`.
4. Rendre les scripts exécutables : `mkdir -p $HOME/.orion/bin && chmod 700 $HOME/.orion/bin/orion-android-{start,stop}.sh`.
5. Configurer le chemin absolu du script existant qui démarre le bridge ORION et le moteur local lorsque les deux sont absents : `printf '%s\\n' '/chemin/absolu/vers/ton-script-de-demarrage' > $HOME/.orion/runtime-start-path`.
6. Si un seul composant manque, configurer un script spécifique pour éviter de relancer celui qui fonctionne déjà : `runtime-model-start-path` pour le modèle seul, `runtime-bridge-start-path` pour le bridge seul. Ces fichiers contiennent chacun un chemin absolu sur une seule ligne.\n7. Configurer de la même manière un script d'arrêt propre : `printf '%s\\n' '/chemin/absolu/vers/ton-script-arret' > $HOME/.orion/runtime-stop-path`.
8. Dans les paramètres Android d'ORION, accorder manuellement la permission supplémentaire « Exécuter des commandes dans l'environnement Termux » (RUN_COMMAND). Dans Termux, garder `allow-external-apps = true` uniquement si tu fais confiance à l'application ORION. Dans ORION, utiliser « Démarrer Termux maintenant » ou activer explicitement le démarrage automatique.

Les scripts intermédiaires sont idempotents : ils ne lancent pas une deuxième instance si le bridge répond déjà. Ils ne tuent aucun processus par nom et ne devinent pas une commande absente. Si aucun script réel n'est configuré, ils retournent une erreur explicite au lieu de simuler une réussite.

## Contrat runtime et dégradation

- Bridge : `GET /api/status` sur le port 8002.
- Modèles : `GET /v1/models` sur le port 8080.
- Délai de sonde : 1,2 seconde par requête.
- Attente après demande de démarrage : au maximum 15 secondes.
- Le bridge et le modèle sont affichés séparément.
- L'indisponibilité de Termux n'empêche pas le CORE Android de démarrer.
- L'arrêt est une demande explicite au script configuré ; l'interface Android reste active.

## Limites et sécurité

- L'appel RUN_COMMAND dépend de la version et de la configuration Termux. Il doit être validé sur l'appareil cible.
- Les chemins d'exécution sont fixes côté application ; les scripts configurés sont des fichiers locaux contrôlés par le propriétaire de l'appareil.
- Le statut HTTP local prouve uniquement qu'un endpoint répond ; il ne constitue pas à lui seul une authentification cryptographique du service.
- Android peut différer ou arrêter les tâches selon les restrictions batterie/arrière-plan. Le flux ne crée aucun service Android permanent.
- Aucun démarrage automatique au boot, microphone permanent ou écoute cachée n'est ajouté.
- La présence de l'icône et du code ne prouve pas encore l'installation ni l'exécution réelle sur l'Infinix X6725.