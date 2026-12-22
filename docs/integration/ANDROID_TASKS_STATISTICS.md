# Intégration Android — statistiques et tâches personnelles

- `OrionStatisticsEngine` et `OrionStatisticsCapability` sont enregistrés dans le registre de capacités CORE.
- L'écran Android « Statistiques » appelle le moteur déterministe local.
- `OrionTaskManager` persiste via `AndroidEncryptedOrionTaskStore`, dans les préférences déjà chiffrées par Android Keystore.
- `OrionTaskCapabilities` enregistre `tasks.list`, `tasks.create` et `tasks.complete`. Les créations et clôtures sont destructives et exigent la confirmation à usage unique du registre CORE.

Limites : l'écran natif de gestion des tâches et les rappels ne sont pas raccordés. Les tests Kotlin sont inclus, mais non exécutés.
