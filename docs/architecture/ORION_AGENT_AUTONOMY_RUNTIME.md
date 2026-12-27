# ORION — autonomie d'exécution des agents

## But et périmètre

Ce document décrit le cycle réellement pris en charge par le runtime Android. Une déclaration dans l'organigramme ne constitue pas une activation : un rôle n'est exécutable que si son provider est explicitement enregistré et si la politique d'autorisation accepte la tâche.

## Cycle d'une mission

1. Une mission est créée dans le CORE avec un identifiant stable, une équipe, un agent déclaré et un prompt borné.
2. Le CORE vérifie la déclaration du rôle, le périmètre hiérarchique et les règles de délégation avant d'insérer la tâche dans le journal chiffré.
3. Le scheduler WorkManager ajoute un travail unique à la file durable. Il ne crée pas de processus ou de modèle par agent.
4. Le Worker demande au CORE d'exécuter une seule tâche. Le routeur de modèles partagé choisit le moteur configuré (local en priorité).
5. Le CORE vérifie l'autorisation et le binding du provider avant l'appel au modèle.
6. Le résultat est persisté dans le journal chiffré. Les spécialistes non-QA déclenchent une revue QA indépendante.
7. S'il reste des tâches en attente, un nouveau réveil WorkManager est ajouté. Les statuts du journal, et non le statut WorkManager seul, font foi.
8. Les erreurs transitoires du Worker bénéficient d'un nombre de tentatives borné. L'épuisement des tentatives produit un résultat d'échec observable au lieu d'une boucle de retry infinie.

## Politique d'autonomie

- Les agents peuvent analyser, rédiger, proposer des plans et déléguer dans leur chaîne hiérarchique autorisée.
- Les agents ne reçoivent pas implicitement les permissions Android, GitHub, réseau, shell ou déploiement.
- Les écritures externes restent derrière le gateway contrôlé et une approbation humaine vérifiable.
- QA-01 reste indépendant des équipes de réalisation et ne peut pas approuver ses propres changements de périmètre.
- Une tâche QA terminée sans verdict structuré valide n'est jamais assimilée à un PASS : le Worker tente de suspendre le livrable source avec le motif `qa_verdict_invalid`. Le statut de sortie distingue la suspension réussie de son échec; aucune approbation implicite n'est créée.
- La délégation est récupérable après interruption entre l'écriture atomique du lot enfant et le passage du parent à `WAITING_CHILDREN` : le dispatcher relit les enfants déjà persistés et les réutilise au lieu de demander un nouveau plan et de créer des doublons. Cette protection suppose que le lot enfant avait été intégralement écrit; elle ne remplace pas un contrôle d'effets de bord des providers.
- À chaque passage du Worker, les livrables non-QA déjà `COMPLETED` sont rapprochés de leur tâche QA à identifiant déterministe. Cela récupère le cas où le processus s'interrompt après la persistance du livrable mais avant l'enqueue de sa revue; l'opération est idempotente tant que le journal actif conserve la tâche QA associée.
- Les tâches, prompts et sorties restent bornés; les secrets et jetons ne sont jamais placés dans les prompts.
- Une panne ou une indisponibilité du modèle ne doit jamais être présentée comme un travail terminé.
- Aucun rôle n'est déclaré « actif » sans binding de provider et trace persistée d'exécution.

## États et preuves attendues

| Niveau | Preuve |
|---|---|
| Déclaré | Rôle présent dans l'organigramme |
| Activé | Provider enregistré pour cet agent |
| Autorisé | Politique d'autorisation validée pour cette tâche |
| En file | Tâche persistée avec statut QUEUED |
| En exécution | Tâche persistée avec statut RUNNING |
| Terminé | Sortie persistée et statut COMPLETED |
| Contrôlé | Tâche QA indépendante terminée avec verdict explicite |
| Opération externe | Journal d'audit + preuve d'approbation + résultat du système externe |

## Limites connues

- Le runtime décrit ici est Android/WorkManager; ce n'est pas un service cloud permanent. Android peut différer l'exécution selon les contraintes batterie, stockage et gestion du système.
- Le Worker traite la file séquentiellement; il n'y a pas de parallélisme multi-agents sur le téléphone.
- La reprise d'une tâche `RUNNING` après un bail périmé est une sémantique « au moins une fois », pas « exactement une fois » : aucun heartbeat de bail n'est encore émis pendant l'appel synchrone au provider. Une exécution longue ou interrompue peut donc être rejouée. Tant qu'un mécanisme de clé d'idempotence/outbox et de confirmation des effets n'est pas ajouté, les providers branchés sur cette file doivent rester limités à la génération sans effet externe non idempotent.
- Un routeur partagé signifie qu'il n'y a pas 60 modèles indépendants. Les rôles sont des configurations de mission.
- L'autonomie de modification du dépôt, d'exécution de tests et de commit n'est pas activée pour les agents. La passerelle GitHub reste séparée.
- Aucun build, test instrumenté ou essai physique n'est revendiqué par ce document.

## Conditions avant activation générale

1. Exécuter les tests CORE et Android sur un runner disponible.
2. Valider sur appareil la reprise après fermeture forcée, redémarrage et indisponibilité du modèle.
3. Mesurer la consommation mémoire, batterie et stockage sur le téléphone cible.
4. Ajouter une vue de supervision des files, tâches bloquées, tentatives et verdicts QA.
5. Activer les rôles par lots, après validation de leurs autorisations, plutôt que d'activer automatiquement les 60 rôles.
