# ORION Next source staging

Cette arborescence conserve les composants de la ligne source ORION 1.13.x, séparément de l'application historique située sous `android-app/`.

La branche historique utilise une architecture Android 0.7.2 et ne possède pas encore les mêmes classes de préférences. Les fichiers de ce dossier sont donc un staging de portage et ne doivent pas être copiés isolément dans `android-app/` avant intégration des dépendances et tests de compilation.

Source de travail complète : archive ORION-Ultime-v1.13.1 remise dans la conversation. Le portage complet vers l'application native historique reste un chantier distinct.


## ORION ULTIMATE 1.13.2 — état du portage

La source locale 1.13.2 ajoute les réglages de profondeur conversationnelle et d'appellation par domaine dans l'interface Android, une validation native des préférences, une détection de domaines par mots entiers, ainsi qu'un audit d'architecture et une feuille de route maîtresse.

Les changements de `OrionBridge.kt` et `index.html` sont consignés dans la source locale de livraison. Cette branche conserve une zone de staging distincte : ces fichiers ne sont pas encore fusionnés dans l'application historique `android-app/`. Ne pas déclarer la branche principale ou l'APK comme intégrés/validés tant que le portage complet et le build Android n'ont pas été réalisés.
