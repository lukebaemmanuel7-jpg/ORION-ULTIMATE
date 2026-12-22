# Extension d'agents Termux — état de consolidation

Le module `termux-runtime/orion_agents.py` et son jeu de tests ont été rassemblés depuis la branche d'adaptation du raisonnement.

## Ce qu'il contient
- Dix équipes et soixante rôles logiques partageant un seul moteur local.
- Collaboration hiérarchique séquentielle, délégation limitée aux rapports directs et contrôle QA séparé.
- Journal de missions chiffré, reprise des tâches interrompues et outils strictement en lecture seule.
- Budget maximal de 16 appels de modèle par mission.

## État d'intégration
Ce module est **présent mais non activé** dans le runtime Termux unifié. Il n'est pas encore enregistré comme adaptateur du CORE et ne doit pas démarrer automatiquement. Avant activation, il faut raccorder explicitement les capacités autorisées au CORE Termux et décider si plusieurs processus Python seront pris en charge ; si oui, l'admission devra être déplacée vers un coordinateur inter-processus unique. Son inclusion ne signifie pas que les 60 rôles sont des processus autonomes ou qu'ils fonctionnent déjà sur le téléphone.


## Admission et concurrence — mise à jour
- Le point d'entrée `run_mission` applique désormais une admission partagée entre toutes les instances `OrionAgentSwarm` du même processus.
- Politique : une mission active, au plus une mission en attente ; toute troisième demande est refusée immédiatement.
- L'attente est bornée à 30 secondes par défaut (paramètre configurable jusqu'à 300 secondes) ; le délai expiré libère son emplacement.
- Le verrou est libéré dans un bloc `finally`, y compris en cas d'erreur ou d'interruption.
- `mission_admission_status()` expose l'état de l'admission. L'extension reste désactivée par défaut et n'est toujours pas raccordée au CORE Termux.
- Limite explicite : cette admission est partagée entre instances dans un même processus Python ; elle ne constitue pas encore un ordonnanceur inter-processus ou multi-appareils. Une intégration multi-processus devra déléguer l'admission à un coordinateur CORE unique.
