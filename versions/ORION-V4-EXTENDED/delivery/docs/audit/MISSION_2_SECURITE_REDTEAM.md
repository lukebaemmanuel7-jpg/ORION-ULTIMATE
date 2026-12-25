# MISSION 2 — Audit de sécurité, corrections défensives et sauvegarde finale d'ORION-ULTIMATE

Date : `2026-12-19T00:49:55Z`  
Périmètre autorisé : client Web/React/TypeScript/PWA `/app/applet` (`orion-ultimate-web@0.4.0`).  
Aucun système tiers, service public ou appareil non autorisé n'a été testé. Aucun résultat n'est inventé.

> **Avertissement de périmètre** : Ce rapport ne prétend pas qu'ORION est invulnérable. Le dépôt Git (`.git`), `gh`, les modules natifs Android/Kotlin/Termux/C++ et l'appareil physique Infinix sont absents de ce workspace. Aucun commit Git, tag Git ni push distant n'a pu être créé ici ; la sauvegarde vérifiable est conservée localement sous `delivery/checkpoints/` avec empreintes SHA-256.

---

## 1. Inventaire des constats, gravité et état

| Référence | Domaine | Gravité | Probabilité | Impact | Statut |
| --- | --- | --- | --- | --- | --- |
| `R2-01` | Liens externes dynamiques (`MasterAgentView`, `ModulesView`, `MemoryView`, `ChatView`) | **Élevé** | Moyenne | Exécution de schémas non sûrs (`javascript:`, `data:`, `vbscript:`) ou navigation `file:` / `http:` distant depuis des artefacts ou sauvegardes altérées | **Corrigé et retesté** |
| `R2-02` | Adaptateur API local (`OrionApiAdapter.ts`) | **Élevé** | Faible | Confusion de chemin/origine vers une autre cible (`//evil.example`, `\`, caractères de contrôle) ou faux état « prêt » si la passerelle retourne `status: "error"` | **Corrigé et retesté** |
| `R2-03` | Préférences `localStorage` (`OrionStorage.ts`) | **Moyen** | Moyenne | Copie aveugle (`...obj`) de clés inattendues ou de types invalides, et confiance accordée à une ancre d'autorité dont l'empreinte SHA-256 est malformée | **Corrigé et retesté** |
| `R2-04` | Parseur déterministe (`OrionScienceEngine.ts`) | **Moyen** | Faible | Saturation de la pile d'appels via des parenthèses, opérateurs unaires ou puissances fortement imbriqués | **Corrigé et retesté** |
| `R2-05` | Archives chiffrées `ORIONBK1` (`OrionDataBackup.ts`) | **Moyen** | Faible | Phrase secrète composée uniquement d'espaces, liens symboliques ZIP, octets nuls, `\\`, chemins hors `data/` | **Corrigé et retesté** |
| `R2-06` | Métadonnées HTTP navigateur (`index.html`) | **Faible** | Faible | Fuite d'URL d'origine dans l'en-tête `Referer` lors des requêtes externes (Wikipédia, polices) | **Corrigé et retesté** |
| `R2-07` | Dépendances de développement (`bun audit`) | **Critique / Élevé (dev uniquement)** | Faible en prod statique | 0 vulnérabilité dans les dépendances d'exécution (`react`, `react-dom`, `lucide-react`, `jszip`). **21 alertes** dans l'outillage dev/build (`vite@5.4.21`, `vitest@2.1.8`, `tinypool@1.1.1`, `esbuild@0.21.5`, `glob`, `minimatch`) | **Non résolu (documenté)** — mise à niveau majeure isolée requise |
| `R2-08` | Stockage navigateur en clair (`localStorage`) | **Élevé (résiduel Web)** | Moyenne sur appareil compromis | Les données actives (mémoires, connaissances, tâches, jeton Termux) ne sont pas chiffrées au repos par un Keystore matériel dans le navigateur | **Risque résiduel accepté côté Web** — Keystore requis côté Android natif |
| `R2-09` | Serveur de dev exposé (`vite.config.ts`) | **Moyen (dev uniquement)** | Faible en prod | `host: '0.0.0.0'` et `allowedHosts: true` requis par la prévisualisation conteneurisée | **À ne jamais exposer publiquement** ; déployer uniquement le build statique `dist/` en HTTPS |
| `R2-10` | Android, Termux, Kiwix, OCR, synchronisation distante | **Non évaluable ici** | — | Sources natives, Keystore, processus Termux et coordinateur HTTPS absents du workspace | **Bloqué — validation hors workspace requise** |

---

## 2. Corrections appliquées et preuves de vérification non destructives

1. **`R2-01` — Validation stricte des liens (`src/core/OrionApiAdapter.ts`, `MasterAgentView.tsx`, `ModulesView.tsx`, `MemoryView.tsx`, `ChatView.tsx`)**
   - Ajout de `toSafeExternalUrl()` qui parse via `new URL()`, rejette les caractères de contrôle et n'autorise que `https:` ou `http:` vers `localhost`/`127.0.0.1`/`[::1]`. Les autres sources sont affichées en texte brut non cliquable.
   - Preuve : `OrionSecurityAudit.test.ts` valide le rejet de `javascript:alert(1)`, `JAVASCRIPT:alert(1)`, `data:text/html,...`, `vbscript:...`, `file:///etc/passwd`, `http://evil.example/...` et des octets nuls.

2. **`R2-02` — Confinement d'origine et état de santé strict (`src/core/OrionApiAdapter.ts`)**
   - Vérification que tout chemin API débute par un seul `/`, ne contient ni `\\` ni caractères de contrôle, et résout exactement vers `base.origin`.
   - `checkHealth()` marque `modelReady: false` lorsque `status` vaut `'error'` ou `'unavailable'`, ou lorsque `modelReady === false`.
   - Preuve : `OrionSecurityAudit.test.ts` vérifie `INVALID_BASE_URL` sans aucun appel `fetch` pour un hôte HTTP distant, ainsi que `modelReady: false` pour `{ status: 'error', modelReady: true }`.

3. **`R2-03` — Liste blanche stricte des préférences (`src/core/OrionStorage.ts`)**
   - Remplacement du spread aveugle `...obj` par un filtrage explicite champ par champ, avec vérification `isValidSha256Hex()` sur `authorityAnchor.rootFingerprintSha256` avant d'accepter `AuthorityStorageStatus.VALID`.
   - Preuve : `OrionSecurityAudit.test.ts` injecte un champ supplémentaire, des types invalides et une fausse empreinte : tous sont neutralisés.

4. **`R2-04` — Plafond de récursion (`src/core/OrionScienceEngine.ts`)**
   - Ajout de `MAX_RECURSION_DEPTH = 32` sur `parsePower()`, `parseUnary()` et `parsePrimary()`.
   - Preuve : `OrionSecurityAudit.test.ts` confirme le rejet propre de 40 parenthèses imbriquées et de 40 `-` consécutifs tout en validant les calculs légitimes.

5. **`R2-05` — Durcissement des archives `ORIONBK1` (`src/core/OrionDataBackup.ts`)**
   - Rejet des phrases secrètes composées uniquement d'espaces.
   - Rejet des liens symboliques ZIP (`unixPermissions`), des `..`, `\\`, `//`, octets nuls et caractères de contrôle, ainsi que de tout fichier hors `data/`.
   - Preuve : `OrionSecurityAudit.test.ts` vérifie le rejet des phrases blanches, de `data/../evil.json`, `data\\memory\\facts.json`, `system/override.json`, des octets nuls et d'un texte chiffré altéré (échec AES-GCM).

6. **`R2-06` — Politique `Referrer` (`index.html`)**
   - Ajout de `<meta name="referrer" content="no-referrer" />`.

---

## 3. Contrôles offensifs & défensifs par catégorie (A → J)

- **A. Authentification & identité** : pas de comptes/mots de passe codés en dur ; jeton Bearer limité au loopback/HTTPS ; ancre d'autorité validée SHA-256. *(Expiration/révocation côté bridge natif = hors périmètre ici.)*
- **B. API & communications** : chemin API confiné à l'origine, `http:` distant refusé, délais dépassés normalisés (`TIMEOUT`). *(Rate limiting serveur = côté Termux.)*
- **C. CORE & orchestration** : aucune seconde implémentation de `CORE` ; exécution séquentielle par défaut ; consentements `externalSearchEnabled` et `personalMemoryEnabled` verrouillés (corrigés en Mission 1).
- **D. Mémoire & données personnelles** : séparation `personal` / `mission`, `VaultView` n'affiche jamais de secret brut, backups chiffrés `ORIONBK1` (PBKDF2-SHA256 210k + AES-256-GCM + AAD). *(`localStorage` reste non chiffré au repos côté Web.)*
- **E. Fichiers & documents** : plafond anti-bombe ZIP `2 Mio`, décompression unique OOXML, limite `512` entrées, rejet traversal/symlinks/octets nuls dans `ORIONBK1`. *(OCR PDF/images = bloqué.)*
- **F. Android & Termux** : **non vérifiable ici** (sources et SDK absents).
- **G. Web & React** : aucun `dangerouslySetInnerHTML`/`innerHTML`/`eval`/`new Function` ; tous les liens dynamiques passent par `toSafeExternalUrl()` ; `no-referrer` ajouté.
- **H. Synchronisation & fédération** : aucun envoi automatique actif ; validateur HTTPS/loopback partagé. *(Appairage signé, anti-rejeu et révocation distante = bloqués jusqu'au serveur réel.)*
- **I. Dépendances & chaîne de construction** : résultat réel `bun audit` consigné ci-dessous (§4).
- **J. Disponibilité & résistance** : plafond de récursion sur le parseur mathématique, limites de longueur et taille, nettoyage des timers de recherche et propagation d'`AbortSignal`.

---

## 4. Résultat réel de l'analyse des dépendances (`bun audit`)

- `npm audit` : non applicable (`ENOLOCK`, lockfile Bun présent).
- `bun audit` (lecture seule, `bun.lock`) :
  - **Dépendances d'exécution (`react`, `react-dom`, `lucide-react`, `jszip`)** : **0 vulnérabilité signalée**.
  - **Outillage de développement / build** : **21 alertes** (`5` critiques, `1` élevée, `14` modérées, `1` faible) portant sur :
    - `vite@5.4.21` (failles serveur de dev exposé au réseau, traversée `.map`, `launch-editor` Windows),
    - `vitest@2.1.8` / `tinypool@1.1.1` / `@vitest/mocker@2.1.8` (serveur API/UI Vitest ou pollution d'options de worker),
    - `esbuild@0.21.5` (requêtes cross-origin vers serveur de dev),
    - `vite-plugin-pwa > workbox-build > glob@11.1.0` & `minimatch@10.2.6 / 5.1.9`.
- **Décision sûre** : aucune mise à niveau majeure aveugle (`bun audit fix --latest`) n'a été lancée car Vite 5 / Vitest 2 / `vite-plugin-pwa@0.21.1` présentent des incompatibilités connues (erreur `ERR_PACKAGE_PATH_NOT_EXPORTED` déjà rencontrée). **Recommandation** : planifier la migration vers `vite >= 6.4.6` + `vitest >= 4.1.12` + `vite-plugin-pwa` compatible sur une branche dédiée.

---

## 5. Résultats des tests après corrections

- **Vitest (`npm test`)** : **11 fichiers / 11, 71 tests réussis / 71** (13,86 s, code sortie `0`, preuve dans `docs/validation/vitest-output.txt`).
  - Remarque : lors du 1er passage, le sous-cas `data//memory/facts.json` a été normalisé automatiquement par JSZip à l'écriture — remplacé par des tests directs de `data\\memory\\facts.json` et `system/override.json` (tout en conservant la garde `//` en défense en profondeur dans `OrionDataBackup.ts`).
- **Build (`vite build`)** : **réussi** (artefacts PWA vérifiés dans `dist/`).
- **Typage (`tsc --noEmit`)** : **0 erreur**.

---

## 6. État des sauvegardes locales et distantes

- **Dépôt Git / distant** : `.git` et `gh` absents → **aucun commit Git, aucun tag Git, aucun push distant** réalisé (signalé honnêtement).
- **Sauvegardes locales vérifiables conservées dans `delivery/checkpoints/`** :
  - `pre-mission1-snapshot.tar.gz` (avant Mission 1)
  - `pre-mission2-snapshot.tar.gz` (avant Mission 2, SHA-256 : `404bbaaf2d161902f49a5aef8c0e257936bb8ad5edca8a3871bb0a66f8648d18`)
  - `orion-web-mission2-secured.tar.gz` (version sécurisée post-Mission 2, vérifiée par `delivery/SHA256SUMS.txt`).
- **Livrable consolidé** : `delivery/build/`, `delivery/docs/`, `delivery/orion-ultimate-web-validated.tar.gz`, `delivery/SHA256SUMS.txt`.

---

## 7. Points nécessitant encore une validation physique sur Infinix & dépôt complet

1. Effectuer `git commit` + `git tag` + push sur une nouvelle branche dédiée depuis le poste disposant du dépôt GitHub `lukebaemmanuel7-jpg/ORION-ULTIMATE` (sans écraser la branche Android).
2. Auditer les modules natifs Android/Kotlin, Termux, Python, C/C++, Keystore, OCR ML Kit et Kiwix/ZIM.
3. Tester la passerelle `127.0.0.1:8080` réelle (jeton Bearer, rate limiting, gestion d'arrêt/redémarrage et mémoire vive Infinix).
4. Valider l'installation PWA hors ligne sur Chrome Android, la compatibilité réelle des archives `ORIONBK1` entre Web et Android, et la politique CSP/en-têtes HTTP de l'hébergement de production (en ne servant que `dist/`).
