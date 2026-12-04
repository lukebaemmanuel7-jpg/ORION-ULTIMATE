# Journal de développement — capacité de profil runtime

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`  
Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`

## Objectif du lot

Rendre une première capacité Android réellement accessible au CORE, plutôt que de laisser le registre de capacités sans gestionnaire opérationnel.

## Modifications

1. Ajout de `OrionRuntimeProfileCapability` dans le CORE.
   - Identifiant : `runtime.profile`.
   - Utilise un fournisseur injecté de `OrionRuntimeProfile?`.
   - Expose uniquement les mesures réellement observées : RAM totale/disponible, stockage disponible, cœurs CPU, ABI, batterie, état thermique et réseau.
   - Si le fournisseur ne peut pas obtenir de profil, renvoie explicitement `available=false` et `runtime_profile_unavailable`, sans inventer de valeurs.
2. Raccordement dans `MainActivity.onCreate`.
   - La capacité est enregistrée dans le même `OrionCapabilityRegistry` injecté dans `OrionCore`.
   - Son exécution passe donc par `OrionCore.executeCapability` et les contrôles du registre.
3. Ajout de tests unitaires :
   - valeurs réelles transmises par le fournisseur ;
   - fournisseur indisponible sans valeurs fabriquées ;
   - refus d'un double enregistrement.

## Fichiers modifiés

- `android-app/app/src/main/java/com/orion/assistant/core/OrionRuntimeProfileCapability.kt` (nouveau)
- `android-app/app/src/test/java/com/orion/assistant/core/OrionRuntimeProfileCapabilityTest.kt` (nouveau)
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt` (raccordement)
- `docs/development/DEVLOG_2026-12-04_RUNTIME_PROFILE_CAPABILITY.md` (journal)

## Commits du lot

- `0ae2a480062ed8952061012c7b58ef1f555d3f6f` — ajout de la capacité CORE.
- `4727f26e2dcefa3aad929bb9fb11a5fdeb75f1fe` — tests unitaires.
- `6d7352f5ebe9334d996ff89d4e8aff2c92673161` — raccordement Android au CORE.

## Vérifications et limites

- Relecture via l'API GitHub : fichiers présents et raccordement dans `MainActivity` confirmé.
- Tests unitaires : écrits, mais pas encore exécutés localement dans cet environnement.
- CI GitHub Actions pour le commit de raccordement : déclenchée, statut observé `pending` au moment de ce journal.
- Validation sur appareil réel : non effectuée.
- Ce lot ne rend pas les 64 capacités opérationnelles ; il constitue une première intégration réelle et testable. La capacité ne déclare pas d'accès aux fichiers, au réseau ou aux actions sensibles.

## Prochaine action technique

Attendre et examiner le résultat CI de ce lot. Ensuite, inventorier les gestionnaires actuellement enregistrés dans l'application et raccorder la prochaine capacité réelle à partir des services déjà disponibles, sans déclarer opérationnel un module qui ne dispose pas de fournisseur effectif.

## Extension du lot — diagnostics du routeur de modèles

Une seconde capacité CORE a été ajoutée au même lot :

- Identifiant : `models.router.health`.
- Source : instantané réel `OrionModelGatewayRouter.healthSnapshot()`.
- Expose les identifiants des candidats, le nombre de candidats, les périodes de refroidissement et les échecs consécutifs observés.
- Inclut explicitement `readiness_claimed=false` : les compteurs du routeur ne prouvent pas qu'un modèle est joignable ou prêt.
- Enregistrée dans le même registre injecté au CORE depuis `MainActivity`.

Fichiers supplémentaires :

- `android-app/app/src/main/java/com/orion/assistant/core/OrionModelRouterDiagnosticsCapability.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionModelRouterDiagnosticsCapabilityTest.kt`

Commits supplémentaires :

- `c6400ca4b936dbaad4d40908a17b56595bc98791` — capacité de diagnostics du routeur.
- `0b4d0a6f729da5069ead4e3307fbfa1065704477` — tests initiaux.
- `92276077aecea97459745d338d703a53debbeab1` — raccordement Android.
- `9bd04e6e4c8300648dc5cc87c68deab4e2752aa3` — correction du stub de test pour utiliser l'interface Kotlin explicitement.

Les deux capacités ajoutées sont des capacités de diagnostic en lecture seule. Elles ne donnent aucun droit d'accès aux fichiers, au réseau ou aux actions sensibles.
