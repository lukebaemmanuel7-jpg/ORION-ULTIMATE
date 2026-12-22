# Extension d'agents Termux — état de consolidation

Le module `termux-runtime/orion_agents.py` et son jeu de tests ont été rassemblés depuis la branche d'adaptation du raisonnement.

## Ce qu'il contient
- Dix équipes et soixante rôles logiques partageant un seul moteur local.
- Collaboration hiérarchique séquentielle, délégation limitée aux rapports directs et contrôle QA séparé.
- Journal de missions chiffré, reprise des tâches interrompues et outils strictement en lecture seule.
- Budget maximal de 16 appels de modèle par mission.

## État d'intégration
Ce module est **présent mais non activé** dans le runtime Termux unifié. Il n'est pas encore enregistré comme adaptateur du CORE et ne doit pas démarrer automatiquement. Avant activation, il faudra ajouter un verrou de mission global et vérifier la limite d'une seule mission active avec au plus une en attente, puis raccorder explicitement les capacités autorisées au CORE. Son inclusion ne signifie pas que les 60 rôles sont des processus autonomes ou qu'ils fonctionnent déjà sur le téléphone.
