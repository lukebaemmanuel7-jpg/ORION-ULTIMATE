# ORION — architecture cible canonique

**Nom complet :** Omniscient Responsive Information & Operations Network  
**Devise :** Comprendre. Anticiper. Analyser. Agir.  
**Identité :** majordome numérique personnel, à identité unique.

## 1. Autorité et identité
ORION est l'identité globale. ORION CORE est l'unique autorité de compréhension opérationnelle, classification, décision, routage, permission, orchestration, coordination, assemblage et validation. Android et Termux sont des adaptateurs d'exécution du même ORION, jamais des identités concurrentes.

Qwen/GGUF n'est qu'un moteur linguistique local : compréhension du langage, raisonnement linguistique, rédaction et synthèse. Qwen n'est ni ORION ni CORE.

## 2. Cycle de traitement
Pour chaque demande :
1. CORE reçoit et normalise la demande dans des limites explicites.
2. CORE identifie l'intention, le risque, les permissions, les ressources et le type de travail.
3. CORE choisit le chemin le plus simple qui suffit : règle déterministe, service, recherche autorisée, spécialiste, ou Qwen.
4. CORE transmet un contexte minimal à une seule étape active.
5. Le service ou spécialiste retourne un résultat borné et traçable.
6. CORE vérifie le résultat et décide de la suite.
7. CORE assemble et valide la réponse finale avant de la retourner via ORION.

Les tâches d'une mission sont séquentielles par défaut. Une seule inférence Qwen lourde à la fois. Pas de fan-out ni de générations parallèles inutiles.

## 3. Décision CORE et boucle de mission
Après chaque résultat, CORE doit choisir explicitement l'une des issues :
- **CONTINUE** : exécuter une tâche déjà autorisée et encore en attente ;
- **ADD_TASK** : valider un nouvel agent enregistré, une instruction bornée, un ID unique, des dépendances valides et les limites, puis persister la décision et la tâche avant toute exécution ;
- **COMPLETE** : terminer seulement lorsque les critères de mission et les contrôles sont satisfaits ;
- **PAUSE / FAIL** : suspendre ou arrêter avec état et raison explicites.

Le journal durable est la source de vérité. Le graphe courant, les décisions, les résultats, les états et les checkpoints doivent évoluer ensemble. Une écriture obsolète ne doit jamais écraser une transition plus récente. Une reprise doit restaurer le graphe réellement persisté, sans le comparer abusivement au seul plan initial.

Le CORE doit rester déterministe en priorité. Qwen peut proposer une interprétation ou une étape si une ambiguïté linguistique l'exige ; CORE vérifie, autorise et persiste. Aucun spécialiste ne crée ni ne lance son propre successeur.

## 4. Facettes d'ORION
- **ATHENA** — analyse, stratégie, réflexion et structuration.
- **SESHAT** — connaissances, documentation, recherche, curation et bibliothèque.
- **HARMONIA** — communication, coordination, médiation et synthèse.
- **THOTH** — mathématiques, physique, chimie, électronique et sciences, avec services déterministes lorsque possibles.

Ce sont des facettes de la même identité. Chaque facette dispose d'un périmètre, d'un style et d'un contexte de session distincts. Une facette ne lit pas l'historique privé d'une autre. Le CORE contrôle les transferts et ne transmet que les éléments strictement nécessaires.

## 5. Services spécialisés
Les services réalisent les opérations dans leur domaine sous les permissions du CORE :
- calculs et conversions déterministes ;
- mémoire personnelle, mémoire de mission et connaissances documentaires ;
- planification, tâches, rappels et sessions ;
- recherche Web, provenance et vérification des sources ;
- import, analyse, OCR, indexation et récupération documentaire ;
- système, fichiers et synchronisation ;
- sécurité, chiffrement, permissions et audit.

Un service n'est pas une autorité d'orchestration. Plusieurs facettes peuvent utiliser un même service ; une facette peut utiliser plusieurs services.

## 6. Ressources et concurrence
- Verrou Qwen acquis uniquement pendant une génération locale.
- Verrou d'admission des missions séparé du verrou Qwen.
- Verrous de données propres aux ressources réellement partagées.
- Aucun verrou Qwen conservé pendant handoff, recherche, calcul, QA ou persistance.
- Une mission reste séquentielle ; les opérations déterministes indépendantes peuvent progresser sans bloquer inutilement Qwen.
- Limites explicites de taille, durée, profondeur, tentatives, mémoire, nombre de tâches et transferts.

## 7. Mémoire et bibliothèque
Trois domaines ne doivent pas être confondus :
- mémoire personnelle privée ;
- contexte et checkpoints de mission ;
- bibliothèque documentaire et connaissances partageables.

Chaque élément durable doit avoir provenance, droits d'accès, intégrité et politique de rétention. Les conversations ne deviennent pas automatiquement des connaissances partagées.

## 8. Kiwix / ZIM
Kiwix sert de source/catalogue facultatif. ORION doit :
1. découvrir les archives disponibles via catalogue/OPDS ;
2. présenter langue, description, taille et date lorsque connue ;
3. demander confirmation avant téléchargement volumineux ;
4. télécharger directement les fichiers ZIM sur le stockage autorisé, avec reprise ;
5. vérifier taille et intégrité ;
6. classer et indexer dans la bibliothèque documentaire ;
7. consulter et rechercher hors ligne avec un moteur ZIM compatible (par exemple libzim).

L'application Kiwix n'est pas une dépendance obligatoire pour exploiter les archives. CORE gouverne ; Seshat organise ; les services documentaires exécutent.

## 9. Sécurité
Moindre privilège, permissions explicites, chiffrement, intégrité, journal d'audit, limites strictes et confirmation humaine pour les actions sensibles. Aucun accès implicite au shell, réseau, fichiers privés, comptes ou opérations externes. En cas d'incertitude, refus ou demande de confirmation.

## 10. Validation
CORE contrôle les faits, sources, calculs, cohérence, contradictions, incertitude, permissions, confidentialité et sécurité. Les spécialistes ne publient pas seuls la réponse finale.

## 11. Règle de vérité
Toujours distinguer :
- conçu ;
- présent dans le code ;
- raccordé ;
- testé avec succès ;
- validé sur l'appareil cible.

La stabilité, la fiabilité, la sobriété des ressources et la vérité priment sur la vitesse et les promesses.