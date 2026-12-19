# Compatibilité avec les contraintes matérielles Infinix — ORION-ULTIMATE

> **Important** : Les résultats ci-dessous sont des **vérifications de logique logicielle** exécutées via `evaluateModelCandidate()` sur des profils réalistes d'appareils Infinix (`src/test/OrionCoreAndRouter.test.ts`). Aucune mesure physique directe n'a pu être effectuée sur le téléphone réel depuis ce conteneur serveur.

## 1. Politique de sélection modèle évaluée

Référence de test (`termux-qwen-local-1.5b`) :
- RAM disponible minimale : `1,5 Gio`
- Stockage disponible minimal : `2,0 Gio`
- Cœurs CPU minimums : `4`
- Architecture requise (mode natif Termux) : `arm64-v8a`
- Réseau requis : `false` (local-first)

| Profil Infinix simulé | RAM dispo | Stockage dispo | CPU | ABI | Résultat | Motif |
| --- | ---: | ---: | ---: | --- | --- | --- |
| Entrée de gamme (2 Go RAM) | 900 Mio | 3,0 Gio | 4 | `arm64-v8a` | Refusé | RAM disponible insuffisante |
| Milieu de gamme stockage bas (4 Go) | 2,2 Gio | 1,0 Gio | 8 | `arm64-v8a` | Refusé | Stockage disponible insuffisant |
| Modèle 32 bits (3 Go) | 1,8 Gio | 5,0 Gio | 4 | `armeabi-v7a` | Refusé | Architecture requise : `arm64-v8a` |
| Infinix Note / 6 Go arm64 | 3,1 Gio | 12,0 Gio | 8 | `arm64-v8a` | **Éligible** | Toutes les contraintes respectées |

## 2. Contraintes de la version Web React sur mobile Infinix

- **Empreinte mémoire de l'interface Web** : faible (SPA React statique sans modèle embarqué dans le navigateur).
- **Stockage navigateur (`localStorage`)** : limité en pratique à ~5 Mio selon le navigateur Android (Chrome). Pour les sauvegardes et documents lourds, limiter l'import local (plafond texte `256 Kio`, Office `10 Mio` compressé / `2 Mio` décompressé).
- **Chiffrement `ORIONBK1` (PBKDF2 210 000 itérations)** : exécuté via `crypto.subtle` (natif). Sur un processeur mobile d'entrée de gamme, prévoir ~1 à 3 secondes lors de l'export/restauration.
- **Moteur IA local (Qwen / Termux)** : ne tourne **pas** dans l'onglet Web ; il doit tourner séparément dans Termux (`localhost:8080`) uniquement si l'Infinix dispose de **>= 4 à 6 Go de RAM totale** et **>= 2 Go de stockage libre**.
