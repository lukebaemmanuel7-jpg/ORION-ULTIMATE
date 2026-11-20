# Interface ORION — refonte 0.6.2

L'écran d'accueil a été reconstruit en interface Android native adaptative : en-tête d'état, zone centrale ORION, actions rapides et centre de contrôle. Les commandes ouvrent les écrans fonctionnels déjà présents dans l'application : assistant vocal, conversations, recherche Web, rappels, moteur GGUF, mémoire, documents, modules, diagnostic et paramètres.

Le visuel de référence est conservé dans `docs/REFERENCE_VISUELLE_INTERFACE_ORION.png`. Il sert de référence esthétique ; l'interface interactive est composée de vrais composants Android et non d'une simple image statique.

Le comportement conversationnel utilise le profil français `android-app/app/src/main/assets/ORION_PERSONA_FR.txt`, chargé par `OrionCore` pour les requêtes envoyées au modèle GGUF. Les règles de fiabilité interdisent à ORION de prétendre avoir réalisé une action non exécutée.

## Limites honnêtes
- Les actions disponibles dépendent des permissions Android, de la connexion réseau et de la présence d'un modèle GGUF compatible.
- Les boutons ne simulent pas des fonctions absentes : ils ouvrent les modules existants ou affichent leurs états réels.
- La référence graphique complète n'est pas utilisée comme image d'écran : les commandes restent redimensionnables, accessibles et interactives.
