# Phase 8 — Dossier de mise en service ORION-ULTIMATE (Web / React)

## 1. Audit de cohérence des modules (UI ↔ code réel)

| Écran / Module | Contrôles affichés | État de connexion réel |
| --- | --- | --- |
| **Centre de commande** | Emblème vocal, 7 cartes navigation, fenêtre runtime | Connecté (`useOrionVoice`, `setPage`, `inspectLocalRuntime`) |
| **Messagerie** | Saisie, dictée micro, envoi, capture `mémorise que…`, sources HTTPS | Connecté (`OrionCore`, `OrionIntelligentMemory`, `OrionUnifiedSearchEngine`, `localStorage`) |
| **Assistant vocal** | Parler, Arrêter, Tester la voix, commandes de navigation | Connecté (`SpeechRecognition` / `speechSynthesis` `fr-FR`) |
| **Intelligence** | Bouton Vérifier, état passerelle `localhost:8080`, profil mesuré, routeur | Connecté (`probeRuntimeProfile`, `OrionModelGatewayRouter.healthSnapshot`) |
| **Mémoire** | Filtre, ajout manuel, suppression unitaire/totale, alerte contradictions | Connecté (`OrionIntelligentMemory`, `OrionModal` confirmations) |
| **Modules** | Recherche Wikipédia FR, import documents, registre capacités, Master Agent | Connecté (`WikipediaSearchProvider`, `parseImportedDocument`, `getRegisteredCapabilities`) |
| **Master Agent** | Aperçu de plan, exécution DAG, états `SUCCESS`/`FAILED`/`SKIPPED`, artefacts | Connecté (`buildAgentPlan`, `OrionMasterAgent`) |
| **Paramètres** | 4 thèmes, appairage Termux (43 car. Base64URL), empreinte SHA-256, sauvegarde/restauration `.orionbackup` | Connecté (`ORIONBK1` Web Crypto PBKDF2-SHA256 + AES-256-GCM) |

## 2. Procédure d'installation et de mise à jour

### Installation locale / serveur
```bash
npm install
npm run lint
npm test
npm run build
npm run preview
```
Le dossier prêt à héberger est `dist/`. En production, servir uniquement via **HTTPS** (indispensable pour `crypto.subtle`, le microphone et la sécurité des jetons).

### Mise à jour sans perte de données
1. Avant toute mise à jour, ouvrir **Paramètres → Exporter une sauvegarde chiffrée** et conserver `ORION_DATA.orionbackup` + la phrase secrète hors de l'appareil.
2. Déployer la nouvelle version du dossier `dist/` sur la **même origine** (protocole + domaine + port) afin de préserver `localStorage`.
3. Recharger l'application et vérifier les compteurs **Mémoire / Connaissances / Messages** dans la barre latérale.

## 3. Procédure de récupération après panne

