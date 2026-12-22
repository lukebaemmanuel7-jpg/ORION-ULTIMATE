# Intégration Android — statistiques et tâches personnelles

- `OrionStatisticsEngine` et `OrionStatisticsCapability` sont enregistrés dans le registre de capacités CORE.
- L'écran Android « Statistiques » appelle le moteur déterministe local.
- `OrionTaskManager` persiste via `AndroidEncryptedOrionTaskStore`, dans les préférences déjà chiffrées par Android Keystore.
- `OrionTaskCapabilities` enregistre `tasks.list`, `tasks.create`, `tasks.complete` et `tasks.attach_reminder`. Les créations et clôtures sont destructives et exigent la confirmation à usage unique du registre CORE ; l'association du rappel est une mise à jour de liaison interne auditée par CORE.

Limites : les échéances sont saisies sous forme de délai relatif en minutes ; il n'y a pas encore de calendrier/date-picker. Les rappels sont ponctuels via `OrionReminderScheduler` ; les tests Kotlin sont inclus, mais non exécutés.


## Interface native — mise à jour
- Un écran « Tâches personnelles » est désormais accessible depuis la page Modules.
- Il affiche les compteurs et les tâches locales, permet de créer une tâche et de demander sa clôture.
- Les mutations passent par `tasks.create` et `tasks.complete` dans le registre CORE, avec confirmation ponctuelle liée aux arguments exacts. Le formulaire accepte une échéance relative facultative en minutes.
- Le stockage reste celui d'`AndroidEncryptedOrionTaskStore`.
- Le formulaire accepte une échéance relative facultative et un rappel relatif facultatif. Le rappel est planifié par `OrionReminderScheduler`, son identifiant est lié à la tâche chiffrée via `tasks.attach_reminder` dans le registre CORE, il est annulé lorsque la tâche est terminée et l'écran reflète les rappels expirés ou annulés. L'écran Rappels reste accessible séparément ; une annulation depuis cet écran est reflétée comme rappel inactif dans la liste des tâches.
