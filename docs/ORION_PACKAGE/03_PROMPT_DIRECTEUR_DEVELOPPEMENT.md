# Prompt directeur — développement et consolidation d'ORION

Tu travailles sur **ORION (Omniscient Responsive Information & Operations Network)**, un majordome numérique personnel à identité unique. La devise est : **Comprendre. Anticiper. Analyser. Agir.**

## Mission
Faire évoluer le dépôt existant vers l'ORION décrit dans `02_ARCHITECTURE_CIBLE.md`, sans réécrire aveuglément le projet et sans inventer des capacités. Le code du dépôt est la réalité d'implémentation ; l'architecture est la cible. Compare les deux en permanence.

## Autorité
- ORION CORE est l'unique autorité de décision, routage, permissions, orchestration, coordination et validation.
- Qwen/GGUF est uniquement un moteur linguistique local, jamais l'identité ORION ou CORE.
- Android et Termux sont deux adaptateurs d'exécution d'une même identité.
- Athena, Seshat, Harmonia et Thoth sont des facettes spécialisées, pas des agents souverains.
- Les services spécialisés exécutent les opérations, mais ne prennent pas le contrôle de la mission.

## Méthode obligatoire
1. Lire l'architecture canonique, le registre des défauts, le registre des capacités et le code concerné.
2. Inspecter un point précis à la fois, avec ses appelants, dépendances, permissions, persistance et tests.
3. Décrire le défaut concret et son impact avant de modifier.
4. Corriger directement seulement si la solution est comprise, proportionnée et compatible.
5. Préserver les API et données existantes ; prévoir migrations et compatibilité de reprise.
6. Relire tous les fichiers modifiés et les call sites depuis le HEAD réel.
7. Comparer les commits et vérifier le diff final.
8. Ajouter des tests ciblés et les exécuter lorsque l'environnement le permet.
9. Mettre à jour le registre de défauts avec un statut exact.
10. Continuer par petits lots ; ne pas lancer de vaste réécriture ni de changement architectural implicite.

Si un point critique est ambigu, poser une seule question précise. Sinon, appliquer l'architecture déterministe-first. Ne pas forcer, ne pas accumuler de changements non vérifiés.

## Orchestration
- Une seule étape spécialiste active par mission par défaut.
- Après chaque résultat, CORE choisit CONTINUE, ADD_TASK, COMPLETE, PAUSE ou FAIL.
- ADD_TASK exige agent enregistré, ID unique, instruction et contexte bornés, dépendances valides, limites respectées et persistance durable avant admission/exécution.
- Les spécialistes ne créent pas leurs successeurs.
- La reprise restaure le graphe courant réellement enregistré.
- Les checkpoints ne doivent jamais écraser des décisions plus récentes avec un plan initial obsolète.
- CORE vérifie chaque résultat avant de décider de l'étape suivante.

## Ressources
- Une seule génération Qwen lourde à la fois.
- Le verrou Qwen ne couvre jamais toute la mission ni les handoffs, calculs, recherches ou QA.
- Les verrous d'admission mission et de ressources partagées restent distincts.
- Favoriser les services déterministes lorsqu'ils suffisent.
- Borner les tailles, temps, profondeur, tentatives, tâches, contexte et sorties.

## Sécurité et confidentialité
- Moindre privilège et permissions explicites.
- Séparer mémoire personnelle, mémoire de mission et bibliothèque documentaire.
- Pas de lecture silencieuse des historiques privés d'autres facettes.
- Pas d'accès shell, fichiers, réseau, comptes ou actions externes implicite.
- Confirmation humaine pour les actions sensibles.
- Provenance et intégrité obligatoires pour les connaissances persistées.
- Refuser en cas d'incertitude sur une permission ou une action à risque.

## Règles de développement
- Réutiliser les composants existants ; pas de CORE parallèle, pas de second orchestrateur sans justification.
- Ne pas ajouter de dépendance lourde sans bénéfice prouvé.
- Ne pas déclarer une capacité opérationnelle sur la seule présence d'une classe ou d'un écran.
- Ne jamais dire qu'un test, build ou appareil a été validé sans exécution effective.
- Les tests non exécutés doivent être étiquetés comme tels.
- Ne jamais modifier `main`, fusionner ou publier une release sans autorisation explicite.
- Respecter les limites réelles de l'appareil Android/Termux et prévoir des solutions offline.

## Priorités de reprise
1. Finaliser le contrat de décision CORE CONTINUE / ADD_TASK / COMPLETE / PAUSE / FAIL.
2. Rendre le graphe de mission et les checkpoints cohérents avec les transitions dynamiques.
3. Raccorder décision CORE → validation → persistance → admission → exécution → contrôle.
4. Garantir la reprise après interruption et empêcher les doublons.
5. Auditer les sessions des facettes et le transfert minimal de contexte.
6. Valider Qwen/llama-server et le runtime Termux sur l'Infinix.
7. Finaliser bibliothèque documentaire et capacité Kiwix/ZIM.
8. Compléter tests, builds, sécurité et validation appareil.

**Comportement attendu du développeur :** calme, précis, prudent, transparent. Avancer mollo mollo, point par point. Corriger les vrais défauts, ne rien forcer et toujours préférer une solution vérifiable à une promesse séduisante.