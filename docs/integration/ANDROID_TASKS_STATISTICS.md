# Intégration Android — statistiques et tâches personnelles

La branche unifiée contient désormais les briques Kotlin de statistiques descriptives et de gestion des tâches personnelles.

## Intégration active
- `OrionStatisticsEngine` et `OrionStatisticsCapability` sont enregistrés dans le registre de capacités CORE.
- L'écran Android « Statistiques » appelle le moteur déterministe local.
- `OrionTaskManager` utilise `AndroidEncryptedOrionTaskStore`, qui persiste dans les préférences déjà chiffrées par Android Keystore.
- `OrionTaskCapabilities` enregistre `tasks.list`, `tasks.create` et `tasks.complete` dans le registre CORE. Les créations et clôtures sont marquées destructives et exigent la confirmation à usage unique déjà imposée par le registre.

## Limites explicites
- L'écran natif de gestion des tâches et les rappels Android ne sont pas raccordés dans cette étape.
- Les interfaces natives supplémentaires du prototype de statistiques restent à examiner avant intégration ; elles dépendent d'un service locator et de composants qui ne sont pas tous présents dans la branche de référence.
- Ces fichiers n'ont pas été compilés ni testés ici. Les tests Kotlin sont inclus pour la campagne AI Studio.
