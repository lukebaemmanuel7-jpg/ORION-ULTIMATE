# Patch de consentement — ORION 1.13.3

## Objectif
Les fonctions d'apprentissage automatique et de traitement proactif doivent être désactivées sur une installation neuve. L'utilisateur peut les activer explicitement depuis les réglages.

## Modifications exactes dans OrionSettings.kt

Remplacer :

```kotlin
get() = prefs.getBoolean("proactive", true)
```

par :

```kotlin
get() = prefs.getBoolean("proactive", false)
```

Et remplacer :

```kotlin
get() = prefs.getBoolean("learning", true)
```

par :

```kotlin
get() = prefs.getBoolean("learning", false)
```

Ne pas réinitialiser les préférences existantes : les valeurs déjà choisies par l'utilisateur restent inchangées. Seules les installations n'ayant aucune valeur enregistrée utilisent le nouveau défaut false.

## Validation exigée
- Test installation neuve : les deux options sont off.
- Test mise à niveau : les valeurs déjà enregistrées sont conservées.
- Test worker : aucun traitement proactif si le réglage est off.
- Test apprentissage : aucune mémorisation automatique si le réglage est off.
- Vérifier que les deux interrupteurs de l'interface reflètent les valeurs natives.

## État
Patch appliqué à la copie locale auditée, documenté ici pour portage cohérent dans la source Android versionnée. Ne pas annoncer ce changement comme déjà livré dans l'APK.
