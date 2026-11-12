# ORION ULTIMATE 1.13.2

- Détection des domaines par mots entiers pour éviter les faux positifs de sous-chaînes.
- Extension du vocabulaire spécialisé et priorité aux termes les plus spécifiques.
- Paramètres : profondeur de réponse (concis, développé, approfondi) et appellation par domaine.
- Pont Android : validation des entrées avant enregistrement.
- Version Android : versionCode 40, versionName 1.13.2.
- Tests isolés Kotlin, contrôles JavaScript/UI, audit d'architecture et feuille de route ajoutés.

Tests locaux : 14 assertions Kotlin, syntaxe JavaScript et 5 scénarios UI Studio réussis.
Non réalisés : compilation Android/NDK, APK release et test physique Android 15.


### Compléments d'audit et de portage
- Cartographie des dépendances et ordre de portage vers l'application Android historique (`PORT-MAP-1.13.2.md`).
- Workflow CI distinct de validation du staging ; il ne prétend pas compiler l'APK.

- Correction du motif regex Unicode de frontière de mot et des retours à la ligne dans ResponseProfile.
- Tests étendus : accents, apostrophe typographique, faux positifs de sous-chaînes et vrais sauts de paragraphe.
- Workflow staging renforcé : compilation Kotlin isolée et tests JavaScript/Studio sur GitHub Actions.
