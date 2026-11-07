# ORION ULTIMATE — Vision produit 0.7.1

## Direction visuelle
- Interface par défaut : centre de commandement Jarvis (référence visuelle 2).
- Interface alternative : réacteur holographique et androïde ORION (référence visuelle 1).
- Les deux interfaces doivent rester accessibles depuis un sélecteur persistant.
- Les cartes et indicateurs doivent refléter des données réellement disponibles. Ne jamais afficher une capacité simulée comme active.

## Intelligence
ORION doit comprendre le langage naturel, l'intention et le contexte, et pas seulement une liste de commandes fixes. Il doit pouvoir clarifier une demande ambiguë, la décomposer en étapes, planifier, choisir des outils réellement connectés, vérifier leurs résultats et expliquer les limites.
La mémoire locale doit être contrôlable par l'utilisateur. L'IA locale (llama.cpp + GGUF) est la cible prioritaire hors ligne. Les services distants sont des compléments facultatifs et configurés explicitement.

## Agent et automatisation
Architecture cible : planificateur, gestionnaire de contexte/mémoire, registre de capacités, exécuteurs d'outils, vérification des résultats et journal d'activité. Les tâches longues doivent être visibles, annulables et reprendre de façon contrôlée.
Le modèle IA ne doit jamais prétendre avoir effectué une action sans confirmation provenant de l'outil concerné.

## Contrôle Android
Le pilotage d'applications doit passer par des API Android, intents, connecteurs dédiés et, si nécessaire, un service d'accessibilité activé volontairement par l'utilisateur. Chaque connecteur doit déclarer ses permissions et son périmètre.
Les actions sensibles (messages, publication, suppression, achats, accès à des données privées, opérations irréversibles) nécessitent une confirmation explicite. Pas de surveillance secrète, de contournement de sécurité ni d'accès sans autorisation.

## État d'intégration à ne pas masquer
La couche d'interface et le prompt de compréhension améliorée ne suffisent pas à fournir un agent autonome complet. Le moteur local GGUF, l'appel d'outils structuré, les connecteurs d'applications Android et la vérification des actions doivent être intégrés et testés séparément avant d'être présentés comme opérationnels.
