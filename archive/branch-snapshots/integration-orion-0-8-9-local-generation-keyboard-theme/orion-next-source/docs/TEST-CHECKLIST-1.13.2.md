# Checklist ORION 1.13.2

- [x] Compilation Kotlin isolée de ResponseProfile avec stub OrionSettings.
- [x] 14 assertions de domaines, appellations et profondeur.
- [x] Détection stratégie/sciences/technologie et faux positif « art » dans « partage ».
- [x] Syntaxe JavaScript des assets.
- [x] 5 scénarios UI Studio.
- [x] Cohérence versionCode 40 / versionName 1.13.2.
- [x] Audit d'architecture et feuille de route.
- [ ] Compilation Android complète Kotlin/Gradle.
- [ ] Compilation native llama.cpp NDK/CMake.
- [ ] Inspection APK, permissions et signature.
- [ ] Installation/test sur Infinix X6725 Android 15.
- [ ] Mesures RAM, latence, batterie et stabilité.

Les tests isolés ne remplacent pas une compilation Android complète ni un essai sur appareil.


## Vérifications complémentaires
- [x] 14 assertions Kotlin ResponseProfile.
- [x] Syntaxe JavaScript et 5 scénarios UI vérifiés localement.
- [x] Cohérence versionCode 40 / versionName 1.13.2 / panneau À propos.
- [x] Cartographie de portage et workflow statique de staging ajoutés.
- [ ] Compilation Gradle/Android/NDK non exécutée : wrapper JAR, Gradle et SDK absents de l'environnement.
- [ ] Essais physiques Android 15 non exécutés.


## Tests complémentaires
- [x] 14 assertions Kotlin : domaines, appellations, profondeur, accents, limites de mots et formatage hors ligne.
- [x] Script shell exécutable et workflow GitHub configuré pour lancer les tests Kotlin/JavaScript.
- [ ] Résultat du workflow GitHub après ce commit : en attente de l'exécution CI.
