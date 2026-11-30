# ORION — Intelligence conversationnelle avancée (Point 7)

## Objectif et périmètre

Le point 7 ajoute une couche conversationnelle déterministe, locale et partagée Kotlin/JVM + Termux Python. Elle analyse les demandes, choisit une tâche modèle, conserve un contexte de session borné, résout certains suivis, demande les précisions manquantes et empêche le moteur conversationnel de prétendre avoir exécuté des actions.

Cette couche est un routeur/gestionnaire de dialogue, pas un modèle de langage et ne prétend pas comprendre parfaitement le langage naturel.

## 1. Compréhension et classification

Intentions reconnues :
- salutations, identité, aide, heure/date, état;
- rappel de mémoire personnelle, mémorisation explicite et suppression;
- recherche documentaire et recherche Web;
- traduction, résumé, code, raisonnement, explication;
- comparaison, planification, suivi de conversation et demande d'action.

L'analyse retourne :
- texte brut et forme normalisée (accents, ponctuation, espaces);
- intention, tâche modèle, langue probable et score de confiance;
- entités bornées : citation, cible, langue cible, sujet, quantité et expression temporelle;
- niveau de risque;
- question de clarification éventuelle;
- résolution d'un suivi uniquement si un contexte précédent existe.

Les décisions de routage sont conservatrices : les demandes inconnues ou ambiguës ne sont pas présentées comme comprises.

## 2. Distinction essentielle : connaissance générale vs mémoire personnelle

- « Que sais-tu de la télécommunication ? » et « Quelle information possèdes-tu sur la 5G ? » sont des questions de connaissance générale.
- « Que sais-tu de moi ? », « retrouve dans ma mémoire » et « montre mes souvenirs » sont des demandes de rappel personnel.
- Les questions générales ne déclenchent jamais une écriture de mémoire personnelle.
- Les formulations de mémorisation explicite restent soumises au contrôle de mémoire personnelle existant.

Le prompt n'injecte pas le résumé de l'ancien magasin de souvenirs si le réglage de mémoire personnelle est désactivé. Les souvenirs universels PERSONAL sont eux aussi exclus dans cet état.

## 3. Dialogue et clarifications

- Historique de session en mémoire vive, plafonné à 12 tours par défaut.
- Longueur maximale de chaque tour et du contexte strictement bornée.
- Suivis tels que « pourquoi ? », « continue » ou « développe » reliés à la demande précédente seulement lorsqu'elle existe.
- Clarification à une question à la fois.
- Réponse à une clarification recomposée avec la demande originale.
- Annulation d'une demande en attente par « annule » / « cancel ».
- Aucun fait personnel durable n'est créé par la simple présence d'un tour de conversation.

Le contexte de dialogue est temporaire et n'est pas confondu avec le dépôt universel de mémoire.

## 4. Routage des modèles

Le routeur historique `ModelTaskRouter` devient une façade vers l'analyseur partagé :
- TRANSLATION pour traduction;
- SUMMARIZATION pour résumé;
- CODING pour programmation;
- REASONING pour raisonnement, comparaison et planification;
- GENERAL_CHAT pour le reste.

Le catalogue et le broker existants continuent de décider si un modèle installé, vérifié et compatible peut être chargé. L'analyse d'intention n'autorise pas le téléchargement ni le chargement arbitraire d'un modèle.

## 5. Prompts et fiabilité

Le constructeur de prompt :
- borne la persona, le contexte, les souvenirs, les documents et la demande;
- sépare les extraits récupérés dans des blocs de données non fiables;
- neutralise les marqueurs de bloc injectés dans les données et les caractères de contrôle;
- rappelle au modèle de ne pas inventer de faits, sources, souvenirs ou actions;
- lui demande de répondre dans la langue détectée et de poser une seule question utile lorsque nécessaire.

Ces séparateurs réduisent les confusions mais ne constituent pas une défense cryptographique contre toutes les injections de prompt. Le modèle peut encore produire des erreurs; les outils et permissions restent les véritables frontières de sécurité.

## 6. Actions et confirmations

Les actions externes (envoi, publication, appel, achat, transfert) et suppressions destructives sont identifiées comme risquées. Le chemin conversationnel actuel n'a pas d'exécuteur d'actions branché : il indique clairement qu'aucune action n'a été effectuée. Une confirmation textuelle seule ne déclenche jamais une action.

Les actions réelles nécessiteront un exécuteur distinct, des permissions minimales, une confirmation contextualisée, une validation des paramètres et une preuve de résultat.

## 7. Intégration

### Android
- `OrionCore.respond()` utilise désormais `ConversationUnderstanding`, `ConversationSession`, `ConversationClarificationPolicy` et `ConversationPromptBuilder`.
- Les tâches sont routées via `ConversationAnalysis.modelTask`.
- Le contexte de session et les clarifications sont partagés entre le chemin texte et le chemin vocal qui appelle le même CORE.
- Les commandes de mémoire restent déterministes et conservent leurs confirmations natives.
- Le résumé des souvenirs personnels n'est injecté que lorsque le réglage correspondant est activé.

