# ORION — récurrences et vérification indépendante des affirmations

Date : 2026-12-02  
Branche : integration/orion-foundation-capabilities-20261202

## Réalisations ajoutées

### Automatisations récurrentes et conditionnelles — couche CORE
- Récurrences déterministes en minutes, heures, jours et semaines.
- Calcul d'occurrence et d'occurrence suivante avec protection contre les dépassements arithmétiques.
- Date de fin facultative.
- Conditions déclaratives : égalité, différence, présence, inclusion textuelle et comparaison numérique.
- Toutes les conditions doivent être vraies ; une donnée manquante échoue de manière fermée.
- Les règles désactivées ne s'exécutent jamais.
- Tests unitaires écrits pour échéances, bornes, overflow, conditions, données manquantes et désactivation.

Limite : cette couche est un moteur de politique pur. Elle n'est pas encore raccordée à AlarmManager/WorkManager, aux capteurs Android, ni à un ordonnanceur PC/Termux. Les tâches récurrentes ne sont donc pas encore exécutées automatiquement sur appareil.

### Vérification sémantique indépendante — pipeline CORE
- Revue séparée de chaque affirmation extraite.
- Récupération de sources via un port explicite, limité à 8 sources par affirmation.
- Le moteur refuse les citations absentes du texte source, les sources d'origine et les jugements ambigus.
- Le jugement sémantique est un port séparé ; le modèle ne peut pas transformer sa propre réponse en preuve.
- Les groupes éditoriaux syndiqués ne sont pas comptés comme indépendants.
- Moins de deux groupes indépendants conduit à INSUFFICIENT.
- Tests écrits pour les affirmations multiples, la syndication, les citations fabriquées et les résultats ambigus.

Limites : aucun fournisseur réseau de recherche indépendante ni juge sémantique réel n'est encore branché dans l'application. Ce pipeline fournit le contrat contrôlé et testable, pas une vérification Web opérationnelle de bout en bout.

## État des autres domaines
- Synchronisation : le dépôt contient un handler Python de réception qui vérifie les messages, les met en boîte AEAD et accuse réception ; le transport complet Android–Termux–PC et l'échange de clés utilisable sur les trois plateformes restent à terminer. Aucun flux bidirectionnel complet n'est revendiqué.
- Vision : l'application possède OCR PDF/image et étiquetage ML Kit. L'analyse visuelle conversationnelle multimodale n'est pas démontrée.
- 64 capacités : le catalogue de 50 + 14 reste une matrice de traçabilité. Aucun statut ne doit être élevé sans tests individuels et raccordement vérifié.
- Permissions : microphone/caméra/réseau sont vérifiés par adaptateur ; fichiers SAF, actions appareil et comptes externes restent refusés par défaut. Audit Android complet encore requis.
- Interface : aucun test fonctionnel sur Android 15 / Infinix X6725 n'a été exécuté.

## Validation
Les tests ci-dessus sont ajoutés au dépôt mais n'ont pas été exécutés ici. Aucun build Gradle, APK, test instrumenté ni essai sur appareil n'est déclaré. Le workflow CI n'a pas encore fourni de résultat vérifiable pour cette révision.
