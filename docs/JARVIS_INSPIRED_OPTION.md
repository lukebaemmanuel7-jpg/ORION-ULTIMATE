# Option indépendante — assistant mobile inspiré de JARVIS

Statut : OPTION NON VALIDÉE. Ce document ne change pas le nom, l'identité ou le comportement de l'application ORION actuelle.

## Intention
Préparer une seconde direction produit : un assistant mobile original évoquant l'expérience futuriste de JARVIS dans les films Iron Man, sans copier à l'identique les éléments protégés de Marvel/Disney (assets, voix, logos, scènes, textes, fichiers ou code fictifs).

Le choix final entre conserver ORION, le faire évoluer ou lancer une application distincte reste à l'utilisateur.

## Direction visuelle
- Écran plein format, sans barre d'action Android classique.
- Noyau central circulaire animé, inspiré d'un réacteur holographique, avec animations légères adaptées au téléphone.
- Anneaux concentriques, grille HUD, lignes de balayage et panneaux translucides.
- Palette sombre, cyan/bleu froid, accents ambre pour les alertes.
- Panneaux contextuels qui apparaissent selon le module actif.
- Écran de conversation intégré au tableau de bord.
- Mode économie de ressources avec animations réduites.

## Expérience d'assistant
- Interaction texte et voix, avec activation vocale seulement après consentement et permission Android.
- Réponses vocales configurables, bouton micro visible et état d'écoute explicite.
- États lisibles : veille, écoute, compréhension, exécution, réponse, erreur.
- Historique consultable et mémoire personnelle opt-in, chiffrée localement.
- Recherche web lorsque le réseau est disponible.
- Moteur local GGUF pour les tâches hors connexion compatibles.
- Moteur distant optionnel pour les demandes plus complexes.
- Routage des tâches vers des modules dédiés, avec confirmation avant les actions sensibles.

## Modules envisagés
1. Centre de commande et état du téléphone.
2. Conversation et raisonnement IA.
3. Recherche et synthèse de documents.
4. Applications et réglages Android autorisés.
5. Mémoire personnelle contrôlée par l'utilisateur.
6. Voix et préférences audio.
7. Automatisations locales limitées aux API Android autorisées.
8. Connexions externes avec permissions explicites.
9. Diagnostic et sécurité : état des permissions, réseau, stockage et erreurs moteur.

## Architecture Android proposée
- Kotlin pour l'application et l'orchestration.
- UI native personnalisée (Canvas/Custom Views ou Compose si le projet migre proprement).
- Couche AssistantOrchestrator indépendante de l'interface.
- Contrats de modules via interfaces Kotlin, pour éviter de lier le tableau de bord au moteur IA.
- LocalModelEngine pour llama.cpp/JNI et RemoteModelEngine pour les services connectés.
- TaskRouter avec liste blanche d'actions Android et confirmations.
- MemoryRepository chiffré, désactivé par défaut.
- VoiceController avec états visibles et permissions explicites.
- SystemInfoRepository utilisant uniquement les API Android accessibles.
- Tests unitaires sur le routage, la mémoire et les erreurs moteur.

## Limites réelles à afficher honnêtement
- Un téléphone ne peut pas reproduire toutes les capacités fictives de JARVIS.
- Les fonctions locales dépendent du modèle, de la RAM, du stockage et de la version Android.
- Les fonctions web et les services distants nécessitent une connexion et peuvent avoir un coût.
- Android limite les opérations en arrière-plan, l'accès aux autres applications et l'écoute permanente.
- Les opérations sur d'autres appareils nécessitent des connexions et permissions dédiées.

## Plan de migration si l'option est approuvée
1. Créer une branche de travail dédiée et préserver la branche ORION existante.
2. Stabiliser le moteur GGUF et les services partagés.
3. Créer un nouveau shell d'interface et un écran de démonstration.
4. Brancher progressivement les modules réels, sans boutons fictifs.
5. Ajouter tests, accessibilité, consommation RAM et mode économie.
6. Générer un APK de test séparé, sans écraser l'APK ORION existante.
7. Comparer les deux versions sur le téléphone.
8. Ne changer l'identité ou le nom de l'application qu'après validation explicite.

## Décision requise avant toute substitution
L'utilisateur doit confirmer séparément :
- garder ORION comme nom ou créer une application distincte ;
- conserver l'option JARVIS comme simple interface ou remplacer aussi l'identité de l'assistant ;
- autoriser ou non la migration de l'application principale.

Aucune substitution automatique, suppression de fonctionnalités ou modification de la branche principale n'est autorisée par cette proposition.
