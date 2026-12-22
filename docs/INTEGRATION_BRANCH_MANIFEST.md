# ORION — registre de consolidation des composants

Date de consolidation : 2026-12-22

## Branche de référence
- Branche : `orion/unified-runtime-ai-studio-20261222`
- Base fonctionnelle : `feat/orion-architecture-contracts-20261222`
- Commit de base : `c39aea36f396a5500493dc8eb5836334673f94c5`
- Source runtime Android/Termux/Kotlin : `fix/orion-widget-kiwix-hardening-20261221`
- Commit source importé : `d527f5702e81874479cddc8c7177b89abdc9a12f`
- Commit initial de consolidation : `55eadfcff1cb11ffdae5bdf9895e5225f2b0aec0`
- Fichiers uniques ajoutés lors du premier import runtime : **587**.
- Sources historiques distinctives archivées sous `archive/branch-snapshots/` : **1 290 fichiers**.
- Intégrations complémentaires : statistiques/tâches Android, coordinateur CORE Android, extension d'agents Termux inactive, sept ressources de connaissances françaises, sous-projet `web-client/` et dossiers de référence.

## Méthode
Les fichiers absents de la branche de référence ont été ajoutés à son arbre Git à partir du commit source. Les fichiers déjà présents dans la branche de référence ont été conservés pour éviter d'écraser les intégrations Web/CORE et les documents plus récents. Les historiques de branches restent intacts.

## Commits de consolidation complémentaires
- `47e8646ba1614d90939fbdb3130b3076cc7bc9ee` — statistiques et capacités de tâches Android.
- `56fbac392a6f773bab6d30f47346676c171d02d1` — coordinateur des travaux lourds Android (une tâche active, une en attente).
- `221a79e9dc3d2f682b710f001e8f0e66f3f02add` — extension d'agents Termux présente mais inactive.
- `c3932b2e8e65d3ae72fa40042d9897c5052c7276` — sept ressources de connaissances françaises.
- `1a852f06f246328ef01f70a8f0930c555b106926` — dossiers d'architecture et client Web secondaire.
- `c47372f98a6f4e8b3aa6b41306fa414ee44ae59a` — archivage de sources distinctives de branches historiques.

## Composants réunis
- Application Web React/TypeScript, CORE, registre et contrats architecturaux, 32 domaines, domaines spécialisés et interfaces.
- Application Android Kotlin, composants natifs, passerelles de modèles locaux et Termux.
- Module partagé `orion-core` Kotlin et ses tests.
- Runtime Termux Python, scripts de déploiement/widget, bibliothèque hors ligne Kiwix, mémoire, recherche, synchronisation et tests.
- Documentation Android, sécurité, architecture, Termux, tests, dossier de transmission et catalogue des branches.
- Prototype Web secondaire isolé et archives de sources historiques non réconciliées.

## Éléments volontairement non importés
- Les quatre workflows GitHub Actions de la branche source : les validations sont confiées à AI Studio et les quotas Actions ne sont pas disponibles.
- Les deux archives ZIP historiques : les sources et modules individuels sont présents dans l'arbre ; les archives binaires redondantes ne sont pas ajoutées.
- Les chemins déjà présents dans la branche de référence ont été conservés sans écrasement. Le README a ensuite été harmonisé pour décrire le dépôt unifié.
- Le workflow GitHub Actions déjà présent sur la branche de référence a été conservé tel quel ; il ne cible pas la nouvelle branche sur événement push. Aucun workflow n'a été exécuté dans cette campagne.

- Dernier commit de l'intégration Android et du coordinateur : `affa8f66e0b9e78d57521cb8ef9acd1c75c9d853`.
- `959414b90713d9f4f5509137293345f8b5957feb` — archivage des sources adaptatives multiplateformes.
- `55b1d76d78ae6d6b48ccd9115e26ed34286161f6` — archivage des sources ORION v4.

## Validation
Aucun test, lint, build, APK, installation Android ou essai matériel n'a été exécuté pendant cette consolidation. Les nouveaux tests Kotlin/Termux sont présents, mais non exécutés. La présence des fichiers ne prouve pas leur compilation ni leur fonctionnement. Les dossiers `docs/testing/AI_STUDIO_READINESS.md` et `docs/testing/AI_STUDIO_PROMPT.md` sont les points d'entrée de la campagne AI Studio. Le build du sous-projet `web-client/` doit être vérifié séparément.


## Derniers raccordements — avant campagne AI Studio
- Admission des missions Termux : verrou partagé entre instances Python du même processus, une mission active + une en attente, rejet de la troisième et timeout ; extension toujours dormante et non raccordée au CORE.
- Tâches Android : écran natif de consultation/création/clôture, échéances relatives, rappels Android liés à la tâche par la capacité CORE `tasks.attach_reminder`, annulation du rappel à la clôture.
- Coordinateur Android : état et verrou partagés entre toutes les instances du processus ; génération Qwen, extraction de documents, sauvegarde/restauration manuelle, snapshots automatiques WorkManager, préparation et livraison de synchronisation.
- Synchronisation : un refus d'admission de livraison renvoie `BUSY`, qui ne signifie ni livraison ni nouvelle tentative déjà planifiée.
- Client Web secondaire : conservé comme prototype isolé ; aucun contrat API/CORE n'a été inventé.
- Validation : aucun test, lint, build, APK, installation ou essai matériel n'a été exécuté après ces modifications. AI Studio reste l'environnement de campagne, puis les contrôles matériels restent obligatoires.
