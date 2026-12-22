# ORION — Politique de raisonnement sobre

La politique est intégrée à `orion_conversation.py`, qui analyse déjà les demandes et construit les prompts. Aucun gestionnaire de budget indépendant n'est nécessaire.

- Répondre brièvement aux demandes simples.
- Approfondir uniquement lorsque la demande l'exige.
- Préserver intégralement la demande actuelle.
- Limiter l'historique et les souvenirs au strict utile.
- Distinguer faits, suppositions et limites.
- Ne jamais modifier les données mémoire pour produire une réponse.
- La recherche Web reste soumise aux autorisations existantes.

Les plafonds initiaux (3000/4200/4800 caractères de prompt) sont à mesurer sur l'appareil et ne garantissent pas la fiabilité factuelle du modèle.
