# ORION — agents et Termux:Widget

## Architecture d'exécution

Le runtime Termux expose le catalogue canonique de 10 équipes et 60 rôles du CORE Android.
Les rôles sont des agents spécialisés pilotés par le même moteur Qwen local : ils ne sont
pas 60 processus ou 60 modèles distincts. L'exécution est séquentielle et bornée pour
préserver la RAM d'un téléphone Android d'entrée/milieu de gamme.

- Les missions sont réparties vers un maximum de quatre équipes de développement.
- Un agent peut déléguer au maximum trois tâches à ses rapports directs.
- La profondeur de délégation est limitée à deux niveaux et le budget à 16 appels modèle.
- Les résultats enfants sont transmis à l'agent parent pour synthèse.
- QA-01 est indépendant, ne délègue pas et exige un verdict JSON structuré.
- Une mission n'est marquée COMPLETED que si QA-01 retourne PASS.
- Les agents peuvent demander des compétences en lecture seule (mémoire, recherche Web,
  document sélectionné, rappels, état du modèle et de l'appareil). Chaque demande passe par
  le registre de compétences et ses autorisations explicites; les compétences non accordées
  ou hors liste sont refusées. Les agents n'inventent pas l'exécution d'outils. Les capacités
  concrètes restent celles réellement raccordées au runtime.

## Persistance et confidentialité

Le journal des missions est chiffré avec le chiffrement AES-GCM de la mémoire ORION.
L'orchestration est désactivée si le trousseau mémoire n'est pas initialisé et déverrouillé.
Si aucun trousseau n'existe encore, initialisez-le lors d'un premier lancement avec
`python ~/.orion/termux-runtime/start_orion_termux.py --adaptive-model --web --save-conversations --memory-encryption initialize`.
Choisissez une phrase secrète forte et conservez-la : elle est nécessaire pour rouvrir les missions
chiffrées à chaque démarrage. Ne réinitialisez jamais un trousseau existant.
Aucun journal de mission en clair n'est créé. Le stockage est atomique, privé et verrouillé
entre processus. Le journal actif est borné à 80 tâches; les tâches terminales les plus
anciennes sont archivées automatiquement dans des fichiers chiffrés individuels. Les tâches
non terminées ne sont jamais supprimées pour libérer de la place. Au redémarrage, les tâches RUNNING dont le processus propriétaire n'existe plus sont
marquées INTERRUPTED; elles ne sont pas relancées automatiquement afin d'éviter une double exécution.

## Utilisation

Après déploiement dans Termux :

- `~/.orion/bin/orion start` : démarre Qwen adaptatif et la console JARVIS.
- `/agents status` : affiche les équipes, rôles, liaisons au modèle et l'état du journal.
- `/agents run MISSION` : lance une mission sur les équipes les plus pertinentes (maximum quatre), avec délégation hiérarchique et QA.
- `/agents run-all MISSION` : sollicite les neuf départements dans une exécution séquentielle bornée, puis QA-01. Le budget de 16 appels peut produire un rapport PARTIAL si les délégations dépassent les ressources prévues.
- `/voice on` puis `/listen` : autorise une écoute ponctuelle.
- `/speak TEXTE` : synthèse vocale française.
- Les profils vocaux des équipes ajustent débit et hauteur sur le moteur TTS installé; ils
  ne garantissent pas des voix neuronales distinctes si Termux ne fournit qu'une seule voix.

## Termux:Widget

Le déploiement installe les raccourcis gérés dans `~/.shortcuts` et
`~/.shortcuts/tasks` sans écraser un raccourci tiers :

- `ORION` démarre le runtime au premier plan.
- `ORION-status` écrit le diagnostic dans `~/.orion/widget-status.json`.
- `ORION-stop` arrête le runtime.

L'application Android Termux:Widget doit être installée séparément depuis la même source
que Termux, puis son widget ajouté à l'écran d'accueil. Le raccourci de démarrage conserve
une session Termux active; il ne contourne pas les restrictions de batterie ou d'arrière-plan
d'Android.

## Validation

Lancer `bash termux-runtime/run_termux_checks.sh` depuis le dépôt après synchronisation.
Le script exécute compileall, les contrôles shell, les tests unitaires et les vérifications
d'installation du widget. La validation sur le vrai téléphone reste obligatoire pour
Qwen, les permissions Termux:API, le TTS, le microphone, le widget et la persistance après
arrêt/redémarrage.