### Termux
- `termux-runtime/orion_conversation.py` fournit la même famille de décisions, un état de dialogue borné, les clarifications, l'annulation, le prompt borné et un orchestrateur qui ne réalise aucune action externe.
- Le module est opt-in. Il n'a pas été branché au `brain.py` historique ni à une API LLM active afin de préserver les sources de référence et d'éviter de casser le runtime existant.
- L'intégration opérationnelle au serveur Termux appartient à la finalisation du point 13.

## 8. Tests source ajoutés

- Kotlin/JVM : intentions FR/EN, normalisation, suivis, risque et confirmation, demandes incomplètes, routage de tâche, session bornée, séparateurs de prompt, distinction mémoire personnelle/connaissance générale.
- Python : équivalents Termux, clarification multi-tour, annulation, blocage des actions externes et prompts bornés.
- Tests **ADDED / NOT RUN** tant que le runner CI ne démarre pas.

## 9. Limites connues

- Classification fondée sur des règles et expressions, non sur une compréhension sémantique complète.
- Détection de langue indicative; pas de détection linguistique statistique.
- Extraction d'entités volontairement simple; dates et quantités nécessitent un parseur spécialisé pour les cas ambigus.
- Pas de mémoire sémantique vectorielle, de résumé automatique multi-session ni de graphe conversationnel durable.
- Pas de vérification factuelle automatique des réponses générées.
- Pas d'exécution d'actions système, d'appels, d'envois, d'achats ou de publications.
- Les capacités réelles restent dépendantes du modèle GGUF chargé et de ses limites matérielles.

## 10. Validation

Aucune compilation Gradle, aucun test JUnit, aucune instrumentation Android, aucun pytest et aucun test sur Infinix n'ont été exécutés pour cette extension. Le dernier historique CI du dépôt indique que les jobs échouent avant le démarrage des étapes (`steps: null`). Statut : source ajoutée et revue statique partielle; **BUILD NOT RUN / TESTS NOT RUN / DEVICE NOT TESTED**.


## Revue statique complémentaire — 29/11/2026
- Les questions « Que sais-tu de la télécommunication ? » et « Quelle information possèdes-tu sur la 5G ? » sont explicitement distinguées du rappel « Que sais-tu de moi ? »; seules les formulations personnelles ciblent la mémoire personnelle.
- Le résumé de l'ancien magasin de souvenirs n'est plus injecté dans le prompt lorsque le réglage de mémoire personnelle est désactivé.
- Le chemin Android applique désormais une politique centralisée : clarification des demandes incomplètes; aucune action externe/destructive n'est exécutée sans exécuteur autorisé. Comme aucun exécuteur n'est branché à ce chemin, ORION dit explicitement qu'aucune action n'a été réalisée.
- Les demandes de précision sont conservées temporairement dans une session bornée; la réponse à la clarification est recombinée avec la demande initiale. « Annule » efface la clarification en attente.
- Le constructeur de prompt distingue la demande utilisateur (tâche à traiter dans les limites des règles) des extraits récupérés non fiables (conversation, mémoire, documents). Les délimiteurs ne sont pas une garantie absolue contre les injections.
- Tests ajoutés pour cette extension : 17 tests Kotlin/JVM + 19 tests Python (comptage source; tous NOT RUN). Tous ADDED / NOT RUN.


## Correctifs de clôture du point 7 — 29/11/2026

- **Expiration des clarifications** : une demande de précision en attente expire après 10 minutes par défaut (configurable dans une plage bornée de 30 secondes à 1 heure). Une réponse tardive ne peut donc pas être absorbée par une ancienne question.
- **Suppression mémoire fail-closed** : les demandes « oublie… » / « supprime de ma mémoire… » sont classées destructives. Le chemin conversationnel Android et le moteur natif ne suppriment plus directement un souvenir à partir d'une simple phrase; l'utilisateur doit passer par l'écran Mémoire et sa confirmation explicite. Les demandes de suppression globale conservent également le parcours de confirmation existant.
- **Tests source supplémentaires** : expiration de clarification et classification destructive des suppressions ciblées. Ces tests sont **ADDED / NOT RUN**.
- **Limite assumée** : le point 7 ne branche pas encore l'orchestrateur Termux au serveur historique brain.py; cette intégration appartient au point 13. Aucun exécuteur d'action externe n'est ajouté.


## Compléments de clôture — 29/11/2026

