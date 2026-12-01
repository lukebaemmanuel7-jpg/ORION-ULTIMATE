# ORION — audit du planificateur et contrainte de compilation APK

Date : 2026-12-01

## Contrainte de livraison confirmée

La compilation APK est actuellement inaccessible parce que le quota de compilation disponible est consommé. Cette contrainte est distincte d'une erreur Gradle ou d'une défaillance du code. Aucun nouvel essai de compilation APK ne doit être lancé tant que le quota n'est pas rétabli ou qu'un autre environnement autorisé n'est disponible.

Les travaux de source, audits, tests Kotlin/JVM isolés, tests Python, contrôles XML/JSON et documentation peuvent continuer sans consommer ce quota, lorsqu'ils sont réalisables dans l'environnement.

## Audit du planificateur historique

Les éléments Library consultés comprennent :
- `ORION_COMPTE_RENDU_0.6.0.md`
- `ORION_ULTIMATE_0.6.0_INTEGRATION.patch`
- `ORION_ULTIMATE_0.6.1_CORRECTIFS_VALIDATION.patch`
- `ORION_RAPPORT_VALIDATION_0.6.1.md`

Les rapports historiques décrivent un mécanisme de rappels ponctuels :
- persistance dans les préférences ;
- restauration après `BOOT_COMPLETED` et `MY_PACKAGE_REPLACED` ;
- suppression de l'entrée persistante à déclenchement ;
- notification conditionnée par l'autorisation Android 13+ ;
- aucune récurrence ni planification calendaire avancée.

Le correctif 0.6.1 décrit `ReminderBootReceiver`, `ReminderReceiver` et `ReminderScheduler`. Les rapports historiques indiquent une compilation Kotlin ciblée de `ReminderScheduler` avec stubs, mais pas une compilation Android complète ni un test réel sur téléphone.

## État du dépôt de travail au moment de l'audit

Branche : `audit/foundation-0.5.0-integration-status-20261201`

HEAD connue avant ce rapport : `0e7b2212ba58b8f68d4c96b3b7539864256bf0e1`

L'arborescence Android actuellement visible dans cette branche contient `MainActivity.kt`, `TermuxQwenModelGateway.kt`, `WikipediaSearchProvider.kt` et, sous `core/`, `OrionCore.kt`, `OrionFileDataRepository.kt`, `OrionUnifiedSearchEngine.kt`. Aucun fichier `ReminderScheduler`, `ReminderBootReceiver` ou `ReminderReceiver` n'apparaît dans ces deux répertoires inspectés. Le rappel historique n'est donc pas démontré comme raccordé à la branche de travail actuelle.

## Décision d'intégration

Ne pas créer un second planificateur. Ne pas porter aveuglément les anciens fichiers 0.6.x dans le CORE actuel : l'implémentation doit d'abord être confrontée à la source complète de la fondation et à son stockage de tâches/rappels, afin de préserver l'unicité du planificateur et de la mémoire.

Le rapport 0.6.0 précise que les rappels sont ponctuels et que les récurrences ne sont pas intégrées. Cette limite est conservée explicitement.

## Vérifications

- PASS — rapports et patchs historiques retrouvés dans la Library.
- PASS — arborescence Android du dépôt de travail consultée.
- PASS — absence de fichiers de rappel dans les deux répertoires inspectés constatée.
- NOT TESTED — comportement des alarmes sur Android 15 / Infinix X6725.
- NOT TESTED — compilation Android/APK ; quota actuellement consommé.
- BLOCKED — intégration sûre du planificateur historique jusqu'à inspection de la source complète de fondation.

## Règle de reprise

Quand la source complète sera disponible, auditer d'abord les classes de tâches, rappels, receivers, stockage, permissions et tests existants. Réutiliser le mécanisme unique déjà présent s'il existe ; sinon, porter et raccorder le planificateur 0.6.x au CORE unique, avec tests ciblés avant toute compilation APK.

