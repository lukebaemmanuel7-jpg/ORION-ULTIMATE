> **Copie de travail V4 étendue.** La V4 d'origine est conservée dans cette arborescence. Les extensions importées, leurs dépendances et leur état réel de raccordement sont suivis dans [ORION_V4_EXTENDED_STATUS.md](./ORION_V4_EXTENDED_STATUS.md). Cette copie n'est pas encore une livraison prête à installer.

# ORION-ULTIMATE (React / Web)

Assistant personnel IA francophone local-first, réécrit depuis l'application Android native vers React, TypeScript, Vite et Tailwind CSS.

## Fonctionnalités portées

- **Centre de commande & 4 thèmes d'origine** : `JARVIS`, `FUTURISTE`, `MINIMALISTE` et `PERSONNALISE`.
- **Messagerie** : historique persistant (200 messages), commandes explicites de mémorisation (`mémorise que …`, `souviens-toi que …`, etc.), dictée vocale et citations des sources HTTPS.
- **Assistant vocal** : reconnaissance et synthèse vocale en français (`fr-FR`) via Web Speech API.
- **ORION CORE & Master Agent** : pipeline conversationnel en deux étapes avec contexte borné, planification par intention (`memory`, `research`, `conversation`), détection de cycles et exécution parallèle des tâches indépendantes.
- **Mémoire structurée & Connaissances** : normalisation sans accents, recherche lexicale, détection des doublons et contradictions, import local de documents (`TXT`, `MD`, `CSV`, `JSON`, `XML`, `DOCX`, `XLSX`, `PPTX`).
- **Recherche unifiée** : recherche en direct via l'API publique Wikipédia FR avec mise en cache TTL et déduplication.
- **Intelligence & Routeur modèle** : profil matériel mesuré dans le navigateur, diagnostic du routeur et passerelle optionnelle vers un serveur local Qwen / Termux (`localhost:8080`).
- **Sauvegardes chiffrées ORIONBK1** : export et restauration `.orionbackup` via Web Crypto (`PBKDF2-SHA256`, 210 000 itérations, `AES-256-GCM` avec en-tête authentifié en AAD) et gestion des conflits.
- **Liaison Termux & Racine d'autorité** : validation du jeton Base64 URL-safe (32 octets) et workflow d'approbation de l'empreinte SHA-256.

## Démarrage

```bash
npm install
npm run dev
```

## Limites connues côté navigateur

- L'OCR local pour PDF et images (`Google ML Kit`) et le lancement direct des scripts Termux (`RUN_COMMAND`) sont spécifiques à Android natif.
- Les adaptateurs DuckDuckGo Instant Answer et Bing RSS étant bloqués par CORS côté navigateur, seule l'API publique Wikipédia FR est active directement.
- Le moteur IA local nécessite un serveur compatible OpenAI démarré sur `localhost:8080` avec CORS activé.

## Extensions locales et Android natif (preview isolé)

- Les manifestes Qwen GGUF indiquent maintenant des sources et SHA-256 à vérifier localement avant activation.
- Le manifeste embeddings Qwen3 0.6B est optionnel et désactivé par défaut. Le script Termux bin/orion-embeddings start|stop|status vérifie la taille et le SHA-256 avant de démarrer le serveur sur loopback.
- Le module android-native/ est un hôte Android WebView séparé avec navigation tactile par balayement. Il n'est pas une réécriture native complète et n'utilise pas la caméra pour reconnaître des gestes.
- Les 32 domaines principaux sont définis au niveau architectural par le brouillon maître ; leur portage runtime ne dépend pas de 32 fichiers distincts.
