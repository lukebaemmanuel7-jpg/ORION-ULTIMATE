# ORION — raccordements runtime des domaines principaux

Référence de la branche `feat/orion-architecture-contracts-20261222`.

## Règle de lecture

- **Gestionnaire** : la capacité est enregistrée dans CORE.
- **Adaptateur raccordé** : une interface applicative réelle est injectée dans CORE.
- **Limite opérationnelle** : le raccordement ne prétend pas fournir un service matériel ou externe qui n'est pas configuré.
- CORE conserve l'autorisation, l'ordonnancement séquentiel, l'audit et la validation. Les propositions ne sont pas des actions exécutées.

## Adaptateurs raccordés dans cette révision

| Domaine | Connexion | Portée réelle et limites |
|---|---|---|
| 07 — Intelligence visuelle | Adaptateur OCR natif du navigateur, injecté seulement si `TextDetector` est disponible | OCR d'images fournies et extraction de texte. Pas de reconnaissance générale d'objets/scènes. Pas de capture caméra ; caméra reste inactive. |
| 14 — Intelligence scientifique | Fournisseur de recherche approuvé par CORE + Qwen | Recherche externe uniquement si l'option est active ; sources transmises comme données non fiables et référencées. |
| 15 — Documents | PDF.js + Tesseract.js local, en plus du parseur Office/TXT existant | PDF texte et PDF numérisés (OCR page par page), JPG/PNG/WebP avec OCR anglais/français. Limites : 80 pages PDF, 12 Mio image, 10 Mio archive Office. Le script installe les workers, WASM et données linguistiques localement. |
| 18 — Système | Profil navigateur + état de la passerelle Termux | Diagnostics et configuration en lecture seule ; maintenance = plan uniquement, aucune commande système. |
| 19 — Réseau | API Network Information si disponible + sondes HTTPS sur liste blanche | Aucun scan de réseau, aucune énumération de sockets. Sondes externes bloquées si la recherche externe est désactivée. |
| 20 — Matériel | Métadonnées navigateur + capteurs CORE + découverte en lecture seule des entités Home Assistant | Les entités `sensor`, `binary_sensor`, `light`, `switch`, `climate`, `cover`, `fan`, `lock` et `media_player` sont inventoriées si Home Assistant est configuré. Aucun appel de commande n’est exposé. |
| 22 — Médias | Générateur local déterministe de compositions SVG | Produit un artefact vectoriel SVG. Ne génère pas de vidéo, d'audio ni d'images photoréalistes. |
| 26 — Mobilité | Photon + OSRM (voiture) et Valhalla (marche/vélo) via HTTPS | Itinéraires estimatifs pour voiture, marche et vélo. Les transports collectifs restent conditionnés à une source de données/API conforme et à une couverture vérifiée. Consentement explicite obligatoire ; les lieux sont transmis aux fournisseurs ; aucune persistance locale. |
| 27 — Domotique | Qwen pour scénarios théoriques | Supervision réelle et diagnostic d'appareils restent indisponibles sans intégration domotique configurée. Aucun appareil commandé. |
| 32 — Résilience | Estimateur de stockage navigateur + compteurs CORE + contrats de sauvegarde | État et plans de sauvegarde/restauration. La création/restauration chiffrée reste dans le parcours explicite de l'interface ; aucune sauvegarde automatique. |

## Domaines 01–32

Les 32 domaines disposent de leurs gestionnaires de capacités enregistrés dans CORE. La couverture des adaptateurs obligatoires est exposée séparément par `getMainDomainExecutorCoverage()`. Un adaptateur raccordé ne signifie pas que toutes ses fonctions périphériques sont disponibles : les limites ci-dessus doivent rester visibles.

## Référentiel maître et PR #83

La branche actuelle descend du commit `98a4d4483d5bdde14cfb3c9e1dd0efc7a1d6cd38` de la PR #83. Les trois documents de référence restaurés sont présents dans cette branche. La PR reste indépendante et non fusionnée ; `main` n'est pas modifiée par ce travail.

## Validation

Les tests correspondants sont ajoutés ou actualisés, mais ne sont pas exécutés dans cette session. La compilation, les tests automatisés, la validation Android et les essais matériels restent à réaliser par l'agent de validation désigné.
