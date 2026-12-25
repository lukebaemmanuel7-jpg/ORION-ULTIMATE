# MISSION PRIORITAIRE — FUSION, CONSOLIDATION ET FINALISATION POUR TERMUX WIDGET

Date d'exécution : 2026-12-19  
Version livrée : `0.4.0-termux-widget`  
Environnement vérifié : `/app/applet` (Linux conteneur, Python 3.11.2, GNU bash 5.2.15, Node v22.24.0, npm 10.9.9)

> **Transparence absolue** : Ce dossier ne contient ni `.git`, ni `gh`, ni `android-app/`, ni `orion-core/` (C++/Kotlin), ni SDK/NDK Android, ni Kiwix/ZIM, ni `llama-server`/modèle `.gguf` préinstallé, ni accès physique au téléphone Infinix. Aucune fusion Git distante, compilation APK ou validation physique Infinix n'est revendiquée.

---

## 1. Architecture unifiée documentée

- **Identité unique** : `ORION — Omniscient Responsive Information & Operations Network`
- **Devise** : *« Comprendre. Anticiper. Analyser. Agir. »*
- **Autorité centrale unique** : `CORE` (`src/core/OrionCore.ts`) classifie les demandes, vérifie les permissions/consentements, choisit les services déterministes ou spécialistes subordonnés, orchestre séquentiellement et vérifie les réponses.
- **Moteur linguistique subordonné** : Qwen (`llama-server` local optionnel derrière la passerelle Python `termux-widget/server/orion_termux_bridge.py`) n'est jamais une identité ni un second CORE.
- **Exécution séquentielle stricte** : un seul verrou d'inférence lourde (`threading.Lock` non bloquant → HTTP `429 SEQUENTIAL_BUSY` en cas de concurrence) et `--parallel 1` côté `llama-server`.
- **Séparation des mémoires** : magasins distincts `personal`, `mission` et `knowledge` (avec garde de consentement `personalMemoryEnabled` et `externalSearchEnabled`).
- **Transport local durci** : écoute loopback uniquement (`127.0.0.1:8080`), jeton Bearer 43 caractères base64url (mode `0600`), comparaison à temps constant (`hmac.compare_digest`), zéro CORS `*`, confinement `realpath()` contre toute traversée de chemin.

## 2. Registre des fonctionnalités intégrées (Web PWA + Termux Widget)

| Domaine | État réel | Composants vérifiés |
| --- | --- | --- |
| Identité & autorité CORE | Opérationnel | `OrionCore`, `ORION_IDENTITY`, `ORION_MOTTO` |
| Passerelle locale Termux | Opérationnel | `termux-widget/server/orion_termux_bridge.py` (`GET /health`, `GET /v1/status`, `POST /v1/chat/completions`, serveur PWA statique) |
| Lanceurs Termux:Widget | Opérationnel (vérifié sous Linux) | `orion-install`, `orion-start`, `orion-stop`, `orion-status`, `orion-recover` + 4 raccourcis `~/.shortcuts/` |
| Authentification & CORS | Opérationnel | Jeton 32 o / 43 car. base64url (`0600`), Bearer obligatoire, origines loopback strictes |
| Verrou séquentiel Qwen | Opérationnel (testé avec mock local) | Proxy `127.0.0.1:8081`, `503` si Qwen absent, `429` si déjà occupé |
| Mémoire structurée | Opérationnel | `OrionIntelligentMemory` (scopes isolés, détection de doublons/conflits) |
| Documents & RAG local | Opérationnel | `OrionDocumentParser` (TXT/MD/CSV/JSON/XML/DOCX/XLSX/PPTX) + `OrionRagIndex` |
| Calcul scientifique déterministe (Thoth) | Opérationnel (zéro LLM) | `OrionScienceEngine` (profondeur récursive plafonnée à 32) |
| Tâches & missions séparées | Opérationnel | `OrionTaskManager`, `OrionMasterAgent` (`AbortSignal`, historique persisté) |
| Sauvegardes chiffrées ORIONBK1 | Opérationnel | `OrionDataBackup` (AES-GCM, contrôle strict des chemins/liens symboliques) |
| Recherche Wikipédia FR consentie | Opérationnel | `consentGatedSearchProvider` + purge du cache hors consentement |
| Voix (Web Speech API) | Partiel (dépend du navigateur Android) | `useOrionVoice` (reconnaissance et synthèse si supportées par le navigateur) |
| Mode hors ligne PWA | Opérationnel | `dist/manifest.webmanifest`, `dist/sw.js`, icônes PNG |

## 3. Registre des fonctionnalités réservées à l'APK Android natif

