# ORION — initiatives et suggestions pertinentes

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Réalisation

Le pipeline d'intelligence locale identifie maintenant les demandes où une prochaine étape peut être utile : planification, analyse et comparaison.

- Ajout du signal `suggestionOpportunity` à l'analyse structurée d'une demande.
- Le signal n'est pas activé pour les salutations, les questions factuelles directes ou les commandes d'action.
- Les formulations explicites telles que « sans suggestion », « pas de suggestion », « réponds uniquement » et « juste la réponse » désactivent cette initiative.
- Le signal est transmis au modèle par les instructions communes du CORE : au maximum une prochaine étape, concrète et pertinente, sans action automatique ni présomption d'autorisation.
- Trois tests unitaires ont été ajoutés : sélection par intention, respect de la consigne de ne pas suggérer, et transmission de la politique au gateway.

## Matrice de capacités

La sous-capacité Phase 2 n°13 « Initiatives et suggestions pertinentes » passe de `AUDIT_REQUIRED` à `PARTIAL`. Ce statut signifie qu'un mécanisme déterministe et un raccordement CORE existent. Il ne signifie pas que la qualité des suggestions est validée de bout en bout.

## Limites et validation

- Les tests JUnit sont ajoutés mais n'ont pas été exécutés dans l'environnement actuel.
- Aucune compilation APK, exécution CI ou validation sur Infinix X6725 n'est revendiquée.
- La pertinence sémantique finale dépend du modèle connecté ; le pipeline local ne produit pas lui-même une suggestion intelligente.
- Les gateways doivent consommer les instructions communes pour que le comportement soit effectif. Leur couverture reste à vérifier.
- Aucune action externe n'est déclenchée par ce mécanisme.

## Seuil de validation

Exécuter les tests, vérifier chaque gateway local/Termux/distant, puis valider sur Android. Le statut ne pourra être relevé qu'après ces preuves.
