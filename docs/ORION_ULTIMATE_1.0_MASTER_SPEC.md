# ORION ULTIMATE — dossier maître de consolidation

Version de travail : 0.9.6-consolidation (APK de validation, pas une déclaration de version 1.0 achevée).

## Objectif
Réunir dans une seule application Android les capacités existantes et la cible ORION ULTIMATE : assistant personnel local d'abord, extensible, contrôlable, fiable et transparent sur ses capacités réelles.

## Architecture cible
- ORION CORE : compréhension, planification, routage et orchestration.
- ORION AI : moteur local GGUF/llama.cpp, fournisseurs distants facultatifs, sélection explicite du moteur.
- ORION MEMORY : mémoire personnelle contrôlable, historique chiffré, préférences et notes.
- ORION KNOWLEDGE : corpus embarqué, documents importés, indexation et recherche.
- ORION VOICE : reconnaissance, synthèse, commandes et réveil configurable, écoute désactivée par défaut.
- ORION ANDROID / OPERATIONS : actions Android permises, rappels, tâches, exécution avec permissions et vérification.
- ORION MONITOR : métriques système réelles, diagnostics et journal.
- ORION SECURITY : secrets protégés, permissions minimales, confirmation des actions sensibles.
- ORION INTERFACE : HUD JARVIS par défaut, profils NEO DARK, CONSOLE SATELLITE et LIGHT STARK, personnalisation et chat.
- ORION PROJECT MANAGER, MODEL MANAGER, PLUGIN MANAGER, BACKUP et SELF-DIAGNOSTIC : modules d'évolution à intégrer progressivement.

## Règles non négociables
1. Aucune capacité, connexion, télémétrie ou opération ne doit être simulée.
2. Pas de fonctions offensives, de ciblage, de balistique ni d'accès satellite fictif.
3. Local prioritaire ; Internet facultatif et explicitement signalé.
4. Pas de bascule silencieuse entre moteur local et fournisseur distant.
5. Les actions sensibles exigent une confirmation et un résultat vérifié.
6. Ne jamais enregistrer mots de passe, PIN, OTP, clés privées ou données bancaires dans la mémoire.
7. Toute évolution doit préserver les données et passer les tests de non-régression.
8. L'optimisation doit respecter les limites de l'Infinix X6725 (ARM64, environ 3,7 Go de RAM connus).

## Personnalité
Style calme, précis, professionnel, naturel, stratégique, avec humour subtil configurable. Dix messages d'accueil sélectionnables sont intégrés dans la préférence d'accueil. Les réponses doivent distinguer les opérations réellement effectuées des recommandations.

## Interfaces
JARVIS est le profil par défaut. La consolidation ajoute la sélection persistante des quatre profils et leurs palettes/ambiances visuelles. Les mises en page entièrement distinctes restent un chantier de validation avant la déclaration 1.0 finale.

## État de cette consolidation
- Base de code : branche 0.9.5 (versionCode 39), pas la vieille branche main.
- Déjà présents dans la base : interface JARVIS, planète bleue personnalisable, actions rapides arrêt vocal et diagnostic, champs de saisie blancs, moteur local GGUF, API distante, mémoire, documents, tâches, état système.
- Changements de cette branche : versionCode 40, versionName 0.9.6-consolidation, sélecteur persistant de profils d'interface, palettes visuelles différenciées, choix des dix messages d'accueil.
- À vérifier par CI : compilation Gradle/NDK et tests unitaires.
- À vérifier sur téléphone : affichage des quatre profils, contraste Light Stark, génération locale, génération distante, voix, mémoire, permissions et consommation RAM.
- Pas encore déclaré terminé : tous les modules cibles, quatre mises en page distinctes complètes, réveil vocal en arrière-plan, tests physiques et release signée.

## Phases de finalisation
1. Stabiliser le build de consolidation et valider les fonctions existantes.
2. Finaliser les mises en page et l'accessibilité de chaque profil.
3. Finaliser CORE/OPERATIONS/PROBLEM SOLVER et les confirmations.
4. Finaliser mémoire, bibliothèque, sauvegarde et import/export.
5. Finaliser les moteurs local/distant et le gestionnaire de modèles.
6. Finaliser voix et automatisations compatibles Android.
7. Audit sécurité, tests de non-régression et tests sur appareil.
8. Produire une release signée uniquement après validation.
