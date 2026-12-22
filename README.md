# ORION-ULTIMATE — client React / TypeScript

**ORION** (« Omniscient Responsive Information & Operations Network ») est l'assistant personnel francophone. Son identité et son autorité d'orchestration appartiennent au **CORE** ; Qwen est un moteur linguistique optionnel, jamais l'identité d'ORION.

Cette branche contient le client Web React/Vite et ses contrats d'intégration. Elle ne remplace pas le runtime Android/Termux : les capacités natives ou externes restent conditionnées par leurs adaptateurs, permissions, ressources et services.

## Architecture et intégration

- **CORE unique** : routage des demandes, autorisation, ordonnancement, audit et validation des résultats.
- **32 domaines principaux** : gestionnaires enregistrés et emplacements d'exécution isolés ; la couverture réelle des adaptateurs obligatoires est exposée dans Modules.
- **10 domaines spécialisés** : activation à la demande, avec retour à l'état inactif selon leur cycle de vie.
- **12 groupes transversaux**, **six espaces mémoire** et contrats de connexion : exposés dans les vues d'architecture. Leur présence ne prouve pas que toutes les fonctions externes sont disponibles.
- **Interfaces React** : 15 routes déclarées et accessibles depuis la vue Modules. Leur déclaration ne vaut pas validation fonctionnelle de chaque écran.
- **Qwen / Termux** : passerelle locale facultative ; l'accessibilité HTTP ne suffit pas à déclarer une génération réussie. Le serveur de modèle reste géré à l'extérieur du client Web.

## Capacités raccordées et limites

- **Documents (domaine 15)** : import piloté par CORE ; PDF.js pour les PDF, Tesseract.js local pour les images et pages PDF numérisées, extraction Office et texte. Limites documentées dans \`docs/architecture/ORION_DOMAIN_RUNTIME_ADAPTERS.md\`. Les ressources OCR doivent être installées.
- **Vision (domaine 07)** : détection d'objets sur une image fournie avec MediaPipe Tasks Vision et modèle local. Ce n'est pas une compréhension générale de scène ; modèle et ressources WASM requis.
- **Médias (domaine 22)** : SVG, tonalité WAV synthétique et carton vidéo WebM local. Pas encore un studio audio/vidéo complet, de la musique, de la narration ou du montage multi-scènes.
- **Domotique (domaine 27)** : lecture seule des états Home Assistant après configuration d'une instance, d'une URL et d'un jeton ; aucune commande d'appareil.
- **Mobilité (domaine 26)** : voiture, marche et vélo via les fournisseurs documentés. Les transports collectifs ne sont pas activés faute de données actuelles et de licence/couverture vérifiées.
- **Sauvegardes** : archives ORIONBK1 chiffrées, restauration explicite et politiques de conflit. Un auto-test isolé utilise des données fictives.

## Démarrage

Prérequis : Node.js compatible avec Vite 5 et npm.

\`\`\`bash
npm install
npm run dev
\`\`\`

Pour les vérifications de développement :

\`\`\`bash
npm run lint
npm test
npm run build
\`\`\`

Ces commandes sont les contrôles prévus ; leur présence dans le dépôt ne signifie pas qu'elles ont été exécutées ni qu'elles réussissent sur chaque appareil.

## Préparer les ressources locales

Depuis la racine du projet, installer les dépendances npm puis récupérer les ressources de vision via le script du dépôt :

\`\`\`bash
bash scripts/download-orion-vision-model.sh
\`\`\`

Vérifier les langues OCR et les ressources Tesseract attendues par le client. Ne pas considérer la vision ou l'OCR opérationnels tant que les fichiers locaux et leur chargement n'ont pas été vérifiés sur l'appareil cible.

## Limites et critères de validation

Le client navigateur ne peut pas, à lui seul, démarrer ou arrêter les services Termux, valider un appareil Android réel, garantir l'accès à une caméra ou à un microphone, ni fournir des données de transport collectif absentes. Les autorisations média restent explicites et les fonctions de lecture seule ne doivent pas être confondues avec des commandes exécutées.

Avant toute qualification « prêt pour les tests externes », consulter \`docs/testing/AI_STUDIO_READINESS.md\` et exécuter la matrice de validation sur l'environnement cible. Aucune validation n'est réputée réussie sur la seule base d'un gestionnaire enregistré, d'un bouton visible ou d'un endpoint accessible.
