# ADDENDUM OFFICIEL — RAPPORT DE SÉCURITÉ, MATRICE, CLÔTURE ET MISE EN SERVICE

Date : 2026-12-19  
Version auditée : `0.4.0-termux-widget` (`/app/applet`)  
Périmètre réel : client Web React/TypeScript/PWA (`src/`), compagnon `termux-widget/`, build `dist/` et sauvegardes `delivery/`.

> **Périmètre et transparence** : Le dépôt Git (`.git`), PR #77 / PR #78, le répertoire Python `termux-runtime/` (623 tests), le projet Android natif (`android-app/`, Kotlin, Keystore matériel, ML Kit OCR), `llama-server`/`.gguf`, `kiwix-serve`/`.zim` et le téléphone Infinix physique sont **absents** de cet environnement. Aucun test intrusif externe, aucun commit Git ni aucune validation matérielle Infinix n'a été simulé.

---

## A. Rapport de sécurité et modèle de menace

| Menace | Composants concernés | Risque | Protection existante | Protection ajoutée dans cet addendum | Risque résiduel |
| --- | --- | --- | --- | --- | --- |
| Usurpation / accès non autorisé à la passerelle locale | `orion_termux_bridge.py` | Élevé | Écoute `127.0.0.1`, Bearer 43 car. base64url (`0600`), comparaison temps constant, CORS loopback strict | — | Accès physique ou processus Termux compromis partageant l'UID utilisateur |
| Redirection vers une URL moteur non locale | `orion_termux_bridge.py` | Élevé | Contrôle d'hôte d'écoute loopback uniquement | `is_loopback_url()` refuse tout `llm_base_url` distant ou non-HTTP(S) avant démarrage | Aucun en configuration par défaut (override explicite désactivé) |
| Injection de rôle `system` ou abus de contrat JSON vers Qwen | `orion_termux_bridge.py` | Moyen | Plafond corps `256 Kio`, présence de la liste `messages` | `sanitize_chat_payload()` : rôles autorisés (`system` uniquement en index `0`), max `64` messages, liste blanche (`model`, `messages`, `max_tokens` borné `1..2048`), suppression clés arbitraires | Dépendance au comportement interne de `llama-server` réel (non installé ici) |
| Prompt injection via documents / résultats Web | `OrionApiAdapter.ts` | Élevé | Séparation logique `OrionCore` / Thoth déterministe, consentements séparés | Instruction système subordonnant Qwen à `ORION CORE` + confinement `<donnees_non_fiables>` avec neutralisation des balises de fermeture et caractères de contrôle | Aucun LLM ne garantit une immunité à 100 % : aucune autorisation sensible n'est déléguée à Qwen |
| Liens dangereux / scripts dans la vue | `MasterAgentView`, `ModulesView`, `MemoryView`, `ChatView` | Élevé | `toSafeExternalUrl()` (`https:` ou loopback `http:` uniquement), aucun rendu HTML brut | — | — |
| Traversée de chemin / fichiers malformés | `orion_termux_bridge.py`, `OrionDataBackup.ts` | Élevé | `os.path.realpath()` + frontière `os.sep`, rejet `..`, `\`, octets nuls, symlinks et hors `data/` | — | — |
| Épuisement mémoire / concurrence | `orion_termux_bridge.py`, `OrionScienceEngine.ts` | Moyen | Verrou séquentiel (`429`), `--parallel 1`, plafond récursion `32`, rotation logs `2 Mio` | Plafond `64` messages et `max_tokens <= 2048` | Charge réelle `.gguf` à mesurer sur Infinix |
| Stockage navigateur en clair | `OrionStorage.ts` (`localStorage`) | Élevé (Web) | `ORIONBK1` chiffré (PBKDF2-SHA256 210k + AES-256-GCM + AAD) pour les sauvegardes | — | `localStorage` actif non chiffré au repos côté navigateur (Keystore requis côté APK natif) |
| Dépendances de développement vulnérables | `bun.lock` (`vite@5.4.21`, `vitest@2.1.8`) | Moyen (dev uniquement) | **0 vulnérabilité** dans les dépendances d'exécution (`react`, `react-dom`, `lucide-react`, `jszip`) | Audit `bun audit` revérifié en lecture seule | 21 avis dev/build (migration majeure Vite 6+ reportée sur branche isolée) |
| Journaux & fuite de secrets | `orion_termux_bridge.py`, `orion_common.sh`, `VaultView` | Moyen | Aucune journalisation d'en-tête `Authorization` ni de corps JSON ; jeton masqué dans `orion-status` | — | Vérifier les permissions sur l'Infinix lors de la mise en service |

## B. Matrice de sécurité (contrôles défensifs exécutés)

| Menace | Protection vérifiée | Test défensif exécuté | Résultat | Limitation restante |
| --- | --- | --- | --- | --- |
| Accès non authentifié `/health`, `/v1/status`, `/v1/chat/completions` | Bearer temps constant (`hmac.compare_digest`) | `test_health_requires_bearer_token` | `401` confirmé | Rotation manuelle si fuite locale |
| Origine Web malveillante (CORS) | Liste blanche loopback stricte, zéro `*` | `test_cors_blocks_external_origin_and_avoids_wildcard` | `403` confirmé | — |
| Écoute réseau non-loopback / URL moteur distante | `is_loopback_host()` & `is_loopback_url()` | `test_non_loopback_host_rejected`, `test_non_loopback_upstream_llm_url_rejected` | `ValueError` avant bind | — |
| Injection de rôle `system`, rôle inconnu, flood messages, clés parasites, payload > 256 Kio | `sanitize_chat_payload()` + plafond `MAX_BODY_BYTES` | `test_chat_payload_sanitization_and_role_spoofing_block` | `400` / `413` et `max_tokens` borné | — |
| Prompt injection avec évasion `</donnees_non_fiables>` | Encapsulation + échappement + prompt subordonné à CORE | `isolates untrusted context and neutralizes prompt-injection breakout tags` | Neutralisé (`1` seule balise fermante) | Vérification continue avec vrai modèle Qwen |
| Concurrence / DoS sur inférence locale | Verrou séquentiel `threading.Lock` | `test_chat_proxies_qwen_and_enforces_sequential_lock` | `[200, 429]` confirmé | — |
| Traversée de chemin statique | `realpath()` + rejet `\` et `\x00` | `test_static_serving_and_path_traversal_block` | `403` sur `/../`, `/%2e%2e/`, `/foo\bar` | — |
| Liens `javascript:`, `data:`, `vbscript:`, `file:`, `http:` distant | `toSafeExternalUrl()` | `OrionSecurityAudit.test.ts` | Tous rejetés (`null`) | — |
| Sauvegarde altérée, traversal ZIP ou phrase secrète vide | AES-256-GCM + contrôle strict des chemins | `OrionSecurityAudit.test.ts` | Rejet systématique | — |
| Saturation pile calcul mathématique | `MAX_RECURSION_DEPTH = 32` | `OrionSecurityAudit.test.ts` | Erreur propre | — |

## C. Rapport de clôture et état final de sécurité (statuts Section 8.E)

- **Authentification & transport loopback passerelle Termux** : `PROTECTION VALIDÉE`
- **Garde URL moteur local non-loopback (`is_loopback_url`)** : `PROTECTION CORRIGÉE ET TESTÉE`
- **Validation stricte / liste blanche JSON `POST /v1/chat/completions`** : `PROTECTION CORRIGÉE ET TESTÉE`
- **Frontière anti-prompt-injection (`OrionApiAdapter.generateChat`)** : `PROTECTION CORRIGÉE ET TESTÉE`
- **Isolation mémoire, consentements & sauvegarde `ORIONBK1`** : `PROTECTION VALIDÉE`
- **Confinement fichiers statiques & protection traversée** : `PROTECTION VALIDÉE`
- **Validation URL & préférences client (`toSafeExternalUrl`, `loadPreferences`)** : `PROTECTION VALIDÉE`
- **Limitation récursion parseur mathématique & verrou séquentiel** : `PROTECTION VALIDÉE`
- **Stockage navigateur actif (`localStorage` en clair)** : `RISQUE RÉSIDUEL ACCEPTÉ ET DOCUMENTÉ`
- **21 avis `bun audit` sur outillage dev/build (0 runtime)** : `RISQUE RÉSIDUEL ACCEPTÉ ET DOCUMENTÉ`
- **Sécurité PR #77/#78, `termux-runtime/`, Kiwix/ZIM, Android natif, fédération multi-appareils & Infinix physique** : `NON VÉRIFIÉ` *(bloqué par validation externe : sources et matériel absents)*
- **Défauts critiques non résolus dans le périmètre présent (`/app/applet`)** : aucun identifié (`0`).

## D. Dossier de mise en service

- **Version livrée** : `0.4.0-termux-widget` (sans dépôt `.git` local : pas de commit/branche créés ici).
- **Dépendances Termux requises** : `python` (stdlib 3.x), `termux-api` (optionnel pour toasts/notifications), `llama-server` + modèle `.gguf` quantifié (optionnel pour Qwen local).
- **Sauvegarde préalable** : `[ -d ~/.orion ] && tar -czf ~/orion-backup-$(date +%Y%m%d-%H%M).tar.gz -C ~ .orion`
- **Installation** :
  ```bash
  cd ~/ORION-ULTIMATE
  chmod +x termux-widget/bin/* termux-widget/shortcuts/*
  ./termux-widget/bin/orion-install
  ```
- **Démarrage & vérification** :
  ```bash
  ./termux-widget/bin/orion-start
  ./termux-widget/bin/orion-status
  python3 -m unittest discover -s termux-widget/tests -v
  ```
- **Restauration** :
  ```bash
  ./termux-widget/bin/orion-stop
  tar -xzf ~/orion-backup-YYYYMMDD-HHMM.tar.gz -C ~
  ```
