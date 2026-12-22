# ORION — registre de consolidation des composants

Date de consolidation : 2026-12-22

## Branche de référence
- Branche : \`orion/unified-runtime-ai-studio-20261222\`
- Base fonctionnelle : \`feat/orion-architecture-contracts-20261222\`
- Commit de base : \`c39aea36f396a5500493dc8eb5836334673f94c5\`
- Source runtime Android/Termux/Kotlin : \`fix/orion-widget-kiwix-hardening-20261221\`
- Commit source importé : \`d527f5702e81874479cddc8c7177b89abdc9a12f\`
- Commit initial de consolidation : \`55eadfcff1cb11ffdae5bdf9895e5225f2b0aec0\`
- Fichiers uniques ajoutés : **587**, plus le présent registre.

## Méthode
Les fichiers absents de la branche de référence ont été ajoutés à son arbre Git à partir du commit source. Les fichiers déjà présents dans la branche de référence ont été conservés pour éviter d'écraser les intégrations Web/CORE et les documents plus récents. Les historiques de branches restent intacts.

## Composants réunis
- Application Web React/TypeScript, CORE, registre et contrats architecturaux, 32 domaines, domaines spécialisés et interfaces.
- Application Android Kotlin, composants natifs, passerelles de modèles locaux et Termux.
- Module partagé \`orion-core\` Kotlin et ses tests.
- Runtime Termux Python, scripts de déploiement/widget, bibliothèque hors ligne Kiwix, mémoire, recherche, synchronisation et tests.
- Documentation Android, sécurité, architecture, Termux et tests.

## Éléments volontairement non importés
- Les quatre workflows GitHub Actions de la branche source : les validations sont confiées à AI Studio et les quotas Actions ne sont pas disponibles.
- Les deux archives ZIP historiques : les sources et modules individuels sont présents dans l'arbre ; les archives binaires redondantes ne sont pas ajoutées.
- Les chemins déjà présents dans la branche de référence ont été conservés sans écrasement. Le README a ensuite été harmonisé pour décrire le dépôt unifié.
- Le workflow GitHub Actions déjà présent sur la branche de référence a été conservé tel quel ; il ne cible pas la nouvelle branche sur événement push. Aucun workflow n'a été exécuté dans cette campagne.

## Validation
Aucun test, lint, build, APK, installation Android ou essai matériel n'a été exécuté pendant cette consolidation. La présence des fichiers ne prouve pas leur compilation ni leur fonctionnement. Les dossiers \`docs/testing/AI_STUDIO_READINESS.md\` et \`docs/testing/AI_STUDIO_PROMPT.md\` sont les points d'entrée de la campagne AI Studio.