1. **Corruptions de `localStorage`** : au démarrage, `OrionStorage.ts` isole et ignore automatiquement tout JSON illisible ou thème invalide sans bloquer l'interface.
2. **Restauration complète depuis `.orionbackup`** :
   - Ouvrir **Paramètres → Restaurer une sauvegarde**.
   - Sélectionner `ORION_DATA.orionbackup` et saisir la phrase secrète (12 caractères min.).
   - Choisir la politique adaptée :
     - `REJECT_EXISTING` : mode sûr par défaut (refuse d'écraser des données présentes).
     - `KEEP_EXISTING` : complète uniquement les dépôts vides.
     - `REPLACE_EXISTING` : écrase l'état local après vérification cryptographique GCM.
3. **Échec d'authentification à la restauration** : aucune donnée locale existante n'est modifiée si la phrase secrète est erronée ou si le fichier/en-tête `ORIONBK1` a été altéré.

## 4. Protocole de tests hors ligne et en ligne

### Hors ligne
- [ ] Couper le Wi-Fi / données mobiles sur le téléphone.
- [ ] Vérifier que la navigation entre les 8 vues fonctionne sans erreur.
- [ ] Enregistrer une information (`Mémorise que …`) et recharger la page : elle doit persister.
- [ ] Créer et restaurer un fichier `ORION_DATA.orionbackup`.
- [ ] Importer un fichier `.txt` ou `.docx` local et vérifier qu'il apparaît dans **Mémoire**.
- [ ] Vérifier que l'envoi d'un message affiche le repli local propre sans plantage.

### En ligne
- [ ] Réactiver le réseau.
- [ ] Ouvrir **Modules → Recherche** et interroger `Orion` : vérifier le retour Wikipédia FR et les liens `https://fr.wikipedia.org/...`.
- [ ] Envoyer une question générale en Messagerie et vérifier la mise en cache des sources consultées dans **Mémoire → Base de connaissances**.

## 5. Liste de vérifications Termux (passerelle locale optionnelle)

- [ ] Le serveur écoute sur `http://localhost:8080` et expose :
  - `GET /health` → HTTP `200 OK`
  - `POST /v1/chat/completions` → format compatible OpenAI (`choices[0].message.content`)
- [ ] Les en-têtes **CORS** autorisent l'origine de l'application Web et l'en-tête `Authorization`.
- [ ] Si l'appairage est activé, le jeton fait exactement **32 octets encodés en Base64 URL-safe (43 caractères)** sans `=`.
- [ ] La rotation du jeton côté Termux est testée avant toute mise en service.
- [ ] Vérifier le comportement lorsque le serveur Termux est arrêté (repli CORE autonome + refroidissement du routeur après 2 échecs).

## 6. Liste de vérifications sur téléphone Infinix physique

- [ ] Vérifier la RAM libre avant lancement du navigateur + Termux (objectif >= 1,5 Gio libre si modèle Qwen actif).
- [ ] Vérifier l'espace de stockage libre (objectif >= 2 Gio si modèle GGUF stocké dans Termux).
- [ ] Tester l'installation/ouverture dans Chrome Android sur l'Infinix.
- [ ] Tester l'export et la restauration `.orionbackup` (chronométrer PBKDF2 sur le CPU de l'Infinix).
- [ ] Tester les 4 thèmes (lisibilité plein soleil pour `MINIMALISTE`, contraste sombre pour `JARVIS`).
- [ ] Tester l'autorisation microphone et la dictée française (`fr-FR`).
- [ ] Surveiller la chauffe et l'autonomie batterie pendant une session de 15 minutes.

## 7. Rapport final de statut

| Catégorie | Fonctionnalités |
| --- | --- |
| **Opérationnelles (testées & validées)** | Centre de commande, 4 thèmes, Messagerie, commandes mémoire explicites, `OrionIntelligentMemory` (accents/doublons/contradictions), `OrionMasterAgent` (DAG/cycles/retries), `OrionCore` (contexte borné/dédup/repli), `OrionModelGatewayRouter` (failover/cooldown/contraintes Infinix), `OrionUnifiedSearchEngine` (cache/timeout/ranking), import `TXT`/`MD`/`CSV`/`JSON`/`XML`/`DOCX`/`XLSX`/`PPTX`, chiffrement/restauration `ORIONBK1`, validation jeton Termux & empreinte SHA-256. |
| **Partielles / Limitées (navigateur)** | Synthèse/reconnaissance vocale dépendante du navigateur ; recherche directe limitée à Wikipédia FR (DuckDuckGo/Bing RSS bloqués par CORS sans proxy backend) ; stockage limité par quota `localStorage` ; import PDF/images sans OCR ML Kit natif. |
| **Bloquées (hors de ce workspace)** | Code Android/Kotlin/C++ NDK et compilation APK (`android-app/`, `orion-core/` supprimés lors de la conversion initiale vers React) ; exécution physique sur Infinix ; démarrage réel du serveur Termux `localhost:8080`. |
