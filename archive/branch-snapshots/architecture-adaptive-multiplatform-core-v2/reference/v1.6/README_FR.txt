ORION — PROTOTYPE 0.1
=====================

Ce dossier contient la première interface de ORION, conçue pour fonctionner
dans un navigateur sur ordinateur et téléphone Android.

CE QUI FONCTIONNE
- Interface responsive (ordinateur et mobile).
- Conversation de démonstration (les réponses ne viennent pas encore d'une IA).
- Lecture vocale des réponses si le navigateur la prend en charge.
- Dictée vocale si le navigateur la prend en charge et si le microphone est autorisé.
- Installation comme application web (PWA) lorsque le site est servi en HTTPS ou localhost.

CE QUI N'EST PAS ENCORE CONNECTÉ
- Aucun véritable modèle d'intelligence artificielle.
- Aucune mémoire persistante.
- Aucun contrôle de l'ordinateur, du téléphone, d'Arduino ou d'ESP32.
- Aucune recherche Internet automatique.

LANCEMENT FACILE SUR ORDINATEUR
1. Décompresse le dossier ORION.
2. Installe Python 3 si nécessaire.
3. Ouvre un terminal dans le dossier ORION.
4. Lance : python -m http.server 8000
5. Ouvre dans ton navigateur : http://localhost:8000

SUR ANDROID
Pour tester rapidement, tu peux ouvrir le dossier sur un hébergement web HTTPS.
Pour installer la PWA, ouvre le site dans Chrome puis utilise le menu
« Ajouter à l'écran d'accueil ». Le microphone dépend du navigateur et des
autorisations accordées.

PROCHAINE ÉTAPE
Connecter un véritable moteur IA via un petit serveur sécurisé. Une clé API
ne doit jamais être écrite dans app.js, index.html ou un autre fichier public.
Il faudra aussi choisir les fonctions exactes autorisées à ORION avant de lui
donner accès à des applications ou appareils.

SÉCURITÉ
Ne connecte pas de comptes sensibles et ne donne pas à ORION d'accès
administrateur ou d'accès sans confirmation. Toute action réelle devra être
limitée, visible et confirmée par l'utilisateur.