Ces capacités ne sont **pas** exécutables depuis ce package Termux Widget seul et restent réservées au futur projet Android natif :
- Services natifs Kotlin / Android Keystore matériel (TEE / StrongBox).
- OCR natif Google ML Kit caméra/galerie.
- Lecteur hors ligne Kiwix / archives `.zim` natives.
- Daemon natif C++/NDK `orion-core` intégré en APK.
- Contrôle système Android privilégié, notifications natives persistantes hors Termux, réveil vocal permanent en arrière-plan.
- Gestion native des permissions runtime Android (hors celles accordées à Termux / Termux:API / navigateur).

## 4. Registre des fonctionnalités réparées et durcies (cumul Missions 1, 2 & Termux)

- **Mission 1** : fermeture du contournement `externalSearchEnabled` et `personalMemoryEnabled` ; isolation des conflits mémoire par scope ; suppression de la double décompression DOCX/XLSX/PPTX ; propagation complète de `AbortSignal` ; durcissement de `isAllowedSecureEndpoint()`.
- **Mission 2** : ajout et enforcement de `toSafeExternalUrl()` sur les 4 vues ; confinement d'origine dans `OrionApiAdapter` ; plafond récursif à 32 dans `MathParser` ; allowlist stricte dans `loadPreferences()` ; rejet des passphrases vides et chemins dangereux dans `OrionDataBackup` ; `<meta name="referrer" content="no-referrer">`.
- **Finalisation Termux Widget** : création du serveur loopback stdlib Python 3 + scripts Bash durcis (PID obsolètes nettoyés, permissions `0600`/`700`, contrôle RAM/stockage réel, rotation logs 2 Mio, aucune journalisation de jeton).

## 5. Carte des connexions CORE / services

```text
[Termux:Widget (~/.shortcuts/ORION-*.sh)]
            │
            ▼
[bin/orion-start | stop | status | recover | install]
            │  (lit/écrit ~/.orion/state/bridge.token [0600], PIDs, logs)
            ▼
[orion_termux_bridge.py @ 127.0.0.1:8080]
   ├── GET  /                     → dist/ (PWA statique confinée realpath)
   ├── GET  /health               → Bearer + {status, modelReady, runtimeId, coreAuthority}
   ├── GET  /v1/status            → Bearer + RAM/disque/CPU réels + état verrou séquentiel
   └── POST /v1/chat/completions  → Bearer + verrou séquentiel → llama-server 127.0.0.1:8081 (optionnel)
            ▲
            │  (fetch loopback + Bearer token via OrionApiAdapter)
[Interface Web ORION PWA]
            │
            ▼
[OrionCore (Autorité centrale unique)]
   ├── OrionScienceEngine (Thoth, déterministe)
   ├── OrionIntelligentMemory (personal / mission / knowledge)
   ├── OrionDocumentParser + OrionRagIndex
   ├── OrionTaskManager + OrionMasterAgent (séquentiel + AbortSignal)
   ├── consentGatedSearchProvider (Wikipédia FR)
   ├── OrionDataBackup (ORIONBK1 chiffré)
   └── TermuxQwenModelGateway (si passerelle + Qwen prêts)
```

## 6. Scripts Termux:Widget finalisés

- `termux-widget/lib/orion_common.sh` — bibliothèque commune (chemins, PIDs, tokens 43 car. `0600`, `/proc/meminfo`, `df`, rotation logs).
- `termux-widget/server/orion_termux_bridge.py` — passerelle loopback HTTP + serveur PWA statique + proxy Qwen séquentiel.
- `termux-widget/bin/orion-install` — installation idempotente des raccourcis `~/.shortcuts/` (`chmod 700`).
- `termux-widget/bin/orion-start` — contrôle dépendances/RAM/stockage, anti-doublon, lancement optionnel `llama-server`, vérification active `/health`.
- `termux-widget/bin/orion-status` — état réel sans divulgation du jeton.
- `termux-widget/bin/orion-recover` — nettoyage PID bloqués, restauration `0600`, rotation logs, redémarrage propre.
- `termux-widget/bin/orion-stop` — arrêt propre (`SIGTERM` puis `SIGKILL`).
- `termux-widget/shortcuts/ORION-{Start,Stop,Status,Recover}.sh` — raccourcis prêts pour Termux:Widget.
- `termux-widget/tests/test_termux_bridge.py` — suite de 8 tests `unittest`.
- `termux-widget/README.md` — guide rapide d'installation et d'utilisation.

## 7. Résultats réels des tests exécutés

- **Syntaxe Shell & Python** : `bash -n` et `python3 -m py_compile` → **OK (code 0)**.
- **Python `unittest` (`docs/validation/termux-bridge-unittest.txt`)** : **8/8 tests réussis** (4,111 s) :
  - Format jeton 43 car. base64url conforme à `isValidTermuxBridgeToken()`
  - Refus d'écoute non-loopback (`0.0.0.0`)
  - Refus `401` sans jeton ou mauvais jeton sur `/health`
  - Réponses `200` `/health` et `/v1/status` avec en-têtes de sécurité et métriques réelles
  - Blocage CORS `403` sur origine externe et absence totale de `*`
  - Repli `503` propre lorsque Qwen est arrêté
  - Proxy `200` vers Qwen mock local + verrou séquentiel `429 SEQUENTIAL_BUSY`
  - Service statique PWA + blocage `403` des traversées `/../`, `/%2e%2e/`, `/foo\bar`