- Le rappel de mémoire personnelle n'est plus déclenché par toute occurrence de « ma mémoire » ou « mes souvenirs » : seules des formulations explicites de rappel personnel sont routées vers ce domaine.
- « Oublie de me prévenir… » n'est plus confondu avec « Oublie mon ancien souvenir… ». Le moteur Android et le routeur partagé appliquent la même distinction.
- Les suivis anglais courts (« Why? ») sont classés avant les requêtes générales de raisonnement et réutilisent le contexte de la question et de la réponse précédentes.
- La détection FR/EN compare des mots entiers au lieu de sous-chaînes, réduisant les faux positifs comme « the » détecté dans « other ».
- Termux applique maintenant aussi une expiration des clarifications (10 minutes par défaut, limites de 30 secondes à 1 heure) et conserve le contexte de la réponse précédente pour les suivis.
- Une traduction sans langue cible demande la langue; une traduction sans texte demande le texte. Les deux cas sont distincts.
- Les tests source ont été étendus. Leur présence ne signifie pas qu'ils ont été exécutés : **Kotlin/JUnit NOT RUN, Python NOT RUN, Gradle BUILD NOT RUN, appareil NOT TESTED**.


### Audit de clôture supplémentaire — routage réel des alias mémoire
- Les alias « montre mes souvenirs », « que te rappelles-tu de moi », « what do you know about me », « what do you remember about me » et « show my memories » sont maintenant cohérents entre classification Android, routage CORE et moteur natif de rappel.
- Les formulations de langage courant « oublie de me prévenir… » ne passent plus dans le chemin de suppression personnelle.
- Les tests source Kotlin sont maintenant 15 et les tests Python 17. Aucun test n'a été exécuté.
- Le workflow #377 (46272298228) associé au HEAD d6382d7d8ce895c43fa8db4e88bafe66d79d3753 a échoué avant le démarrage du job : steps=null; les logs retournent BlobNotFound. Le code n'a donc été ni compilé ni testé par ce run.


### Dernière extension des tests — alias mémoire (29/11/2026)
- Tests ajoutés pour les formulations FR/EN de rappel explicite dans les deux analyseurs.
- Inventaire source : **16 tests Kotlin/JVM + 18 tests Python**. Ils restent **ADDED / NOT RUN**.


### Comptage final actualisé des tests source — 29/11/2026
- Kotlin/JVM : 17 méthodes de test dédiées au point 7.
- Termux Python : 19 méthodes de test dédiées au point 7.
- Les deux suites restent **NOT RUN** faute d'exécution CI disponible; ces nombres désignent uniquement les tests présents dans les sources.


### Validation finale du Point 7 — HEAD de code deea2adf2289dbf6ee7850b43ab1bf75c400e327
- Inventaire vérifié dans les fichiers : **17 tests Kotlin/JVM + 19 tests Python**.
- Les corrections de classification, mémoire, suivi, traduction et TTL sont présentes dans la branche.
- Workflow CI #400 (run 46272758735), job 141377121361 : échec avant démarrage des étapes, avec steps=null. Aucun code n'a été compilé ni testé; ce n'est pas un échec de test.
- Compilation Gradle/JVM, JUnit, pytest, instrumentation Android et tests Infinix : **NOT RUN / NOT TESTED**.
- Le Point 7 est considéré **développé au niveau source**. L'intégration Termux au brain.py historique reste volontairement dans le Point 13; les exécuteurs d'actions et la mémoire persistante multi-session relèvent des points 6 et 11. Le Point 8 prend en charge recherche Web et acquisition de connaissances.


## Correctifs supplémentaires de sûreté — 29/11/2026

- Une clarification en attente expire après 10 minutes (configurable, bornée entre 30 secondes et une heure); une réponse tardive ne peut plus être associée à une ancienne demande.
- Une suppression ciblée exige maintenant une confirmation unique exacte (« CONFIRMER LA SUPPRESSION »), valable deux minutes. Toute autre demande ou annulation invalide l'autorisation; le CORE ne supprime rien avant cette confirmation.
- Après confirmation, la suppression ciblée est appliquée au magasin local historique et aux enregistrements PERSONAL universels correspondants. Limite résiduelle : le bouton de suppression globale de l'écran Mémoire purge encore uniquement le magasin historique; l'effacement global du domaine PERSONAL universel reste à finaliser dans l'intégration des dépôts (point 14).
- Les formulations ordinaires comme « oublie de me prévenir » ne sont pas classées comme une suppression mémoire.
- Tests de confirmation à usage unique et expiration ajoutés; tous ADDED / NOT RUN.


## Clôture des lacunes antérieures au point 8 — 29/11/2026

Le bouton de suppression globale du panneau Mémoire passe maintenant par `OrionCore.clearAllPersonalMemoryAfterConfirmation()`, qui supprime le domaine PERSONAL du dépôt universel en plus du magasin historique. Le dépôt universel expose une suppression de domaine explicite; les autres partitions sont conservées. Les implémentations Android chiffrée, portable fichier et mémoire de test sont couvertes par des tests source d'isolation. Tous ADDED / NOT RUN.

La suppression ciblée reste protégée par confirmation à usage unique. La suppression globale depuis l'écran Mémoire reste protégée par le dialogue existant. Les limites de l'analyse heuristique et l'absence d'exécuteur d'actions externes restent intentionnelles.
