# ORION — contrôle des appareils liés

ORION adopte un modèle d'accès explicite, appareil par appareil. Il ne reçoit pas un « accès complet » universel : Android, Windows, Linux et les microcontrôleurs imposent des permissions et des limites différentes.

## Android
- L'utilisateur démarre le service vocal depuis l'application et accorde le microphone et les notifications.
- Les réglages système peuvent être ouverts depuis ORION ; les opérations sensibles restent confirmées par l'utilisateur.
- Les futures fonctions (fichiers, caméra, localisation, Bluetooth, contacts, etc.) devront demander uniquement la permission correspondante au moment utile.
- ORION ne contourne pas le verrouillage, les protections Android, les permissions d'autres applications ni les contrôles de sécurité.

## Appareils externes
- Chaque appareil doit être appairé/enregistré explicitement et authentifié.
- Les commandes doivent être limitées à une liste de capacités autorisées, journalisées et révocables.
- Les actions destructrices, achats, suppression de données, changements de sécurité ou mises à jour de firmware exigent une confirmation explicite.
- Aucun accès furtif, prise de contrôle d'un appareil tiers ou contournement d'autorisation n'est prévu.

## Commandes vocales
- Réveil : « ORION, réveille-toi ».
- Veille : « ORION veille », « ORION endors-toi » ou « ORION mets-toi en veille ».
- Arrêt complet : bouton Arrêter dans l'application ou dans la notification persistante.

La disponibilité du réveil écran éteint dépend des versions Android, du moteur de reconnaissance hors ligne et des règles du fabricant. Le service vocal doit être démarré volontairement, reste visible par une notification et peut être interrompu par Android. Il n'est pas garanti après redémarrage ou arrêt forcé.

## Interfaces
L'application propose plusieurs thèmes sélectionnables localement : JARVIS holographique, minimaliste, cyberpunk, clair et terminal technique. Ces thèmes sont des bases d'interface, pas des copies exactes d'un produit tiers. La personnalisation plus poussée (widgets, couleurs, disposition, animations et éditeur de profils) reste une évolution à réaliser.