- **Smoke test de bout en bout (`docs/validation/termux-widget-smoketest.txt`)** : **`SMOKE_TEST_PASSED`** (install → start → token mode `600` → anti-doublon → `index=200`, `health_unauth=401`, `health_auth=200` → `orion-status` → nettoyage PID obsolète via `orion-recover` → arrêt propre `orion-stop`).
- **Suite Web Vitest (`docs/validation/vitest-output.txt`)** : **11/11 fichiers, 71/71 tests réussis** (9,99 s).

## 8. Défauts restants et blocages honnêtes

1. **Matériel Infinix non testé** : aucun essai réel sur Termux Android, gestion Doze/batterie, Web Speech API Android ou widget écran d'accueil.
2. **Qwen local (`llama-server`) non installé ici** : le proxy et le verrou séquentiel sont testés contre un serveur mock HTTP local ; le chargement réel d'un fichier `.gguf` et la vitesse tokens/s sur l'Infinix restent à mesurer.
3. **Dépôt Git & Android natif absents** : pas de synchronisation/fusion Git distante ni de compilation APK.
4. **Dépendances dev (`bun audit`)** : 21 avis sur la chaîne dev/build (`vite@5.4.21`, `vitest@2.1.8`, etc.), **0 vulnérabilité** sur les dépendances runtime (`react`, `react-dom`, `lucide-react`, `jszip`). Migration vers Vite 6+ volontairement reportée sur branche dédiée pour ne pas casser le build.
5. **Rechargement du jeton côté navigateur** : l'utilisateur doit coller une première fois le contenu de `~/.orion/state/bridge.token` dans l'écran *Synchronisation* de la PWA.

## 9. Limites matérielles configurées (Infinix / Android milieu de gamme)

| Paramètre | Seuil par défaut | Comportement si dépassé |
| --- | --- | --- |
| `ORION_MIN_DISK_MB` | `200 Mio` | Refus propre de démarrage (évite corruption logs/état) |
| `ORION_MIN_RAM_MB` | `1200 Mio` | Mode CORE léger forcé (`ORION_DISABLE_LLM=1`) |
| `ORION_LLM_MIN_RAM_MB` | `2200 Mio` | Qwen `.gguf` non lancé automatiquement ; CORE autonome actif |
| `ORION_LLM_CTX` | `2048` | Contexte conservateur ajustable selon la RAM libre réelle |
| `ORION_LLM_THREADS` | `4` | Évite la saturation CPU / chauffe |
| `--parallel 1` + verrou Python | `1` inférence | Aucune exécution lourde parallèle (`429 SEQUENTIAL_BUSY`) |
| `ORION_MAX_LOG_BYTES` | `2 Mio` | Rotation automatique des journaux |

## 10. Instructions d'installation et de démarrage (Termux Android)

```bash
pkg update && pkg upgrade -y
pkg install -y python termux-api
cd ~/ORION-ULTIMATE
chmod +x termux-widget/bin/* termux-widget/shortcuts/*
./termux-widget/bin/orion-install
./termux-widget/bin/orion-start
```
Ajouter ensuite le widget **Termux:Widget** sur l'écran d'accueil Android (raccourcis `ORION-Start.sh`, `ORION-Status.sh`, `ORION-Recover.sh`, `ORION-Stop.sh`).
Pour appairer l'interface Web une première fois : `cat ~/.orion/state/bridge.token` puis coller dans **Synchronisation / Passerelle locale**.

## 11. Commandes de diagnostic et de récupération

```bash
./termux-widget/bin/orion-status
./termux-widget/bin/orion-recover
./termux-widget/bin/orion-stop
python3 -m unittest discover -s termux-widget/tests -v
tail -n 50 ~/.orion/logs/events.log ~/.orion/logs/bridge.log
```

## 12. Points de contrôle et sauvegardes vérifiées

- Point de contrôle avant intervention Termux Widget : `delivery/checkpoints/pre-termux-widget-snapshot.tar.gz` (SHA-256 `2db534393134202aa454950c22d1442161006608e5709a07f29dd82bd9d954e8`).
- Points de contrôle antérieurs conservés : `pre-mission1-snapshot.tar.gz`, `pre-mission2-snapshot.tar.gz`, `orion-web-mission2-secured.tar.gz`.
- Archive finale validée : `delivery/checkpoints/orion-termux-widget-final.tar.gz` et `delivery/orion-ultimate-web-validated.tar.gz`.
- Empreintes vérifiées : `delivery/SHA256SUMS.txt` (`sha256sum -c`).
